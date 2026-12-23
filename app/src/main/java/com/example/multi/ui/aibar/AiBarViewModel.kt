package com.example.multi.ui.aibar

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.TaskPriority
import com.example.multi.data.DraftStore
import com.example.multi.data.EventReminders
import com.example.multi.data.EventsRepository
import com.example.multi.data.NotesRepository
import com.example.multi.data.TasksRepository
import com.example.multi.data.assistant.Assistant
import com.example.multi.data.assistant.AssistantProblem
import com.example.multi.data.assistant.Notice
import com.example.multi.data.assistant.Sent
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.events.REMINDER_FAILED
import com.example.multi.ui.events.SaveEventResult
import com.example.multi.ui.events.createEvent
import com.example.multi.ui.voice.ReturnedRequest
import com.example.multi.ui.voice.ReturnedWhy
import com.example.multi.ui.voice.SpokenRequests
import com.example.multi.ui.voice.VoiceTarget
import com.example.multi.ui.voice.VoiceWords
import com.example.multi.ui.voice.voiceWordsFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.util.Locale

/** What the AI bar tells the person after Save, in a snackbar. */
sealed interface AiBarMessage {
    /** What was sent was saved, as a [target]. */
    data class Saved(val target: VoiceTarget) : AiBarMessage

    data class Error(val text: String) : AiBarMessage

    /** Android 12 or newer needs "Alarms & reminders" before an event with a reminder is saved. */
    data object AlarmPermissionNeeded : AiBarMessage
}

/** Immutable snapshot the AI bar and its sheet render from. */
data class AiBarUiState(
    /** What is typed in the bar: one text for the whole app. */
    val text: String = "",
    /** Whether the bar is open, as a sheet over the page. */
    val isOpen: Boolean = false,
    /** What Send made of [text], shown on a card until it's saved; null while the person types. */
    val item: AiBarItem? = null,
    /** Whether [item] is being saved. */
    val isSaving: Boolean = false,
    val message: AiBarMessage? = null,
    /** The day dates are picked from. */
    val today: LocalDate,
    /** Whether it's open for a spoken request (#744), which shows it even while the bar rests hidden. */
    val isSpoken: Boolean = false,
) {
    /** Text can be sent, once, while there is some. */
    val canSend: Boolean get() = item == null && text.isNotBlank()

    /** What the bar shows when it rests: [text], or nothing while what was sent is being saved. */
    val shownText: String get() = if (isSaving) "" else text
}

/**
 * Owns the AI bar (#759): one text for the whole app, which the AI page shows
 * in its own box too. On a phone that is connected to AI Multi, Send asks its
 * assistant (#766), and the text stays until the AI has answered it.
 * Otherwise, or when the person would rather add it on this phone, it becomes
 * a task, an event or a note, understood on the phone (#738), and nothing
 * leaves it.
 *
 * What is typed, whether the bar is open, and what was sent are kept in
 * [store] as each changes, as the box [BOX], so switching screens, closing
 * Multi or restarting the phone loses nothing: the bar opens again as it was.
 * The text goes only once what was sent is saved, from its card, or once Edit
 * has handed it to its editor, which keeps it from there: the event sheet in
 * [store] too (#757), and a note as soon as it opens. The task sheet keeps
 * its text only while the app runs (#816), so for a task the bar keeps its
 * own until that sheet closes: if Android ends the app first, the bar has it
 * again.
 *
 * Home's spoken requests go to the assistant here too ([SpokenRequests],
 * #744), each as a question of its own: the sheet opens with its answer, and
 * what is typed stays as it is.
 *
 * @param assistant AI Multi's, or null in a build without AI Multi's address.
 * @param clock injected, so tests choose the day that "tomorrow" counts from.
 * @param words the phone's language, which the sentence is understood in.
 */
class AiBarViewModel(
    private val store: DraftStore,
    private val tasks: TasksRepository,
    private val notes: NotesRepository,
    private val events: EventsRepository,
    private val reminders: EventReminders,
    private val assistant: Assistant? = null,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val words: () -> VoiceWords = { voiceWordsFor(Locale.getDefault()) },
) : ViewModel(), SpokenRequests {

    private val _uiState = MutableStateFlow(kept())
    val uiState: StateFlow<AiBarUiState> = _uiState.asStateFlow()

    private val _returned = MutableStateFlow<ReturnedRequest?>(null)
    override val returned: StateFlow<ReturnedRequest?> = _returned.asStateFlow()

    /** The spoken request that waits for the person to agree to AI Multi's notice, which "Agree and send" sends. */
    private var spokenWaiting: String? = null

    /** Whether the task sheet has what Edit handed it, while [store] still keeps it in case the app ends. */
    private var handedToTaskSheet = false

    private fun kept(): AiBarUiState {
        val fields = store.draft(BOX).orEmpty()
        return AiBarUiState(
            text = fields[TEXT].orEmpty(),
            isOpen = fields[OPEN] == true.toString(),
            item = AiBarItem.of(fields.filterKeys { it.startsWith(SENT) }.mapKeys { it.key.removePrefix(SENT) }),
            today = LocalDate.now(clock),
        )
    }

    /** Changes the state with [change], and keeps on the phone what it has to. */
    private fun change(change: (AiBarUiState) -> AiBarUiState) {
        _uiState.update(change)
        keep()
    }

    private fun keep() {
        if (handedToTaskSheet) return // What the store has is what the task sheet has, until it closes.
        val state = _uiState.value
        store.keep(
            BOX,
            buildMap {
                if (state.text.isNotEmpty()) put(TEXT, state.text)
                if (state.isOpen) put(OPEN, true.toString())
                state.item?.fields()?.forEach { (name, value) -> put(SENT + name, value) }
            },
        )
    }

    /** Opens the bar as a sheet over the page, as it was left. */
    fun open() = change { it.copy(isOpen = true, today = LocalDate.now(clock)) }

    /** Closes the sheet with ⌄, Back or a swipe. What is typed stays. */
    fun close() = change { it.copy(isOpen = false, isSpoken = false) }

    /**
     * The text typed in the open bar. What the keyboard still sends once the
     * bar has closed, or once the text was sent, changes nothing (#818).
     */
    fun type(text: String) {
        if (_uiState.value.isOpen) typeOnPage(text)
    }

    /** The text typed in the AI page's box. */
    fun typeOnPage(text: String) {
        val state = _uiState.value
        if (state.item != null || state.text == text || assistant?.state?.value?.isAnswering == true) return
        change { it.copy(text = text) }
    }

    /**
     * Sends the text to AI Multi's assistant, or without one shows what it
     * makes, on a card, without saving anything. Empty text can't be sent.
     *
     * @param agreesTo what AI Multi asks before the first question, when the person has just agreed to it.
     */
    fun send(agreesTo: Notice? = null) {
        val spoken = spokenWaiting
        if (agreesTo != null && spoken != null && assistant != null) {
            // The notice came with a spoken request: it's what goes once the person agrees.
            viewModelScope.launch { askFor(assistant, spoken, agreesTo) }
            return
        }
        val state = _uiState.value
        if (!state.canSend) return
        if (assistant == null) return addOnPhone()
        spokenWaiting = null
        _uiState.update { it.copy(today = LocalDate.now(clock)) }
        viewModelScope.launch {
            when (assistant.send(state.text, agreesTo)) {
                Sent.ANSWERED -> change { it.copy(text = "") }
                Sent.NOT_ANSWERED -> Unit
                Sent.NO_ASSISTANT -> addOnPhone()
            }
        }
    }

    /**
     * A spoken request from Home (#744). On a phone connected to AI Multi,
     * what was [heard] goes to its assistant, as a question of its own, and
     * the sheet opens on its answer and what it proposes, even while the bar
     * rests hidden. It comes back on [returned], and the sheet closes, when
     * the assistant can't take it: no connection, this phone's daily messages
     * or AI Multi's used up (its planner answers then), an answer that broke
     * off without a proposal, or another question still on its way.
     */
    override fun ask(heard: String): Boolean {
        val assistant = assistant ?: return false
        val now = assistant.state.value
        if (!now.isOn) return false
        when {
            now.isAnswering -> _returned.value = ReturnedRequest(heard, ReturnedWhy.BUSY)
            now.left(LocalDate.now(clock)) == 0 -> _returned.value = ReturnedRequest(heard, ReturnedWhy.USED_UP)
            else -> {
                change { it.copy(isOpen = true, isSpoken = true, today = LocalDate.now(clock)) }
                viewModelScope.launch { askFor(assistant, heard, agreesTo = null) }
            }
        }
        return true
    }

    override fun consumeReturned() {
        _returned.value = null
    }

    private suspend fun askFor(assistant: Assistant, heard: String, agreesTo: Notice?) {
        spokenWaiting = null
        val sent = assistant.send(heard, agreesTo)
        val after = assistant.state.value
        val why = when (sent) {
            Sent.ANSWERED -> return
            Sent.NO_ASSISTANT -> null
            Sent.NOT_ANSWERED -> when (after.problem) {
                // The sheet shows the notice, and "Agree and send" sends what was heard.
                is AssistantProblem.NeedsYes -> {
                    spokenWaiting = heard
                    return
                }
                AssistantProblem.Unreachable -> ReturnedWhy.OFFLINE
                AssistantProblem.UsedUp -> ReturnedWhy.USED_UP
                null -> {
                    val answer = after.chat.turns.lastOrNull()?.takeIf { it.question == heard }?.answer
                    // The person went to another chat meanwhile, or has changes to decide on.
                    if (answer == null || answer.proposal != null) return
                    ReturnedWhy.NO_AI
                }
                else -> ReturnedWhy.NO_AI
            }
        }
        assistant.dismissProblem()
        change { it.copy(isOpen = false, isSpoken = false) }
        _returned.value = ReturnedRequest(heard, why)
    }

    /** Shows what the phone makes of the text by itself, on a card. */
    fun addOnPhone() {
        val state = _uiState.value
        if (!state.canSend) return
        assistant?.dismissProblem()
        change { it.copy(item = AiBarItem.of(state.text, LocalDate.now(clock), words())) }
    }

    /** A day picked on the card, or none. What to check about a guessed day goes with it. */
    fun pickDate(date: LocalDate?) = change { it.copy(item = it.item?.copy(date = date, dateNote = null)) }

    /** A priority picked on a task's card. */
    fun pickPriority(priority: TaskPriority) = change { it.copy(item = it.item?.copy(priority = priority)) }

    /**
     * Saves what was sent, and only then drops the text. The sheet closes at
     * once; if the item can't be saved, it opens again with everything, and
     * says why. On the AI page, the card just stays.
     */
    fun save() {
        val state = _uiState.value
        val item = state.item ?: return
        if (state.isSaving || !item.canSave) return
        if (item.target == VoiceTarget.EVENT && item.time != null && !reminders.canScheduleExactAlarms()) {
            _uiState.update { it.copy(message = AiBarMessage.AlarmPermissionNeeded) }
            return
        }
        change { it.copy(isOpen = false, isSaving = true) }
        viewModelScope.launch {
            val error = try {
                saveAs(item)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Couldn't save the ${item.target.name.lowercase()}"
            }
            if (error == null) {
                change { AiBarUiState(message = AiBarMessage.Saved(item.target), today = it.today) }
            } else {
                change { it.copy(isOpen = state.isOpen, isSaving = false, message = AiBarMessage.Error(error)) }
            }
        }
    }

    /** Saves [item] as what it is, and says what went wrong, or null when nothing did. */
    private suspend fun saveAs(item: AiBarItem): String? = when (item.target) {
        VoiceTarget.TASK -> null.also { tasks.insert(item.task()) }
        VoiceTarget.NOTE -> null.also { notes.insert(item.note()) }
        VoiceTarget.EVENT -> when (createEvent(item.event(), events, reminders)) {
            is SaveEventResult.Saved -> null
            SaveEventResult.ReminderFailed -> REMINDER_FAILED
            // Asked before saving: Android took the permission back meanwhile.
            SaveEventResult.ExactAlarmPermissionNeeded -> "Allow Alarms & reminders for AI Multi, then save the event again"
        }
    }

    /**
     * Hands what was sent to its editor and returns it, for the shell to open
     * its [AiBarItem.editor] filled in: New task, the event sheet or a new
     * note. The bar is empty again.
     */
    fun edit(): AiBarItem? {
        val item = _uiState.value.item ?: return null
        change { it.copy(isOpen = false) } // In case the app ends while the task sheet has it.
        handedToTaskSheet = item.target == VoiceTarget.TASK
        change { AiBarUiState(today = it.today) }
        return item
    }

    /** The task sheet closed: saved, discarded or kept there. Anything Edit handed it is its own now. */
    fun taskSheetClosed() {
        if (!handedToTaskSheet) return
        handedToTaskSheet = false
        keep()
    }

    fun consumeMessage() = _uiState.update { it.copy(message = null) }

    companion object {
        /** The bar's name among the boxes that keep what was typed in them. */
        const val BOX = "ai-bar"

        private const val TEXT = "text"
        private const val OPEN = "open"
        private const val SENT = "sent."

        /** Factory so the shell can hand in what the [ServiceLocator] provides. */
        fun factory(context: Context): ViewModelProvider.Factory {
            val appContext = context.applicationContext
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(AiBarViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return AiBarViewModel(
                        store = ServiceLocator.provideDraftStore(appContext),
                        tasks = ServiceLocator.provideTasksRepository(appContext),
                        notes = ServiceLocator.provideNotesRepository(appContext),
                        events = ServiceLocator.provideEventsRepository(appContext),
                        reminders = ServiceLocator.provideEventReminders(appContext),
                        assistant = ServiceLocator.provideAssistant(appContext),
                    ) as T
                }
            }
        }
    }
}

package com.example.multi.ui.events

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.Event
import com.example.multi.Note
import com.example.multi.data.DraftStore
import com.example.multi.data.EventReminders
import com.example.multi.data.EventsRepository
import com.example.multi.data.NotesRepository
import com.example.multi.ui.voice.EventPrefill
import com.example.multi.util.toDayOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.withContext

/**
 * The event sheet, open.
 *
 * @property event the event it edits, as it was when the sheet opened, or null for a new one.
 * @property start what the sheet shows before the person changes anything.
 * @property form what it shows now.
 * @property error why it couldn't be saved, until something in it changes.
 * @property opening goes up each time a sheet opens, so one that comes back is drawn anew.
 */
data class EventSheet(
    val event: Event?,
    val start: EventForm,
    val form: EventForm = start,
    val error: String? = null,
    val opening: Int = 0,
) {
    val isNew: Boolean get() = event == null

    /** The sheet's name among the boxes that keep what was typed in them. */
    val box: String get() = event?.let { eventBox(it.id) } ?: NEW_EVENT_BOX

    /** What the person changed, field by field. */
    val changes: Map<String, String>
        get() {
            val before = start.fields()
            return form.fields().filter { (name, value) -> before[name] != value }
        }
}

/** What the event sheet tells the person after an action. */
sealed interface EventEditorMessage {
    /** [event] is saved: whether it's a new one, and whether that or its new day puts it where it wasn't before. */
    data class Saved(val event: Event, val isNew: Boolean, val isMoved: Boolean) : EventEditorMessage

    /** [event] went to the trash; Undo brings it back with its reminder. */
    data class MovedToTrash(val event: Event) : EventEditorMessage

    /** Discard threw away what was typed in [sheet]; Undo opens it again. */
    data class DraftDiscarded(val sheet: EventSheet) : EventEditorMessage

    /** Android 12 or newer needs "Alarms & reminders" before an event with a reminder is saved. */
    data object AlarmPermissionNeeded : EventEditorMessage

    data class Error(val text: String) : EventEditorMessage
}

/** Immutable snapshot the event sheet renders from. */
data class EventEditorUiState(
    /** The sheet, or null while it's closed. */
    val sheet: EventSheet? = null,
    val message: EventEditorMessage? = null,
    /** The ID of an event's note, for the screen to open. */
    val noteToOpen: Long? = null,
)

/**
 * Owns the event sheet (#761), which creates and edits events: their text,
 * day or repeat, start time, address and reminder, moving them to the trash,
 * and Undo.
 *
 * What is typed is kept in [drafts] at every change, and which sheet is open
 * too, so it comes back after the app closes or the phone restarts (#757).
 * Closing the sheet keeps it for the next time that sheet opens; only saving
 * and Discard drop it.
 *
 * Sync can change an event while its sheet is open or keeps something typed.
 * Saving saves only what the person changed, and opening it again shows the
 * rest as it is now.
 *
 * @param clock injected, so tests choose the moment.
 * @param screen the name in [drafts] of the page the sheet opens over, which
 *   keeps the sheet left open there: the Calendar, or Search (#765).
 */
class EventEditorViewModel(
    private val events: EventsRepository,
    private val notes: NotesRepository,
    private val reminders: EventReminders,
    private val drafts: DraftStore,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val screen: String = SCREEN,
) : ViewModel() {

    private val _uiState = MutableStateFlow(EventEditorUiState())
    val uiState: StateFlow<EventEditorUiState> = _uiState.asStateFlow()

    private var openings = 0

    /** The boxes whose sheet is being saved: what they still keep is for that one only. */
    private val saving = mutableSetOf<String>()

    /** Opens the sheet for a new event on [day], with what was typed in it before if it was closed without saving. */
    fun newEvent(day: LocalDate) {
        val start = EventForm().on(day)
        open(event = null, start = start, form = start.with(kept(NEW_EVENT_BOX)))
    }

    /**
     * Opens the sheet for a new event filled in from a spoken request or the
     * AI bar, instead of what was typed in it before. Nothing is saved until
     * Save. A request that says nothing about the event opens it on [day].
     */
    fun newEvent(prefill: EventPrefill, day: LocalDate) {
        if (prefill == EventPrefill()) return newEvent(day)
        open(event = null, start = EventForm(), form = EventForm.of(prefill))
    }

    /** Opens the sheet for [event], with the changes typed before if it was closed without saving. */
    fun openEvent(event: Event) {
        val start = EventForm.of(event)
        open(event, start, form = start.with(kept(eventBox(event.id))))
    }

    /** Opens the sheet for the event [id], unless it's gone, and gives [onFound] the event first. */
    fun openEvent(id: Long, onFound: (Event) -> Unit = {}) = launchCatching("Couldn't open the event") {
        val event = events.getEvents().firstOrNull { it.id == id }
        if (event == null) {
            if (drafts.openBox(screen) == eventBox(id)) drafts.setOpenBox(screen, null)
        } else {
            onFound(event)
            openEvent(event)
        }
    }

    /**
     * Leaves the sheet that was open when the app closed as it is, since the
     * calendar was asked for something else, such as a reminder's day. What was
     * typed in it waits for the next time it opens.
     */
    fun leaveClosed() {
        if (_uiState.value.sheet == null) drafts.setOpenBox(screen, null)
    }

    /** Opens the sheet that was open when the app closed, as it was. */
    fun reopen() {
        if (_uiState.value.sheet != null) return
        val box = drafts.openBox(screen) ?: return
        val id = eventIdOf(box)
        if (id != null) {
            openEvent(id)
        } else if (box == NEW_EVENT_BOX) {
            val kept = kept(box)
            val start = kept[DAY]?.toDayOrNull()?.let { EventForm().on(it) } ?: EventForm()
            open(event = null, start = start, form = start.with(kept))
        }
    }

    private fun EventForm.with(changes: Map<String, String>): EventForm =
        if (changes.isEmpty()) this else EventForm.of(fields() + changes)

    private fun kept(box: String): Map<String, String> = if (box in saving) emptyMap() else drafts.draft(box).orEmpty()

    private fun open(event: Event?, start: EventForm, form: EventForm) = open(EventSheet(event, start, form))

    private fun open(sheet: EventSheet) {
        _uiState.update { it.copy(sheet = sheet.copy(opening = ++openings)) }
        drafts.setOpenBox(screen, sheet.box)
        keepOpen(sheet)
    }

    /** Keeps what [sheet] shows while it's open: for a new event, that's also the day it opened on. */
    private fun keepOpen(sheet: EventSheet) {
        val day = sheet.start.date.takeIf { sheet.isNew }
        drafts.keep(sheet.box, if (day == null) sheet.changes else sheet.changes + (DAY to day))
    }

    /**
     * Something was typed or picked in the sheet that opened [opening]th. What
     * it still sends once it has closed, such as the keyboard letting go of
     * the word being typed, changes nothing (#818).
     */
    fun change(opening: Int, form: EventForm) {
        val sheet = _uiState.value.sheet?.takeIf { it.opening == opening && it.form != form } ?: return
        val changed = sheet.copy(form = form, error = null)
        _uiState.update { it.copy(sheet = changed) }
        keepOpen(changed)
    }

    /** Closes the sheet with ×, Back or a swipe, keeping what was typed for when it opens again. */
    fun close() {
        val sheet = takeSheet() ?: return
        drafts.keep(sheet.box, sheet.changes)
    }

    /** Closes the sheet and throws away what was typed in it, with Undo when that was anything. */
    fun discard() {
        val sheet = takeSheet() ?: return
        drafts.drop(sheet.box)
        if (sheet.changes.isNotEmpty()) tell(EventEditorMessage.DraftDiscarded(sheet))
    }

    /** Takes the open sheet off the screen. */
    private fun takeSheet(): EventSheet? {
        val sheet = _uiState.value.sheet ?: return null
        _uiState.update { it.copy(sheet = null) }
        drafts.setOpenBox(screen, null)
        return sheet
    }

    /**
     * Saves the open sheet, as a new event or as the event's changes, and
     * closes it. If it can't be saved, it opens again with everything in it,
     * and says why.
     */
    fun save() {
        if (_uiState.value.sheet?.form?.canSave != true) return
        val sheet = takeSheet() ?: return
        if (!sheet.isNew && sheet.changes.isEmpty()) return drafts.drop(sheet.box)
        saving += sheet.box
        viewModelScope.launch {
            val result = try {
                save(sheet)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            } finally {
                saving -= sheet.box
            }
            when (result) {
                is SaveEventResult.Saved -> {
                    // Unless a new sheet for the next event is open already, and keeps its own text there.
                    if (_uiState.value.sheet?.box != sheet.box) drafts.drop(sheet.box)
                    tell(EventEditorMessage.Saved(result.event, isNew = sheet.isNew, isMoved = result.event.date != sheet.event?.date))
                }
                SaveEventResult.ExactAlarmPermissionNeeded -> {
                    bringBack(sheet, error = null)
                    tell(EventEditorMessage.AlarmPermissionNeeded)
                }
                SaveEventResult.ReminderFailed -> bringBack(sheet, REMINDER_FAILED)
                null -> bringBack(sheet, "Couldn't save the event")
            }
        }
    }

    /** Opens [sheet] again with the [error] that kept it from being saved. */
    private fun bringBack(sheet: EventSheet, error: String?) {
        val openNow = _uiState.value.sheet
        if (openNow == null || openNow.changes.isEmpty()) {
            open(sheet.copy(error = error))
        } else if (error != null) {
            // The person types in another one by now. This one's text waits in its box.
            tell(EventEditorMessage.Error(error))
        }
    }

    private suspend fun save(sheet: EventSheet): SaveEventResult {
        val opened = sheet.event
        return if (opened == null) {
            createEvent(sheet.form.applyTo(Event(title = "", description = "")), events, reminders)
        } else {
            updateEvent(sheet.form.applyTo(opened), from = opened, events, reminders, now = LocalDateTime.now(clock))
        }
    }

    /** Closes the sheet, moves its event to the trash and cancels its reminder. */
    fun moveToTrash() {
        val opened = _uiState.value.sheet?.event ?: return
        takeSheet()
        drafts.drop(eventBox(opened.id))
        launchCatching("Couldn't move the event to the trash") {
            // As it's saved now, since sync can have changed it.
            val event = events.getEvents().firstOrNull { it.id == opened.id } ?: return@launchCatching
            events.moveToTrash(event)
            reminders.cancel(event)
            tell(EventEditorMessage.MovedToTrash(event))
        }
    }

    /**
     * Closes the sheet, keeping what was typed, and opens the note attached to
     * its event, or a new one attached to it ([EventEditorUiState.noteToOpen]).
     */
    fun openNote() {
        val event = _uiState.value.sheet?.event ?: return
        close()
        launchCatching("Couldn't open the note") {
            val all = notes.getNotes()
            val note = attachedNotes(all)[event.id] ?: all.lastOrNull { it.attachmentUri == noteAttachment(event.id) }
            val time = clock.millis()
            val id = note?.id ?: notes.insert(
                Note(header = event.title, content = "", created = time, lastOpened = time, attachmentUri = noteAttachment(event.id)),
            )
            _uiState.update { it.copy(noteToOpen = id) }
        }
    }

    /** Undoes what [message] said was done, also once the page that this is for has closed. */
    suspend fun undo(message: EventEditorMessage) {
        when (message) {
            is EventEditorMessage.DraftDiscarded -> {
                // Kept for its sheet, and shown at once unless another sheet is open.
                if (_uiState.value.sheet == null) open(message.sheet) else drafts.keep(message.sheet.box, message.sheet.changes)
            }
            is EventEditorMessage.MovedToTrash -> withContext(NonCancellable) {
                catching("Couldn't bring the event back") {
                    events.observeTrash().first().firstOrNull { it.id == message.event.id }?.let { restoreEvent(it, events, reminders) }
                }
            }
            else -> Unit
        }
    }

    fun consumeMessage() = _uiState.update { it.copy(message = null) }

    fun consumeNoteToOpen() = _uiState.update { it.copy(noteToOpen = null) }

    private fun tell(message: EventEditorMessage) = _uiState.update { it.copy(message = message) }

    private fun launchCatching(error: String, block: suspend () -> Unit) {
        viewModelScope.launch { catching(error, block) }
    }

    private suspend fun catching(error: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            tell(EventEditorMessage.Error(error))
        }
    }

    companion object {
        /** The Calendar's name in [DraftStore], which keeps the sheet open on each screen. */
        const val SCREEN = "calendar"

        /** The day a new event's sheet opened on, next to what was typed in it. */
        private const val DAY = "day"

        /** Factory so the screen can hand in the dependencies from the [com.example.multi.di.ServiceLocator]. */
        fun factory(
            events: EventsRepository,
            notes: NotesRepository,
            reminders: EventReminders,
            drafts: DraftStore,
            screen: String = SCREEN,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(EventEditorViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return EventEditorViewModel(events, notes, reminders, drafts, screen = screen) as T
                }
            }
    }
}

/** What a note attached to the event [id] has as its attachment. */
private fun noteAttachment(id: Long) = "event:$id"

/**
 * Each event's attached note, by event ID. Notes without text don't count. If
 * several notes are attached to one event, the last one in [notes] wins.
 */
internal fun attachedNotes(notes: List<Note>): Map<Long, Note> =
    notes.filter { it.content.isNotBlank() }
        .mapNotNull { note -> note.attachmentUri?.let(::eventIdOf)?.let { id -> id to note } }
        .toMap()

/** What each event's sheet calls its attached note, by event ID: the note's title, or its first words when it has none. */
internal fun attachedNoteTitles(notes: List<Note>): Map<Long, String> =
    attachedNotes(notes).mapValues { (_, note) -> note.header.ifBlank { note.content.trim().lineSequence().first() } }

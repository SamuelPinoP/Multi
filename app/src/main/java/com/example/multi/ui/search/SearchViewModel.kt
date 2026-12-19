package com.example.multi.ui.search

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.multi.WeeklyGoal
import com.example.multi.data.DraftStore
import com.example.multi.data.EventsRepository
import com.example.multi.data.NotesRepository
import com.example.multi.data.SearchWords
import com.example.multi.data.TasksRepository
import com.example.multi.data.WeeklyGoalsPreferences
import com.example.multi.data.WeeklyGoalsRepository
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.events.attachedNoteTitles
import com.example.multi.ui.goals.GoalSheet
import com.example.multi.ui.home.everyMinute
import com.example.multi.withRemainingFromDays
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate

/**
 * Immutable snapshot Search renders from (#765).
 *
 * @property now when this was put together, which "Edited today" counts from.
 * @property isLoading whether it's still looking for the words that the page came back with.
 * @property words the words that [groups] have: the ones typed, or for a moment the ones before them.
 * @property groups the kinds with something found, in order.
 * @property failed the kinds that couldn't be searched.
 */
data class SearchUiState(
    val today: LocalDate,
    val now: Long,
    val isLoading: Boolean = false,
    val words: SearchWords = SearchWords(),
    val groups: List<SearchGroup> = emptyList(),
    val failed: List<SearchKind> = emptyList(),
) {
    /** How many items were found, listed or not. */
    val count: Int get() = groups.sumOf { it.count }
}

/** The box that keeps what was typed in Search, under [SEARCH_TEXT]. */
internal const val SEARCH_BOX = "search"
internal const val SEARCH_TEXT = "text"

/** Search's names for the sheets that open over it, among the pages that keep the one left open. */
internal const val SEARCH_EVENT = "search-event"
internal const val SEARCH_GOAL = "search-goal"

/** Forgets the last search, so the next one starts empty. Only an app that reopens on Search shows it again. */
internal fun DraftStore.startNewSearch() {
    drop(SEARCH_BOX)
    setOpenBox(SEARCH_EVENT, null)
    setOpenBox(SEARCH_GOAL, null)
}

/**
 * Owns Search (#765): finds the tasks, events, notes and goals with the words
 * typed, on the phone alone, and follows every change to them. What is in the
 * Trash is never found.
 *
 * The words are kept in [state], for when Android ends the app's process, and
 * in [drafts], for when the person closes the app and opens it again.
 *
 * @param minutes ticks when the minute changes: tests tick it themselves.
 * @param dispatcher where the results are put in order, off the main thread.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class SearchViewModel(
    private val tasks: TasksRepository,
    private val events: EventsRepository,
    private val notes: NotesRepository,
    private val goals: WeeklyGoalsRepository,
    private val goalsPreferences: WeeklyGoalsPreferences,
    private val drafts: DraftStore,
    private val state: SavedStateHandle,
    private val clock: Clock = Clock.systemDefaultZone(),
    minutes: Flow<Unit> = everyMinute(clock),
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    /** What's in the field. */
    val text: StateFlow<String> = state.getStateFlow(TEXT, drafts.draft(SEARCH_BOX)?.get(SEARCH_TEXT).orEmpty())

    /** The kinds listed in full, for as long as the words stay the same. */
    private data class InFull(val words: SearchWords = SearchWords(), val kinds: Set<SearchKind> = emptySet())

    private val inFull = MutableStateFlow(InFull())

    /** Goes up when why a goal matters is saved: that isn't in the database, which tells of its own changes. */
    private val goalsSaved = MutableStateFlow(0)
    private val shown = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val today: Flow<LocalDate> = merge(minutes, shown).onStart { emit(Unit) }.map { today() }.distinctUntilChanged()

    val uiState: StateFlow<SearchUiState> = text.map { SearchWords.of(it) }.distinctUntilChanged()
        // Not for each letter typed fast: the phone's work for the ones before would hold up the last one's.
        .debounce { if (it.isEmpty) 0L else TYPING_PAUSE_MS }
        // The results before stay until all the new ones are here, so they change once and the page never goes blank.
        .flatMapLatest { words -> if (words.isEmpty) today.map { SearchUiState(it, clock.millis()) } else results(words) }
        .flowOn(dispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = SearchUiState(today(), clock.millis(), isLoading = !SearchWords.of(text.value).isEmpty),
        )

    /** The titles of the notes that events have, by the event's ID, for the event's sheet. */
    val noteTitles: StateFlow<Map<Long, String>> = notes.observeNotes().map(::attachedNoteTitles)
        .catch { emit(emptyMap()) }
        .flowOn(dispatcher)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyMap())

    private val _message = MutableStateFlow<String?>(null)

    /** What to tell the person, such as that a goal couldn't be saved. */
    val message: StateFlow<String?> = _message.asStateFlow()

    private fun results(words: SearchWords): Flow<SearchUiState> {
        val limits = inFull.map { if (it.words == words) it.kinds else emptySet() }.distinctUntilChanged()
        fun limitOf(kind: SearchKind): Flow<Int> =
            limits.map { if (kind in it) Int.MAX_VALUE else FEW_RESULTS }.distinctUntilChanged()

        return combine(
            combine(tasks.search(words), tasks.observeProjects(), today, limitOf(SearchKind.TASKS)) { found, projects, today, limit ->
                taskGroup(found, projects, words, today, limit)
            }.orFailed(SearchKind.TASKS),
            combine(events.search(words), today, limitOf(SearchKind.EVENTS)) { found, today, limit ->
                eventGroup(found, words, today, limit)
            }.orFailed(SearchKind.EVENTS),
            limitOf(SearchKind.NOTES).flatMapLatest { limit -> notes.search(words, limit) }
                .map { noteGroup(it, words) }
                .orFailed(SearchKind.NOTES),
            combine(goals.observeGoals(), goalsSaved, today, limitOf(SearchKind.GOALS)) { all, _, today, limit ->
                goalGroup(all, goalsPreferences::goalDescription, words, today, limit)
            }.orFailed(SearchKind.GOALS),
            today,
        ) { tasks, events, notes, goals, today ->
            val groups = listOf(tasks, events, notes, goals)
            SearchUiState(
                today = today,
                now = clock.millis(),
                words = words,
                groups = groups.filter { it.count > 0 },
                failed = groups.filter { it.failed }.map { it.kind },
            )
        }
    }

    /** This [kind], or that it failed when its items can't be read: the other kinds still show. */
    private fun Flow<SearchGroup>.orFailed(kind: SearchKind): Flow<SearchGroup> =
        catch { emit(SearchGroup(kind, results = emptyList(), count = 0, failed = true)) }

    /** The page is in front again: its words are the ones to come back to, and today may have changed meanwhile. */
    fun shown() {
        keep(text.value)
        shown.tryEmit(Unit)
    }

    /** [text] is in the field now. */
    fun type(text: String) {
        state[TEXT] = text
        keep(text)
    }

    private fun keep(text: String) = drafts.keep(SEARCH_BOX, if (text.isEmpty()) emptyMap() else mapOf(SEARCH_TEXT to text))

    /** Lists every item found of this [kind], until other words are typed. */
    fun showAll(kind: SearchKind) {
        val words = uiState.value.words
        inFull.update { InFull(words, if (it.words == words) it.kinds + kind else setOf(kind)) }
    }

    /** Goal [id] and why it matters, or null when it's gone or can't be read. */
    suspend fun goal(id: Long): Pair<WeeklyGoal, String>? = try {
        goals.getGoals().firstOrNull { it.id == id }?.let { it to goalsPreferences.goalDescription(id) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** Saves what the person changed in a goal's [sheet], as Weekly Goals does: the days done stay. */
    fun saveGoal(sheet: GoalSheet) = launchCatching("Couldn't save the goal") {
        val id = sheet.goalId ?: return@launchCatching
        val (_, description, frequency) = sheet.form
        val name = sheet.form.name.trim()
        if (name != sheet.start.name || frequency != sheet.start.frequency) {
            val goal = goals.getGoals().first { it.id == id }
            goals.update(goal.copy(header = name, frequency = frequency).withRemainingFromDays())
        }
        if (description != sheet.start.description) {
            goalsPreferences.setGoalDescription(id, description.trim())
            goalsPreferences.setGoalExpanded(id, true)
            goalsSaved.update { it + 1 }
        }
    }

    /** Deletes the goal of [sheet], for good: goals have no trash. */
    fun deleteGoal(sheet: GoalSheet) = launchCatching("Couldn't delete the goal") {
        goals.getGoals().firstOrNull { it.id == sheet.goalId }?.let { goals.delete(it) }
    }

    fun consumeMessage() {
        _message.value = null
    }

    private fun today(): LocalDate = LocalDate.now(clock)

    private fun launchCatching(error: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = error
            }
        }
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L
        private const val TYPING_PAUSE_MS = 120L
        private const val TEXT = "text"

        fun factory(context: Context): ViewModelProvider.Factory {
            val appContext = context.applicationContext
            return viewModelFactory {
                initializer {
                    SearchViewModel(
                        tasks = ServiceLocator.provideTasksRepository(appContext),
                        events = ServiceLocator.provideEventsRepository(appContext),
                        notes = ServiceLocator.provideNotesRepository(appContext),
                        goals = ServiceLocator.provideWeeklyGoalsRepository(appContext),
                        goalsPreferences = ServiceLocator.provideWeeklyGoalsPreferences(appContext),
                        drafts = ServiceLocator.provideDraftStore(appContext),
                        state = createSavedStateHandle(),
                    )
                }
            }
        }
    }
}

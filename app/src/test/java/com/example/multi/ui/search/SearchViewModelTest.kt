package com.example.multi.ui.search

import androidx.lifecycle.SavedStateHandle
import com.example.multi.Event
import com.example.multi.Note
import com.example.multi.Task
import com.example.multi.WeeklyGoal
import com.example.multi.data.FoundNotes
import com.example.multi.data.NotesRepository
import com.example.multi.data.SearchWords
import com.example.multi.testutil.FakeDraftStore
import com.example.multi.testutil.FakeEventsRepository
import com.example.multi.testutil.FakeNotesRepository
import com.example.multi.testutil.FakeTasksRepository
import com.example.multi.testutil.FakeWeeklyGoalsPreferences
import com.example.multi.testutil.FakeWeeklyGoalsRepository
import com.example.multi.ui.goals.GoalForm
import com.example.multi.ui.goals.GoalSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** Search (#765): what it finds while the person types, and how it keeps the words. Today is Wednesday, December 9, 2026. */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    /** A clock that the test moves on. */
    private class TestClock(var today: LocalDate) : Clock() {
        override fun instant(): Instant = today.atTime(12, 0).toInstant(ZoneOffset.UTC)
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
    }

    private val wednesday = LocalDate.of(2026, 12, 9)
    private val clock = TestClock(wednesday)
    private val minutes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private val tasks = FakeTasksRepository(
        listOf(Task(id = 1, title = "Buy MILK"), Task(id = 2, title = "Call mom", description = "About milk"), Task(id = 3, title = "Rent")),
    )
    private val events = FakeEventsRepository(
        listOf(Event(id = 1, title = "Milk tasting", description = "", date = "2026-12-10"), Event(id = 2, title = "Dentist", description = "")),
    )
    private val notes = FakeNotesRepository(
        listOf(Note(id = 1, header = "Groceries", content = "Eggs, milk", updatedAt = 2), Note(id = 2, header = "Books", content = "Dune", updatedAt = 1)),
    )
    private val goals = FakeWeeklyGoalsRepository(
        listOf(
            WeeklyGoal(id = 1, header = "Drink milk", frequency = 3, weekNumber = 50, dayStates = "C------"),
            WeeklyGoal(id = 2, header = "Read", frequency = 2, weekNumber = 50),
        ),
    )
    private val goalsPreferences = FakeWeeklyGoalsPreferences()
    private val drafts = FakeDraftStore()

    private fun viewModel(state: SavedStateHandle = SavedStateHandle(), notes: NotesRepository = this.notes) =
        SearchViewModel(tasks, events, notes, goals, goalsPreferences, drafts, state, clock, minutes, dispatcher)

    /** A search that's on screen. */
    private fun TestScope.shownViewModel(state: SavedStateHandle = SavedStateHandle(), notes: NotesRepository = this@SearchViewModelTest.notes): SearchViewModel =
        viewModel(state, notes).also {
            it.uiState.launchIn(backgroundScope)
            it.shown()
            advanceUntilIdle()
        }

    private fun TestScope.type(viewModel: SearchViewModel, text: String) {
        viewModel.type(text)
        advanceUntilIdle()
    }

    private val SearchViewModel.state: SearchUiState get() = uiState.value

    /** The titles found, by kind. */
    private val SearchViewModel.found: Map<SearchKind, List<String>>
        get() = state.groups.associate { group -> group.kind to group.results.map { it.title } }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // Finding

    @Test
    fun nothingIsLookedFor_untilAWordIsTyped() = runTest(dispatcher) {
        val viewModel = shownViewModel()
        assertEquals(SearchUiState(today = wednesday, now = clock.millis()), viewModel.state)

        type(viewModel, "  ")

        assertEquals(SearchUiState(today = wednesday, now = clock.millis()), viewModel.state)
    }

    @Test
    fun theWordsAreFound_inEveryKind_whateverTheirCase() = runTest(dispatcher) {
        val viewModel = shownViewModel()

        type(viewModel, "mILk")

        assertEquals(
            listOf(
                SearchKind.TASKS to listOf("Buy MILK", "Call mom"),
                SearchKind.EVENTS to listOf("Milk tasting"),
                SearchKind.NOTES to listOf("Groceries"),
                SearchKind.GOALS to listOf("Drink milk"),
            ),
            viewModel.found.toList(),
        )
        assertEquals(5, viewModel.state.count)
        assertEquals(SearchWords(listOf("mILk")), viewModel.state.words)
        assertEquals(listOf(null, "About milk"), viewModel.state.groups.first().results.map { it.excerpt })
    }

    @Test
    fun theResults_changeWithTheWords() = runTest(dispatcher) {
        val viewModel = shownViewModel()

        type(viewModel, "milk e")
        assertEquals(mapOf(SearchKind.NOTES to listOf("Groceries")), viewModel.found)

        type(viewModel, "milk eggplant")
        assertEquals(0, viewModel.state.count)
        assertEquals(SearchWords(listOf("milk", "eggplant")), viewModel.state.words)

        type(viewModel, "")
        assertEquals(SearchUiState(today = wednesday, now = clock.millis()), viewModel.state)
    }

    @Test
    fun theResultsBefore_stayUntilAllTheNewOnesAreHere() = runTest(dispatcher) {
        val viewModel = shownViewModel()
        val seen = mutableListOf<Pair<String, Int>>()
        viewModel.uiState.onEach { seen += it.words.toString() to it.count }.launchIn(backgroundScope)

        type(viewModel, "milk")
        type(viewModel, "milk eggs")
        runCurrent() // The collector is in the background, which nothing waits for.

        assertEquals(listOf("" to 0, "milk" to 5, "milk eggs" to 1), seen)
    }

    @Test
    fun typedFast_onlyTheLastWordsAreLookedFor() = runTest(dispatcher) {
        val asked = mutableListOf<SearchWords>()
        val viewModel = shownViewModel(
            notes = object : NotesRepository by notes {
                override fun search(words: SearchWords, limit: Int): Flow<FoundNotes> {
                    asked += words
                    return notes.search(words, limit)
                }
            },
        )

        listOf("m", "mi", "mil", "milk").forEach {
            viewModel.type(it)
            advanceTimeBy(50)
        }
        advanceUntilIdle()

        assertEquals(listOf(SearchWords(listOf("milk"))), asked)
        assertEquals(5, viewModel.state.count)
    }

    @Test
    fun theResults_followEveryChange_andNeverHaveADeletedItem() = runTest(dispatcher) {
        val viewModel = shownViewModel()
        type(viewModel, "milk")

        tasks.moveToTrash(1)
        events.moveToTrash(events.getEvents().first { it.id == 1L })
        notes.moveToTrash(listOf(notes.getNote(1)!!))
        goals.delete(goals.currentGoals.first { it.id == 1L })
        advanceUntilIdle()
        assertEquals(mapOf(SearchKind.TASKS to listOf("Call mom")), viewModel.found)

        val rent = tasks.getTask(3)!!
        tasks.update(rent.copy(title = "Rent and milk"), from = rent)
        advanceUntilIdle()
        assertEquals(mapOf(SearchKind.TASKS to listOf("Rent and milk", "Call mom")), viewModel.found)
    }

    @Test
    fun showAll_listsEveryResultOfItsKind_untilOtherWordsAreTyped() = runTest(dispatcher) {
        repeat(20) {
            tasks.insert(Task(title = "Bill $it"))
            notes.insert(Note(header = "Bill $it", content = ""))
        }
        val viewModel = shownViewModel()
        fun listed() = viewModel.state.groups.associate { it.kind to (it.results.size to it.count) }

        type(viewModel, "bill")
        assertEquals(mapOf(SearchKind.TASKS to (FEW_RESULTS to 20), SearchKind.NOTES to (FEW_RESULTS to 20)), listed())

        viewModel.showAll(SearchKind.NOTES)
        advanceUntilIdle()
        assertEquals(mapOf(SearchKind.TASKS to (FEW_RESULTS to 20), SearchKind.NOTES to (20 to 20)), listed())

        viewModel.showAll(SearchKind.TASKS)
        advanceUntilIdle()
        assertEquals(mapOf(SearchKind.TASKS to (20 to 20), SearchKind.NOTES to (20 to 20)), listed())

        type(viewModel, "bill 1")
        assertEquals(mapOf(SearchKind.TASKS to (FEW_RESULTS to 11), SearchKind.NOTES to (FEW_RESULTS to 11)), listed())
    }

    @Test
    fun aKindThatCantBeRead_isSaid_andTheOthersStillShow() = runTest(dispatcher) {
        val viewModel = shownViewModel()
        events.failObserve = true
        notes.failObserve = true

        type(viewModel, "milk")

        assertEquals(setOf(SearchKind.TASKS, SearchKind.GOALS), viewModel.found.keys)
        assertEquals(listOf(SearchKind.EVENTS, SearchKind.NOTES), viewModel.state.failed)

        // The next words ask again.
        events.failObserve = false
        notes.failObserve = false
        type(viewModel, "mil")
        assertEquals(SearchKind.entries.toSet(), viewModel.found.keys)
        assertEquals(emptyList<SearchKind>(), viewModel.state.failed)
    }

    @Test
    fun afterMidnight_theEventsToComeAreFromTheNewDayOn() = runTest(dispatcher) {
        events.insert(Event(title = "Milk party", description = "", date = "2026-12-12"))
        val viewModel = shownViewModel()
        type(viewModel, "milk")
        assertEquals(listOf("Milk tasting", "Milk party"), viewModel.found[SearchKind.EVENTS])

        clock.today = wednesday.plusDays(2)
        minutes.emit(Unit)
        advanceUntilIdle()

        assertEquals(wednesday.plusDays(2), viewModel.state.today)
        assertEquals("The one that's over goes last", listOf("Milk party", "Milk tasting"), viewModel.found[SearchKind.EVENTS])
    }

    // Keeping the words

    @Test
    fun theWordsComeBack_afterAndroidEndsTheAppsProcess_withoutSayingNothingMeanwhile() = runTest(dispatcher) {
        val state = SavedStateHandle()
        type(shownViewModel(state), "milk")

        // The other tab's search was the last one typed in.
        drafts.keep(SEARCH_BOX, mapOf(SEARCH_TEXT to "rent"))
        val again = viewModel(state)
        assertEquals("milk", again.text.value)
        assertTrue("It's still looking for them", again.state.isLoading)

        again.uiState.launchIn(backgroundScope)
        again.shown()
        advanceUntilIdle()

        assertFalse(again.state.isLoading)
        assertEquals(5, again.state.count)
        assertEquals("The page in front is the one to reopen", mapOf(SEARCH_TEXT to "milk"), drafts.drafts[SEARCH_BOX])
    }

    @Test
    fun theWordsComeBack_whenTheAppOpensAgainOnSearch_butANewSearchIsEmpty() = runTest(dispatcher) {
        type(shownViewModel(), "milk")
        drafts.openBoxes += mapOf(SEARCH_EVENT to "event:1", SEARCH_GOAL to "goal:1", "calendar" to "event:2")

        assertEquals("milk", viewModel().text.value)

        drafts.startNewSearch()
        val new = viewModel()
        assertEquals("", new.text.value)
        assertFalse(new.state.isLoading)
        assertEquals("No sheet comes back over it", mapOf("calendar" to "event:2"), drafts.openBoxes)
    }

    @Test
    fun aClearedSearch_keepsNothing() = runTest(dispatcher) {
        val viewModel = shownViewModel()
        type(viewModel, "milk")

        type(viewModel, "")

        assertNull(drafts.draft(SEARCH_BOX))
    }

    // The sheets over it

    @Test
    fun aGoalSaved_keepsItsDaysDone_andItsRowFollows() = runTest(dispatcher) {
        val viewModel = shownViewModel()
        type(viewModel, "milk")
        val sheet = GoalSheet(goalId = 1, start = GoalForm("Drink milk", "", 3), form = GoalForm(" Drink more milk ", "For strong bones ", 5))

        viewModel.saveGoal(sheet)
        advanceUntilIdle()

        val result = viewModel.state.groups.last().results.single() as GoalResult
        assertEquals("Drink more milk", result.title)
        assertEquals("For strong bones", result.description)
        assertEquals(1, result.daysDone)
        assertEquals(WeeklyGoal(id = 1, header = "Drink more milk", frequency = 5, remaining = 4, weekNumber = 50, dayStates = "C------"), goals.currentGoals.first())
        assertEquals("Weekly Goals shows it open, as when it's saved there", true, goalsPreferences.descriptionsOpen[1])
        assertNull(viewModel.message.value)
    }

    @Test
    fun whyAGoalMatters_isSavedAlone_andFoundAtOnce() = runTest(dispatcher) {
        val viewModel = shownViewModel()
        type(viewModel, "bones")
        assertEquals(0, viewModel.state.count)
        goals.failWrites = true

        viewModel.saveGoal(GoalSheet(goalId = 2, start = GoalForm("Read", "", 2), form = GoalForm("Read", "About bones", 2)))
        advanceUntilIdle()

        assertEquals(mapOf(SearchKind.GOALS to listOf("Read")), viewModel.found)
        assertNull("The goal itself isn't written", viewModel.message.value)
    }

    @Test
    fun aGoalThatCantBeSavedOrDeleted_isSaid() = runTest(dispatcher) {
        val viewModel = shownViewModel()
        goals.failWrites = true
        val sheet = GoalSheet(goalId = 1, start = GoalForm("Drink milk", "", 3), form = GoalForm("Milk", "", 3))

        viewModel.saveGoal(sheet)
        advanceUntilIdle()
        assertEquals("Couldn't save the goal", viewModel.message.value)
        viewModel.consumeMessage()
        assertNull(viewModel.message.value)

        viewModel.deleteGoal(sheet)
        advanceUntilIdle()
        assertEquals("Couldn't delete the goal", viewModel.message.value)
        assertEquals(2, goals.currentGoals.size)
    }

    @Test
    fun aGoalDeleted_leavesTheResults() = runTest(dispatcher) {
        val viewModel = shownViewModel()
        type(viewModel, "drink")

        viewModel.deleteGoal(GoalSheet(goalId = 1, start = GoalForm("Drink milk", "", 3)))
        advanceUntilIdle()

        assertEquals(listOf(2L), goals.currentGoals.map { it.id })
        assertEquals(0, viewModel.state.count)
    }

    @Test
    fun aGoalLeftOpen_isReadAgain_unlessItsGone() = runTest(dispatcher) {
        goalsPreferences.descriptions[2] = "To rest"
        val viewModel = shownViewModel()

        assertEquals(goals.currentGoals[1] to "To rest", viewModel.goal(2))
        assertNull(viewModel.goal(9))
    }

    @Test
    fun theTitlesOfTheEventsNotes_areReadOnlyWhenAskedFor() = runTest(dispatcher) {
        notes.insert(Note(header = "Questions", content = "Ask about the filling", attachmentUri = "event:2"))
        val viewModel = shownViewModel()
        assertEquals(emptyMap<Long, String>(), viewModel.noteTitles.value)

        val titles = backgroundScope.launch { viewModel.noteTitles.collect {} }
        runCurrent()
        advanceUntilIdle()

        assertEquals(mapOf(2L to "Questions"), viewModel.noteTitles.value)
        titles.cancel()
    }
}

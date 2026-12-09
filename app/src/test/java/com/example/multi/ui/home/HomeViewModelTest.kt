package com.example.multi.ui.home

import com.example.multi.Event
import com.example.multi.Note
import com.example.multi.Task
import com.example.multi.TrashedEvent
import com.example.multi.TrashedNote
import com.example.multi.WeeklyGoal
import com.example.multi.testutil.FakeEventsRepository
import com.example.multi.testutil.FakeNotesRepository
import com.example.multi.testutil.FakeTasksRepository
import com.example.multi.testutil.FakeWeeklyGoalsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val tuesday = LocalDate.of(2026, 12, 8)
    private val clock = Clock.fixed(tuesday.atTime(12, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC)
    private val day = 24L * 60 * 60 * 1000
    private val now = 100 * day

    private fun note(id: Long) = Note(id = id, header = "Note $id", content = "Text $id", created = id, lastOpened = id)
    private fun event(id: Long, date: String?) = Event(id = id, title = "Event $id", description = "", date = date)
    private fun goal(id: Long, frequency: Int, dayStates: String) =
        WeeklyGoal(id = id, header = "Goal $id", frequency = frequency, dayStates = dayStates)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun uiState_countsTheNotes_theEventsTodayAndThisWeek_andThisWeeksGoalDays() = runTest(dispatcher) {
        val notes = FakeNotesRepository(listOf(note(1), note(2), note(3)))
        val events = FakeEventsRepository(
            listOf(
                event(1, "2026-12-08"), // today
                event(2, "2026-12-13"), // Sunday, the last day of this week
                event(3, "2026-12-14"), // next Monday
                event(4, "Every Tuesday and Thursday"),
            )
        )
        val goals = FakeWeeklyGoalsRepository(listOf(goal(1, 3, "CC-----"), goal(2, 2, "CCC----")))
        val viewModel = HomeViewModel(notes, events, goals, FakeTasksRepository(), clock)

        viewModel.uiState.launchIn(backgroundScope)
        advanceUntilIdle()

        assertEquals(
            HomeUiState(
                notesCount = 3,
                events = EventsSummary(todayCount = 2, weekCount = 4),
                goals = GoalsSummary(completed = 4, total = 5),
            ),
            viewModel.uiState.value,
        )
        assertEquals(80, viewModel.uiState.value.goals.percent)
    }

    @Test
    fun uiState_followsChangesMadeOnOtherScreens() = runTest(dispatcher) {
        val notes = FakeNotesRepository()
        val events = FakeEventsRepository()
        val viewModel = HomeViewModel(notes, events, FakeWeeklyGoalsRepository(), FakeTasksRepository(), clock)
        viewModel.uiState.launchIn(backgroundScope)
        advanceUntilIdle()

        notes.insert(note(1))
        events.insert(event(1, "2026-12-08"))
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.notesCount)
        assertEquals(EventsSummary(todayCount = 1, weekCount = 1), viewModel.uiState.value.events)
    }

    @Test
    fun aSliceThatCannotBeRead_showsItsEmptyValue_andTheOthersTheirs() = runTest(dispatcher) {
        val notes = FakeNotesRepository(listOf(note(1))).apply { failObserve = true }
        val events = FakeEventsRepository(listOf(event(1, "2026-12-08")))
        val goals = FakeWeeklyGoalsRepository(listOf(goal(1, 2, "C------"))).apply { failObserve = true }
        val viewModel = HomeViewModel(notes, events, goals, FakeTasksRepository(), clock)

        viewModel.uiState.launchIn(backgroundScope)
        advanceUntilIdle()

        assertEquals(
            HomeUiState(notesCount = 0, events = EventsSummary(todayCount = 1, weekCount = 1), goals = GoalsSummary()),
            viewModel.uiState.value,
        )
    }

    @Test
    fun opening_dropsWhatHasBeenInTheNotesEventsAndTasksTrashForOver30Days() = runTest(dispatcher) {
        val notes = FakeNotesRepository(
            initialTrash = listOf(
                TrashedNote(id = 1, header = "old", content = "", created = 0, deleted = now - 31 * day),
                TrashedNote(id = 2, header = "recent", content = "", created = 0, deleted = now - day),
            ),
            now = { now },
        )
        val events = FakeEventsRepository(
            initialTrash = listOf(
                TrashedEvent(id = 1, title = "old", description = "", date = null, deleted = now - 31 * day),
                TrashedEvent(id = 2, title = "recent", description = "", date = null, deleted = now - day),
            ),
            now = { now },
        )

        var time = now - 31 * day
        val tasks = FakeTasksRepository(listOf(Task(id = 1, title = "old"), Task(id = 2, title = "recent")), now = { time })
        tasks.moveToTrash(1)
        time = now - day
        tasks.moveToTrash(2)
        time = now

        HomeViewModel(notes, events, FakeWeeklyGoalsRepository(), tasks, clock)
        advanceUntilIdle()

        assertEquals(listOf(2L), notes.currentTrash.map { it.id })
        assertEquals(listOf(2L), events.currentTrash.map { it.id })
        assertEquals(listOf(2L), tasks.currentTrash.map { it.task.id })
    }

    @Test
    fun lastOpenedNote_isTheFirstNote_orNoneWithoutNotes() = runTest(dispatcher) {
        // The repository lists the most recently opened note first.
        val withNotes = HomeViewModel(
            FakeNotesRepository(listOf(note(2), note(1))), FakeEventsRepository(), FakeWeeklyGoalsRepository(),
            FakeTasksRepository(), clock,
        )
        val withoutNotes = HomeViewModel(
            FakeNotesRepository(), FakeEventsRepository(), FakeWeeklyGoalsRepository(), FakeTasksRepository(), clock,
        )

        assertEquals(note(2), withNotes.lastOpenedNote())
        assertNull(withoutNotes.lastOpenedNote())
    }

    @Test
    fun summarizeEvents_onSunday_countsTheWeekBackToMonday() {
        val sunday = LocalDate.of(2026, 12, 13)
        val events = listOf(
            event(1, "2026-12-06"), // the Sunday before
            event(2, "2026-12-07"), // Monday
            event(3, "2026-12-13"), // today
            event(4, "2026-12-14"), // next Monday
            event(5, "Every Sunday"),
        )

        assertEquals(EventsSummary(todayCount = 2, weekCount = 3), summarizeEvents(events, sunday))
    }

    @Test
    fun summarizeEvents_aWeekAcrossTheNewYear() {
        val thursday = LocalDate.of(2026, 12, 31)
        val events = listOf(
            event(1, "2026-12-27"), // the Sunday before
            event(2, "2026-12-28"), // Monday
            event(3, "2027-01-03"), // Sunday
            event(4, "2027-01-04"), // the Monday after
        )

        assertEquals(EventsSummary(todayCount = 0, weekCount = 2), summarizeEvents(events, thursday))
    }

    @Test
    fun summarizeEvents_skipsEventsWithoutADate_orWithOneThatDoesNotParse() {
        val events = listOf(event(1, null), event(2, ""), event(3, "  "), event(4, "next week"))

        assertEquals(EventsSummary(), summarizeEvents(events, tuesday))
    }

    @Test
    fun summarizeGoals_capsEachGoalAtItsFrequency() {
        val goals = listOf(goal(1, 3, "CC-X---"), goal(2, 1, "CCC----"), goal(3, -2, "C------"))

        val summary = summarizeGoals(goals)

        assertEquals(GoalsSummary(completed = 3, total = 4), summary)
        assertEquals(75, summary.percent)
        assertEquals(0, summarizeGoals(emptyList()).percent)
    }
}

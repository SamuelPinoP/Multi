package com.example.multi.ui

import androidx.lifecycle.SavedStateHandle
import com.example.multi.Event
import com.example.multi.Note
import com.example.multi.Project
import com.example.multi.Task
import com.example.multi.WeeklyGoal
import com.example.multi.data.TasksRepository
import com.example.multi.testutil.FakeAttachmentsRepository
import com.example.multi.testutil.FakeDraftStore
import com.example.multi.testutil.FakeEventReminders
import com.example.multi.testutil.FakeEventsRepository
import com.example.multi.testutil.FakeNotesRepository
import com.example.multi.testutil.FakeTasksRepository
import com.example.multi.testutil.FakeWeeklyGoalsPreferences
import com.example.multi.testutil.FakeWeeklyGoalsRepository
import com.example.multi.testutil.UnreadableTasks
import com.example.multi.ui.calendar.CalendarView
import com.example.multi.ui.calendar.CalendarViewModel
import com.example.multi.ui.goals.GoalsCalendarViewModel
import com.example.multi.ui.goals.RecordViewModel
import com.example.multi.ui.goals.WeeklyGoalsViewModel
import com.example.multi.ui.home.HomeViewModel
import com.example.multi.ui.notes.NotesViewModel
import com.example.multi.ui.projects.ProjectsViewModel
import com.example.multi.ui.tasks.TasksViewModel
import com.example.multi.ui.trash.TrashViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** A page whose list the phone's database didn't give (#915) says so, and not that there's nothing yet, and looks again when asked. */
@OptIn(ExperimentalCoroutinesApi::class)
class FailedLoadTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.open(uiState: StateFlow<*>) {
        uiState.launchIn(backgroundScope)
        advanceUntilIdle()
    }

    private fun TestScope.after(change: () -> Unit) {
        change()
        advanceUntilIdle()
    }

    @Test
    fun notes() = runTest(dispatcher) {
        val repository = FakeNotesRepository().apply { failObserve = true }
        val viewModel = NotesViewModel(repository, FakeEventsRepository(), FakeAttachmentsRepository(), itemsDispatcher = dispatcher)
        open(viewModel.uiState)
        assertTrue(viewModel.uiState.value.loadFailed)
        assertFalse(viewModel.uiState.value.isEmpty)

        repository.failObserve = false
        after { viewModel.retry() }

        assertFalse(viewModel.uiState.value.loadFailed)
        assertTrue(viewModel.uiState.value.isEmpty)
    }

    @Test
    fun tasks() = runTest(dispatcher) {
        val repository = FakeTasksRepository().apply { failObserve = true }
        val viewModel = TasksViewModel(repository, FakeDraftStore())
        open(viewModel.uiState)
        assertTrue(viewModel.uiState.value.loadFailed)
        assertFalse(viewModel.uiState.value.isEmpty)

        repository.failObserve = false
        after { viewModel.retry() }

        assertFalse(viewModel.uiState.value.loadFailed)
        assertTrue(viewModel.uiState.value.isEmpty)
    }

    @Test
    fun projects() = runTest(dispatcher) {
        var fails = true
        val projects = FakeTasksRepository()
        val repository = object : TasksRepository by projects {
            override fun observeProjects(): Flow<List<Project>> =
                if (fails) flow { throw IllegalStateException("boom") } else projects.observeProjects()
        }
        val viewModel = ProjectsViewModel(repository, FakeDraftStore())
        open(viewModel.uiState)
        assertTrue(viewModel.uiState.value.loadFailed)
        assertFalse(viewModel.uiState.value.isEmpty)

        fails = false
        after { viewModel.retry() }

        assertFalse(viewModel.uiState.value.loadFailed)
        assertTrue(viewModel.uiState.value.isEmpty)
    }

    @Test
    fun goals() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository().apply { failObserve = true }
        val viewModel = WeeklyGoalsViewModel(repository, FakeWeeklyGoalsPreferences())
        open(viewModel.uiState)
        assertTrue(viewModel.uiState.value.loadFailed)
        assertFalse(viewModel.uiState.value.isEmpty)

        repository.failObserve = false
        after { viewModel.retry() }

        assertFalse(viewModel.uiState.value.loadFailed)
        assertTrue(viewModel.uiState.value.isEmpty)
    }

    /** What a page shows besides its list is back with it, and so is what the other pages show (#1018). */
    @Test
    fun tryAgain_readsEverythingAgain() = runTest(dispatcher) {
        val tasks = FakeTasksRepository(
            initial = listOf(Task(id = 1, title = "Pay the rent", dueDate = LocalDate.of(2027, 1, 2), projectUuid = "flat")),
            projects = listOf(Project("flat", "Flat", null)),
        )
        val goals = FakeWeeklyGoalsRepository(listOf(WeeklyGoal(id = 1, header = "Run", frequency = 3, weekNumber = 1)))
        val notes = FakeNotesRepository(listOf(Note(id = 1, header = "Groceries", content = "Milk")))
        val events = FakeEventsRepository(listOf(Event(id = 1, title = "Dentist", description = "", date = "2027-01-02")))
        var fails = true
        fun fail(now: Boolean) {
            fails = now
            goals.failObserve = now
            notes.failObserve = now
            events.failObserve = now
        }
        fail(true)
        val unreadable = UnreadableTasks(tasks) { fails }
        val reading = Reading()
        val clock = Clock.fixed(Instant.parse("2027-01-02T12:00:00Z"), ZoneOffset.UTC)
        val home = HomeViewModel(
            unreadable, events, notes, null, goals, FakeWeeklyGoalsPreferences(), FakeDraftStore(), null, true, {}, clock, emptyFlow(),
            reading = reading,
        ).also { open(it.uiState) }
        val calendar = CalendarViewModel(
            events, unreadable, notes, flowOf(true), SavedStateHandle(), CalendarView.MONTH, clock = clock, minutes = emptyFlow(), reading = reading,
        ).also { open(it.uiState) }
        val goalDays = GoalsCalendarViewModel(goals, clock, reading).also { open(it.uiState) }
        val trash = TrashViewModel(notes, events, unreadable, FakeEventReminders(), reading).also { open(it.uiState) }
        fun failed() = listOf(home.uiState.value.loadFailed, calendar.uiState.value.loadFailed, trash.uiState.value.loadFailed)
        assertEquals(listOf(true, true, true), failed())
        assertNotNull(goalDays.uiState.value.errorMessage)

        fail(false)
        after { home.retry() }

        assertEquals(listOf(false, false, false), failed())
        assertEquals(listOf("Flat"), home.uiState.value.projects.map { it.name })
        assertEquals(listOf("Run"), home.uiState.value.goals.map { it.name })
        assertEquals(mapOf(1L to 3), goalDays.uiState.value.targets)
    }

    @Test
    fun pastWeeks() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository().apply { failObserve = true }
        val viewModel = RecordViewModel(repository)
        open(viewModel.uiState)
        assertTrue(viewModel.uiState.value.loadFailed)
        assertFalse(viewModel.uiState.value.isEmpty)

        repository.failObserve = false
        after { viewModel.retry() }

        assertFalse(viewModel.uiState.value.loadFailed)
        assertTrue(viewModel.uiState.value.isEmpty)
    }
}

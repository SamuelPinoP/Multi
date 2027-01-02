package com.example.multi.ui

import com.example.multi.Project
import com.example.multi.data.TasksRepository
import com.example.multi.testutil.FakeAttachmentsRepository
import com.example.multi.testutil.FakeDraftStore
import com.example.multi.testutil.FakeEventsRepository
import com.example.multi.testutil.FakeNotesRepository
import com.example.multi.testutil.FakeTasksRepository
import com.example.multi.testutil.FakeWeeklyGoalsPreferences
import com.example.multi.testutil.FakeWeeklyGoalsRepository
import com.example.multi.ui.goals.RecordViewModel
import com.example.multi.ui.goals.WeeklyGoalsViewModel
import com.example.multi.ui.notes.NotesViewModel
import com.example.multi.ui.projects.ProjectsViewModel
import com.example.multi.ui.tasks.TasksViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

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

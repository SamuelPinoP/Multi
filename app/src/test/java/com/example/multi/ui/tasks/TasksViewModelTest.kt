package com.example.multi.ui.tasks

import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.TaskStatus
import com.example.multi.testutil.FakeTasksRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class TasksViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    /** Monday, December 7, 2026, at noon. */
    private val today = LocalDate.of(2026, 12, 7)
    private val clock = Clock.fixed(today.atTime(12, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC)
    private val now = 5_000L

    private fun task(id: Long, due: LocalDate? = null, status: TaskStatus = TaskStatus.TODO) =
        Task(id = id, title = "Task $id", description = "About $id", status = status, dueDate = due, createdAt = id)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.subscribedViewModel(repository: FakeTasksRepository): TasksViewModel {
        val viewModel = TasksViewModel(repository, clock)
        viewModel.uiState.launchIn(backgroundScope)
        advanceUntilIdle()
        return viewModel
    }

    private val TasksViewModel.state get() = uiState.value

    @Test
    fun uiState_groupsTheTasks_andCountsTheOpenAndOverdueOnes() = runTest(dispatcher) {
        val repository = FakeTasksRepository(
            listOf(
                task(1, due = today.minusDays(2)),
                task(2, due = today),
                task(3),
                task(4, due = today.minusDays(1), status = TaskStatus.DONE),
            ),
        )

        val viewModel = subscribedViewModel(repository)

        assertFalse(viewModel.state.isLoading)
        assertEquals(today, viewModel.state.today)
        assertEquals(
            listOf(TaskSectionKind.OVERDUE, TaskSectionKind.TODAY, TaskSectionKind.NO_DATE, TaskSectionKind.DONE),
            viewModel.state.sections.map { it.kind },
        )
        assertEquals(3 to 1, viewModel.state.openCount to viewModel.state.overdueCount)
        assertFalse(viewModel.state.isEmpty)
    }

    @Test
    fun uiState_withNoTasks_isEmpty_onceLoaded() = runTest(dispatcher) {
        val viewModel = TasksViewModel(FakeTasksRepository(), clock)
        assertFalse("not empty before the tasks are read", viewModel.state.isEmpty)

        viewModel.uiState.launchIn(backgroundScope)
        advanceUntilIdle()

        assertTrue(viewModel.state.isEmpty)
    }

    @Test
    fun uiState_whenTheTasksCantBeRead_showsNoneAndSaysSo() = runTest(dispatcher) {
        val viewModel = subscribedViewModel(FakeTasksRepository(listOf(task(1))).apply { failObserve = true })

        assertTrue(viewModel.state.sections.isEmpty())
        assertEquals(TasksMessage.Error("Couldn't load the tasks"), viewModel.state.message)
    }

    @Test
    fun newTask_thenSave_createsTheTask_andClosesTheSheet() = runTest(dispatcher) {
        val repository = FakeTasksRepository(now = { now })
        val viewModel = subscribedViewModel(repository)

        viewModel.newTask()
        advanceUntilIdle()
        assertEquals(TaskDraft(), viewModel.state.editor)
        viewModel.updateDraft(
            TaskDraft(
                title = "  Book the car service ", description = "Ask about the brakes.\n",
                priority = TaskPriority.MEDIUM, dueDate = today.plusDays(3),
            )
        )
        viewModel.saveEditor()
        advanceUntilIdle()

        assertNull(viewModel.state.editor)
        assertEquals(
            listOf(
                Task(
                    id = 1, title = "Book the car service", description = "Ask about the brakes.",
                    priority = TaskPriority.MEDIUM, dueDate = today.plusDays(3), createdAt = now,
                )
            ),
            repository.currentTasks,
        )
        assertEquals(TaskSectionKind.UPCOMING, viewModel.state.sections.single().kind)
    }

    @Test
    fun saveEditor_withoutATitle_keepsTheSheetOpen_andSavesNothing() = runTest(dispatcher) {
        val repository = FakeTasksRepository()
        val viewModel = subscribedViewModel(repository)

        viewModel.newTask()
        viewModel.updateDraft(TaskDraft(title = "   ", description = "Only a description"))
        viewModel.saveEditor()
        advanceUntilIdle()

        assertEquals(TaskDraft(title = "   ", description = "Only a description"), viewModel.state.editor)
        assertTrue(repository.currentTasks.isEmpty())
    }

    @Test
    fun openTask_thenSave_savesTheEdits() = runTest(dispatcher) {
        val repository = FakeTasksRepository(listOf(task(1, due = today)))
        val viewModel = subscribedViewModel(repository)

        viewModel.openTask(repository.currentTasks.single())
        advanceUntilIdle()
        assertEquals(TaskDraft(1, "Task 1", "About 1", dueDate = today), viewModel.state.editor)
        viewModel.updateDraft(
            TaskDraft(1, "Task one", "About 1", TaskStatus.IN_PROGRESS, TaskPriority.HIGH, dueDate = null)
        )
        viewModel.saveEditor()
        advanceUntilIdle()

        assertNull(viewModel.state.editor)
        assertEquals(
            Task(1, "Task one", "About 1", TaskStatus.IN_PROGRESS, TaskPriority.HIGH, dueDate = null, createdAt = 1),
            repository.currentTasks.single(),
        )
    }

    @Test
    fun closingASheet_keepsWhatWasTyped_forWhenThatSheetOpensAgain() = runTest(dispatcher) {
        val repository = FakeTasksRepository(listOf(task(1)))
        val viewModel = subscribedViewModel(repository)
        val newDraft = TaskDraft(title = "Buy flowers for Lisa's birthd")
        val editDraft = TaskDraft(1, "Task 1, renamed", "About 1")

        viewModel.newTask()
        viewModel.updateDraft(newDraft)
        viewModel.closeEditor()
        advanceUntilIdle()
        assertNull(viewModel.state.editor)
        viewModel.openTask(repository.currentTasks.single())
        viewModel.updateDraft(editDraft)
        viewModel.closeEditor()

        viewModel.newTask()
        advanceUntilIdle()
        assertEquals(newDraft, viewModel.state.editor)
        viewModel.closeEditor()
        viewModel.openTask(repository.currentTasks.single())
        advanceUntilIdle()
        assertEquals(editDraft, viewModel.state.editor)
        assertEquals(listOf(task(1)), repository.currentTasks)
    }

    @Test
    fun discard_throwsAwayWhatWasTyped() = runTest(dispatcher) {
        val repository = FakeTasksRepository()
        val viewModel = subscribedViewModel(repository)

        viewModel.newTask()
        viewModel.updateDraft(TaskDraft(title = "Never mind"))
        viewModel.discardEditor()
        viewModel.newTask()
        advanceUntilIdle()

        assertEquals(TaskDraft(), viewModel.state.editor)
        assertTrue(repository.currentTasks.isEmpty())
    }

    @Test
    fun discard_offersUndo_thatOpensTheSheetAgainWithWhatWasTyped() = runTest(dispatcher) {
        val repository = FakeTasksRepository(listOf(task(1)))
        val viewModel = subscribedViewModel(repository)
        val edited = TaskDraft.of(repository.currentTasks.single()).copy(title = "Task 1, renamed")

        viewModel.openTask(repository.currentTasks.single())
        viewModel.updateDraft(edited)
        viewModel.discardEditor()
        advanceUntilIdle()

        assertNull(viewModel.state.editor)
        assertEquals(TasksMessage.DraftDiscarded(edited), viewModel.state.message)

        viewModel.undo(viewModel.state.message!!)
        advanceUntilIdle()

        assertEquals(edited, viewModel.state.editor)
        assertEquals("Task 1", repository.currentTasks.single().title)
    }

    @Test
    fun discard_withNothingTypedOrChanged_saysNothing() = runTest(dispatcher) {
        val repository = FakeTasksRepository(listOf(task(1)))
        val viewModel = subscribedViewModel(repository)

        viewModel.newTask()
        viewModel.discardEditor()
        viewModel.openTask(repository.currentTasks.single())
        viewModel.discardEditor()
        advanceUntilIdle()

        assertNull(viewModel.state.message)
    }

    @Test
    fun saving_aNewTask_startsTheNextNewTaskEmpty() = runTest(dispatcher) {
        val viewModel = subscribedViewModel(FakeTasksRepository())

        viewModel.newTask()
        viewModel.updateDraft(TaskDraft(title = "Buy groceries"))
        viewModel.closeEditor()
        viewModel.newTask()
        viewModel.saveEditor()
        advanceUntilIdle()
        viewModel.newTask()
        advanceUntilIdle()

        assertEquals(TaskDraft(), viewModel.state.editor)
    }

    @Test
    fun aSaveThatFails_opensTheSheetAgainWithWhatWasTyped_andSaysSo() = runTest(dispatcher) {
        val repository = FakeTasksRepository().apply { failWrites = true }
        val viewModel = subscribedViewModel(repository)
        val draft = TaskDraft(title = "Call the bank", priority = TaskPriority.HIGH)

        viewModel.newTask()
        viewModel.updateDraft(draft)
        viewModel.saveEditor()
        advanceUntilIdle()

        assertEquals(draft, viewModel.state.editor)
        assertEquals(TasksMessage.Error("Couldn't save the task"), viewModel.state.message)
    }

    @Test
    fun toggleDone_checksTheTaskOff_andUndoGivesItBackItsStatus() = runTest(dispatcher) {
        val repository = FakeTasksRepository(listOf(task(1, status = TaskStatus.IN_PROGRESS)), now = { now })
        val viewModel = subscribedViewModel(repository)

        viewModel.toggleDone(repository.currentTasks.single())
        advanceUntilIdle()

        assertEquals(TaskStatus.DONE to now, repository.currentTasks.single().let { it.status to it.completedAt })
        assertEquals(listOf(TaskSectionKind.DONE), viewModel.state.sections.map { it.kind })
        val message = viewModel.state.message
        assertEquals(TasksMessage.Completed(1, TaskStatus.IN_PROGRESS), message)

        viewModel.consumeMessage()
        viewModel.undo(message!!)
        advanceUntilIdle()

        assertEquals(TaskStatus.IN_PROGRESS to null, repository.currentTasks.single().let { it.status to it.completedAt })
        assertNull(viewModel.state.message)
    }

    @Test
    fun toggleDone_onADoneTask_opensItAgain() = runTest(dispatcher) {
        val repository = FakeTasksRepository(listOf(task(1, status = TaskStatus.DONE)))
        val viewModel = subscribedViewModel(repository)

        viewModel.toggleDone(repository.currentTasks.single())
        advanceUntilIdle()

        assertEquals(TaskStatus.TODO, repository.currentTasks.single().status)
        assertNull(viewModel.state.message)
    }

    @Test
    fun checkingOffATask_givesASheetClosedWithEditsToIt_itsNewStatus() = runTest(dispatcher) {
        val repository = FakeTasksRepository(listOf(task(1)))
        val viewModel = subscribedViewModel(repository)
        viewModel.openTask(repository.currentTasks.single())
        viewModel.updateDraft(TaskDraft(1, "Task 1, renamed", "About 1"))
        viewModel.closeEditor()

        viewModel.toggleDone(repository.currentTasks.single())
        advanceUntilIdle()
        viewModel.openTask(repository.currentTasks.single())
        viewModel.saveEditor()
        advanceUntilIdle()

        assertEquals("Task 1, renamed" to TaskStatus.DONE, repository.currentTasks.single().let { it.title to it.status })
    }

    @Test
    fun moveToTrash_movesTheTaskInTheSheet_andUndoBringsItBack() = runTest(dispatcher) {
        val repository = FakeTasksRepository(listOf(task(1), task(2)))
        val viewModel = subscribedViewModel(repository)

        viewModel.openTask(repository.currentTasks.first())
        viewModel.moveToTrash()
        advanceUntilIdle()

        assertNull(viewModel.state.editor)
        assertEquals(listOf(2L), repository.currentTasks.map { it.id })
        assertEquals(listOf(1L), repository.currentTrash.map { it.task.id })
        assertEquals(TasksMessage.MovedToTrash(1), viewModel.state.message)

        viewModel.undo(viewModel.state.message!!)
        advanceUntilIdle()

        assertEquals(setOf(1L, 2L), repository.currentTasks.map { it.id }.toSet())
        assertTrue(repository.currentTrash.isEmpty())
    }

    @Test
    fun moveToTrash_whileWritingANewTask_doesNothing() = runTest(dispatcher) {
        val repository = FakeTasksRepository(listOf(task(1)))
        val viewModel = subscribedViewModel(repository)

        viewModel.newTask()
        viewModel.moveToTrash()
        advanceUntilIdle()

        assertEquals(TaskDraft(), viewModel.state.editor)
        assertEquals(listOf(task(1)), repository.currentTasks)
    }

    @Test
    fun aChangeThatFails_saysSo() = runTest(dispatcher) {
        val repository = FakeTasksRepository(listOf(task(1)))
        val viewModel = subscribedViewModel(repository)
        repository.failWrites = true

        viewModel.toggleDone(repository.currentTasks.single())
        advanceUntilIdle()
        assertEquals(TasksMessage.Error("Couldn't change the task"), viewModel.state.message)

        viewModel.openTask(repository.currentTasks.single())
        viewModel.moveToTrash()
        advanceUntilIdle()
        assertEquals(TasksMessage.Error("Couldn't move the task to the trash"), viewModel.state.message)

        viewModel.undo(TasksMessage.MovedToTrash(1))
        advanceUntilIdle()
        assertEquals(TasksMessage.Error("Couldn't bring the task back"), viewModel.state.message)
        assertEquals(listOf(task(1)), repository.currentTasks)
    }
}

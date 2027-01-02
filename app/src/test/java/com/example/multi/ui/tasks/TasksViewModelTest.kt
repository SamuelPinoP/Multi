package com.example.multi.ui.tasks

import com.example.multi.Label
import com.example.multi.LabelColor
import com.example.multi.Project
import com.example.multi.ProjectMember
import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.TaskStatus
import com.example.multi.testutil.FakeDraftStore
import com.example.multi.testutil.FakeTasksRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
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

    private val drafts = FakeDraftStore()

    private fun TestScope.subscribedViewModel(repository: FakeTasksRepository): TasksViewModel {
        val viewModel = TasksViewModel(repository, drafts, clock)
        viewModel.uiState.launchIn(backgroundScope)
        advanceUntilIdle()
        return viewModel
    }

    /** The app after it closed and opened again: nothing is left of the last one but what's on the phone. */
    private fun TestScope.viewModelAfterRestart(repository: FakeTasksRepository): TasksViewModel =
        subscribedViewModel(repository).also {
            it.reopen()
            advanceUntilIdle()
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
        val viewModel = TasksViewModel(FakeTasksRepository(), drafts, clock)
        assertFalse("not empty before the tasks are read", viewModel.state.isEmpty)

        viewModel.uiState.launchIn(backgroundScope)
        advanceUntilIdle()

        assertTrue(viewModel.state.isEmpty)
    }

    @Test
    fun uiState_whenTheTasksCantBeRead_showsNoneAndSaysSo() = runTest(dispatcher) {
        val viewModel = subscribedViewModel(FakeTasksRepository(listOf(task(1))).apply { failObserve = true })

        assertTrue(viewModel.state.sections.isEmpty())
        assertTrue(viewModel.state.loadFailed)
        assertNull("The page says so, and no message over it", viewModel.state.message)
    }

    @Test
    fun aSpokenTask_opensTheSheetFilledIn_andSavesNothingUntilCreate() = runTest(dispatcher) {
        val repository = FakeTasksRepository(now = { now })
        val viewModel = subscribedViewModel(repository)
        val spoken = TaskDraft(title = "Call the bank", dueDate = today.plusDays(5), dateNote = "Check the date.")

        viewModel.newTask(spoken)
        advanceUntilIdle()

        assertEquals(spoken, viewModel.state.editor)
        assertTrue(repository.currentTasks.isEmpty())

        viewModel.saveEditor()
        advanceUntilIdle()

        assertEquals(
            listOf(Task(id = 1, title = "Call the bank", dueDate = today.plusDays(5), createdAt = now, uuid = "task-1", updatedAt = now)),
            repository.currentTasks,
        )
    }

    @Test
    fun aSpokenTaskClosedWithoutSaving_comesBackAsTheNewTasksDraft() = runTest(dispatcher) {
        val viewModel = subscribedViewModel(FakeTasksRepository(now = { now }))
        val spoken = TaskDraft(title = "Call the bank", dueDate = today.plusDays(1))

        viewModel.newTask(spoken)
        viewModel.closeEditor()
        viewModel.newTask()
        advanceUntilIdle()

        assertEquals(spoken, viewModel.state.editor)
    }

    @Test
    fun whatTheSheetSendsAsItGoes_doesNotOpenItAgain() = runTest(dispatcher) {
        val repository = FakeTasksRepository(now = { now })
        val viewModel = subscribedViewModel(repository)
        viewModel.newTask()
        advanceUntilIdle()
        val typed = viewModel.state.editor!!.copy(title = "Call the bank")
        viewModel.updateDraft(typed)

        // Such as the keyboard letting go of the word being typed, as the title field goes with the sheet (#818).
        viewModel.closeEditor()
        viewModel.updateDraft(typed)
        advanceUntilIdle()
        assertNull("the sheet closed with ×", viewModel.state.editor)

        viewModel.newTask()
        viewModel.saveEditor()
        viewModel.updateDraft(typed)
        advanceUntilIdle()
        assertNull("the saved sheet", viewModel.state.editor)
        assertEquals(listOf("Call the bank"), repository.currentTasks.map { it.title })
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
                    priority = TaskPriority.MEDIUM, dueDate = today.plusDays(3), createdAt = now, uuid = "task-1", updatedAt = now,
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
        assertEquals(edited, (viewModel.state.message as TasksMessage.DraftDiscarded).sheet.draft)
        assertEquals("Nothing is left of it on the phone", emptyMap<String, Any>(), drafts.drafts)

        viewModel.undo(viewModel.state.message!!)
        advanceUntilIdle()

        assertEquals(edited, viewModel.state.editor)
        assertEquals("Task 1", repository.currentTasks.single().title)
        assertEquals("It's on the phone again", edited, viewModelAfterRestart(repository).state.editor)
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
        assertEquals("It's on the phone too", draft, viewModelAfterRestart(repository).state.editor)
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
        assertEquals("As it was before", TaskStatus.IN_PROGRESS, (message as TasksMessage.Completed).task.status)

        viewModel.consumeMessage()
        viewModel.undo(message)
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
        assertEquals(1L, (viewModel.state.message as TasksMessage.MovedToTrash).task.id)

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

        viewModel.undo(TasksMessage.MovedToTrash(task(1)))
        advanceUntilIdle()
        assertEquals(TasksMessage.Error("Couldn't bring the task back"), viewModel.state.message)
        assertEquals(listOf(task(1)), repository.currentTasks)
    }

    private val home = Project("home", "Home", LabelColor.BLUE.value)
    private val trip = Project("trip", "Trip", LabelColor.AMBER.value)
    private val bills = Label("bills", "Bills", LabelColor.RED.value)
    private val errands = Label("errands", "Errands", LabelColor.GREEN.value)
    private val tools = Label("tools", "Tools", LabelColor.SLATE.value, projectUuid = "home")

    /** Task 1 has Bills; 2 is in Home with Tools; 3 is in Trip; 4 has Bills and Errands. */
    private fun organizedRepository() = FakeTasksRepository(
        listOf(
            task(1).copy(labelUuids = setOf("bills")),
            task(2).copy(projectUuid = "home", labelUuids = setOf("tools")),
            task(3).copy(projectUuid = "trip"),
            task(4).copy(labelUuids = setOf("bills", "errands")),
        ),
        labels = listOf(tools, errands, bills),
        projects = listOf(trip, home),
    )

    private val TasksViewModel.shownIds get() = state.sections.flatMap { section -> section.tasks.map { it.id } }.sorted()

    @Test
    fun uiState_hasTheLabelsAndProjectsByName_andEachTasksLabels() = runTest(dispatcher) {
        val viewModel = subscribedViewModel(organizedRepository())

        assertEquals(listOf(bills, errands, tools), viewModel.state.labels)
        assertEquals(listOf(home, trip), viewModel.state.projects)
        assertEquals(listOf(bills, errands), viewModel.state.labelsOf(viewModel.state.tasks.single { it.id == 4L }))
        assertEquals(home, viewModel.state.projectsByUuid["home"])
    }

    @Test
    fun projectFilter_showsTheTasksInTheChosenProjects_orInNone() = runTest(dispatcher) {
        val viewModel = subscribedViewModel(organizedRepository())

        viewModel.setProjectFilter(setOf("home"))
        advanceUntilIdle()
        assertEquals(listOf(2L), viewModel.shownIds)
        assertEquals(1, viewModel.state.openCount)

        viewModel.setProjectFilter(setOf("trip", null))
        advanceUntilIdle()
        assertEquals(listOf(1L, 3L, 4L), viewModel.shownIds)
        assertEquals(TaskListFilter(projects = setOf("trip", null)), viewModel.state.filter)
    }

    @Test
    fun labelFilter_showsTheTasksWithAnyChosenLabel_withinTheProjectFilter_untilCleared() = runTest(dispatcher) {
        val viewModel = subscribedViewModel(organizedRepository())

        viewModel.setLabelFilter(setOf("bills", "tools"))
        advanceUntilIdle()
        assertEquals(listOf(1L, 2L, 4L), viewModel.shownIds)

        viewModel.setProjectFilter(setOf(null))
        advanceUntilIdle()
        assertEquals(listOf(1L, 4L), viewModel.shownIds)

        viewModel.clearFilters()
        advanceUntilIdle()
        assertEquals(listOf(1L, 2L, 3L, 4L), viewModel.shownIds)
        assertEquals(TaskListFilter(), viewModel.state.filter)
    }

    @Test
    fun filtersThatMatchNoTask_leaveTheListEmpty_butNotWithoutTasks() = runTest(dispatcher) {
        val viewModel = subscribedViewModel(organizedRepository())

        viewModel.setProjectFilter(setOf("trip"))
        viewModel.setLabelFilter(setOf("errands"))
        advanceUntilIdle()

        assertTrue(viewModel.state.sections.isEmpty())
        assertTrue(viewModel.state.filter.isActive)
        assertFalse("the empty state is for no tasks at all", viewModel.state.isEmpty)
    }

    @Test
    fun deletingALabel_takesItOffTheTasks_theFilter_andSheetsClosedWithIt() = runTest(dispatcher) {
        val repository = organizedRepository()
        val viewModel = subscribedViewModel(repository)
        viewModel.setLabelFilter(setOf("errands"))
        viewModel.openTask(repository.currentTasks.single { it.id == 4L })
        advanceUntilIdle()
        viewModel.updateDraft(viewModel.state.editor!!.copy(title = "Errands and bills"))
        viewModel.closeEditor()

        viewModel.deleteLabel("errands")
        advanceUntilIdle()

        assertEquals(listOf(bills, tools), repository.currentLabels.sortedBy { it.name })
        assertEquals(setOf("bills"), repository.currentTasks.single { it.id == 4L }.labelUuids)
        assertEquals("a filter by a label that is gone shows every task", TaskListFilter(), viewModel.state.filter)
        assertEquals(listOf(1L, 2L, 3L, 4L), viewModel.shownIds)
        viewModel.openTask(repository.currentTasks.single { it.id == 4L })
        advanceUntilIdle()
        assertEquals(TaskDraft(4, "Errands and bills", "About 4", labelUuids = setOf("bills")), viewModel.state.editor)
    }

    @Test
    fun newTask_inAListFilteredToOneProjectOrLabel_startsThere() = runTest(dispatcher) {
        val viewModel = subscribedViewModel(organizedRepository())

        viewModel.setProjectFilter(setOf("home"))
        viewModel.setLabelFilter(setOf("tools"))
        advanceUntilIdle()
        viewModel.newTask()
        advanceUntilIdle()
        assertEquals(TaskDraft(projectUuid = "home", labelUuids = setOf("tools")), viewModel.state.editor)
        viewModel.discardEditor()
        advanceUntilIdle()
        assertNull("nothing was typed", viewModel.state.message)

        viewModel.setLabelFilter(setOf("bills"))
        advanceUntilIdle()
        viewModel.newTask()
        advanceUntilIdle()
        assertEquals("Bills isn't one of Home's labels", TaskDraft(projectUuid = "home"), viewModel.state.editor)
        viewModel.discardEditor()

        viewModel.setProjectFilter(setOf("home", "trip"))
        advanceUntilIdle()
        viewModel.newTask()
        advanceUntilIdle()
        assertEquals(TaskDraft(), viewModel.state.editor)
    }

    /** The page that the menu opens for a project (#901). */
    @Test
    fun aProjectsPage_hasAllItsTasks_whateverTheListsFiltersShow_andANewOneStartsInIt() = runTest(dispatcher) {
        val viewModel = subscribedViewModel(organizedRepository())
        viewModel.setProjectFilter(setOf("trip"))
        viewModel.setLabelFilter(setOf("errands"))
        advanceUntilIdle()

        val page = viewModel.state.ofProject("home")
        assertEquals(listOf(2L), page.tasks.map { it.id })
        assertEquals(listOf(2L), page.sections.flatMap { section -> section.tasks.map { it.id } })
        assertEquals(1, page.openCount)
        assertFalse(page.filter.isActive)
        assertTrue("A project without tasks", viewModel.state.ofProject("new").isEmpty)

        viewModel.newTaskIn("home")
        advanceUntilIdle()
        assertEquals(TaskDraft(projectUuid = "home"), viewModel.state.editor)
        assertEquals("The list's own filters stay", setOf("trip"), viewModel.state.filter.projects)
        viewModel.discardEditor()

        viewModel.newTaskIn("gone")
        advanceUntilIdle()
        assertEquals("One that sync took away meanwhile", TaskDraft(), viewModel.state.editor)
    }

    @Test
    fun inProject_keepsOnlyTheLabelsOfTheTasksNewScope() {
        val labels = listOf(bills, errands, tools)
        val personal = TaskDraft(title = "Fix the tap", labelUuids = setOf("bills", "errands"))

        assertEquals(TaskDraft(title = "Fix the tap", projectUuid = "home"), personal.inProject("home", labels))
        assertEquals(personal, personal.inProject(null, labels))
        val inHome = TaskDraft(projectUuid = "home", labelUuids = setOf("tools"))
        assertEquals(TaskDraft(), inHome.inProject(null, labels))
    }

    @Test
    fun save_keepsTheTasksProjectAndLabels() = runTest(dispatcher) {
        val repository = organizedRepository()
        val viewModel = subscribedViewModel(repository)

        viewModel.newTask()
        viewModel.updateDraft(TaskDraft(title = "Fix the tap", projectUuid = "home", labelUuids = setOf("tools")))
        viewModel.saveEditor()
        advanceUntilIdle()

        val saved = repository.currentTasks.single { it.title == "Fix the tap" }
        assertEquals("home" to setOf("tools"), saved.projectUuid to saved.labelUuids)
    }

    @Test
    fun createAndRenameLabel_giveTheLabel_orWhatToTellThePerson() = runTest(dispatcher) {
        val repository = organizedRepository()
        val viewModel = subscribedViewModel(repository)

        assertEquals(
            "the first color Home's labels don't use",
            Label("label-1", "Garden", LabelColor.TEAL.value, projectUuid = "home"),
            viewModel.createLabel(" Garden ", "home").getOrThrow(),
        )
        assertEquals("“Bills” already exists.", viewModel.createLabel("bills", null).exceptionOrNull()?.message)
        assertEquals("“Bills” already exists.", viewModel.renameLabel("errands", " BILLS ").exceptionOrNull()?.message)
        assertEquals("Give the label a name of up to 40 characters.", viewModel.createLabel("  ", null).exceptionOrNull()?.message)
        assertTrue(viewModel.renameLabel("errands", "Shopping").isSuccess)
        assertEquals("Shopping", repository.currentLabels.single { it.uuid == "errands" }.name)

        repository.failWrites = true
        assertEquals("Couldn't create the label", viewModel.createLabel("Car", null).exceptionOrNull()?.message)
        assertEquals("Couldn't rename the label", viewModel.renameLabel("errands", "Car").exceptionOrNull()?.message)
    }

    @Test
    fun recolorAndDeleteLabel_changeTheLabel_orSaySo() = runTest(dispatcher) {
        val repository = organizedRepository()
        val viewModel = subscribedViewModel(repository)

        viewModel.recolorLabel("bills", LabelColor.PINK)
        advanceUntilIdle()
        assertEquals(LabelColor.PINK.value, repository.currentLabels.single { it.uuid == "bills" }.color)

        repository.failWrites = true
        viewModel.recolorLabel("bills", LabelColor.RED)
        advanceUntilIdle()
        assertEquals(TasksMessage.Error("Couldn't change the label's color"), viewModel.state.message)
        viewModel.deleteLabel("bills")
        advanceUntilIdle()
        assertEquals(TasksMessage.Error("Couldn't delete the label"), viewModel.state.message)
        assertEquals(3, repository.currentLabels.size)
    }

    @Test
    fun createProject_takesTheFirstColorNoProjectUses_orSaysWhyNot() = runTest(dispatcher) {
        val repository = organizedRepository()
        val viewModel = subscribedViewModel(repository)

        assertEquals(Project("project-1", "Garden", LabelColor.TEAL.value), viewModel.createProject("Garden").getOrThrow())
        advanceUntilIdle()
        assertEquals(LabelColor.VIOLET.value, viewModel.createProject("Car").getOrThrow().color)
        assertEquals(
            "Give the project a name of up to 120 characters.",
            viewModel.createProject(" ").exceptionOrNull()?.message,
        )

        repository.failWrites = true
        assertEquals("Couldn't create the project", viewModel.createProject("Boat").exceptionOrNull()?.message)
    }

    @Test
    fun start_marksTheTaskInProgress_andOpensItAsItIsThen() = runTest(dispatcher) {
        val repository = FakeTasksRepository(listOf(task(1, due = today)), now = { 5_000L })
        val viewModel = subscribedViewModel(repository)
        val shown = repository.currentTasks.single()
        // Sync changed it after Home showed it.
        repository.sync(1) { copy(title = "Task one") }

        viewModel.start(shown)
        advanceUntilIdle()

        assertEquals(TaskStatus.IN_PROGRESS, repository.currentTasks.single().status)
        assertEquals(TaskDraft(1, "Task one", "About 1", TaskStatus.IN_PROGRESS, dueDate = today), viewModel.state.editor)
        assertNull(viewModel.state.message)
    }

    @Test
    fun start_aTaskAlreadyInProgress_onlyOpensIt() = runTest(dispatcher) {
        val repository = FakeTasksRepository(listOf(task(1).copy(status = TaskStatus.IN_PROGRESS)), now = { 5_000L })
        val viewModel = subscribedViewModel(repository)

        viewModel.start(repository.currentTasks.single())
        advanceUntilIdle()

        assertEquals(1L, viewModel.state.editor?.taskId)
        assertEquals("Nothing was written", 0L, repository.currentTasks.single().updatedAt)
    }

    @Test
    fun start_thatCannotBeSaved_opensNothing_andSaysSo() = runTest(dispatcher) {
        val repository = FakeTasksRepository(listOf(task(1))).apply { failWrites = true }
        val viewModel = subscribedViewModel(repository)

        viewModel.start(repository.currentTasks.single())
        advanceUntilIdle()

        assertNull(viewModel.state.editor)
        assertEquals(TaskStatus.TODO, repository.currentTasks.single().status)
        assertEquals(TasksMessage.Error("Couldn't start the task"), viewModel.state.message)
    }

    // Sync with AI Multi changes a task while its sheet is open or closed with something typed (#741).

    @Test
    fun saving_changesOnlyWhatWasEdited_soWhatSyncBroughtMeanwhileStays() = runTest(dispatcher) {
        val repository = FakeTasksRepository(listOf(task(1, due = today)))
        val viewModel = subscribedViewModel(repository)
        viewModel.openTask(repository.currentTasks.single())

        repository.sync(1) { copy(title = "From AI Multi", dueDate = today.plusDays(1)) }
        advanceUntilIdle()
        viewModel.updateDraft(viewModel.state.editor!!.copy(description = "Edited"))
        viewModel.saveEditor()
        advanceUntilIdle()

        val saved = repository.currentTasks.single()
        assertEquals(Triple("From AI Multi", "Edited", today.plusDays(1)), Triple(saved.title, saved.description, saved.dueDate))
    }

    @Test
    fun aSheetClosedWithoutSaving_opensAgainWithItsEdits_onTheTaskAsItIsNow() = runTest(dispatcher) {
        val repository = FakeTasksRepository(listOf(task(1, due = today)))
        val viewModel = subscribedViewModel(repository)
        viewModel.openTask(repository.currentTasks.single())
        advanceUntilIdle()
        viewModel.updateDraft(viewModel.state.editor!!.copy(description = "Edited"))
        viewModel.closeEditor()

        repository.sync(1) { copy(title = "From AI Multi") }
        viewModel.openTask(repository.currentTasks.single())
        advanceUntilIdle()

        assertEquals(TaskDraft(1, "From AI Multi", "Edited", dueDate = today), viewModel.state.editor)
    }

    @Test
    fun discardingASheetWithNothingTyped_saysNothing_evenIfSyncChangedTheTask() = runTest(dispatcher) {
        val repository = FakeTasksRepository(listOf(task(1)))
        val viewModel = subscribedViewModel(repository)
        viewModel.openTask(repository.currentTasks.single())

        repository.sync(1) { copy(title = "From AI Multi") }
        advanceUntilIdle()
        viewModel.discardEditor()
        advanceUntilIdle()

        assertNull(viewModel.state.message)
    }

    // What is typed outlives the app (#816).

    @Test
    fun theSheetThatWasOpen_comesBackWithItsText_afterTheAppCloses() = runTest(dispatcher) {
        val repository = FakeTasksRepository(listOf(task(1, due = today)))
        val typed = TaskDraft(title = "Buy milk", description = "Two", priority = TaskPriority.HIGH, dueDate = today)
        var viewModel = subscribedViewModel(repository)
        viewModel.newTask()
        viewModel.updateDraft(typed)

        viewModel = viewModelAfterRestart(repository)
        assertEquals(typed, viewModel.state.editor)

        viewModel.openTask(repository.currentTasks.single())
        advanceUntilIdle()
        viewModel.type { copy(title = "Task 1, renamed", dueDate = null) }
        assertEquals("Only what changed", mapOf("title" to "Task 1, renamed", "dueDate" to ""), drafts.drafts[taskBox(1)])
        repository.sync(1) { copy(description = "From AI Multi") }

        viewModel = viewModelAfterRestart(repository)
        assertEquals(TaskDraft(1, "Task 1, renamed", "From AI Multi"), viewModel.state.editor)
        assertEquals("The new task's text waits for its own sheet", "Buy milk", drafts.drafts[NEW_TASK_BOX]?.get("title"))
    }

    @Test
    fun aClosedSheet_staysClosed_afterTheAppCloses_andItsTextWaitsForIt() = runTest(dispatcher) {
        val repository = FakeTasksRepository(listOf(task(1)))
        var viewModel = subscribedViewModel(repository)
        viewModel.newTask()
        viewModel.updateDraft(TaskDraft(title = "Buy milk"))
        viewModel.closeEditor()

        viewModel = viewModelAfterRestart(repository)
        assertNull(viewModel.state.editor)

        viewModel.newTask(TaskDraft()) // A spoken request that says nothing about the task, or the +.
        advanceUntilIdle()
        assertEquals(TaskDraft(title = "Buy milk"), viewModel.state.editor)
    }

    @Test
    fun anAppThatOpensOnSomethingElse_leavesTheSheetClosed_andKeepsItsText() = runTest(dispatcher) {
        val repository = FakeTasksRepository(listOf(task(1)))
        var viewModel = subscribedViewModel(repository)
        viewModel.openTask(repository.currentTasks.single())
        viewModel.updateDraft(TaskDraft(1, "Task 1, renamed", "About 1"))

        viewModel = subscribedViewModel(repository)
        viewModel.reopen()
        viewModel.leaveClosed() // A link arrives while the task is still being read.
        advanceUntilIdle()
        assertNull(viewModel.state.editor)
        assertNull("Nor the next time", viewModelAfterRestart(repository).state.editor)

        viewModel.openTask(repository.currentTasks.single())
        advanceUntilIdle()
        assertEquals("Task 1, renamed", viewModel.state.editor?.title)
        viewModel.leaveClosed()
        assertEquals("One that's open stays", "Task 1, renamed", viewModelAfterRestart(repository).state.editor?.title)
    }

    @Test
    fun aTaskThatIsGone_opensNoSheet_afterTheAppCloses() = runTest(dispatcher) {
        val repository = FakeTasksRepository(listOf(task(1), task(2)))
        subscribedViewModel(repository).openTask(repository.currentTasks.first())
        repository.moveToTrash(1)

        assertNull(viewModelAfterRestart(repository).state.editor)
        assertEquals(emptyMap<String, String>(), drafts.openBoxes)
    }

    @Test
    fun aSheetOpenedMeanwhile_staysInFront_whenTheAppOpens() = runTest(dispatcher) {
        val repository = FakeTasksRepository(listOf(task(1), task(2)))
        subscribedViewModel(repository).openTask(repository.currentTasks.first())

        val viewModel = subscribedViewModel(repository)
        viewModel.reopen()
        viewModel.openTask(repository.currentTasks.last())
        advanceUntilIdle()

        assertEquals(2L, viewModel.state.editor?.taskId)
    }

    @Test
    fun theDraftGoes_onlyOnceTheTaskIsSaved_andTheNextNewOneIsEmptyMeanwhile() = runTest(dispatcher) {
        val repository = FakeTasksRepository()
        val viewModel = subscribedViewModel(repository)
        viewModel.newTask()
        viewModel.updateDraft(TaskDraft(title = "Buy milk"))

        viewModel.saveEditor()
        assertEquals("Should the app end before it's saved", mapOf("title" to "Buy milk"), drafts.drafts[NEW_TASK_BOX])
        advanceUntilIdle()
        assertEquals(emptyMap<String, Any>(), drafts.drafts)

        viewModel.newTask()
        viewModel.updateDraft(TaskDraft(title = "Buy bread"))
        viewModel.saveEditor()
        viewModel.newTask()
        runCurrent()
        assertEquals("Before the last one is saved", TaskDraft(), viewModel.state.editor)
        viewModel.updateDraft(TaskDraft(title = "Buy eggs"))
        advanceUntilIdle()

        assertEquals(listOf("Buy milk", "Buy bread"), repository.currentTasks.map { it.title })
        assertEquals(TaskDraft(title = "Buy eggs"), viewModel.state.editor)
        assertEquals(TaskDraft(title = "Buy eggs"), viewModelAfterRestart(repository).state.editor)
    }

    @Test
    fun aSaveThatFails_afterAnotherSheetOpened_leavesTheTextInItsOwn() = runTest(dispatcher) {
        val repository = FakeTasksRepository(listOf(task(1))).apply { failWrites = true }
        val viewModel = subscribedViewModel(repository)
        viewModel.newTask()
        viewModel.updateDraft(TaskDraft(title = "Buy milk"))

        viewModel.saveEditor()
        viewModel.openTask(repository.currentTasks.single())
        advanceUntilIdle()

        assertEquals("The one in front stays", 1L, viewModel.state.editor?.taskId)
        assertEquals(TasksMessage.Error("Couldn't save the task"), viewModel.state.message)
        viewModel.closeEditor()
        viewModel.newTask()
        advanceUntilIdle()
        assertEquals(TaskDraft(title = "Buy milk"), viewModel.state.editor)
    }

    @Test
    fun aNewTaskFromAFilteredList_comesBackWhereItStarted_andLeavesNothingWhenNothingWasTyped() = runTest(dispatcher) {
        val repository = organizedRepository()
        var viewModel = subscribedViewModel(repository)
        viewModel.setProjectFilter(setOf("home"))
        viewModel.setLabelFilter(setOf("tools"))
        advanceUntilIdle()
        val inHome = TaskDraft(projectUuid = "home", labelUuids = setOf("tools"))
        viewModel.newTask()
        viewModel.closeEditor()
        assertEquals(emptyMap<String, Any>(), drafts.drafts)

        viewModel.newTask()
        viewModel = viewModelAfterRestart(repository) // Its list isn't filtered.
        assertEquals("Still open, with nothing typed", inHome, viewModel.state.editor)
        viewModel.type { copy(title = "Fix the tap") }
        viewModel.closeEditor()

        viewModel = viewModelAfterRestart(repository)
        viewModel.newTask()
        advanceUntilIdle()
        assertEquals(inHome.copy(title = "Fix the tap"), viewModel.state.editor)
    }

    @Test
    fun movingATaskToTheTrash_dropsWhatWasTypedInItsSheet() = runTest(dispatcher) {
        val repository = FakeTasksRepository(listOf(task(1)))
        val viewModel = subscribedViewModel(repository)
        viewModel.openTask(repository.currentTasks.single())
        viewModel.updateDraft(TaskDraft(1, "Task 1, renamed", "About 1"))

        viewModel.moveToTrash()
        advanceUntilIdle()

        assertEquals(emptyMap<String, Any>(), drafts.drafts)
        assertNull(viewModelAfterRestart(repository).state.editor)
    }

    // Subtasks and assignees (#855).

    private val summer = Project("summer", "Summer", null, members = listOf(ProjectMember("m1", "Ana"), ProjectMember("m2", "Leo")))
    private val planning = task(1).copy(title = "Plan the trip", uuid = "t1", projectUuid = "summer", assigneeId = "m1")
    private val hotel = task(2).copy(title = "Book the hotel", uuid = "t2", projectUuid = "summer", parentUuid = "t1")

    private fun tripRepository() = FakeTasksRepository(listOf(planning, hotel), now = { now }, projects = listOf(summer))

    private fun TasksViewModel.type(change: TaskDraft.() -> TaskDraft) = updateDraft(state.editor!!.change())

    @Test
    fun aSubtask_showsInsideItsTask_unlessThatOneIsFilteredOutOrDeleted() = runTest(dispatcher) {
        val travel = Label("travel", "Travel", LabelColor.BLUE.value, projectUuid = "summer")
        val repository = FakeTasksRepository(
            listOf(planning, hotel.copy(labelUuids = setOf("travel"), dueDate = today.minusDays(1))), labels = listOf(travel), projects = listOf(summer),
        )
        val viewModel = subscribedViewModel(repository)
        fun shown() = viewModel.state.sections.flatMap { it.tasks }.map { it.id }

        assertEquals(listOf(1L), shown())
        assertEquals("As many as the list shows", 1 to 0, viewModel.state.openCount to viewModel.state.overdueCount)

        viewModel.setLabelFilter(setOf("travel"))
        advanceUntilIdle()
        assertEquals(listOf(2L), shown())

        viewModel.clearFilters()
        repository.moveToTrash(1)
        advanceUntilIdle()
        assertEquals(listOf(2L), shown())
        assertNull(viewModel.state.family.parentOf(repository.currentTasks.single()))
    }

    @Test
    fun addSubtask_addsItToTheTaskInTheSheet_atOnce_inItsProject() = runTest(dispatcher) {
        val repository = tripRepository()
        val viewModel = subscribedViewModel(repository)
        viewModel.openTask(planning)

        viewModel.addSubtask(" Pack the bags ") { error("It was saved") }
        advanceUntilIdle()

        val pack = repository.currentTasks.last()
        assertEquals(Triple("Pack the bags", "t1", "summer"), Triple(pack.title, pack.parentUuid, pack.projectUuid))
        assertEquals(listOf(hotel, pack), viewModel.state.family.subtasksOf("t1"))
        assertEquals("The sheet stays open", 1L, viewModel.state.editor?.taskId)
        assertNull(viewModel.state.message)

        repository.failWrites = true
        var gaveBack = false
        viewModel.addSubtask("Buy a map") { gaveBack = true }
        advanceUntilIdle()
        assertTrue(gaveBack)
        assertEquals(TasksMessage.Error("Couldn't add the subtask"), viewModel.state.message)
    }

    @Test
    fun aSubtaskTypedInTheSheet_isKeptWithIt_andSaveAddsItToo() = runTest(dispatcher) {
        val repository = tripRepository()
        val viewModel = subscribedViewModel(repository)
        viewModel.openTask(planning)
        advanceUntilIdle()
        viewModel.type { copy(newSubtask = "Pack the bags") }
        viewModel.closeEditor()
        repository.sync(1) { copy(description = "From AI Multi") }
        advanceUntilIdle()

        viewModel.openTask(repository.currentTasks.first())
        advanceUntilIdle()
        assertEquals("From AI Multi" to "Pack the bags", viewModel.state.editor!!.let { it.description to it.newSubtask })

        viewModel.discardEditor()
        advanceUntilIdle()
        val discarded = viewModel.state.message as TasksMessage.DraftDiscarded
        viewModel.undo(discarded)
        advanceUntilIdle()
        assertEquals("Pack the bags", viewModel.state.editor?.newSubtask)

        viewModel.saveEditor()
        advanceUntilIdle()
        assertNull(viewModel.state.editor)
        assertEquals(listOf("Pack the bags" to "t1"), repository.currentTasks.drop(2).map { it.title to it.parentUuid })
    }

    @Test
    fun closingASubtasksSheet_goesBackToItsTasks_withWhatWasTypedInBoth() = runTest(dispatcher) {
        val viewModel = subscribedViewModel(tripRepository())
        viewModel.openTask(planning)
        advanceUntilIdle()
        viewModel.type { copy(title = "Plan the summer trip") }

        viewModel.openSubtask(hotel)
        advanceUntilIdle()
        assertEquals(TaskDraft.of(hotel), viewModel.state.editor)
        viewModel.type { copy(title = "Book the hostel") }
        viewModel.closeEditor()
        advanceUntilIdle()

        assertEquals(TaskDraft.of(planning).copy(title = "Plan the summer trip"), viewModel.state.editor)
        viewModel.openSubtask(hotel)
        advanceUntilIdle()
        assertEquals("Book the hostel", viewModel.state.editor?.title)

        viewModel.closeEditor()
        viewModel.closeEditor()
        advanceUntilIdle()
        assertNull("Its task's sheet closes for good", viewModel.state.editor)
    }

    @Test
    fun aSubtasksSheet_goesBackToItsTasks_afterTheAppClosesToo() = runTest(dispatcher) {
        val repository = tripRepository()
        var viewModel = subscribedViewModel(repository)
        viewModel.openTask(planning)
        advanceUntilIdle()
        viewModel.type { copy(title = "Plan the summer trip") }
        viewModel.openSubtask(hotel)
        advanceUntilIdle()
        viewModel.type { copy(title = "Book the hostel") }

        viewModel = viewModelAfterRestart(repository)
        assertEquals(2L to "Book the hostel", viewModel.state.editor!!.let { it.taskId to it.title })
        viewModel.closeEditor()
        advanceUntilIdle()
        assertEquals(1L to "Plan the summer trip", viewModel.state.editor!!.let { it.taskId to it.title })

        viewModel.openSubtask(hotel)
        repository.moveToTrash(2)
        viewModel = viewModelAfterRestart(repository)
        assertEquals("The subtask is gone", 1L to "Plan the summer trip", viewModel.state.editor!!.let { it.taskId to it.title })
        viewModel.closeEditor()
        advanceUntilIdle()
        assertNull(viewModel.state.editor)
        assertNull(viewModelAfterRestart(repository).state.editor)
    }

    @Test
    fun savingDiscardingOrDeletingASubtask_goesBackToItsTasksSheet_andUndoBringsItBack() = runTest(dispatcher) {
        val repository = tripRepository()
        val viewModel = subscribedViewModel(repository)
        suspend fun open() {
            viewModel.openTask(planning)
            viewModel.openSubtask(repository.getTask(2)!!)
            advanceUntilIdle()
        }

        open()
        viewModel.type { copy(title = "Book the hostel") }
        viewModel.saveEditor()
        advanceUntilIdle()
        assertEquals(1L, viewModel.state.editor?.taskId)
        assertEquals("Book the hostel", repository.getTask(2)?.title)

        open()
        viewModel.type { copy(title = "Something else") }
        viewModel.discardEditor()
        advanceUntilIdle()
        assertEquals(1L, viewModel.state.editor?.taskId)
        viewModel.undo(viewModel.state.message!!)
        advanceUntilIdle()
        assertEquals(2L to "Something else", viewModel.state.editor!!.let { it.taskId to it.title })
        viewModel.closeEditor()
        advanceUntilIdle()
        assertEquals("Its sheet knows where it came from", 1L, viewModel.state.editor?.taskId)

        open()
        viewModel.moveToTrash()
        advanceUntilIdle()
        assertEquals(1L, viewModel.state.editor?.taskId)
        assertEquals(emptyList<Task>(), viewModel.state.family.subtasksOf("t1"))
        viewModel.undo(viewModel.state.message!!)
        advanceUntilIdle()
        assertEquals(listOf(2L), viewModel.state.family.subtasksOf("t1").map { it.id })
    }

    @Test
    fun aSubtaskThatCannotBeSaved_opensAgainWithWhatWasTyped_overItsTask() = runTest(dispatcher) {
        val repository = tripRepository()
        val viewModel = subscribedViewModel(repository)
        viewModel.openTask(planning)
        viewModel.openSubtask(hotel)
        advanceUntilIdle()
        viewModel.type { copy(title = "Book the hostel") }
        repository.failWrites = true

        viewModel.saveEditor()
        advanceUntilIdle()

        assertEquals(2L to "Book the hostel", viewModel.state.editor!!.let { it.taskId to it.title })
        assertEquals(TasksMessage.Error("Couldn't save the task"), viewModel.state.message)
        viewModel.closeEditor()
        advanceUntilIdle()
        assertEquals(1L, viewModel.state.editor?.taskId)
    }

    @Test
    fun aSubtaskOpenedFromAList_leadsToItsTask_andClosesToTheList() = runTest(dispatcher) {
        val viewModel = subscribedViewModel(tripRepository())
        viewModel.openTask(hotel)
        viewModel.closeEditor()
        advanceUntilIdle()
        assertNull(viewModel.state.editor)

        viewModel.openTask(hotel)
        advanceUntilIdle()
        viewModel.openParent()
        advanceUntilIdle()
        assertEquals(1L, viewModel.state.editor?.taskId)
        viewModel.closeEditor()
        advanceUntilIdle()
        assertNull(viewModel.state.editor)
    }

    @Test
    fun checkingOffASubtaskInTheSheet_andOpeningItAgain_needNoUndo() = runTest(dispatcher) {
        val repository = tripRepository()
        val viewModel = subscribedViewModel(repository)
        viewModel.openTask(planning)

        viewModel.toggleSubtask(hotel)
        advanceUntilIdle()
        assertEquals(SubtaskProgress(1, 1), viewModel.state.family.progressOf(planning))
        assertNull(viewModel.state.message)
        assertEquals("Its task isn't done with it", TaskStatus.TODO, repository.getTask(1)?.status)

        viewModel.toggleSubtask(repository.getTask(2)!!)
        advanceUntilIdle()
        assertEquals(SubtaskProgress(0, 1), viewModel.state.family.progressOf(planning))
    }

    @Test
    fun theAssignee_isSavedWithTheTask_andNobodyIsLeftWhenItMoves() = runTest(dispatcher) {
        val repository = tripRepository()
        val viewModel = subscribedViewModel(repository)
        viewModel.openTask(planning)
        advanceUntilIdle()
        assertEquals("Ana", viewModel.state.family.assigneeOf(planning))

        viewModel.type { copy(assigneeId = "m2") }
        viewModel.saveEditor()
        advanceUntilIdle()
        assertEquals("m2", repository.getTask(1)?.assigneeId)

        val draft = TaskDraft.of(planning)
        assertEquals("m1", draft.inProject("summer", emptyList()).assigneeId)
        assertNull(draft.inProject(null, emptyList()).assigneeId)
        assertNull(draft.inProject("home", emptyList()).assigneeId)
    }
}

package com.example.multi.ui.projects

import com.example.multi.LabelColor
import com.example.multi.Project
import com.example.multi.ProjectStatus
import com.example.multi.Task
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

@OptIn(ExperimentalCoroutinesApi::class)
class ProjectsViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    private val home = Project("home", "Home", LabelColor.BLUE.value)
    private val trip = Project("trip", "Trip", LabelColor.AMBER.value)
    private val garden = Project("garden", "Garden", LabelColor.GREEN.value, ProjectStatus.COMPLETED)
    private val attic = Project("attic", "Attic", LabelColor.SLATE.value, ProjectStatus.ARCHIVED)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.subscribedViewModel(repository: FakeTasksRepository): ProjectsViewModel {
        val viewModel = ProjectsViewModel(repository)
        viewModel.uiState.launchIn(backgroundScope)
        advanceUntilIdle()
        return viewModel
    }

    private val ProjectsViewModel.state get() = uiState.value

    @Test
    fun uiState_groupsTheProjectsByStatus_eachWithItsOpenTasks() = runTest(dispatcher) {
        val repository = FakeTasksRepository(
            listOf(
                Task(1, "Fix the tap", projectUuid = "home"),
                Task(2, "Paint the door", projectUuid = "home", status = TaskStatus.DONE),
                Task(3, "Book the flights", projectUuid = "trip", status = TaskStatus.IN_PROGRESS),
                Task(4, "Call the bank"),
            ),
            projects = listOf(trip, attic, home, garden),
        )

        val viewModel = subscribedViewModel(repository)

        assertEquals(
            listOf(
                ProjectSection(ProjectStatus.ACTIVE, listOf(ProjectSummary(home, 1), ProjectSummary(trip, 1))),
                ProjectSection(ProjectStatus.COMPLETED, listOf(ProjectSummary(garden, 0))),
                ProjectSection(ProjectStatus.ARCHIVED, listOf(ProjectSummary(attic, 0))),
            ),
            viewModel.state.sections,
        )
        assertFalse(viewModel.state.isEmpty)
    }

    @Test
    fun uiState_withNoProjects_isEmpty_onceLoaded() = runTest(dispatcher) {
        val viewModel = ProjectsViewModel(FakeTasksRepository())
        assertFalse("not empty before the projects are read", viewModel.state.isEmpty)

        viewModel.uiState.launchIn(backgroundScope)
        advanceUntilIdle()

        assertTrue(viewModel.state.isEmpty)
    }

    @Test
    fun uiState_whenTheTasksCantBeRead_stillListsTheProjects_andSaysSo() = runTest(dispatcher) {
        val repository = FakeTasksRepository(listOf(Task(1, "Fix the tap", projectUuid = "home")), projects = listOf(home))
        repository.failObserve = true

        val viewModel = subscribedViewModel(repository)

        assertEquals(listOf(ProjectSection(ProjectStatus.ACTIVE, listOf(ProjectSummary(home, 0)))), viewModel.state.sections)
        assertEquals(ProjectsMessage.Error("Couldn't count the tasks"), viewModel.state.message)
    }

    @Test
    fun newProject_thenSave_createsItInTheNextColor_andClosesTheSheet() = runTest(dispatcher) {
        val repository = FakeTasksRepository(projects = listOf(home))
        val viewModel = subscribedViewModel(repository)

        viewModel.newProject()
        advanceUntilIdle()
        assertEquals("the first color no project uses", ProjectDraft(color = LabelColor.TEAL.value), viewModel.state.editor)
        viewModel.updateDraft(ProjectDraft(name = " Garden ", color = LabelColor.GREEN.value))
        viewModel.saveEditor()
        advanceUntilIdle()

        assertNull(viewModel.state.editor)
        assertEquals(listOf(home, Project("project-1", "Garden", LabelColor.GREEN.value)), repository.currentProjects)
    }

    @Test
    fun saveEditor_withoutAName_keepsTheSheetOpen_andSavesNothing() = runTest(dispatcher) {
        val repository = FakeTasksRepository()
        val viewModel = subscribedViewModel(repository)
        val draft = ProjectDraft(name = "   ", color = LabelColor.TEAL.value)

        viewModel.newProject()
        viewModel.updateDraft(draft)
        viewModel.saveEditor()
        advanceUntilIdle()

        assertEquals(draft, viewModel.state.editor)
        assertTrue(repository.currentProjects.isEmpty())
    }

    @Test
    fun openProject_thenSave_renamesRecolorsCompletesAndArchivesIt() = runTest(dispatcher) {
        val repository = FakeTasksRepository(projects = listOf(home))
        val viewModel = subscribedViewModel(repository)

        viewModel.openProject(home)
        advanceUntilIdle()
        assertEquals(ProjectDraft("home", "Home", LabelColor.BLUE.value, ProjectStatus.ACTIVE), viewModel.state.editor)
        viewModel.updateDraft(ProjectDraft("home", "House", LabelColor.PINK.value, ProjectStatus.COMPLETED))
        viewModel.saveEditor()
        advanceUntilIdle()
        assertEquals(listOf(Project("home", "House", LabelColor.PINK.value, ProjectStatus.COMPLETED)), repository.currentProjects)

        viewModel.openProject(repository.currentProjects.single())
        advanceUntilIdle()
        viewModel.updateDraft(viewModel.state.editor!!.copy(status = ProjectStatus.ARCHIVED))
        viewModel.saveEditor()
        advanceUntilIdle()
        assertEquals(ProjectStatus.ARCHIVED, repository.currentProjects.single().status)
        assertEquals(listOf(ProjectStatus.ARCHIVED), viewModel.state.sections.map { it.status })
    }

    @Test
    fun closingTheSheet_keepsWhatWasTyped_andDiscardThrowsItAway_withUndo() = runTest(dispatcher) {
        val viewModel = subscribedViewModel(FakeTasksRepository(projects = listOf(home)))
        val edited = ProjectDraft.of(home).copy(name = "House")

        viewModel.openProject(home)
        viewModel.updateDraft(edited)
        viewModel.closeEditor()
        advanceUntilIdle()
        assertNull(viewModel.state.editor)
        viewModel.openProject(home)
        advanceUntilIdle()
        assertEquals(edited, viewModel.state.editor)

        viewModel.discardEditor()
        advanceUntilIdle()
        assertEquals(ProjectsMessage.DraftDiscarded(edited), viewModel.state.message)
        viewModel.openProject(home)
        advanceUntilIdle()
        assertEquals(ProjectDraft.of(home), viewModel.state.editor)
        viewModel.closeEditor()

        viewModel.undo(ProjectsMessage.DraftDiscarded(edited))
        advanceUntilIdle()
        assertEquals(edited, viewModel.state.editor)
    }

    @Test
    fun discard_withNothingTypedOrChanged_saysNothing() = runTest(dispatcher) {
        val viewModel = subscribedViewModel(FakeTasksRepository(projects = listOf(home)))

        viewModel.newProject()
        viewModel.discardEditor()
        viewModel.openProject(home)
        viewModel.discardEditor()
        advanceUntilIdle()

        assertNull(viewModel.state.message)
    }

    @Test
    fun aSaveThatFails_opensTheSheetAgainWithWhatWasTyped_andSaysSo() = runTest(dispatcher) {
        val repository = FakeTasksRepository().apply { failWrites = true }
        val viewModel = subscribedViewModel(repository)
        val draft = ProjectDraft(name = "Garden", color = LabelColor.GREEN.value)

        viewModel.newProject()
        viewModel.updateDraft(draft)
        viewModel.saveEditor()
        advanceUntilIdle()

        assertEquals(draft, viewModel.state.editor)
        assertEquals(ProjectsMessage.Error("Couldn't save the project"), viewModel.state.message)
    }

    @Test
    fun projectSections_leaveOutTheStatusesNoProjectHas() {
        assertEquals(
            listOf(ProjectSection(ProjectStatus.ARCHIVED, listOf(ProjectSummary(attic, 0)))),
            projectSections(listOf(attic), emptyList()),
        )
        assertTrue(projectSections(emptyList(), listOf(Task(1, "Call the bank"))).isEmpty())
    }

    @Test
    fun openTasksText_countsTheOpenTasks() {
        assertEquals("No open tasks", openTasksText(0))
        assertEquals("1 open task", openTasksText(1))
        assertEquals("12 open tasks", openTasksText(12))
    }
}

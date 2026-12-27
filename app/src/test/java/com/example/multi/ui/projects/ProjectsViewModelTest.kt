package com.example.multi.ui.projects

import com.example.multi.LabelColor
import com.example.multi.Project
import com.example.multi.ProjectStatus
import com.example.multi.Task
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

    private val drafts = FakeDraftStore()

    private fun TestScope.subscribedViewModel(repository: FakeTasksRepository): ProjectsViewModel {
        val viewModel = ProjectsViewModel(repository, drafts)
        viewModel.uiState.launchIn(backgroundScope)
        advanceUntilIdle()
        return viewModel
    }

    /** The page after the app closed and opened again on it: nothing is left of the last one but what's on the phone. */
    private fun TestScope.viewModelAfterRestart(repository: FakeTasksRepository): ProjectsViewModel =
        subscribedViewModel(repository).also {
            it.reopen()
            advanceUntilIdle()
        }

    private fun ProjectsViewModel.type(change: ProjectDraft.() -> ProjectDraft) = updateDraft(state.editor!!.change())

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
        val viewModel = ProjectsViewModel(FakeTasksRepository(), drafts)
        assertFalse("not empty before the projects are read", viewModel.state.isEmpty)

        viewModel.uiState.launchIn(backgroundScope)
        advanceUntilIdle()

        assertTrue(viewModel.state.isEmpty)
    }

    /** The menu's + (#901), on a phone that has another page in front, so that nobody has read the projects yet. */
    @Test
    fun startNewProject_opensTheSheetInTheNextColor_beforeThePageHasTheProjects() = runTest(dispatcher) {
        val viewModel = ProjectsViewModel(FakeTasksRepository(projects = listOf(Project("home", "Home", LabelColor.TEAL.value))), drafts)

        viewModel.startNewProject()
        viewModel.uiState.launchIn(backgroundScope)
        viewModel.reopen()
        advanceUntilIdle()

        assertEquals(ProjectDraft(color = LabelColor.next(listOf(LabelColor.TEAL.value)).value), viewModel.state.editor)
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
        val discarded = viewModel.state.message as ProjectsMessage.DraftDiscarded
        assertEquals(edited, discarded.sheet.draft)
        assertEquals("Nothing is left of it on the phone", emptyMap<String, Any>(), drafts.drafts)
        viewModel.openProject(home)
        advanceUntilIdle()
        assertEquals(ProjectDraft.of(home), viewModel.state.editor)
        viewModel.closeEditor()

        viewModel.undo(discarded)
        advanceUntilIdle()
        assertEquals(edited, viewModel.state.editor)
        assertEquals(edited, viewModelAfterRestart(FakeTasksRepository(projects = listOf(home))).state.editor)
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
        assertEquals("It's on the phone too", draft, viewModelAfterRestart(repository).state.editor)
    }

    // What is typed outlives the app (#816).

    @Test
    fun theSheetThatWasOpen_comesBackWithItsText_afterTheAppCloses() = runTest(dispatcher) {
        val repository = FakeTasksRepository(projects = listOf(home))
        var viewModel = subscribedViewModel(repository)
        viewModel.newProject()
        advanceUntilIdle()
        viewModel.type { copy(name = "Garden") }

        viewModel = viewModelAfterRestart(repository)
        assertEquals(ProjectDraft(name = "Garden", color = LabelColor.TEAL.value), viewModel.state.editor)
        viewModel.closeEditor()

        viewModel.openProject(home)
        advanceUntilIdle()
        viewModel.type { copy(name = "House") }
        assertEquals("Only what changed", mapOf("name" to "House"), drafts.drafts[projectBox("home")])
        repository.syncProject("home") { copy(status = ProjectStatus.COMPLETED) }

        viewModel = viewModelAfterRestart(repository)
        assertEquals(ProjectDraft("home", "House", LabelColor.BLUE.value, ProjectStatus.COMPLETED), viewModel.state.editor)
    }

    @Test
    fun aClosedSheet_staysClosed_afterTheAppCloses_andItsTextWaitsForIt() = runTest(dispatcher) {
        val repository = FakeTasksRepository(projects = listOf(home))
        var viewModel = subscribedViewModel(repository)
        viewModel.newProject()
        advanceUntilIdle()
        viewModel.type { copy(name = "Garden") }
        viewModel.closeEditor()
        // Another project takes the color that the new one started with.
        repository.insertProject(Project("", "Kitchen", LabelColor.TEAL.value))

        viewModel = viewModelAfterRestart(repository)
        assertNull(viewModel.state.editor)

        viewModel.newProject()
        advanceUntilIdle()
        assertEquals(ProjectDraft(name = "Garden", color = LabelColor.TEAL.value), viewModel.state.editor)
    }

    @Test
    fun aNewProjectWithNothingTyped_leavesNothing_andTheNextOneHasItsOwnColor() = runTest(dispatcher) {
        val repository = FakeTasksRepository(projects = listOf(home))
        val viewModel = subscribedViewModel(repository)
        viewModel.newProject()
        viewModel.closeEditor()
        assertEquals(emptyMap<String, Any>(), drafts.drafts)

        repository.insertProject(Project("", "Kitchen", LabelColor.TEAL.value))
        advanceUntilIdle()
        viewModel.newProject()
        advanceUntilIdle()

        assertEquals(ProjectDraft(color = LabelColor.next(listOf(home.color, LabelColor.TEAL.value)).value), viewModel.state.editor)
    }

    @Test
    fun aProjectThatIsGone_opensNoSheet_afterTheAppCloses() = runTest(dispatcher) {
        val repository = FakeTasksRepository(projects = listOf(home, trip))
        subscribedViewModel(repository).openProject(home)
        repository.syncProject("home") { null }

        assertNull(viewModelAfterRestart(repository).state.editor)
        assertEquals(emptyMap<String, String>(), drafts.openBoxes)
    }

    @Test
    fun aSheetOpenedMeanwhile_staysInFront_whenTheAppOpens() = runTest(dispatcher) {
        val repository = FakeTasksRepository(projects = listOf(home, trip))
        subscribedViewModel(repository).openProject(home)

        val viewModel = subscribedViewModel(repository)
        viewModel.reopen()
        viewModel.openProject(trip)
        advanceUntilIdle()

        assertEquals("trip", viewModel.state.editor?.uuid)
    }

    @Test
    fun saving_changesOnlyWhatWasEdited_soWhatSyncBroughtMeanwhileStays() = runTest(dispatcher) {
        val repository = FakeTasksRepository(projects = listOf(home))
        val viewModel = subscribedViewModel(repository)
        viewModel.openProject(home)
        advanceUntilIdle()

        repository.syncProject("home") { copy(name = "From AI Multi", color = LabelColor.PINK.value) }
        viewModel.type { copy(status = ProjectStatus.COMPLETED) }
        viewModel.saveEditor()
        advanceUntilIdle()

        assertEquals(
            listOf(Project("home", "From AI Multi", LabelColor.PINK.value, ProjectStatus.COMPLETED)),
            repository.currentProjects,
        )
    }

    @Test
    fun saving_withNothingChanged_writesNothing() = runTest(dispatcher) {
        val repository = FakeTasksRepository(projects = listOf(home)).apply { failWrites = true }
        val viewModel = subscribedViewModel(repository)

        viewModel.openProject(home)
        viewModel.saveEditor()
        advanceUntilIdle()

        assertNull(viewModel.state.editor)
        assertNull(viewModel.state.message)
    }

    @Test
    fun theDraftGoes_onlyOnceTheProjectIsSaved_andTheNextNewOneIsEmptyMeanwhile() = runTest(dispatcher) {
        val repository = FakeTasksRepository()
        val viewModel = subscribedViewModel(repository)
        viewModel.newProject()
        advanceUntilIdle()
        viewModel.type { copy(name = "Garden") }

        viewModel.saveEditor()
        assertEquals("Should the app end before it's saved", "Garden", drafts.drafts[NEW_PROJECT_BOX]?.get("name"))
        advanceUntilIdle()
        assertEquals(emptyMap<String, Any>(), drafts.drafts)

        viewModel.newProject()
        advanceUntilIdle()
        viewModel.type { copy(name = "Kitchen") }
        viewModel.saveEditor()
        viewModel.newProject()
        runCurrent()
        assertEquals("Before the last one is saved", "", viewModel.state.editor?.name)
        viewModel.type { copy(name = "Attic") }
        advanceUntilIdle()

        assertEquals(listOf("Garden", "Kitchen"), repository.currentProjects.map { it.name })
        assertEquals("Attic", viewModel.state.editor?.name)
        assertEquals("Attic", viewModelAfterRestart(repository).state.editor?.name)
    }

    @Test
    fun aDraft_withWhatCannotBeRead_keepsWhatTheProjectHas() {
        val draft = ProjectDraft.of(garden)

        assertEquals(draft, draft.with(mapOf("color" to "#123456", "status" to "LATER", "notes" to "?")))
        assertEquals(draft.copy(name = "Rose garden"), draft.with(mapOf("name" to "Rose garden", "status" to "")))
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

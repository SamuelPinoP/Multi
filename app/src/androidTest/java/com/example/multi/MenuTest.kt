package com.example.multi

import android.Manifest
import android.os.Build
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.multi.data.EventDatabase
import com.example.multi.data.RoomEventsRepository
import com.example.multi.data.RoomTasksRepository
import com.example.multi.data.RoomWeeklyGoalsRepository
import com.example.multi.data.SharedDraftStore
import com.example.multi.di.ServiceLocator
import com.example.multi.util.LastVisitedPreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The menu (#901) in the app: it lists and counts what's on the phone, and its rows open what they say. `AppMenuTest`
 * has how it looks, `ChatsTest` a project's chat and `WhoIsSignedInTest` the last row.
 */
@RunWith(AndroidJUnit4::class)
class MenuTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var database: EventDatabase
    private lateinit var tasks: RoomTasksRepository

    private val openMenu = hasContentDescription("Open the menu")
    private val sheetOfANewTask = hasText("Create task")

    /** A task in a list. */
    private fun task(title: String) = hasContentDescription(title, substring = true) and hasClickAction()

    /** The page with this [title], such as the one of a project's tasks. */
    private fun page(title: String) = hasText(title) and !hasClickAction()

    private fun tab(name: String) = hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context)
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        tasks = RoomTasksRepository(database, ServiceLocator.provideAttachedFiles(context))
        context.getSharedPreferences(DRAFTS_FILE, 0).edit().clear().commit()
        ServiceLocator.setTasksRepository(tasks)
        ServiceLocator.setEventsRepository(RoomEventsRepository(database))
        ServiceLocator.setWeeklyGoalsRepository(RoomWeeklyGoalsRepository(database))
        ServiceLocator.setDraftStore(SharedDraftStore(context, DRAFTS_FILE))
    }

    @After
    fun tearDown() {
        ServiceLocator.setTasksRepository(null)
        ServiceLocator.setEventsRepository(null)
        ServiceLocator.setWeeklyGoalsRepository(null)
        ServiceLocator.setDraftStore(null)
        LastVisitedPreferences.forget(context)
        database.close()
    }

    /** Opens the app from its icon, and closes it after [block]. */
    private fun openApp(block: () -> Unit) = ActivityScenario.launch(MainActivity::class.java).use {
        waitFor(home)
        block()
    }

    private fun isThere(node: SemanticsMatcher) = try {
        composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty()
    } catch (e: IllegalStateException) {
        false // The app hasn't drawn yet.
    }

    private fun waitFor(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) { isThere(node) }
    private fun waitUntilGone(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) { !isThere(node) }

    private fun tap(node: SemanticsMatcher) {
        waitFor(node)
        composeRule.waitForIdle()
        composeRule.onNode(node).tap()
    }

    private fun save(vararg projects: Project) = runBlocking { projects.forEach { tasks.insertProject(it) } }
    private fun save(vararg some: Task) = runBlocking { some.forEach { tasks.insert(it) } }
    private fun idOf(project: String) = runBlocking { tasks.observeProjects().first().single { it.name == project }.uuid }

    @Test
    fun itsNumbersAreThePhones_andAProjectOpensItsOwnTasks_whereANewOneStartsInIt() {
        save(Project("", "Trip to Lisbon", null), Project("", "Old flat", null, ProjectStatus.ARCHIVED))
        val trip = idOf("Trip to Lisbon")
        save(Task(title = "Book the flights", projectUuid = trip), Task(title = "Call the bank"))
        openApp {
            tap(openMenu)
            waitFor(hasContentDescription("Tasks, 2 open"))
            composeRule.onAllNodes(hasText("Old flat")).assertCountEquals(0)
            tap(hasContentDescription("Trip to Lisbon, 1 open task"))

            waitFor(page("Trip to Lisbon"))
            waitFor(task("Book the flights"))
            waitUntilGone(menuRow("Home"))
            composeRule.onNode(task("Call the bank")).assertDoesNotExist()
            composeRule.onNode(hasContentDescription("Filter by project", substring = true)).assertDoesNotExist()
            composeRule.onNode(tab("Tasks")).assertIsSelected()

            tap(hasContentDescription("New task"))
            waitFor(sheetOfANewTask)
            composeRule.onNode(hasText("Task title") and hasSetTextAction()).performTextInput("Find a hotel")
            tap(sheetOfANewTask and hasClickAction())
            waitFor(task("Find a hotel"))
            assertEquals(trip, runBlocking { tasks.observeTasks().first().single { it.title == "Find a hotel" }.projectUuid })

            tap(hasContentDescription("Back"))
            waitFor(task("Call the bank")) // Tasks, with all of them.
            tap(openMenu)
            waitFor(hasContentDescription("Trip to Lisbon, 2 open tasks"))
            composeRule.onNode(menuRow("Tasks") and hasContentDescription("Tasks, 3 open")).assertIsSelected()
        }
    }

    @Test
    fun anotherProject_takesThePlaceOfTheOneThatWasOpen() {
        save(Project("", "Trip to Lisbon", null), Project("", "Garden", null))
        openApp {
            listOf("Trip to Lisbon", "Garden").forEach { project ->
                tap(tab("Home"))
                tap(openMenu)
                tap(hasContentDescription(project))
                waitFor(page(project))
                waitUntilGone(menuRow("Home"))
            }
            tap(hasContentDescription("Back"))
            waitFor(page("Tasks"))
        }
    }

    /** As when it's deleted on the web, or when someone there takes the person out of it. */
    @Test
    fun aProjectThatIsGone_closesItsPage_andTheMenuHasItNoMore() {
        save(Project("", "Trip to Lisbon", null))
        val trip = idOf("Trip to Lisbon")
        openApp {
            tap(openMenu)
            tap(hasContentDescription("Trip to Lisbon"))
            waitFor(page("Trip to Lisbon"))
            waitUntilGone(menuRow("Home"))

            runBlocking { database.syncDao().removeProject(trip) }
            waitUntilGone(page("Trip to Lisbon"))
            waitFor(page("Tasks"))
            tap(openMenu)
            waitFor(hasText("No projects yet. Create one"))
        }
    }

    @Test
    fun createOne_opensNewProject_onProjects_andTheMenuHasItThen() = openApp {
        tap(openMenu)
        tap(hasText("No projects yet. Create one"))
        val name = hasText("Project name") and hasSetTextAction()
        waitFor(name)
        composeRule.onNode(name).performTextInput("Garden")
        tap(hasText("Create project") and hasClickAction())

        waitUntilGone(hasText("Create project"))
        waitFor(hasText("Garden"))
        composeRule.onNode(tab("Projects")).assertIsSelected()
        tap(openMenu)
        waitFor(hasText("Garden") and !tab("Garden"))
        tap(hasContentDescription("Create a project"))
        waitFor(name) // Another one, over the same page.
    }

    @Test
    fun newTask_opensOverThePageInFront() = openApp {
        tap(tab("Calendar"))
        tap(openMenu)
        tap(hasText("New task") and hasClickAction())
        waitFor(sheetOfANewTask)
        waitUntilGone(menuRow("Home"))

        tap(hasContentDescription("Close"))
        waitUntilGone(sheetOfANewTask)
        composeRule.onNode(tab("Calendar")).assertIsSelected()
    }

    @Test
    fun back_aSwipeToTheSide_andTheX_closeIt() = openApp {
        listOf<() -> Unit>(
            { composeRule.pressBackIn(menuRow("Home")) },
            { composeRule.onNode(menuRow("Goals")).performTouchInput { swipeLeft() } },
            { composeRule.onNode(hasContentDescription("Close the menu")).tap() },
        ).forEach { close ->
            tap(openMenu)
            waitFor(menuRow("Home"))
            composeRule.waitForIdle()
            close()
            waitUntilGone(menuRow("Home"))
            composeRule.onNode(home).assertIsDisplayed()
        }
    }

    private companion object {
        const val DRAFTS_FILE = "menu-test"
    }
}

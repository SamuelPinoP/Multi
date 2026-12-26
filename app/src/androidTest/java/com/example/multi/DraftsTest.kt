package com.example.multi

import android.Manifest
import android.os.Build
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.example.multi.data.EventDatabase
import com.example.multi.data.PrivateAudioFiles
import com.example.multi.data.RoomEventsRepository
import com.example.multi.data.RoomNotesRepository
import com.example.multi.data.RoomTasksRepository
import com.example.multi.data.RoomWeeklyGoalsRepository
import com.example.multi.data.SharedDraftStore
import com.example.multi.data.SharedWeeklyGoalsPreferences
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.calendar.CalendarView
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.linkIntent
import com.example.multi.util.LastCalendarPreferences
import com.example.multi.util.LastVisitedPreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

/**
 * What is typed in a box that doesn't save as you type stays until it's saved
 * or thrown away (#757): when the box is closed with Back and opened again, and
 * when the app is closed and opens again on the screen with the box open.
 * Drafts are kept in the test's own file, not among the phone's.
 */
@RunWith(AndroidJUnit4::class)
class DraftsTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var database: EventDatabase
    private lateinit var events: RoomEventsRepository
    private lateinit var tasks: RoomTasksRepository

    // Mindsets are kept in the phone's own preferences: the test starts without any, and puts back what was there.
    private val goalPreferences = SharedWeeklyGoalsPreferences(context)
    private val mindsetsBefore = goalPreferences.mindsets() to goalPreferences.mindsetsExpanded()

    private val noEvents = hasText("No events yet")

    /** The title in an event's or a task's sheet. While it's empty, "Event title" or "Task title" shows in it. */
    private val titleBox = hasContentDescription("Title") and hasSetTextAction()
    private val emptyTitle = hasText("Event title")
    private val emptyTaskTitle = hasText("Task title")

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context)
        LastCalendarPreferences.setLastView(context, CalendarView.AGENDA) // The Calendar tab opens on the view used last.
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        val recordings = PrivateAudioFiles(File(context.cacheDir, "drafts-test"))
        ServiceLocator.setNotesRepository(RoomNotesRepository(database, recordings, ServiceLocator.provideAttachedFiles(context)))
        ServiceLocator.setAudioFiles(recordings)
        ServiceLocator.setAudioRecorder(null) // Makes the app's recorder again, with this folder.
        events = RoomEventsRepository(database)
        ServiceLocator.setEventsRepository(events)
        ServiceLocator.setWeeklyGoalsRepository(RoomWeeklyGoalsRepository(database))
        tasks = RoomTasksRepository(database, ServiceLocator.provideAttachedFiles(context))
        ServiceLocator.setTasksRepository(tasks)
        context.getSharedPreferences(DRAFTS_FILE, 0).edit().clear().commit()
        ServiceLocator.setDraftStore(SharedDraftStore(context, DRAFTS_FILE))
        goalPreferences.saveMindsets(emptyList(), emptyList())
    }

    @After
    fun tearDown() {
        instrumentation.runOnMainSync {
            val monitor = ActivityLifecycleMonitorRegistry.getInstance()
            Stage.entries.flatMap { monitor.getActivitiesInStage(it) }.forEach { it.finish() }
        }
        ServiceLocator.setNotesRepository(null)
        ServiceLocator.setAudioFiles(null)
        ServiceLocator.setAudioRecorder(null)
        ServiceLocator.setEventsRepository(null)
        ServiceLocator.setWeeklyGoalsRepository(null)
        ServiceLocator.setTasksRepository(null)
        ServiceLocator.setDraftStore(null)
        goalPreferences.saveMindsets(mindsetsBefore.first, mindsetsBefore.second)
        database.close()
    }

    private fun waitFor(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) {
        try {
            composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty()
        } catch (e: IllegalStateException) {
            false // One activity has closed and the next hasn't drawn yet.
        }
    }

    private fun waitUntilGone(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) {
        composeRule.onAllNodes(node).fetchSemanticsNodes().isEmpty()
    }

    /** Opens the app from its icon, on the screen it was left on. */
    private fun openApp() {
        ActivityScenario.launch(MainActivity::class.java)
    }

    /** Closes the app for good, as swiping it away from Recents does: Android keeps none of its screens or their state. */
    private fun closeApp() {
        composeRule.waitForTheKeyboard()
        val activity = activityInFront()
        instrumentation.runOnMainSync { activity.finishAndRemoveTask() }
        composeRule.waitUntil(TIMEOUT_MS) { activity.isDestroyed }
    }

    /** Opens the Calendar tab, once it has read [what] it lists. */
    private fun openCalendar(what: SemanticsMatcher = noEvents) {
        openApp()
        waitFor(home)
        composeRule.onNode(tab("Calendar")).tap()
        waitFor(what)
    }

    /** An event on the calendar, as TalkBack reads it. */
    private fun event(title: String) = hasContentDescription("$title, ", substring = true) and hasClickAction()

    private fun tab(name: String) = hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    /** Opens the menu with ☰, and one of its sections. */
    private fun openFromMenu(section: String) {
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Open the menu").tap()
        val item = hasText(section) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected) and !tab(section)
        waitFor(item)
        composeRule.onNode(item).tap()
    }

    private fun typedIn(text: String) = hasText(text) and hasSetTextAction()

    /** Opens the sheet of a new event, which comes with [what] in its title. */
    private fun addEvent(what: SemanticsMatcher = emptyTitle) {
        composeRule.onNode(hasText("Event") and hasClickAction()).tap()
        waitFor(titleBox)
        waitFor(what)
    }

    /** Opens the sheet of a new task with the + between the tabs. It comes with [what] in its title. */
    private fun addTask(what: SemanticsMatcher = emptyTaskTitle) {
        composeRule.onNode(hasContentDescription("New task") and hasClickAction()).tap()
        waitFor(titleBox)
        waitFor(what)
    }

    private fun tap(button: String) = composeRule.onNode(hasText(button) and hasClickAction()).tap()

    @Test
    fun aNewEventsText_isThereAgain_whenTheSheetClosedWithBackOpensAgain() {
        openCalendar()
        addEvent()
        composeRule.onNode(titleBox).performTextInput("Dentist")

        composeRule.pressBackIn(titleBox)
        waitUntilGone(titleBox)

        addEvent(typedIn("Dentist"))
    }

    @Test
    fun theNewEventSheet_opensAgainWithItsText_afterTheAppIsClosed() {
        openCalendar()
        addEvent()
        composeRule.onNode(titleBox).performTextInput("Dentist")

        closeApp()
        openApp()

        waitFor(typedIn("Dentist"))
    }

    @Test
    fun discard_andSavingTheEvent_leaveTheNextSheetEmpty_andUndoBringsBackWhatWasDiscarded() {
        openCalendar()
        addEvent()
        composeRule.onNode(titleBox).performTextInput("Dentist")
        tap("Discard")
        waitUntilGone(titleBox)

        waitFor(hasText("Undo"))
        tap("Undo")
        waitFor(typedIn("Dentist"))
        tap("Discard")
        waitUntilGone(titleBox)

        addEvent()
        composeRule.onNode(titleBox).performTextInput("Dentist")
        tap("Save event")
        waitUntilGone(titleBox)
        waitFor(event("Dentist"))

        addEvent()
    }

    @Test
    fun anEventsChanges_areThereAgain_afterTheAppIsClosed_onTopOfWhatChangedMeanwhile() {
        runBlocking { events.insert(Event(title = "Dentist", description = "Check-up", date = "${LocalDate.now()}")) }
        openCalendar(event("Dentist"))
        composeRule.onNode(event("Dentist")).tap()
        waitFor(typedIn("Dentist"))
        composeRule.onNode(typedIn("Dentist")).performTextReplacement("Dentist at 5")
        waitFor(typedIn("Dentist at 5"))

        closeApp()
        // Sync changed the description while the app was closed.
        runBlocking {
            val event = events.getEvents().single()
            events.update(event.copy(description = "Cleaning"), from = event)
        }
        openApp()

        waitFor(typedIn("Dentist at 5"))
        waitFor(typedIn("Cleaning"))
    }

    @Test
    fun aNewMindset_opensAgainWithItsText_afterTheAppIsClosed() {
        openApp()
        waitFor(home)
        openFromMenu("Weekly Goals")
        waitFor(hasText("No goals yet"))
        composeRule.onNodeWithContentDescription("More options").tap()
        waitFor(hasText("Add a mindset"))
        tap("Add a mindset")
        val mindsetBox = hasContentDescription("Mindset") and hasSetTextAction()
        waitFor(mindsetBox)
        composeRule.onNode(mindsetBox).performTextInput("Be kind")

        closeApp()
        openApp()

        waitFor(typedIn("Be kind"))
        tap("Save")
        waitFor(hasText("Be kind") and !hasSetTextAction())
        closeApp()
        openApp()
        waitFor(hasText("Be kind"))
        composeRule.onNode(mindsetBox).assertDoesNotExist()
    }

    @Test
    fun theNewTaskSheet_opensAgainWithItsText_afterTheAppIsClosed_untilTheTaskIsCreated() {
        openApp()
        waitFor(home)
        addTask()
        composeRule.onNode(titleBox).performTextInput("Buy milk")

        closeApp()
        openApp()

        waitFor(typedIn("Buy milk"))
        composeRule.onNode(hasText("Closing keeps your draft.")).assertExists()
        composeRule.pressBackIn(titleBox)
        waitUntilGone(titleBox)
        closeApp()
        openApp()
        waitFor(home)
        addTask(typedIn("Buy milk"))
        tap("Create task")
        waitUntilGone(titleBox)
        composeRule.waitUntil(TIMEOUT_MS) { runBlocking { tasks.observeTasks().first() }.map { it.title } == listOf("Buy milk") }
        addTask()
    }

    @Test
    fun aTasksChanges_areThereAgain_afterTheAppIsClosed_onTopOfWhatChangedMeanwhile() {
        val milk = runBlocking { tasks.insert(Task(title = "Buy milk", description = "Two bottles")) }
        openApp()
        waitFor(home)
        composeRule.onNode(tab("Tasks")).tap()
        val row = hasContentDescription("Buy milk, ", substring = true) and hasClickAction()
        waitFor(row)
        composeRule.onNode(row).tap()
        waitFor(typedIn("Buy milk"))
        composeRule.onNode(titleBox).performTextReplacement("Buy oat milk")
        waitFor(typedIn("Buy oat milk"))

        closeApp()
        // Sync changed the description while the app was closed.
        runBlocking {
            val task = checkNotNull(tasks.getTask(milk))
            tasks.update(task.copy(description = "One bottle"), from = task)
        }
        openApp()

        waitFor(typedIn("Buy oat milk"))
        waitFor(typedIn("One bottle"))
    }

    @Test
    fun aProjectsSheet_opensAgainWithItsText_afterTheAppIsClosed_forANewOne_andForOneThatIsSaved() {
        openApp()
        waitFor(home)
        openFromMenu("Projects")
        waitFor(hasText("No projects yet"))
        tap("New project")
        val nameBox = hasContentDescription("Name") and hasSetTextAction()
        waitFor(nameBox)
        composeRule.onNode(nameBox).performTextInput("Garden")

        closeApp()
        openApp()

        waitFor(typedIn("Garden"))
        composeRule.onNode(hasText("Closing keeps your draft.")).assertExists()
        tap("Create project")
        waitUntilGone(nameBox)
        val project = hasText("Garden") and hasClickAction()
        waitFor(project)
        composeRule.onNode(project).tap()
        waitFor(typedIn("Garden"))
        composeRule.onNode(nameBox).performTextReplacement("Rose garden")
        waitFor(typedIn("Rose garden"))

        closeApp()
        openApp()

        waitFor(typedIn("Rose garden"))
        waitFor(hasText("Edit project"))
    }

    /** What a reminder or the widget asks for is in front, as over the AI bar (#759). The text waits in its sheet. */
    @Test
    fun aLink_opensItsScreen_andNotTheTaskSheetThatWasOpen() {
        openApp()
        waitFor(home)
        addTask()
        composeRule.onNode(titleBox).performTextInput("Buy milk")
        closeApp()

        ActivityScenario.launch<MainActivity>(linkIntent(context, Screen.Notes))

        waitFor(hasText("No notes yet"))
        composeRule.waitForIdle()
        composeRule.onNode(titleBox).assertDoesNotExist()
        addTask(typedIn("Buy milk"))
    }

    /** Android makes the activity again when the phone turns dark or light (#979). */
    @Test
    fun aTasksOpenCalendar_andTheDayPickedInIt_areStillThere_whenAndroidMakesTheActivityAgain() {
        runBlocking { tasks.insert(Task(title = "Buy milk", dueDate = LocalDate.of(2027, 1, 15))) }
        val app = ActivityScenario.launch(MainActivity::class.java)
        waitFor(home)
        composeRule.onNode(tab("Tasks")).tap()
        val row = hasContentDescription("Buy milk, ", substring = true) and hasClickAction()
        waitFor(row)
        composeRule.onNode(row).tap()
        val due = hasContentDescription("Due date: Friday, January 15, 2027")
        waitFor(due)
        composeRule.onNode(due).tap()
        val day = hasText("Wednesday, January 20, 2027") and hasClickAction()
        waitFor(day)
        composeRule.onNode(day).tap()

        app.recreate()

        waitFor(hasText("OK"))
        tap("OK")
        waitFor(hasContentDescription("Due date: Wednesday, January 20, 2027"))
    }

    @Test
    fun theQuestionBeforeALabelIsDeleted_isStillThere_whenAndroidMakesTheActivityAgain() {
        runBlocking {
            tasks.insert(Task(title = "Buy milk"))
            tasks.createLabel("Shopping", projectUuid = null)
        }
        val app = ActivityScenario.launch(MainActivity::class.java)
        waitFor(home)
        composeRule.onNode(tab("Tasks")).tap()
        val row = hasContentDescription("Buy milk, ", substring = true) and hasClickAction()
        waitFor(row)
        composeRule.onNode(row).tap()
        val labels = hasContentDescription("Labels: none")
        waitFor(labels)
        composeRule.onNode(labels).tap()
        waitFor(hasText("Shopping"))
        tap("Edit labels")
        waitFor(hasText("Changes apply to every task that has the label.", substring = true))
        tap("Shopping")
        waitFor(hasText("Delete label"))
        tap("Delete label")
        val question = hasText("Delete “Shopping”?")
        waitFor(question)

        app.recreate()

        waitFor(question)
        // The Delete label that opened the question is still behind it.
        composeRule.onNode(hasText("Delete label") and hasClickAction() and hasAnyAncestor(hasAnyDescendant(question))).tap()
        waitFor(hasText("No labels yet. Create one from a task’s Labels."))
        composeRule.onNode(question).assertDoesNotExist()
    }

    private companion object {
        const val DRAFTS_FILE = "drafts-test"
    }
}

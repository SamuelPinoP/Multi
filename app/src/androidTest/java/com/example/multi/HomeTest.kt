package com.example.multi

import android.Manifest
import android.os.Build
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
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
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.home.QUICK_ADD_LABEL
import com.example.multi.util.LastVisitedPreferences
import com.example.multi.util.formatDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Home (#760) in the app: under the day, its heading, it says what is due as
 * the tasks change (#898); a task added on the quick add line shows in Focus,
 * which checks it off in place, with Undo, and Done this week counts it; Focus
 * lists the tasks with no date too, and Done this week the last seven days
 * (#903); a number opens the tasks it counts; the next event today opens on the
 * calendar (#826), Suggested next starts its task, and with nothing planned the
 * band leads to the quick add line (#904); and what is typed on the line is still
 * there after the app is closed. What the line keeps goes in the test's own
 * drafts file, not among the phone's.
 */
@RunWith(AndroidJUnit4::class)
class HomeTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var database: EventDatabase
    private lateinit var tasks: RoomTasksRepository
    private lateinit var events: RoomEventsRepository
    private val today = LocalDate.now()

    /** The day, Home's heading. */
    private val day = hasText(formatDate(today, today, "EEEE, MMM d")) and isHeading()
    private val allClear = hasText("All clear. Nice work.")
    private val quickAdd = hasContentDescription(QUICK_ADD_LABEL) and hasSetTextAction()

    /** One of Home's numbers, which TalkBack reads before its bars. */
    private fun number(words: String) = hasContentDescription("$words. ", substring = true) and hasClickAction()

    /** A task's row, as TalkBack reads it. */
    private fun row(words: String) = hasContentDescription(words, substring = true) and hasClickAction()

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context)
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        val recordings = PrivateAudioFiles(File(context.cacheDir, "home-test"))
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

    /**
     * Closes the keyboard, as Back does while it's up, and waits until [row] shows. Since Home has its band (#904), Focus
     * starts behind the keyboard, where a tap does nothing, and the keyboard goes some time after it's told to.
     */
    private fun closeKeyboardOver(row: SemanticsMatcher) {
        composeRule.waitForTheKeyboard()
        val window = activityInFront().window
        instrumentation.runOnMainSync { WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.ime()) }
        waitFor(tab("Home")) // The tabs step aside for the keyboard.
        composeRule.waitUntil(TIMEOUT_MS) { composeRule.onNode(row).isDisplayed() }
    }

    private fun pressBack() {
        composeRule.waitForIdle()
        val activity = activityInFront()
        instrumentation.runOnMainSync { activity.onBackPressedDispatcher.onBackPressed() }
    }

    private fun tab(name: String) = hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    private fun savedTasks() = runBlocking { tasks.observeTasks().first() }

    @Test
    fun underTheDay_homeSaysWhatIsDue_andWhatIsOverdue_asTheTasksChange() {
        openApp()
        waitFor(day)
        waitFor(hasText("Nothing is due today."))

        val bank = runBlocking { tasks.insert(Task(title = "Call the bank", dueDate = today)) }
        waitFor(hasText("1 task due today."))

        runBlocking { tasks.insert(Task(title = "Pay the electricity bill", dueDate = today.minusDays(2))) }
        waitFor(hasText("1 task due today and 1 overdue."))

        runBlocking { tasks.setStatus(bank, TaskStatus.DONE) }
        waitFor(hasText("1 task overdue."))
        waitFor(day)
    }

    @Test
    fun aTaskAddedOnTheQuickAddLine_showsInFocus_andChecksOffThere_withUndo() {
        openApp()
        waitFor(quickAdd)
        composeRule.onNode(quickAdd).performTextInput("Call the bank today")
        composeRule.onNode(quickAdd).performImeAction()

        waitFor(hasText("Task added"))
        assertEquals(listOf("Call the bank" to today), savedTasks().map { it.title to it.dueDate })
        val called = row("Call the bank, due today")
        waitFor(called)
        waitFor(quickAdd and hasText("")) // Empty, for the next task.
        waitFor(number("Due today: 1"))

        val ring = hasContentDescription("Mark done")
        closeKeyboardOver(ring)
        composeRule.onNode(ring).tap()
        waitFor(hasText("Task done"))
        waitUntilGone(called)
        composeRule.waitUntil(TIMEOUT_MS) { savedTasks().single().isDone }
        waitFor(number("Done this week: 1"))
        waitFor(allClear)

        composeRule.onNode(hasText("Undo") and hasClickAction()).tap()
        waitFor(called)
        composeRule.waitUntil(TIMEOUT_MS) { !savedTasks().single().isDone }
        waitFor(number("Done this week: 0"))
    }

    /** Home said "All clear" with these open, as none was due by today (#903). */
    @Test
    fun focus_listsTheTasksDueLater_andWithNoDate_andSaysAllClear_onlyOnceNoneIsOpen() {
        val (photos, passport) = runBlocking {
            tasks.insert(Task(title = "Sort the photos")) to tasks.insert(Task(title = "Renew the passport", dueDate = today.plusDays(20)))
        }
        openApp()
        waitFor(row("Renew the passport, due "))
        waitFor(row("Sort the photos, no due date"))
        composeRule.onAllNodes(allClear).assertCountEquals(0)

        runBlocking { tasks.setStatus(passport, TaskStatus.DONE) }
        waitUntilGone(row("Renew the passport"))
        waitFor(row("Sort the photos"))
        composeRule.onAllNodes(allClear).assertCountEquals(0)

        runBlocking { tasks.setStatus(photos, TaskStatus.DONE) }
        waitFor(allClear)
    }

    /** It counted from Sunday on, and AI Multi counts the last seven days (#903). */
    @Test
    fun doneThisWeek_countsTheLastSevenDays_andListsTheirTasks() {
        fun doneAt(date: LocalDate, title: String) = runBlocking {
            val noon = date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            RoomTasksRepository(database, ServiceLocator.provideAttachedFiles(context), now = { noon })
                .insert(Task(title = title, status = TaskStatus.DONE))
        }
        doneAt(today.minusDays(6), "Fix the sink")
        doneAt(today.minusDays(7), "Paint the door")
        openApp()
        waitFor(number("Done this week: 1"))
        composeRule.onNode(number("Done this week: 1")).tap()

        waitFor(row("Fix the sink"))
        composeRule.onAllNodes(row("Paint the door")).assertCountEquals(0)
    }

    @Test
    fun theOverdueNumber_listsTheOverdueTasks_andBackGoesToTheTaskList_thenHome() {
        runBlocking {
            tasks.insert(Task(title = "Pay the electricity bill", dueDate = today.minusDays(2)))
            tasks.insert(Task(title = "Return the library books", dueDate = today))
        }
        openApp()
        val overdue = number("Overdue: 1")
        waitFor(overdue)
        composeRule.onNode(overdue).tap()

        waitUntilGone(home) // Its Focus lists both tasks.
        waitFor(hasText("Overdue"))
        waitFor(row("Pay the electricity bill"))
        composeRule.onAllNodes(row("Return the library books")).assertCountEquals(0)
        composeRule.onNode(tab("Tasks")).assertIsSelected()

        pressBack()
        waitFor(row("Return the library books"))
        waitFor(row("Pay the electricity bill"))
        composeRule.onNode(tab("Tasks")).assertIsSelected()

        pressBack()
        waitFor(home)
        composeRule.onNode(tab("Home")).assertIsSelected()
    }

    @Test
    fun theNextEventToday_opensOnTheCalendar_andBackGoesHome() {
        // The last minute of the day, so it hasn't started yet.
        runBlocking { events.insert(Event(title = "Dentist", description = "", date = "$today", startTime = LocalTime.of(23, 59))) }
        openApp()
        val next = hasContentDescription("Next, in ", substring = true) and hasContentDescription("Dentist", substring = true) and hasClickAction()
        waitFor(next)
        composeRule.onNode(next).tap()

        val sheet = hasText("Dentist") and hasSetTextAction()
        waitFor(sheet)
        composeRule.onNode(tab("Calendar")).assertIsSelected()
        composeRule.onNode(hasContentDescription("Close")).tap()
        waitUntilGone(sheet)

        pressBack()
        waitFor(next)
        composeRule.onNode(tab("Home")).assertIsSelected()
    }

    /** Focus and the planner both start with the late task, so Now has it and Suggested next the one after it. */
    @Test
    fun suggestedNext_startsItsTask_andOpensIt_andIsThenContinued() {
        val water = runBlocking {
            tasks.insert(Task(title = "Pay the rent", dueDate = today.minusDays(1)))
            tasks.insert(Task(title = "Water the plants", dueDate = today))
        }
        openApp()
        waitFor(row("Now, Pay the rent, top of your list, due yesterday"))
        waitFor(hasText("Due today; schedule it before flexible work."))
        composeRule.onNode(row("Start Water the plants")).tap()

        val sheet = hasText("Water the plants") and hasSetTextAction()
        waitFor(sheet)
        composeRule.waitUntil(TIMEOUT_MS) { savedTasks().single { it.id == water }.status == TaskStatus.IN_PROGRESS }
        waitFor(hasContentDescription("Status: In progress"))
        composeRule.onNode(hasContentDescription("Close")).tap()
        waitUntilGone(sheet)

        waitFor(row("Continue Water the plants"))
    }

    @Test
    fun withNothingPlanned_theBandLeadsToTheQuickAddLine_andShowsTheTaskOnceItIsAdded() {
        openApp()
        waitFor(hasText("No events today and no open tasks."))
        composeRule.onNode(hasText("Add a task") and hasClickAction()).tap()
        waitFor(quickAdd and isFocused())
        composeRule.onNode(quickAdd).performTextInput("Call the bank today")
        composeRule.onNode(quickAdd).performImeAction()

        waitFor(row("Now, Call the bank, top of your list, due today"))
        waitFor(row("Next, no events today"))
        waitFor(hasText("Nothing else lined up"))
    }

    @Test
    fun whatIsTypedOnTheQuickAddLine_isStillThere_afterTheAppIsClosed() {
        openApp()
        waitFor(home)
        composeRule.onNode(quickAdd).performTextInput("Water the plants")

        closeApp()
        openApp()

        waitFor(quickAdd and hasText("Water the plants"))
        assertEquals(emptyList<Task>(), savedTasks())
    }

    /** Android makes the activity again when the phone turns dark or light (#979). */
    @Test
    fun theQuickAddLinesOpenCalendar_isStillThere_whenAndroidMakesTheActivityAgain() {
        val app = ActivityScenario.launch(MainActivity::class.java)
        waitFor(home)
        composeRule.onNode(hasContentDescription("Due date for the new task: none")).tap()
        val ok = hasText("OK") and hasClickAction()
        waitFor(ok)

        app.recreate()

        waitFor(ok)
        composeRule.onNode(ok).tap() // The day it opens on is today.
        waitFor(hasContentDescription("Due date for the new task: ${formatDate(today, today, "EEEE, MMMM d, yyyy")}"))
    }

    private companion object {
        const val DRAFTS_FILE = "home-test"
    }
}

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
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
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
import com.example.multi.ui.home.QUICK_ADD_PLACEHOLDER
import com.example.multi.util.LastVisitedPreferences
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

/**
 * Home (#760) in the app: a task added on the quick add line shows in Focus,
 * which checks it off in place, with Undo, and Done this week counts it; a
 * number opens the tasks it counts; and what is typed on the line is still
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
    private val today = LocalDate.now()

    private val home = hasText("Good ", substring = true)
    private val quickAdd = hasContentDescription(QUICK_ADD_LABEL) and hasSetTextAction()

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
        ServiceLocator.setNotesRepository(RoomNotesRepository(database, recordings))
        ServiceLocator.setAudioFiles(recordings)
        ServiceLocator.setAudioRecorder(null) // Makes the app's recorder again, with this folder.
        ServiceLocator.setEventsRepository(RoomEventsRepository(database))
        ServiceLocator.setWeeklyGoalsRepository(RoomWeeklyGoalsRepository(database))
        tasks = RoomTasksRepository(database)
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

    /** Closes the keyboard, as Back does while it's up. */
    private fun closeKeyboard() {
        composeRule.waitForIdle()
        val window = activityInFront().window
        instrumentation.runOnMainSync { WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.ime()) }
    }

    private fun pressBack() {
        composeRule.waitForIdle()
        val activity = activityInFront()
        instrumentation.runOnMainSync { activity.onBackPressedDispatcher.onBackPressed() }
    }

    private fun tab(name: String) = hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    private fun savedTasks() = runBlocking { tasks.observeTasks().first() }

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
        waitFor(quickAdd and hasText(QUICK_ADD_PLACEHOLDER)) // Empty, for the next task.
        waitFor(hasContentDescription("Due today: 1"))

        closeKeyboard()
        composeRule.onNode(hasContentDescription("Mark done")).performClick()
        waitFor(hasText("Task done"))
        waitUntilGone(called)
        composeRule.waitUntil(TIMEOUT_MS) { savedTasks().single().isDone }
        waitFor(hasContentDescription("Done this week: 1", substring = true))
        waitFor(hasText("All clear. Nice work."))

        composeRule.onNode(hasText("Undo") and hasClickAction()).performClick()
        waitFor(called)
        composeRule.waitUntil(TIMEOUT_MS) { !savedTasks().single().isDone }
        waitFor(hasContentDescription("Done this week: 0", substring = true))
    }

    @Test
    fun theOverdueNumber_listsTheOverdueTasks_andBackGoesToTheTaskList_thenHome() {
        runBlocking {
            tasks.insert(Task(title = "Pay the electricity bill", dueDate = today.minusDays(2)))
            tasks.insert(Task(title = "Return the library books", dueDate = today))
        }
        openApp()
        val overdue = hasContentDescription("Overdue: 1") and hasClickAction()
        waitFor(overdue)
        composeRule.onNode(overdue).performClick()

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
    fun whatIsTypedOnTheQuickAddLine_isStillThere_afterTheAppIsClosed() {
        openApp()
        waitFor(home)
        composeRule.onNode(quickAdd).performTextInput("Water the plants")

        closeApp()
        openApp()

        waitFor(quickAdd and hasText("Water the plants"))
        assertEquals(emptyList<Task>(), savedTasks())
    }

    private companion object {
        const val DRAFTS_FILE = "home-test"
    }
}

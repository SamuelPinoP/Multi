package com.example.multi

import android.Manifest
import android.os.Build
import android.view.KeyEvent
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.core.view.ViewCompat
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
import com.example.multi.ui.aibar.AiBarPlace
import com.example.multi.ui.aibar.AiBarPreferences
import com.example.multi.ui.navigation.Screen
import com.example.multi.util.LastCalendarPreferences
import com.example.multi.util.LastVisitedPreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The AI bar on every screen (#759): it keeps what is typed in it, one text
 * for the whole app, and opens again as it was left, even after the app was
 * closed; Send shows what it makes, which only Save saves; and it can be
 * minimized or hidden, which Settings undoes. What the bar keeps goes in the
 * test's own drafts file, not among the phone's.
 */
@RunWith(AndroidJUnit4::class)
class AiBarTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var database: EventDatabase
    private lateinit var tasks: RoomTasksRepository

    /** Where the phone has the bar, which the test puts back. */
    private val placeBefore = AiBarPreferences.place(context)

    private val home = hasText("Good ", substring = true)
    private val calendar = hasText("Events in Calendar")
    private val noTasks = hasText("No tasks yet")
    private val noNotes = hasText("No notes yet")
    private val settings = hasText("Theme")

    /** The bar resting above the tabs, with [text] in it, or the ✦. */
    private fun bar(text: String = "") =
        hasContentDescription(if (text.isEmpty()) "Add a task" else "Add a task: $text") and hasClickAction() and !hasSetTextAction()

    /** The open bar's box. */
    private val box = hasContentDescription("Add a task") and hasSetTextAction()
    private fun boxWith(text: String) = box and hasText(text)
    private val send = hasContentDescription("Send") and hasClickAction()

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context)
        // The Calendar tab opens on the calendar used last: here, the list of calendars.
        LastCalendarPreferences.setLastCalendar(context, Screen.CalendarMenu)
        AiBarPreferences.setPlace(context, AiBarPlace.BAR)
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        val recordings = PrivateAudioFiles(File(context.cacheDir, "ai-bar-test"))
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
        AiBarPreferences.setPlace(context, placeBefore)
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

    private fun tab(name: String) = hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    /** Closes the keyboard, as Back does while it's up. */
    private fun closeKeyboard() {
        composeRule.waitForIdle()
        val window = activityInFront().window
        instrumentation.runOnMainSync { WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.ime()) }
    }

    private fun tapTab(name: String) {
        closeKeyboard()
        waitFor(tab(name))
        composeRule.onNode(tab(name)).performClick()
    }

    /** Opens the bar with a tap on it, or on the ✦. */
    private fun openBar(text: String = "") {
        waitFor(bar(text))
        composeRule.onNode(bar(text)).performClick()
        waitFor(box)
    }

    /** Back, while the bar is open: it goes to the bar's sheet, as the phone's own Back does. */
    private fun pressBackInTheBar() {
        composeRule.waitForIdle()
        val sheet = (composeRule.onNode(box).fetchSemanticsNode().root as ViewRootForTest).view.rootView
        instrumentation.runOnMainSync {
            sheet.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
            sheet.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
        }
        waitUntilGone(box)
    }

    /** Taps [text] on a button or a menu. */
    private fun tap(text: String) {
        waitFor(hasText(text) and hasClickAction())
        composeRule.onNode(hasText(text) and hasClickAction() and !tab(text)).performClick()
    }

    private fun savedTasks() = runBlocking { tasks.observeTasks().first() }

    @Test
    fun theOwnersTest_onCalendar_theBarOpensAgainWithItsHalfSentence_afterTheAppIsClosed() {
        openApp()
        tapTab("Calendar")
        waitFor(calendar)
        openBar()
        composeRule.onNode(box).performTextInput("Buy flowers for Li")

        closeApp()
        openApp()

        waitFor(boxWith("Buy flowers for Li"))
        waitFor(calendar)
        closeKeyboard()
        composeRule.onNode(tab("Calendar")).assertIsSelected()
    }

    @Test
    fun theText_isOneForTheWholeApp_andBackKeepsIt() {
        openApp()
        waitFor(home)
        openBar()
        composeRule.onNode(box).performTextInput("Call the bank")
        pressBackInTheBar()
        waitFor(bar("Call the bank"))

        listOf("Tasks" to noTasks, "Calendar" to calendar, "Notes" to noNotes).forEach { (name, screen) ->
            tapTab(name)
            waitFor(screen)
            waitFor(bar("Call the bank"))
        }
        openBar("Call the bank")
        waitFor(boxWith("Call the bank"))
        composeRule.onNodeWithContentDescription("Close").performClick()
        waitUntilGone(box)
        waitFor(noNotes)
        waitFor(bar("Call the bank"))
        assertTrue(savedTasks().isEmpty())
    }

    @Test
    fun send_showsTheTask_whichIsKept_andSave_makesIt_andOnlyThenEmptiesTheBar() {
        openApp()
        waitFor(home)
        openBar()
        composeRule.onNode(send).assertIsNotEnabled()
        composeRule.onNode(box).performTextInput("Buy flowers for Lisa's birthday")
        composeRule.onNode(send).performClick()
        waitFor(hasText("Save task"))
        waitFor(hasText("Buy flowers for Lisa's birthday") and !hasSetTextAction())
        // A chip says what it is to TalkBack, which reads "No date" and "No priority" as these.
        waitFor(hasContentDescription("Due date: none"))
        waitFor(hasContentDescription("Priority: No priority"))
        assertTrue(savedTasks().isEmpty())

        closeApp()
        openApp()
        waitFor(hasText("Save task"))
        assertTrue(savedTasks().isEmpty())

        tap("Save task")
        waitFor(hasText("Task saved"))
        waitFor(bar())
        assertEquals(listOf("Buy flowers for Lisa's birthday"), savedTasks().map { it.title })

        tapTab("Tasks")
        waitFor(hasContentDescription("Buy flowers for Lisa's birthday", substring = true)) // Its row, as TalkBack reads it.
        closeApp()
        openApp()
        waitFor(bar())
        composeRule.onNode(box).assertDoesNotExist()
    }

    @Test
    fun edit_opensNewTask_filledIn_andTheBarIsEmptyAgain() {
        openApp()
        waitFor(home)
        openBar()
        composeRule.onNode(box).performTextInput("Pay the rent")
        composeRule.onNode(send).performClick()
        tap("Edit")

        waitFor(hasText("Create task"))
        waitFor(hasText("Pay the rent") and hasSetTextAction())
        composeRule.onNodeWithContentDescription("Close").performClick()
        waitUntilGone(hasText("Create task"))
        waitFor(bar())
        assertTrue(savedTasks().isEmpty())
    }

    @Test
    fun theBar_canBeMinimizedOrHidden_andThatIsKept_andSettingsBringsItBack() {
        openApp()
        waitFor(home)
        openBar()
        composeRule.onNodeWithContentDescription("More options").performClick()
        tap("Minimize to a button")
        waitUntilGone(box)
        waitFor(bar())
        // The ✦ alone: 56 dp, not the bar across the page.
        val button = composeRule.onNode(bar()).getBoundsInRoot()
        assertTrue("The ✦ is ${button.width} wide", button.width < 100.dp)
        assertEquals(AiBarPlace.BUTTON, AiBarPreferences.place(context))

        openBar()
        composeRule.onNodeWithContentDescription("More options").performClick()
        waitFor(hasText("Hide from pages"))
        composeRule.onNode(hasText("Minimize to a button")).assertDoesNotExist()
        tap("Hide from pages")
        waitUntilGone(box)
        waitFor(hasText("AI bar hidden"))
        composeRule.onNode(bar()).assertDoesNotExist()

        closeApp()
        openApp()
        waitFor(home)
        composeRule.onNode(bar()).assertDoesNotExist()

        composeRule.onNodeWithContentDescription("Open the menu").performClick()
        val settingsItem = hasText("Settings") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)
        waitFor(settingsItem)
        composeRule.onNode(settingsItem).performClick()
        waitFor(settings)
        composeRule.onNode(hasText("Hidden") and hasClickAction()).assertIsSelected()
        composeRule.onNode(hasText("Bar") and hasClickAction()).performClick()
        waitFor(bar())
        assertEquals(AiBarPlace.BAR, AiBarPreferences.place(context))
    }

    /** Whether the keyboard comes up over the activity in front within the test's time. */
    private fun keyboardComesUp(): Boolean {
        val page = activityInFront().window.decorView
        return runCatching {
            composeRule.waitUntil(TIMEOUT_MS) {
                var isUp = false
                instrumentation.runOnMainSync { isUp = ViewCompat.getRootWindowInsets(page)?.isVisible(WindowInsetsCompat.Type.ime()) == true }
                isUp
            }
        }.isSuccess
    }

    @Test
    fun theBar_stepsAsideForThePagesKeyboard() {
        openApp()
        tapTab("Notes")
        waitFor(noNotes)
        waitFor(bar())
        composeRule.onNodeWithText("New note").performClick()
        waitFor(hasText("Start writing…"))
        composeRule.waitForIdle()
        composeRule.onAllNodes(hasSetTextAction())[1].performTextInput("Gamma") // The first one is the title.
        assumeTrue("No keyboard came up on this phone", keyboardComesUp())
        waitUntilGone(bar())

        closeKeyboard()
        waitFor(bar())
    }

    private companion object {
        const val DRAFTS_FILE = "ai-bar-test"
    }
}

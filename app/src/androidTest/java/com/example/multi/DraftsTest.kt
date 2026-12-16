package com.example.multi

import android.Manifest
import android.os.Build
import android.view.KeyEvent
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
import com.example.multi.ui.navigation.Screen
import com.example.multi.util.LastCalendarPreferences
import com.example.multi.util.LastVisitedPreferences
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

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

    // Mindsets are kept in the phone's own preferences: the test starts without any, and puts back what was there.
    private val goalPreferences = SharedWeeklyGoalsPreferences(context)
    private val mindsetsBefore = goalPreferences.mindsets() to goalPreferences.mindsetsExpanded()

    /** Home's greeting: "Good morning", "Good afternoon" or "Good evening". */
    private val home = hasText("Good ", substring = true)
    private val noEvents = hasText("No events yet")
    private val titleBox = hasText("Title") and hasSetTextAction()

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context)
        LastCalendarPreferences.setLastCalendar(context, Screen.CalendarMenu) // So the Calendar tab opens its page.
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        val recordings = PrivateAudioFiles(File(context.cacheDir, "drafts-test"))
        ServiceLocator.setNotesRepository(RoomNotesRepository(database, recordings))
        ServiceLocator.setAudioFiles(recordings)
        ServiceLocator.setAudioRecorder(null) // Makes the app's recorder again, with this folder.
        events = RoomEventsRepository(database)
        ServiceLocator.setEventsRepository(events)
        ServiceLocator.setWeeklyGoalsRepository(RoomWeeklyGoalsRepository(database))
        ServiceLocator.setTasksRepository(RoomTasksRepository(database))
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

    /** Back, while a dialog is open: it goes to the dialog, as the phone's own Back does, not to the screen under it. */
    private fun pressBackInTheDialog() {
        composeRule.waitForIdle()
        val root: RootForTest = checkNotNull(composeRule.onNode(isDialog()).fetchSemanticsNode().root)
        val window = (root as ViewRootForTest).view.rootView
        instrumentation.runOnMainSync {
            window.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
            window.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
        }
        waitUntilGone(isDialog())
    }

    /** Opens the events list from the Calendar tab, once it has read [what] it lists. */
    private fun openEvents(what: SemanticsMatcher = noEvents) {
        openApp()
        waitFor(home)
        composeRule.onNode(tab("Calendar")).performClick()
        val events = hasText("Events") and hasClickAction() and !tab("Events")
        waitFor(events)
        composeRule.onNode(events).performClick()
        waitFor(what)
    }

    private fun tab(name: String) = hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    /** Opens the menu with ☰, and one of its sections. */
    private fun openFromMenu(section: String) {
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Open the menu").performClick()
        val item = hasText(section) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected) and !tab(section)
        waitFor(item)
        composeRule.onNode(item).performClick()
    }

    private fun typedIn(text: String) = hasText(text) and hasSetTextAction()

    /** Taps Add Event on the events list. Material hides the words of this kind of button from the merged tree. */
    private fun addEvent() {
        composeRule.onNodeWithText("Add Event", useUnmergedTree = true).performClick()
        waitFor(titleBox)
    }

    @Test
    fun aNewEventsText_isThereAgain_whenTheFormClosedWithBackOpensAgain() {
        openEvents()
        addEvent()
        composeRule.onNode(titleBox).performTextInput("Dentist")

        pressBackInTheDialog()
        addEvent()

        waitFor(typedIn("Dentist"))
    }

    @Test
    fun theNewEventForm_opensAgainWithItsText_afterTheAppIsClosed() {
        openEvents()
        addEvent()
        composeRule.onNode(titleBox).performTextInput("Dentist")

        closeApp()
        openApp()

        waitFor(typedIn("Dentist"))
    }

    @Test
    fun cancel_andCreatingTheEvent_leaveTheNextFormEmpty() {
        openEvents()
        addEvent()
        composeRule.onNode(titleBox).performTextInput("Dentist")
        composeRule.onNode(hasText("Cancel") and hasClickAction()).performClick()
        waitUntilGone(isDialog())

        addEvent()
        composeRule.onNode(titleBox).assertTextEquals("Title", "")
        composeRule.onNode(titleBox).performTextInput("Dentist")
        composeRule.onNode(hasText("Create without Notification") and hasClickAction()).performClick()
        waitUntilGone(isDialog())
        waitFor(hasText("1. Dentist"))

        addEvent()
        composeRule.onNode(titleBox).assertTextEquals("Title", "")
    }

    @Test
    fun anEventsChanges_areThereAgain_afterTheAppIsClosed_onTopOfWhatChangedMeanwhile() {
        runBlocking { events.insert(Event(title = "Dentist", description = "Check-up")) }
        openEvents(hasText("1. Dentist"))
        composeRule.onNode(hasText("1. Dentist")).performClick()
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
        composeRule.onNode(hasContentDescription("Add mindset")).performClick()
        waitFor(isDialog())
        composeRule.onNode(hasSetTextAction()).performTextInput("Be kind")

        closeApp()
        openApp()

        waitFor(typedIn("Be kind"))
        composeRule.onNode(hasText("Save") and hasClickAction()).performClick()
        waitFor(hasText("Be kind") and !hasSetTextAction())
        closeApp()
        openApp()
        waitFor(hasText("Be kind"))
        composeRule.onNode(isDialog()).assertDoesNotExist()
    }

    private companion object {
        const val DRAFTS_FILE = "drafts-test"
    }
}

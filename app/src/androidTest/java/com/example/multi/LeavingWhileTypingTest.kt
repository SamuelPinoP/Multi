package com.example.multi

import android.Manifest
import android.os.Build
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performTextInput
import androidx.core.view.ViewCompat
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
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.linkIntent
import com.example.multi.util.LastVisitedPreferences
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Closing Multi while a note's keyboard is up (#819). As the app leaves, Android asks the note's text field whether it
 * still takes typing, and in the middle of that question finishes the word being typed. Compose 1.6's text field
 * cleared what it knew about itself then, and read it right after, which crashed Multi on CI's emulator. Notes are
 * kept in memory, not in the phone's database.
 */
@RunWith(AndroidJUnit4::class)
class LeavingWhileTypingTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var database: EventDatabase
    private lateinit var notes: RoomNotesRepository

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context)
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        val recordings = PrivateAudioFiles(File(context.cacheDir, "leaving-while-typing-test"))
        notes = RoomNotesRepository(database, recordings, ServiceLocator.provideAttachedFiles(context))
        ServiceLocator.setNotesRepository(notes)
        ServiceLocator.setAudioFiles(recordings)
        ServiceLocator.setAudioRecorder(null) // Makes the app's recorder again, with this folder.
        ServiceLocator.setEventsRepository(RoomEventsRepository(database))
        ServiceLocator.setWeeklyGoalsRepository(RoomWeeklyGoalsRepository(database))
        ServiceLocator.setTasksRepository(RoomTasksRepository(database, ServiceLocator.provideAttachedFiles(context)))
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
        LastVisitedPreferences.forget(context) // So the next test's app opens on the home screen.
        database.close()
    }

    /** The moment is short, so the test closes the app on it a few times. */
    @Test
    fun closingTheApp_whileANoteIsTypedWithTheKeyboardUp_doesNotCrashIt() {
        val note = runBlocking { notes.insert(Note(header = "Groceries", content = "Milk")) }
        repeat(5) {
            ActivityScenario.launch<MainActivity>(linkIntent(context, Screen.Note(note)))
            waitFor(hasText("Groceries") and hasSetTextAction())
            val text = composeRule.onAllNodes(hasSetTextAction())[1] // The first one is the title.
            text.tap()
            text.performTextInput(" and eggs")
            followTheCursor()
            waitForTheKeyboard()

            closeApp()
        }
    }

    /**
     * Asks the text field to tell the keyboard where its cursor is after every change, as Gboard does. Then the field
     * asks Android whether it still takes typing every time it moves, also while the app leaves.
     */
    private fun followTheCursor() {
        composeRule.waitForIdle()
        val field = checkNotNull(activityInFront().currentFocus)
        instrumentation.runOnMainSync {
            checkNotNull(field.onCreateInputConnection(EditorInfo())).requestCursorUpdates(InputConnection.CURSOR_UPDATE_MONITOR)
        }
    }

    /** Waits until the keyboard is up. A phone with no keyboard on screen goes on after [TIMEOUT_MS]. */
    private fun waitForTheKeyboard() {
        val field = composeRule.onAllNodes(isFocused() and hasSetTextAction()).fetchSemanticsNodes().single()
        val window = (field.root as ViewRootForTest).view
        try {
            composeRule.waitUntil(TIMEOUT_MS) {
                var isUp = false
                instrumentation.runOnMainSync {
                    isUp = ViewCompat.getRootWindowInsets(window)?.isVisible(WindowInsetsCompat.Type.ime()) == true
                }
                isUp
            }
        } catch (e: ComposeTimeoutException) {
            // No keyboard came, so none can still be coming.
        }
    }

    /** Closes the app for good, as swiping it away from Recents does. */
    private fun closeApp() {
        val activity = activityInFront()
        instrumentation.runOnMainSync { activity.finishAndRemoveTask() }
        composeRule.waitUntil(TIMEOUT_MS) { activity.isDestroyed }
    }

    private fun waitFor(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) {
        try {
            composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty()
        } catch (e: IllegalStateException) {
            false // One activity has closed and the next hasn't drawn yet.
        }
    }
}

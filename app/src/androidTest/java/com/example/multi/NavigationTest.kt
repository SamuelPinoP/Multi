package com.example.multi

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.example.multi.data.EventDatabase
import com.example.multi.data.PrivateAudioFiles
import com.example.multi.data.RoomEventsRepository
import com.example.multi.data.NotesRepository
import com.example.multi.data.RoomNotesRepository
import com.example.multi.data.RoomTasksRepository
import com.example.multi.data.RoomWeeklyGoalsRepository
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.linkIntent
import com.example.multi.util.LastVisitedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The app's screens in its one activity (#739): each link from outside the
 * app, with the app closed and open, the home screen's quick actions, and
 * where Back goes from each. Everything is kept in memory and in the test's own
 * folder, not in the phone's database or among its recordings.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class NavigationTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var database: EventDatabase
    private lateinit var notes: RoomNotesRepository

    private val home = hasContentDescription("Multi wheel")

    /** The notes list, with notes (its + button) or without them (the button in the middle). */
    private val notesList = hasContentDescription("New note") or hasText("New note")
    private val editor = hasText("Groceries") and hasSetTextAction()
    private val goals = hasText("No goals yet")
    private val events = hasText("No events yet")

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        val recordings = PrivateAudioFiles(File(context.cacheDir, "navigation-test"))
        notes = RoomNotesRepository(database, recordings)
        ServiceLocator.setNotesRepository(notes)
        ServiceLocator.setAudioFiles(recordings)
        ServiceLocator.setAudioRecorder(null) // Makes the app's recorder again, with this folder.
        ServiceLocator.setEventsRepository(RoomEventsRepository(database))
        ServiceLocator.setWeeklyGoalsRepository(RoomWeeklyGoalsRepository(database))
        ServiceLocator.setTasksRepository(RoomTasksRepository(database))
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
        database.close()
    }

    private fun saveNote(): Long = runBlocking { notes.insert(Note(header = "Groceries", content = "Milk")) }

    /** Opens the app from its icon. */
    private fun openApp() {
        ActivityScenario.launch(MainActivity::class.java)
        waitFor(home)
    }

    /** Opens a link while the app is closed. */
    private fun openClosedAppOn(screen: Screen) {
        ActivityScenario.launch<MainActivity>(linkIntent(context, screen))
    }

    /** Opens a link as the widget and the notifications do, while the app is open. */
    private fun openLink(screen: Screen, startOver: Boolean = false) = context.startActivity(linkIntent(context, screen, startOver))

    private fun waitFor(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) {
        try {
            composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty()
        } catch (e: IllegalStateException) {
            false // One activity has closed and the next hasn't drawn yet.
        }
    }

    /** Taps one of the buttons under the wheel, which names some of the same screens. */
    private fun tapOnHome(button: String) = composeRule.onNode(hasText(button) and hasClickAction()).performClick()

    private fun activity(): ComponentActivity {
        var resumed: List<ComponentActivity> = emptyList()
        instrumentation.runOnMainSync {
            resumed = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                .filterIsInstance<ComponentActivity>()
        }
        return resumed.single()
    }

    private fun pressBack() {
        composeRule.waitForIdle()
        val activity = activity()
        instrumentation.runOnMainSync { activity.onBackPressedDispatcher.onBackPressed() }
    }

    // ---- Links from outside, with the app closed: Back goes to the home screen.

    @Test
    fun theWidgetsNote_opensTheEditor_andBackGoesHome() {
        openClosedAppOn(Screen.Note(saveNote()))
        waitFor(editor)
        pressBack()
        waitFor(home)
    }

    @Test
    fun theWidgetWithoutNotes_opensTheNotesList_andBackGoesHome() {
        openClosedAppOn(Screen.Notes)
        waitFor(hasText("No notes yet"))
        pressBack()
        waitFor(home)
    }

    @Test
    fun anEventsReminder_opensTheEvents_andBackGoesHome() {
        openClosedAppOn(Screen.Events())
        waitFor(events)
        pressBack()
        waitFor(home)
    }

    @Test
    fun theDailyReminder_opensWeeklyGoals_andBackGoesHome() {
        openClosedAppOn(Screen.WeeklyGoals())
        waitFor(goals)
        pressBack()
        waitFor(home)
    }

    @Test
    fun theRecordingsNotification_opensItsPage_andBackGoesHome() {
        openClosedAppOn(Screen.AudioNote)
        waitFor(hasText("Audio note"))
        pressBack()
        waitFor(home)
    }

    // ---- Links from outside, with the app open.

    @Test
    fun theWidgetsNote_opensOverTheScreenThatWasOpen_andBackGoesThere() {
        val note = saveNote()
        openApp()
        tapOnHome("Goals")
        waitFor(goals)

        openLink(Screen.Note(note))
        waitFor(editor)
        openLink(Screen.Note(note)) // The same note again opens nothing more.
        composeRule.waitForIdle()
        pressBack()
        waitFor(goals)
        pressBack()
        waitFor(home)
    }

    @Test
    fun whatIsBeingTypedInADialog_isStillThere_afterALinkOpensAnotherScreen() {
        val note = saveNote()
        openApp()
        tapOnHome("Events")
        waitFor(events)
        // Material hides the words of this kind of button from the merged tree.
        composeRule.onNodeWithText("Add Event", useUnmergedTree = true).performClick()
        composeRule.onNode(hasText("Title") and hasSetTextAction()).performTextInput("Dentist")

        openLink(Screen.Note(note))
        waitFor(editor)
        pressBack()
        waitFor(hasText("Dentist"))
    }

    @Test
    fun aReminder_closesTheScreensThatWereOpen_andBackGoesHome() {
        openApp()
        tapOnHome("Goals")
        waitFor(goals)

        openLink(Screen.Events(), startOver = true)
        waitFor(events)
        pressBack()
        waitFor(home)
    }

    @Test
    fun theRecordingsNotification_bringsBackThePageThatIsOpen() {
        openClosedAppOn(Screen.Notes)
        waitFor(notesList)
        openLink(Screen.AudioNote)
        waitFor(hasText("Audio note"))

        openLink(Screen.AudioNote)
        composeRule.waitForIdle()
        pressBack()
        waitFor(notesList)
    }

    @Test
    fun anotherAppsIntent_cannotNameAScreenOfTheNavigationGraph() {
        val intent = Intent(context, MainActivity::class.java)
            .setData(Uri.parse("android-app://androidx.navigation/new-note?title=Hello"))
            .putExtra("android-support-nav:controller:deepLinkIds", intArrayOf(1))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        waitFor(home)
        assertNull(activity().intent.data)
        assertNull(activity().intent.extras)
    }

    // ---- The home screen's quick actions.

    @Test
    fun notesOnHome_opensTheLastNote_andBackGoesToTheNotesList_thenHome() {
        saveNote()
        // A read that takes a while, as on a phone that just started.
        ServiceLocator.setNotesRepository(object : NotesRepository by notes {
            override suspend fun getNotes(): List<Note> {
                withContext(Dispatchers.IO) { delay(300) }
                return notes.getNotes()
            }
        })
        openApp()
        tapOnHome("Notes")
        waitFor(editor)
        pressBack()
        waitFor(notesList)
        composeRule.onNodeWithText("Groceries").assertIsDisplayed()
        pressBack()
        waitFor(home)
    }

    @Test
    fun notesOnHome_withoutNotes_opensTheNotesList() {
        openApp()
        tapOnHome("Notes")
        waitFor(hasText("No notes yet"))
        pressBack()
        waitFor(home)
    }

    @Test
    fun theOtherQuickActions_openTheirScreens_andBackGoesHome() {
        openApp()
        listOf(
            "Tasks" to hasContentDescription("Projects"),
            "Goals" to goals,
            "Events" to events,
            "Calendar" to hasText("Events in Calendar"),
        ).forEach { (button, screen) ->
            tapOnHome(button)
            waitFor(screen)
            pressBack()
            waitFor(home)
        }
    }

    // ---- Inside the app.

    @Test
    fun aNewNoteThatWasTyped_isTheSameNote_afterAndroidBringsTheEditorBack() {
        val scenario = ActivityScenario.launch<MainActivity>(linkIntent(context, Screen.Notes))
        waitFor(hasText("New note"))
        composeRule.onNodeWithText("New note").performClick()
        waitFor(hasText("Start writing…"))
        composeRule.onNodeWithText("Title").performClick()
        composeRule.onAllNodes(hasSetTextAction())[0].performTextInput("Groceries")
        composeRule.waitUntil(TIMEOUT_MS) { runBlocking { notes.getNotes() }.singleOrNull()?.header == "Groceries" }

        scenario.recreate()
        waitFor(editor)

        assertEquals(1, runBlocking { notes.getNotes() }.size)
        pressBack()
        waitFor(notesList)
        composeRule.onNodeWithText("Groceries").assertIsDisplayed()
    }

    @Test
    fun theLastScreen_isKept() {
        val note = saveNote()
        openClosedAppOn(Screen.Note(note))
        waitFor(editor)
        composeRule.waitUntil(TIMEOUT_MS) { LastVisitedPreferences.getLastRoute(context) == "note/$note" }
        pressBack()
        waitFor(home)
        composeRule.waitUntil(TIMEOUT_MS) { LastVisitedPreferences.getLastRoute(context) == "home" }
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L // Long, because CI's emulator draws whole screens without a GPU.
    }
}

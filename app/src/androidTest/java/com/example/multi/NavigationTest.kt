package com.example.multi

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.Lifecycle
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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
 * app, with the app closed and open, the home screen's quick actions, the
 * screen that the app opens on again (#756), and where Back goes from each.
 * Everything is kept in memory and in the test's own folder, not in the phone's
 * database or among its recordings.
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

    /** The note in the notes list, which opens before it has read its notes. */
    private val listed = hasText("Groceries") and !hasSetTextAction()
    private val goals = hasText("No goals yet")
    private val events = hasText("No events yet")

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context)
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

    private fun waitFor(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) {
        try {
            composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty()
        } catch (e: IllegalStateException) {
            false // One activity has closed and the next hasn't drawn yet.
        }
    }

    /** Taps one of the buttons under the wheel, which names some of the same screens. */
    private fun tapOnHome(button: String) = composeRule.onNode(hasText(button) and hasClickAction()).performClick()

    private fun pressBack() {
        composeRule.waitForIdle()
        val activity = activityInFront()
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

        composeRule.openLink(Screen.Note(note))
        waitFor(editor)
        composeRule.openLink(Screen.Note(note)) // The same note again opens nothing more.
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

        composeRule.openLink(Screen.Note(note))
        waitFor(editor)
        pressBack()
        waitFor(hasText("Dentist"))
    }

    @Test
    fun aReminder_closesTheScreensThatWereOpen_andBackGoesHome() {
        openApp()
        tapOnHome("Goals")
        waitFor(goals)

        context.startActivity(linkIntent(context, Screen.Events(), startOver = true))
        waitFor(events)
        pressBack()
        waitFor(home)
    }

    @Test
    fun theRecordingsNotification_bringsBackThePageThatIsOpen() {
        openClosedAppOn(Screen.Notes)
        waitFor(notesList)
        composeRule.openLink(Screen.AudioNote)
        waitFor(hasText("Audio note"))

        composeRule.openLink(Screen.AudioNote)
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
        assertNull(activityInFront().intent.data)
        assertNull(activityInFront().intent.extras)
    }

    // ---- Links from outside to a note that is open in an editor already (#799).

    /** Types [words] at the cursor of the note in front, once it is the only one drawn and shows its text. */
    private fun type(words: String) {
        composeRule.waitForIdle()
        waitFor(hasSetTextAction())
        composeRule.onAllNodes(hasSetTextAction())[1].performTextInput(words) // The first one is the title.
    }

    /** Waits until the only note says [text]. If it never does, fails with what it says. */
    private fun assertSaved(text: String) = runBlocking {
        withTimeoutOrNull(TIMEOUT_MS) { notes.observeNotes().first { it.singleOrNull()?.content == text } }
        assertEquals(listOf(text), notes.getNotes().map { it.content })
    }

    /** From the notes list, writes a new note that says [text], and leaves its editor open. */
    private fun writeNewNote(text: String): Long {
        openClosedAppOn(Screen.Notes)
        waitFor(hasText("New note"))
        composeRule.onNodeWithText("New note").performClick()
        waitFor(hasText("Start writing…"))
        type(text)
        assertSaved(text)
        return runBlocking { notes.getNotes() }.single().id
    }

    @Test
    fun aNewNoteThatTheWidgetOpensAgain_keepsWhatIsTypedInBothEditors() {
        val note = writeNewNote("Gamma")

        composeRule.openLink(Screen.Note(note))
        type(" delta")
        pressBack()
        type(" x")
        pressBack()
        waitFor(notesList)

        assertSaved("Gamma delta x")
    }

    @Test
    fun aNoteUnderAnotherScreenThatTheWidgetOpensAgain_keepsWhatIsTypedInBothEditors() {
        val note = runBlocking { notes.insert(Note(content = "Gamma", cursor = 5)) }
        openClosedAppOn(Screen.Note(note))
        type(" one")
        composeRule.openLink(Screen.AudioNote)

        composeRule.openLink(Screen.Note(note))
        type(" two")
        pressBack()
        waitFor(hasText("Audio note"))
        pressBack()
        type(" three")
        pressBack()
        waitFor(home)

        assertSaved("Gamma one two three")
    }

    @Test
    fun aNoteDeletedInTheEditorTheWidgetOpened_isNotLeftOpenInTheFirstOne() {
        val note = writeNewNote("Gamma")

        composeRule.openLink(Screen.Note(note))
        waitFor(hasText("Gamma")) // Delete does nothing before the editor has read the note.
        composeRule.onNodeWithContentDescription("More options").performClick()
        composeRule.onNodeWithText("Delete").performClick()

        waitFor(hasText("No notes yet"))
    }

    /** What a keyboard gets to talk to the text field that has the focus. */
    private fun connectKeyboard(): InputConnection {
        composeRule.waitForIdle()
        val field = checkNotNull(activityInFront().currentFocus)
        lateinit var connection: InputConnection
        instrumentation.runOnMainSync { connection = checkNotNull(field.onCreateInputConnection(EditorInfo())) }
        return connection
    }

    /**
     * The editor stays drawn while the app is in the background, where sync
     * can change its note (#741). A keyboard still tells the editor which word
     * it underlines, sometimes late, so the test does that too, at the two
     * worst moments.
     */
    @Test
    fun aNoteThatChangesWhileItsEditorIsInTheBackground_isShownAsItIsNow() {
        var onRead = {}
        ServiceLocator.setNotesRepository(object : NotesRepository by notes {
            override suspend fun getNote(id: Long): Note? = notes.getNote(id).also { onRead() }
        })
        val note = runBlocking { notes.insert(Note(content = "Gamma", cursor = 5)) }
        val scenario = ActivityScenario.launch<MainActivity>(linkIntent(context, Screen.Note(note)))
        type(" one")
        assertSaved("Gamma one")
        val keyboard = connectKeyboard()

        scenario.moveToState(Lifecycle.State.CREATED)
        changeNote(note) { copy(content = "Gamma one two", cursor = 13) }
        instrumentation.runOnMainSync { keyboard.setComposingRegion(6, 9) }
        // Once the editor has read the note again, and before it shows it.
        onRead = { Handler(Looper.getMainLooper()).postAtFrontOfQueue { keyboard.setComposingRegion(0, 5) } }
        scenario.moveToState(Lifecycle.State.RESUMED)
        waitFor(hasText("Gamma one two") and hasSetTextAction())
        type(" three")

        assertSaved("Gamma one two three")
    }

    /** Changes the note [id] as sync does it (#741), without the editor. */
    private fun changeNote(id: Long, change: Note.() -> Note) = runBlocking {
        val saved = checkNotNull(notes.getNote(id))
        notes.update(saved.change(), from = saved)
    }

    @Test
    fun aNoteThatSyncChangesWhileItIsOpen_showsItAtOnce_andTypingGoesOnWhereItWas() {
        val note = runBlocking { notes.insert(Note(content = "Gamma", cursor = 5)) }
        openClosedAppOn(Screen.Note(note))
        type(" one")
        assertSaved("Gamma one")

        changeNote(note) { copy(header = "Letters", content = "Gamma one two") }
        waitFor(hasText("Gamma one two") and hasSetTextAction())
        waitFor(hasText("Letters") and hasSetTextAction())
        type(" and a half")

        assertSaved("Gamma one and a half two")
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
        waitFor(listed)
        composeRule.onNode(listed).assertIsDisplayed()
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
        waitFor(listed)
        composeRule.onNode(listed).assertIsDisplayed()
    }

    // ---- Opening the app again, on the screen the person left (#756).

    /** Closes the app for good, as swiping it away from Recents does: Android doesn't keep its screens. */
    private fun closeApp() {
        composeRule.waitForIdle()
        val activity = activityInFront()
        instrumentation.runOnMainSync { activity.finishAndRemoveTask() }
        composeRule.waitUntil(TIMEOUT_MS) { activity.isDestroyed }
    }

    private fun reopenApp(): ActivityScenario<MainActivity> = ActivityScenario.launch(MainActivity::class.java)

    @Test
    fun theNotesList_opensAgain_andBackGoesHome_andThenOutOfTheApp() {
        saveNote()
        openApp()
        composeRule.openLink(Screen.Notes)
        waitFor(listed)
        closeApp()

        val app = reopenApp()
        waitFor(listed)
        pressBack()
        waitFor(home)
        pressBack()
        composeRule.waitUntil(TIMEOUT_MS) { app.state != Lifecycle.State.RESUMED }

        // Left on the home screen, it opens there.
        reopenApp()
        waitFor(home)
    }

    @Test
    fun theNoteInTheEditor_opensAgain_andBackGoesHome() {
        openClosedAppOn(Screen.Note(saveNote()))
        waitFor(editor)
        closeApp()

        reopenApp()
        waitFor(editor)
        pressBack()
        waitFor(home)
    }

    @Test
    fun aNoteDeletedWhileTheAppIsClosed_opensTheNotesListInstead() {
        val note = saveNote()
        openClosedAppOn(Screen.Note(note))
        waitFor(editor)
        closeApp()
        runBlocking { notes.moveToTrash(listOf(checkNotNull(notes.getNote(note)))) }

        reopenApp()
        waitFor(hasText("No notes yet"))
        pressBack()
        waitFor(home)
    }

    @Test
    fun anEditorThatAndroidBringsBack_toANoteDeletedMeanwhile_opensTheNotesListInstead() {
        val note = saveNote()
        val app = ActivityScenario.launch<MainActivity>(linkIntent(context, Screen.Note(note)))
        waitFor(editor)

        // Android ended the app, so only its saved state is left, and sync deleted the note before the person came back.
        app.onActivity { it.viewModelStore.clear() }
        runBlocking { notes.moveToTrash(listOf(checkNotNull(notes.getNote(note)))) }
        app.recreate()

        waitFor(hasText("No notes yet"))
        pressBack()
        waitFor(home)
    }

    @Test
    fun aNewNoteThatWasTyped_opensAgain_andAnEmptyOneOpensTheNotesList() {
        writeNewNote("Gamma")
        closeApp()

        reopenApp()
        waitFor(hasText("Gamma") and hasSetTextAction())
        pressBack()
        composeRule.openLink(Screen.Notes)
        waitFor(notesList)
        composeRule.onNodeWithContentDescription("New note").performClick()
        waitFor(hasText("Start writing…"))
        closeApp()

        reopenApp()
        waitFor(notesList)
    }

    @Test
    fun aLink_opensItsScreen_notTheOneTheAppWasLeftOn() {
        openClosedAppOn(Screen.Notes)
        waitFor(notesList)
        closeApp()

        openClosedAppOn(Screen.Events())
        waitFor(events)
        pressBack()
        waitFor(home)
    }

    /** Android opens an app from Recents with the link that opened it last, however old. */
    @Test
    fun fromRecents_theScreenThePersonLeftOpens_notTheLinkThatOpenedTheAppLast() {
        val link = linkIntent(context, Screen.Events())
        ActivityScenario.launch<MainActivity>(link)
        waitFor(events)
        composeRule.openLink(Screen.Notes)
        waitFor(notesList)
        closeApp()

        ActivityScenario.launch<MainActivity>(Intent(link).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))
        waitFor(notesList)
        pressBack()
        waitFor(home)
    }

    @Test
    fun anActivityMadeAgain_staysOnTheScreenInFront_notTheOneTheAppOpenedOn() {
        openClosedAppOn(Screen.Notes)
        waitFor(notesList)
        closeApp()
        val app = reopenApp()
        waitFor(notesList)
        pressBack()
        waitFor(home)

        app.recreate()
        waitFor(home)
        composeRule.onNode(home).assertIsDisplayed()
    }
}

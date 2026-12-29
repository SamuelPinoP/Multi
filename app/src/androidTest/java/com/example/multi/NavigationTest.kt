package com.example.multi

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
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
import com.example.multi.data.SharedDraftStore
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.account.ONLY_ON_THIS_PHONE
import com.example.multi.ui.calendar.CalendarView
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.linkIntent
import com.example.multi.util.LastCalendarPreferences
import com.example.multi.util.LastVisitedPreferences
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

/**
 * The app's screens in its one activity (#739): the tabs, the + and the menu
 * (#758), each link from outside the app, with the app closed and open, the
 * screen and tab that the app opens on again (#756), and where Back goes from
 * each. Everything is kept in memory and in the test's own folder, not in the
 * phone's database or among its recordings.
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

    private val calendar = hasText("No events yet")
    private val noTasks = hasText("No tasks yet")
    private val noProjects = hasText("No projects yet")
    private val noNotes = hasText("No notes yet")
    private val recordingPage = hasText("Record")

    /** The notes list, with notes (its + button) or without them (the button in the middle). */
    private val notesList = hasContentDescription("New note") or hasText("New note")
    private val editor = hasText("Groceries") and hasSetTextAction()

    /** The note in the notes list, which opens before it has read its notes. */
    private val listed = hasText("Groceries") and !hasSetTextAction()
    private val goals = hasText("No goals yet")
    private val search = hasText("Search everything")
    private val trash = hasText("Deleted items stay 30 days", substring = true)

    /** The Calendar tab on its Month view, which isn't the one it opens on in these tests. */
    private val month = hasText("Month") and SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context)
        LastCalendarPreferences.setLastView(context, CalendarView.AGENDA) // The Calendar tab opens on the view used last.
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        val recordings = PrivateAudioFiles(File(context.cacheDir, "navigation-test"))
        notes = RoomNotesRepository(database, recordings, ServiceLocator.provideAttachedFiles(context))
        ServiceLocator.setNotesRepository(notes)
        ServiceLocator.setAudioFiles(recordings)
        ServiceLocator.setAudioRecorder(null) // Makes the app's recorder again, with this folder.
        ServiceLocator.setEventsRepository(RoomEventsRepository(database))
        ServiceLocator.setWeeklyGoalsRepository(RoomWeeklyGoalsRepository(database))
        ServiceLocator.setTasksRepository(RoomTasksRepository(database, ServiceLocator.provideAttachedFiles(context)))
        context.getSharedPreferences(DRAFTS_FILE, 0).edit().clear().commit()
        ServiceLocator.setDraftStore(SharedDraftStore(context, DRAFTS_FILE))
    }

    @After
    fun tearDown() {
        val open = openActivities()
        instrumentation.runOnMainSync { open.forEach { it.finish() } }
        // Every activity has tabs: one still closing would answer for the next test's.
        composeRule.waitUntil(TIMEOUT_MS) { openActivities().isEmpty() }
        ServiceLocator.setNotesRepository(null)
        ServiceLocator.setAudioFiles(null)
        ServiceLocator.setAudioRecorder(null)
        ServiceLocator.setEventsRepository(null)
        ServiceLocator.setWeeklyGoalsRepository(null)
        ServiceLocator.setTasksRepository(null)
        ServiceLocator.setDraftStore(null)
        ThemePreferences.setChoice(context, themeBefore)
        database.close()
    }

    /** The activities that haven't closed yet. */
    private fun openActivities(): List<Activity> {
        var open = emptyList<Activity>()
        instrumentation.runOnMainSync {
            val monitor = ActivityLifecycleMonitorRegistry.getInstance()
            open = Stage.entries.filter { it != Stage.DESTROYED }.flatMap { monitor.getActivitiesInStage(it) }
        }
        return open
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

    private val tabs = listOf("Home", "Tasks", "Calendar", "Projects")

    /** The phone's own theme, which the test puts back. */
    private val themeBefore = ThemePreferences.choice(context)

    /** One of the tabs at the bottom, beside the +. TalkBack calls the parts of a filter tabs too, such as Trash's. */
    private fun tab(name: String) = hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and
        hasAnySibling(hasContentDescription("New task"))

    /**
     * Closes the keyboard, as Back does while it's up. The editors open with it, but it comes a moment after them, so
     * this waits for it first: closed before it was up, it came up a moment later and took the tabs away under the
     * tap that followed, which was lost (once on CI's emulator, #760).
     */
    private fun closeKeyboard() {
        composeRule.waitForTheKeyboard()
        val window = activityInFront().window
        instrumentation.runOnMainSync { WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.ime()) }
    }

    /** Taps the tab [name]. The tabs step aside while the keyboard is up, so it closes the keyboard first. */
    private fun tapTab(name: String) {
        closeKeyboard()
        waitFor(tab(name))
        composeRule.onNode(tab(name)).tap()
    }

    /** Shows the calendar by month, with the switch at the top of its page. */
    private fun showMonth() {
        val switch = hasText("Month") and hasClickAction()
        waitFor(switch)
        composeRule.onNode(switch).tap()
        waitFor(month)
    }

    private fun openMenu() {
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Open the menu").tap()
    }

    /** Opens the menu with ☰, and one of its sections. */
    private fun openFromMenu(section: String) {
        openMenu()
        waitFor(menuRow(section))
        composeRule.onNode(menuRow(section)).tap()
    }

    /** Taps a card on Home, or a button of the screen in front, that has [text]. */
    private fun tap(text: String) {
        composeRule.waitForIdle()
        composeRule.onNode(hasText(text) and hasClickAction() and !tab(text)).tap()
    }

    /** Checks that the tab [name] is lit, and no other; none, for a section from the menu. */
    private fun assertTabLit(name: String?) {
        closeKeyboard()
        waitFor(tab("Home"))
        tabs.forEach { if (it == name) composeRule.onNode(tab(it)).assertIsSelected() else composeRule.onNode(tab(it)).assertIsNotSelected() }
    }

    /** A note has the screen to itself, with its own tools where the other pages have the tabs (#906). */
    private fun assertNoTabs() {
        composeRule.closeTheKeyboard()
        composeRule.waitForIdle()
        composeRule.onAllNodes(tab("Home")).assertCountEquals(0)
    }

    /** The + between the tabs: opens New task over the screen in front. */
    private fun tapPlus() {
        closeKeyboard()
        waitFor(hasContentDescription("New task"))
        composeRule.onNodeWithContentDescription("New task").tap()
        waitFor(hasText("Create task"))
    }

    /** Closes the task sheet with ×, which keeps what was typed in it. */
    private fun closeTaskSheet() {
        composeRule.onNodeWithContentDescription("Close").tap()
        composeRule.waitUntil(TIMEOUT_MS) { composeRule.onAllNodes(hasText("Create task")).fetchSemanticsNodes().isEmpty() }
    }

    private fun pressBack() {
        composeRule.waitForIdle()
        val activity = activityInFront()
        instrumentation.runOnMainSync { activity.onBackPressedDispatcher.onBackPressed() }
    }

    // ---- Links from outside, with the app closed: each opens in its own tab or section, and Back goes to that one's
    // first screen, then Home.

    /** What an event's reminder opens: the calendar, on its day. */
    private val eventsDay = Screen.Calendar(day = LocalDate.now())

    @Test
    fun theWidgetsNote_opensTheEditor_withoutTheTabs_andBackGoesToTheList_withNoTabLit_thenHome() {
        openClosedAppOn(Screen.Note(saveNote()))
        waitFor(editor)
        assertNoTabs()
        pressBack()
        waitFor(listed)
        assertTabLit(null)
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
    fun anEventsReminder_opensTheCalendarTab_andBackGoesHome() {
        openClosedAppOn(eventsDay)
        waitFor(calendar)
        assertTabLit("Calendar")
        pressBack()
        waitFor(home)
    }

    @Test
    fun theDailyReminder_opensWeeklyGoals_withNoTabLit_andBackGoesHome() {
        openClosedAppOn(Screen.WeeklyGoals())
        waitFor(goals)
        assertTabLit(null)
        pressBack()
        waitFor(home)
    }

    @Test
    fun theRecordingsNotification_opensItsPage_withoutTheTabs_andBackGoesToTheList_thenHome() {
        openClosedAppOn(Screen.AudioNote())
        waitFor(recordingPage)
        tabs.forEach { composeRule.onNode(tab(it)).assertDoesNotExist() }
        pressBack()
        waitFor(noNotes)
        assertTabLit(null)
        pressBack()
        waitFor(home)
    }

    // ---- Links from outside, with the app open.

    @Test
    fun theWidgetsNote_opensOverTheNotesList_andTheSectionThatWasOpenKeepsItsScreens() {
        val note = saveNote()
        openApp()
        openFromMenu("Goals")
        waitFor(goals)
        tap("Past weeks")
        waitFor(hasText("No past weeks yet"))

        composeRule.openLink(Screen.Note(note))
        waitFor(editor)
        composeRule.openLink(Screen.Note(note)) // The same note again opens nothing more.
        pressBack()
        waitFor(listed)
        assertTabLit(null)

        openFromMenu("Goals")
        waitFor(hasText("No past weeks yet"))
        pressBack()
        waitFor(goals)
        pressBack()
        waitFor(home)
    }

    @Test
    fun whatIsBeingTypedInASheet_isStillThere_afterALinkOpensAnotherTab() {
        val note = saveNote()
        openApp()
        tapTab("Calendar")
        waitFor(calendar)
        tap("Event")
        waitFor(hasContentDescription("Title") and hasSetTextAction())
        composeRule.onNode(hasContentDescription("Title") and hasSetTextAction()).performTextInput("Dentist")

        composeRule.openLink(Screen.Note(note))
        waitFor(editor)
        pressBack()
        waitFor(listed)
        tapTab("Calendar")
        waitFor(hasText("Dentist") and hasSetTextAction())
    }

    @Test
    fun aReminder_closesTheScreensThatWereOpen_andBackGoesHome() {
        openApp()
        openFromMenu("Goals")
        waitFor(goals)

        context.startActivity(linkIntent(context, eventsDay, startOver = true))
        waitFor(calendar)
        pressBack()
        waitFor(home)
    }

    @Test
    fun theRecordingsNotification_bringsBackThePageThatIsOpen() {
        openClosedAppOn(Screen.Notes)
        waitFor(notesList)
        composeRule.openLink(Screen.AudioNote())
        waitFor(recordingPage)

        composeRule.openLink(Screen.AudioNote())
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
        composeRule.onNodeWithText("New note").tap()
        waitFor(hasText("Start writing"))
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
        composeRule.openLink(Screen.AudioNote())

        composeRule.openLink(Screen.Note(note))
        type(" two")
        pressBack()
        waitFor(recordingPage)
        pressBack()
        type(" three")
        pressBack()
        waitFor(notesList)

        assertSaved("Gamma one two three")
    }

    @Test
    fun aNoteDeletedInTheEditorTheWidgetOpened_isNotLeftOpenInTheFirstOne() {
        val note = writeNewNote("Gamma")

        composeRule.openLink(Screen.Note(note))
        waitFor(hasText("Gamma")) // Delete does nothing before the editor has read the note.
        composeRule.onNodeWithContentDescription("More options").tap()
        composeRule.onNodeWithText("Delete").tap()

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

    // ---- The tabs, the + and the menu (#758).

    @Test
    fun eachTab_opensItsFirstScreen_lit_andBackGoesHome_thenOutOfTheApp() {
        val app = ActivityScenario.launch(MainActivity::class.java)
        waitFor(home)
        assertTabLit("Home")
        listOf("Tasks" to noTasks, "Calendar" to calendar, "Projects" to noProjects).forEach { (name, screen) ->
            tapTab(name)
            waitFor(screen)
            assertTabLit(name)
            pressBack()
            waitFor(home)
            assertTabLit("Home")
        }

        pressBack()
        composeRule.waitUntil(TIMEOUT_MS) { app.state != Lifecycle.State.RESUMED }
    }

    @Test
    fun eachTab_keepsItsScreens_andTappingItAgain_goesToItsFirstScreen() {
        openApp()
        tapTab("Projects")
        waitFor(noProjects)
        composeRule.onNodeWithContentDescription("Search").tap()
        waitFor(search)
        tapTab("Calendar")
        waitFor(calendar)
        showMonth()

        tapTab("Projects")
        waitFor(search)
        tapTab("Calendar")
        waitFor(month)
        tapTab("Home")
        waitFor(home)
        tapTab("Projects")
        waitFor(search)

        tapTab("Projects")
        waitFor(noProjects)
        pressBack()
        waitFor(home)
        tapTab("Calendar") // Still as it was.
        waitFor(month)
    }

    /** Notes has no tab, as on the web (#897). */
    @Test
    fun notes_openFromTheMenu_asTheyWereLeft_withNoTabLit_andBackGoesToTheList_thenHome() {
        saveNote()
        openApp()
        openFromMenu("Notes")
        waitFor(listed)
        assertTabLit(null)
        openMenu()
        waitFor(menuRow("Notes") and isSelected())
        composeRule.onNodeWithContentDescription("Close the menu").tap()
        composeRule.onNode(listed).tap()
        waitFor(editor)
        composeRule.openLink(eventsDay) // A note has no tabs to leave it with (#906).
        waitFor(calendar)

        openFromMenu("Notes")
        waitFor(editor)
        pressBack()
        waitFor(listed)
        assertTabLit(null)
        pressBack()
        waitFor(home)
        assertTabLit("Home")
    }

    @Test
    fun theMenu_reachesEverySection_andThoseNotInTheTabs_lightNone() {
        saveNote()
        runBlocking { notes.moveToTrash(notes.getNotes()) } // Trash is in the menu while it holds something.
        openApp()
        listOf(
            "Notes" to noNotes,
            "AI" to hasText(ONLY_ON_THIS_PHONE),
            "Chats" to hasText(ONLY_ON_THIS_PHONE),
            "Goals" to goals,
            "Trash" to trash,
        ).forEach { (section, screen) ->
            openFromMenu(section)
            waitFor(screen)
            assertTabLit(null)
            pressBack()
            waitFor(home)
        }
        composeRule.openSettings()
        assertTabLit(null)
        pressBack()
        waitFor(home)
        listOf("Tasks" to noTasks, "Calendar" to calendar, "Projects" to noProjects, "Home" to home).forEach { (section, screen) ->
            openFromMenu(section)
            waitFor(screen)
            assertTabLit(section)
        }
    }

    @Test
    fun aNoteInTheTrash_opensOverIt_andBackGoesToIt() {
        saveNote()
        runBlocking { notes.moveToTrash(notes.getNotes()) }
        openApp()
        openFromMenu("Trash")
        waitFor(listed)
        tap("Groceries")
        waitFor(hasContentDescription("Back")) // A page opened from the trash.
        waitFor(hasText("In the trash", substring = true))
        assertNoTabs()
        pressBack()
        waitFor(trash)
        waitFor(listed)
        assertTabLit(null)
    }

    /** The theme is in the sheet that the menu's last row opens, as on the web (#901), and in Settings, which opens from there. */
    @Test
    fun theSheetsTheme_isTheApps_andSettingsHasIt() {
        fun theme(name: String) = hasText(name) and hasClickAction()
        openApp()
        openMenu()
        waitFor(menuAccount)
        composeRule.onNode(menuAccount).tap()
        waitFor(theme("Dark"))
        val other = if (ThemePreferences.choice(context) == ThemeChoice.DARK) "Light" else "Dark"
        composeRule.onNode(theme(other)).performScrollTo()
        composeRule.onNode(theme(other)).tap()
        waitFor(theme(other) and isSelected())
        composeRule.onNode(hasText("Settings") and hasClickAction()).performScrollTo()
        composeRule.onNode(hasText("Settings") and hasClickAction()).tap()
        waitFor(settingsPage)
        composeRule.waitUntil(TIMEOUT_MS) { composeRule.onAllNodes(hasText("Settings") and hasClickAction()).fetchSemanticsNodes().isEmpty() }
        composeRule.onNode(theme(other)).assertIsSelected()

        composeRule.onNode(theme("System")).tap()
        composeRule.onNode(theme("System")).assertIsSelected()
        assertEquals(ThemeChoice.SYSTEM, ThemePreferences.choice(context))
    }

    /** Beside the menu, as behind a sheet: `PageBehindTest` has those (#972). */
    @Test
    fun behindTheMenu_thePageIsBlurredAndShaded_andComesBackWithoutIt() {
        openApp()
        val (width, height) = screenshot().run { width to height }
        // To the right of the menu, the end of the AI bar and the tab Projects, which stay the same meanwhile. With Android's
        // three buttons, as on CI's emulator, the page goes on behind their bar.
        val part = with(composeRule.density) {
            Rect(width - 76.dp.roundToPx(), height - 140.dp.roundToPx(), width - 16.dp.roundToPx(), height - 32.dp.roundToPx())
        }
        val page = composeRule.stillScreenshot(part)
        openMenu()
        waitFor(menuRow("Home"))
        composeRule.assertOneMoreOverlay(page, part)

        pressBack()
        composeRule.waitUntil("the page is back as it was", TIMEOUT_MS) { screenshot().sameIn(part, page) }
    }

    @Test
    fun thePlus_opensNewTask_overEveryTab_andKeepsWhatIsTypedInIt() {
        openApp()
        tapPlus()
        composeRule.onNode(hasText("Task title") and hasSetTextAction()).performTextInput("Call the bank")
        closeTaskSheet()
        waitFor(home)

        listOf("Tasks" to noTasks, "Calendar" to calendar, "Projects" to noProjects).forEach { (name, screen) ->
            tapTab(name)
            waitFor(screen)
            tapPlus()
            waitFor(hasText("Call the bank") and hasSetTextAction())
            closeTaskSheet()
            waitFor(screen) // Still on the same tab.
            assertTabLit(name)
        }
        composeRule.openSettings()
        tapPlus()
        waitFor(hasText("Call the bank") and hasSetTextAction())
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

    /**
     * The tabs step aside for the keyboard of the page in front (DESIGN.md, rule 3), and only for that one. A sheet
     * covers them with its own, and Android can leave a keyboard up with no field to type in, as after it made the
     * activity again while the sheet's was up (#818).
     */
    @Test
    fun theTabs_stepAsideForThePagesKeyboard_butStayUnderTheTaskSheets() {
        openApp()
        openFromMenu("Notes")
        waitFor(noNotes)
        tapPlus()
        composeRule.onNode(hasText("Task title") and hasSetTextAction()).performTextInput("Call the bank")
        assumeTrue("No keyboard came up on this phone", keyboardComesUp())
        composeRule.onNode(tab("Home")).assertIsNotSelected()

        closeTaskSheet()
        composeRule.onNodeWithText("New note").tap()
        waitFor(hasText("Start writing"))
        type("Gamma")
        assumeTrue("No keyboard came up on this phone", keyboardComesUp())
        composeRule.waitUntil(TIMEOUT_MS) { composeRule.onAllNodes(tab("Home")).fetchSemanticsNodes().isEmpty() }
    }

    /** A note that closes takes its focus with it. If not, the tabs step aside for the next sheet's keyboard too (#765). */
    @Test
    fun theTabs_stayUnderTheTaskSheets_afterBackFromANoteThatWasTypedIn() {
        openApp()
        openFromMenu("Notes")
        waitFor(noNotes)
        composeRule.onNodeWithText("New note").tap()
        waitFor(hasText("Start writing"))
        assumeTrue("No keyboard came up on this phone", keyboardComesUp())
        pressBack()
        waitFor(noNotes)

        tapPlus()
        composeRule.onNode(hasText("Task title") and hasSetTextAction()).performTextInput("Call the bank")
        assumeTrue("No keyboard came up on this phone", keyboardComesUp())
        composeRule.onNode(tab("Home")).assertIsNotSelected()
    }

    /**
     * The notes list's ⋯ menu stays open when the notes come in after it was
     * opened, as they can on a busy phone (#762): the list's header stays as
     * it is, whether notes come or there are none.
     */
    @Test
    fun theNotesMenu_staysOpen_whenTheNotesComeLate() {
        val notesCome = CompletableDeferred<Unit>()
        ServiceLocator.setNotesRepository(object : NotesRepository by notes {
            override fun observeNotes() = notes.observeNotes().onStart { notesCome.await() }
        })
        openApp()
        openFromMenu("Notes")
        composeRule.waitForIdle() // The app's menu has a Trash too.
        composeRule.onNodeWithContentDescription("More options").tap()
        waitFor(hasText("Trash"))

        notesCome.complete(Unit)
        waitFor(noNotes)
        composeRule.onNodeWithText("Trash").assertIsDisplayed()
    }

    @Test
    fun theTaskSheet_andItsText_stay_whenAndroidMakesTheActivityAgain() {
        val app = ActivityScenario.launch(MainActivity::class.java)
        waitFor(home)
        tapTab("Projects")
        waitFor(noProjects)
        tapPlus()
        composeRule.onNode(hasText("Task title") and hasSetTextAction()).performTextInput("Call the bank")
        composeRule.waitForTheKeyboard()

        app.recreate()
        waitFor(hasText("Call the bank") and hasSetTextAction())
        closeTaskSheet()
        waitFor(noProjects)
        assertTabLit("Projects")
    }

    @Test
    fun theTabsThePlusAndTheMenuButton_sayWhatTheyAre_andAreBigEnoughToTap() {
        openApp()
        tabs.forEachIndexed { index, name ->
            composeRule.onNode(tab(name))
                .assertHeightIsAtLeast(48.dp)
                .assertWidthIsAtLeast(48.dp)
                .assert(SemanticsMatcher("is tab ${index + 1} of 4") { it.config.getOrNull(SemanticsProperties.CollectionItemInfo)?.columnIndex == index })
        }
        // The + is 44 dp wide, as on the web, and takes taps 48 dp around its middle: 23 dp over it opens New task.
        composeRule.onNode(hasContentDescription("New task") and hasClickAction() and !SemanticsMatcher.keyIsDefined(SemanticsProperties.CollectionItemInfo))
            .performTouchInput { click(center - Offset(0f, 23.dp.toPx())) }
        waitFor(hasText("Create task"))
        closeTaskSheet()
        // ☰ is drawn 40 dp wide, as Material's icon buttons are, and takes taps 48 dp around its middle: 22 dp below it opens the menu.
        composeRule.onNodeWithContentDescription("Open the menu").performTouchInput { click(center + Offset(0f, 22.dp.toPx())) }
        waitFor(menuRow("Home"))
    }

    /** What opened last hears Back first, and the page closes only once nothing on it or over it wants Back. */
    @Test
    fun back_closesTheMenu_thenEndsTheSelectionOfNotes_thenGoesHome() {
        saveNote()
        openClosedAppOn(Screen.Notes)
        waitFor(listed)
        composeRule.onNode(listed).performTouchInput { longClick() }
        val selection = hasText("1 selected")
        waitFor(selection)
        openMenu()
        waitFor(menuRow("Home"))

        pressBack()
        composeRule.waitUntil(TIMEOUT_MS) { composeRule.onAllNodes(menuRow("Home")).fetchSemanticsNodes().isEmpty() }
        composeRule.onNode(selection).assertIsDisplayed()
        pressBack()
        composeRule.waitUntil(TIMEOUT_MS) { composeRule.onAllNodes(selection).fetchSemanticsNodes().isEmpty() }
        composeRule.onNode(listed).assertIsDisplayed()
        pressBack()
        waitFor(home)
    }

    // ---- Back that comes before the app has drawn what was done right before it (#976).

    @Test
    fun backTwiceFromATab_leavesTheApp() {
        val app = ActivityScenario.launch(MainActivity::class.java)
        waitFor(home)
        tapTab("Tasks")
        waitFor(noTasks)
        composeRule.inOneFrame { repeat(2) { pressBack() } }
        composeRule.waitUntil(TIMEOUT_MS) { app.state != Lifecycle.State.RESUMED }
    }

    @Test
    fun backTwiceFromAPageOverHome_leavesTheApp() {
        val app = ActivityScenario.launch(MainActivity::class.java)
        waitFor(home)
        composeRule.onNodeWithContentDescription("Search").tap()
        waitFor(search)
        composeRule.inOneFrame { repeat(2) { pressBack() } }
        composeRule.waitUntil(TIMEOUT_MS) { app.state != Lifecycle.State.RESUMED }
    }

    @Test
    fun backTwiceFromAPageOverAnotherTab_goesHome() {
        openApp()
        tapTab("Projects")
        waitFor(noProjects)
        composeRule.onNodeWithContentDescription("Search").tap()
        waitFor(search)
        composeRule.inOneFrame { repeat(2) { pressBack() } }
        waitFor(home)
        assertTabLit("Home")
    }

    @Test
    fun backThreeTimesFromAPageOverAnotherTab_leavesTheApp() {
        val app = ActivityScenario.launch(MainActivity::class.java)
        waitFor(home)
        tapTab("Projects")
        waitFor(noProjects)
        composeRule.onNodeWithContentDescription("Search").tap()
        waitFor(search)
        composeRule.inOneFrame { repeat(3) { pressBack() } }
        composeRule.waitUntil(TIMEOUT_MS) { app.state != Lifecycle.State.RESUMED }
    }

    @Test
    fun backRightAfterATapOnHome_leavesTheApp() {
        val app = ActivityScenario.launch(MainActivity::class.java)
        waitFor(home)
        tapTab("Tasks")
        waitFor(noTasks)
        composeRule.inOneFrame {
            composeRule.onNode(tab("Home")).tap()
            pressBack()
        }
        composeRule.waitUntil(TIMEOUT_MS) { app.state != Lifecycle.State.RESUMED }
    }

    @Test
    fun backRightAfterATapOnAnotherTab_goesHome() {
        openApp()
        composeRule.inOneFrame {
            composeRule.onNode(tab("Tasks")).tap()
            pressBack()
        }
        waitFor(home)
        assertTabLit("Home")
    }

    // ---- Inside the app.

    @Test
    fun aNewNoteThatWasTyped_isTheSameNote_afterAndroidBringsTheEditorBack() {
        val scenario = ActivityScenario.launch<MainActivity>(linkIntent(context, Screen.Notes))
        waitFor(hasText("New note"))
        composeRule.onNodeWithText("New note").tap()
        waitFor(hasText("Start writing"))
        composeRule.onNodeWithText("Title").tap()
        composeRule.onAllNodes(hasSetTextAction())[0].performTextInput("Groceries")
        composeRule.waitUntil(TIMEOUT_MS) { runBlocking { notes.getNotes() }.singleOrNull()?.header == "Groceries" }
        composeRule.waitForTheKeyboard()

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
        composeRule.waitForTheKeyboard()
        val activity = activityInFront()
        instrumentation.runOnMainSync { activity.finishAndRemoveTask() }
        composeRule.waitUntil(TIMEOUT_MS) { activity.isDestroyed }
    }

    private fun reopenApp(): ActivityScenario<MainActivity> = ActivityScenario.launch(MainActivity::class.java)

    @Test
    fun theNotesList_opensAgain_andBackGoesHome_andThenOutOfTheApp() {
        saveNote()
        openApp()
        openFromMenu("Notes")
        waitFor(listed)
        closeApp()

        val app = reopenApp()
        waitFor(listed)
        assertTabLit(null)
        pressBack()
        waitFor(home)
        pressBack()
        composeRule.waitUntil(TIMEOUT_MS) { app.state != Lifecycle.State.RESUMED }

        // Left on the home screen, it opens there.
        reopenApp()
        waitFor(home)
    }

    @Test
    fun theNoteInTheEditor_opensAgain_andBackGoesToTheList_thenHome() {
        openClosedAppOn(Screen.Note(saveNote()))
        waitFor(editor)
        closeApp()

        reopenApp()
        waitFor(editor)
        pressBack()
        waitFor(listed)
        pressBack()
        waitFor(home)
    }

    @Test
    fun theTabAndTheScreenThePersonLeft_openAgain() {
        openApp()
        tapTab("Calendar")
        waitFor(calendar)
        showMonth()
        closeApp()

        reopenApp()
        waitFor(month)
        assertTabLit("Calendar")
        pressBack()
        waitFor(home)
    }

    @Test
    fun aSectionFromTheMenu_opensAgain_withNoTabLit() {
        openApp()
        composeRule.openSettings()
        closeApp()

        reopenApp()
        waitFor(settingsPage)
        assertTabLit(null)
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
        composeRule.waitForTheKeyboard()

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
        composeRule.onNodeWithContentDescription("New note").tap()
        waitFor(hasText("Start writing"))
        closeApp()

        reopenApp()
        waitFor(notesList)
    }

    @Test
    fun aLink_opensItsScreen_notTheOneTheAppWasLeftOn() {
        openClosedAppOn(Screen.Notes)
        waitFor(notesList)
        closeApp()

        openClosedAppOn(eventsDay)
        waitFor(calendar)
        pressBack()
        waitFor(home)
    }

    /** Android opens an app from Recents with the link that opened it last, however old. */
    @Test
    fun fromRecents_theScreenThePersonLeftOpens_notTheLinkThatOpenedTheAppLast() {
        val link = linkIntent(context, eventsDay)
        ActivityScenario.launch<MainActivity>(link)
        waitFor(calendar)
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

    private companion object {
        const val DRAFTS_FILE = "navigation-test"
    }
}

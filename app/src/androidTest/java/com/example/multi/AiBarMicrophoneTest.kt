package com.example.multi

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Build
import android.text.format.DateFormat
import android.view.accessibility.AccessibilityEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.example.multi.data.EventDatabase
import com.example.multi.data.RecordingEvent
import com.example.multi.data.RoomEventsRepository
import com.example.multi.data.RoomNotesRepository
import com.example.multi.data.RoomTasksRepository
import com.example.multi.data.SharedDraftStore
import com.example.multi.data.SpeechError
import com.example.multi.data.SpeechEvent
import com.example.multi.data.attachments.PrivateAttachedFiles
import com.example.multi.di.ServiceLocator
import com.example.multi.testutil.FakeAiMultiFiles
import com.example.multi.ui.aibar.AiBarDock
import com.example.multi.ui.aibar.AiBarPlace
import com.example.multi.ui.aibar.AiBarPreferences
import com.example.multi.ui.aibar.rememberAiBarMicrophone
import com.example.multi.ui.calendar.CalendarView
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.voice.DictationViewModel
import com.example.multi.util.LastCalendarPreferences
import com.example.multi.util.LastVisitedPreferences
import com.example.multi.util.formatDate
import com.example.multi.util.formatTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The AI bar's microphone (#899), with a recognizer the test speaks into: it's
 * the round button while the bar is empty, what is said waits in the bar for a
 * tap on Send, and from there it works as a typed request does (#759). It can
 * go on as a voice note too (#905). Tasks and events are kept in memory, not in the phone's database, and drafts in
 * the test's own file, not among the phone's.
 */
@RunWith(AndroidJUnit4::class)
class AiBarMicrophoneTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var database: EventDatabase
    private lateinit var tasks: RoomTasksRepository
    private lateinit var events: RoomEventsRepository
    private val speech = ScriptedSpeech()
    private val phoneLanguage = Locale.getDefault()

    /** Where the phone has the bar, which the test puts back. */
    private val placeBefore = AiBarPreferences.place(context)
    private val themeBefore = ThemePreferences.choice(context)

    /** The bar resting above the tabs, with [text] in it. */
    private fun bar(text: String = "") =
        hasContentDescription(if (text.isEmpty()) "Add a task" else "Add a task: $text") and hasClickAction() and !hasSetTextAction()

    /** The open bar's box. */
    private val box = hasContentDescription("Add a task") and hasSetTextAction()
    private val inTheOpenBar = hasAnyAncestor(isPopup())
    private val microphone = hasContentDescription("Speak") and hasClickAction()
    private val send = hasContentDescription("Send") and hasClickAction()
    private val listening = hasText("Listening")

    @Before
    fun setUp() {
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context) // So the app opens on the home screen.
        LastCalendarPreferences.setLastView(context, CalendarView.AGENDA) // The Calendar tab opens on the view used last.
        AiBarPreferences.setPlace(context, AiBarPlace.BAR)
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        tasks = RoomTasksRepository(database, ServiceLocator.provideAttachedFiles(context))
        events = RoomEventsRepository(database)
        ServiceLocator.setTasksRepository(tasks)
        ServiceLocator.setEventsRepository(events)
        ServiceLocator.setSpeechToText(speech)
        context.getSharedPreferences(DRAFTS_FILE, 0).edit().clear().commit()
        ServiceLocator.setDraftStore(SharedDraftStore(context, DRAFTS_FILE))
    }

    @After
    fun tearDown() {
        // The editor the request opened, too.
        instrumentation.runOnMainSync {
            val monitor = ActivityLifecycleMonitorRegistry.getInstance()
            Stage.entries.flatMap { monitor.getActivitiesInStage(it) }.forEach { it.finish() }
        }
        ServiceLocator.setTasksRepository(null)
        ServiceLocator.setEventsRepository(null)
        ServiceLocator.setSpeechToText(null)
        ServiceLocator.setDraftStore(null)
        AiBarPreferences.setPlace(context, placeBefore)
        ThemePreferences.setChoice(context, themeBefore)
        database.close()
        Locale.setDefault(phoneLanguage)
    }

    private fun waitFor(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) {
        try {
            composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty()
        } catch (e: IllegalStateException) {
            false // One activity has closed and the next hasn't drawn yet.
        }
    }

    private fun waitFor(text: String) = waitFor(hasText(text))

    private fun waitUntilGone(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) {
        composeRule.onAllNodes(node).fetchSemanticsNodes().isEmpty()
    }

    private fun tap(node: SemanticsMatcher) {
        waitFor(node)
        composeRule.onNode(node).tap()
    }

    private fun tap(text: String) = tap(hasText(text) and hasClickAction())

    /** Opens the app on Home, on a phone in [language]. */
    private fun openApp(language: Locale = Locale.US): ActivityScenario<MainActivity> {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        // After the launch: opening an activity sets the language back to the device's.
        Locale.setDefault(language)
        return scenario
    }

    /** Taps [button], and the microphone turns on. */
    private fun startSpeaking(button: SemanticsMatcher = microphone) {
        tap(button)
        composeRule.waitUntil(TIMEOUT_MS) { speech.isListening }
        speech.hear(SpeechEvent.Ready)
        waitFor(listening)
    }

    /** Says [sentence] into the resting bar's microphone, where it waits, and sends it from the open bar. */
    private fun sayAndSend(sentence: String) {
        startSpeaking()
        speech.hear(SpeechEvent.Final(sentence))
        tap(bar(sentence.replaceFirstChar { it.uppercase() }))
        tap(send)
    }

    private fun savedTasks() = runBlocking { tasks.observeTasks().first() }

    /** The event sheet has 5 pm as when the event starts, and as its reminder. */
    private fun assertItStartsAndRemindsAtFive() {
        val fivePm = formatTime(LocalTime.of(17, 0), DateFormat.is24HourFormat(context))
        listOf("Starts (optional)", "Reminder").forEach { composeRule.onNode(hasText(it) and hasText(fivePm)).assertIsDisplayed() }
    }

    /** What TalkBack reads for a due date chip on tomorrow. */
    private fun dueTomorrow() = hasContentDescription(
        "Due date: " + DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.getDefault()).format(LocalDate.now().plusDays(1)),
    )

    @Test
    fun theRoundButton_isTheMicrophone_untilThereIsText_onEveryPageAndInTheOpenBar() {
        openApp()
        listOf("Home", "Tasks", "Calendar").forEach { page ->
            tap(hasText(page) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            waitFor(bar())
            // One on each page: Home's top bar has none.
            composeRule.onNode(hasContentDescription("Speak", substring = true) and hasClickAction()).assertIsDisplayed()
                .assertTouchWidthIsEqualTo(48.dp).assertTouchHeightIsEqualTo(48.dp)
        }
        composeRule.onNode(hasContentDescription("Say what to create")).assertDoesNotExist()

        tap(bar())
        waitFor(microphone and inTheOpenBar)
        composeRule.onNode(microphone and inTheOpenBar).assertTouchWidthIsEqualTo(48.dp).assertTouchHeightIsEqualTo(48.dp)
        composeRule.onNode(send).assertDoesNotExist()
        composeRule.onNode(box).performTextInput("C")
        waitFor(send)
        composeRule.onNode(send).assertIsEnabled()
        composeRule.onNode(microphone and inTheOpenBar).assertDoesNotExist()
        composeRule.onNode(box).performTextClearance()
        waitFor(microphone and inTheOpenBar)
        composeRule.onNode(send).assertDoesNotExist()

        composeRule.onNode(box).performTextInput("Call the bank")
        waitFor(send)
        composeRule.pressBackIn(box)
        waitUntilGone(box)
        waitFor(bar("Call the bank"))
        composeRule.onNode(microphone).assertDoesNotExist()
    }

    @Test
    fun whatIsSaid_showsAsItsSaid_andWaitsInTheBar_untilItsSentAndSaved() {
        openApp()
        startSpeaking()
        speech.hear(SpeechEvent.Level(0.8f))
        speech.hear(SpeechEvent.Partial("create a task"))
        speech.hear(SpeechEvent.Partial("create a task call the"))
        waitFor("create a task call the…") // The last ones may still change.

        speech.hear(SpeechEvent.Final("create a task call the bank tomorrow"))
        waitUntilGone(listening)

        waitFor(bar("Create a task call the bank tomorrow"))
        composeRule.onNode(box).assertDoesNotExist()
        composeRule.onNode(home).assertIsDisplayed()
        tap(bar("Create a task call the bank tomorrow"))
        waitFor(box and hasText("Create a task call the bank tomorrow"))
        assertTrue("Nothing is saved, or on a card, without a tap", savedTasks().isEmpty())
        composeRule.onNode(hasText("Save task")).assertDoesNotExist()

        tap(send)
        waitFor("Save task")
        waitFor(dueTomorrow())
        assertTrue(savedTasks().isEmpty())
        tap("Save task")
        waitFor("Task saved")
        assertEquals(listOf("Call the bank"), savedTasks().map { it.title })
        waitFor(microphone)
    }

    @Test
    fun stop_keepsWhatWasSaid_andInTheOpenBarItGoesInItsBox() {
        openApp()
        tap(bar())
        startSpeaking(microphone and inTheOpenBar)
        speech.hear(SpeechEvent.Partial("buy flowers"))
        waitFor("buy flowers…")

        tap(hasContentDescription("Stop"))

        waitUntilGone(listening)
        waitFor(box and hasText("Buy flowers"))
        composeRule.onNode(send).assertIsEnabled()
        assertFalse(speech.isListening)
    }

    @Test
    fun cancelAndBack_dropWhatWasSaid() {
        openApp()
        listOf({ tap("Cancel") }, { composeRule.pressBackIn(listening) }).forEach { leave ->
            startSpeaking()
            speech.hear(SpeechEvent.Partial("buy flowers"))
            waitFor("buy flowers…")

            leave()

            waitUntilGone(listening)
            waitFor(bar())
            assertFalse(speech.isListening)
            composeRule.onNode(microphone).assertIsDisplayed()
        }
        composeRule.onNode(home).assertIsDisplayed()
    }

    @Test
    fun whileItListens_thePageIsDarkerDownToTheBottomEdge() = darkensThePage(ThemeChoice.LIGHT)

    @Test
    fun whileItListens_inDark_thePageIsDarkerDownToTheBottomEdge() = darkensThePage(ThemeChoice.DARK)

    /** Behind Android's three buttons, as CI's emulator has them, was a strip of Android's own that hardly got darker (#980). */
    private fun darkensThePage(theme: ThemeChoice) {
        ThemePreferences.setChoice(context, theme)
        openApp()
        val projects = hasText("Projects") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        waitFor(projects)
        // The end of the last tab and all that is under it: below the panel's shadow, and to the right of Android's buttons.
        val tab = composeRule.onNode(projects).fetchSemanticsNode().boundsInWindow
        val part = Rect(tab.center.x.roundToInt(), tab.center.y.roundToInt(), tab.right.roundToInt(), screenshot().height)
        val page = composeRule.stillScreenshot(part)

        startSpeaking()
        composeRule.assertDarkerWhileListening(page, part, isDark = theme == ThemeChoice.DARK)

        tap("Cancel")
        composeRule.waitUntil("the page is back as it was", TIMEOUT_MS) { screenshot().sameIn(part, page) }
    }

    /** From the bar's Voice note (#905): the recording starts with the tap, and what was said before is in its note. */
    @Test
    fun voiceNote_goesOnWithWhatWasSaid_asANoteOfItsOwn() {
        val folder = File(context.cacheDir, "ai-bar-voice-note")
        val files = PrivateAttachedFiles(folder)
        val notes = RoomNotesRepository(database, files)
        val recorder = ScriptedAudioRecorder()
        ServiceLocator.setAttachedFiles(files)
        ServiceLocator.setAiMultiFiles(FakeAiMultiFiles()) // The app's own deletes the files that aren't in the app's own database.
        ServiceLocator.setNotesRepository(notes)
        ServiceLocator.setAudioRecorder(recorder)
        try {
            openApp()
            startSpeaking()
            speech.hear(SpeechEvent.Partial("ask Leo"))
            waitFor("ask Leo…")

            tap("Voice note")

            composeRule.waitUntil(TIMEOUT_MS) { recorder.isRecording }
            assertFalse("The bar's microphone is off", speech.isListening)
            recorder.hear(RecordingEvent.Started)
            recorder.hear(RecordingEvent.Words("about the", changing = "apart"))
            waitFor("ask Leo about the apart…")
            // The page has the screen to itself.
            composeRule.onNode(bar()).assertDoesNotExist()
            composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).assertDoesNotExist()

            // What was said before would go with it, so it asks however short it is.
            tap("Discard")
            tap("Keep recording")
            recorder.hear(RecordingEvent.Words("about the apartment"))
            tap("Stop and save")
            composeRule.waitUntil(TIMEOUT_MS) { recorder.isStopped }
            recorder.finishFile()
            recorder.end()

            waitFor("Ask Leo about the apartment")
            assertEquals(listOf("Ask Leo about the apartment"), runBlocking { notes.getNotes() }.map { it.content })
            composeRule.pressBackIn(hasContentDescription("More options")) // A note has no AI bar (#906), and its list has.
            waitFor(bar()) // Empty again.
        } finally {
            ServiceLocator.setAudioRecorder(null)
            ServiceLocator.setNotesRepository(null)
            ServiceLocator.setAttachedFiles(null)
            ServiceLocator.setAiMultiFiles(null)
            folder.deleteRecursively()
        }
    }

    @Test
    fun whenNothingIsHeard_itSaysWhy_overThePageAndOverTheOpenBar() {
        val why = "Didn't catch that. Tap the microphone and try again."
        openApp()
        startSpeaking()
        speech.hear(SpeechEvent.Failed(SpeechError.NOTHING_HEARD))
        waitFor(why)
        waitUntilGone(listening)

        tap(bar())
        startSpeaking(microphone and inTheOpenBar)
        speech.hear(SpeechEvent.Failed(SpeechError.NOTHING_HEARD))
        waitFor(hasText(why) and inTheOpenBar)
        waitFor(microphone and inTheOpenBar)
    }

    @Test
    fun talkBack_saysListening_startsAtStop_andSaysStopped() {
        fun titled(title: String) = SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, title)
        openApp()
        tap(microphone)
        waitFor(titled("Starting…"))
        composeRule.waitUntil(TIMEOUT_MS) { speech.isListening }
        speech.hear(SpeechEvent.Ready)
        waitFor(titled("Listening"))
        composeRule.onNode(hasContentDescription("Stop") and hasClickAction())
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.TraversalIndex, -1f))
        assertSaid("Stopped") {
            speech.hear(SpeechEvent.Final("buy milk"))
            waitUntilGone(listening)
            waitFor(bar("Buy milk"))
        }
    }

    /** That TalkBack is told to say [words] while the test [does] something. */
    private fun assertSaid(words: String, does: () -> Unit) {
        instrumentation.uiAutomation.executeAndWaitForEvent(
            {
                does()
                composeRule.waitForIdle()
            },
            { event -> event.eventType == AccessibilityEvent.TYPE_ANNOUNCEMENT && event.text.any { it.toString() == words } },
            TIMEOUT_MS,
        )
    }

    @Test
    fun aRefusedMicrophone_isExplained_andNothingListens() {
        // The phone may have allowed it already, and taking that back would end the test: here Android says no.
        val refuses = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                assertEquals(Manifest.permission.RECORD_AUDIO, input)
                dispatchResult(requestCode, false)
            }
        }
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = refuses
        }
        ActivityScenario.launch(ComponentActivity::class.java).onActivity { activity ->
            activity.setContent {
                CompositionLocalProvider(LocalContext provides NotAllowed(activity), LocalActivityResultRegistryOwner provides owner) {
                    MultiTheme {
                        val dictation = viewModel { DictationViewModel(speech) }
                        AiBarDock(AiBarPlace.BAR, text = "", onOpen = {}, microphone = rememberAiBarMicrophone(dictation))
                    }
                }
            }
        }

        tap(microphone)
        waitFor("AI Multi listens only while the microphone button is on, and types what you say.")
        tap("Continue")
        waitFor("Allow the microphone")
        composeRule.onNode(hasText("Open settings")).assertIsDisplayed()
        tap("Not now")

        waitUntilGone(hasText("Allow the microphone"))
        composeRule.onNode(microphone).assertIsDisplayed()
        assertEquals(0, speech.listens)
    }

    /** An app that isn't allowed to use the microphone. */
    private class NotAllowed(context: Context) : ContextWrapper(context) {
        override fun checkPermission(permission: String, pid: Int, uid: Int): Int =
            if (permission == Manifest.permission.RECORD_AUDIO) PackageManager.PERMISSION_DENIED else super.checkPermission(permission, pid, uid)
    }

    @Test
    fun onAPhoneThatCannotTurnSpeechIntoText_theArrowStaysGray() {
        ServiceLocator.setSpeechToText(ScriptedSpeech(isThere = false))
        openApp()
        waitFor(bar())
        composeRule.onNode(microphone).assertDoesNotExist()

        tap(bar())
        waitFor(send)
        composeRule.onNode(send).assertIsNotEnabled()
        composeRule.onNode(microphone).assertDoesNotExist()
    }

    @Test
    fun whatWasSaid_beforeAndroidMakesTheActivityAgain_isKept_andGoesInOnce() {
        val scenario = openApp()
        startSpeaking()
        speech.hear(SpeechEvent.Partial("buy milk"))
        waitFor("buy milk…")

        scenario.recreate() // As when the phone goes dark. Like leaving the app, it turns the microphone off.

        waitFor(bar("Buy milk"))
        waitUntilGone(listening)
        assertFalse(speech.isListening)
        scenario.recreate()
        waitFor(bar("Buy milk"))
        assertEquals(1, speech.listens)
    }

    @Test
    fun aSpokenEvent_isEditedInItsSheet_withTheTimeAsItsStartAndItsReminder() {
        openApp()
        sayAndSend("create an event camping trip tomorrow at 5 pm")
        waitFor("Save event")
        tap("Edit")

        waitFor(hasText("Camping trip") and hasSetTextAction())
        composeRule.onNode(hasText(formatDate(LocalDate.now().plusDays(1), LocalDate.now(), "EEEE, MMMM d"))).assertIsDisplayed()
        assertItStartsAndRemindsAtFive()
        assertTrue(runBlocking { events.observeEvents().first() }.isEmpty())
    }

    @Test
    fun aGuessedDate_isFlaggedOnTheEventSheet_untilTheEventRepeatsOnWeekdays() {
        val date = LocalDate.now().plusDays(3)
        val said = date.dayOfWeek.plus(1)
        val name = { day: DayOfWeek -> day.getDisplayName(TextStyle.FULL, Locale.ENGLISH) }
        openApp()
        sayAndSend("create an event camping on ${name(said)} the ${date.dayOfMonth}")

        val month = date.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        val note = "You said ${name(said)}, but $month ${date.dayOfMonth} is a ${name(date.dayOfWeek)}. Check the date."
        waitFor(note)
        tap("Edit")
        tap("Doesn't repeat")
        waitFor(note)
        tap("Repeats")
        tap("OK")
        waitUntilGone(hasText(note))
    }

    @Test
    fun onASpanishPhone_aRequestInSpanishIsUnderstood() {
        openApp(Locale.forLanguageTag("es-ES"))
        sayAndSend("crea una tarea llamar al banco mañana")

        waitFor("Llamar al banco")
        waitFor(dueTomorrow())
        assertTrue(savedTasks().isEmpty())
    }

    private companion object {
        const val DRAFTS_FILE = "ai-bar-microphone-test"
    }
}

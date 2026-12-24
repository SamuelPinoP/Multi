package com.example.multi

import android.Manifest
import android.os.Build
import android.text.format.DateFormat
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.example.multi.data.EventDatabase
import com.example.multi.data.RoomEventsRepository
import com.example.multi.data.RoomTasksRepository
import com.example.multi.data.SharedDraftStore
import com.example.multi.data.SpeechEvent
import com.example.multi.data.SpeechToText
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.calendar.CalendarView
import com.example.multi.util.LastCalendarPreferences
import com.example.multi.util.LastVisitedPreferences
import com.example.multi.util.formatDate
import com.example.multi.util.formatTime
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * Saying what to create on the home screen (#738), with a recognizer the test
 * speaks into: the editor of what was asked for opens filled in, and nothing
 * is saved. Tasks and events are kept in memory, not in the phone's database,
 * and drafts in the test's own file, not among the phone's.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class VoiceCommandHomeTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var database: EventDatabase
    private lateinit var tasks: RoomTasksRepository
    private lateinit var events: RoomEventsRepository
    private val speech = TestSpeechToText()
    private val phoneLanguage = Locale.getDefault()

    @Before
    fun setUp() {
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context) // So the app opens on the home screen.
        LastCalendarPreferences.setLastView(context, CalendarView.AGENDA) // The Calendar tab opens on the view used last.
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
        database.close()
        Locale.setDefault(phoneLanguage)
    }

    /** Opens Home, taps its microphone and says [sentence] in [language], the phone's. */
    private fun say(sentence: String, language: Locale = Locale.US): ActivityScenario<MainActivity> {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        // After the launch: opening an activity sets the language back to the device's.
        Locale.setDefault(language)
        composeRule.onNodeWithContentDescription("Say what to create").tap()
        composeRule.waitForIdle()
        speech.hear(SpeechEvent.Ready)
        speech.hear(SpeechEvent.Final(sentence))
        return scenario
    }

    private fun waitFor(text: String) = composeRule.waitUntilAtLeastOneExists(hasText(text), TIMEOUT_MS)

    /** The event sheet has 5 pm as when the event starts, and as its reminder. */
    private fun assertItStartsAndRemindsAtFive() {
        val fivePm = formatTime(LocalTime.of(17, 0), DateFormat.is24HourFormat(context))
        listOf("Starts (optional)", "Reminder").forEach { composeRule.onNode(hasText(it) and hasText(fivePm)).assertIsDisplayed() }
    }

    @Test
    fun aSpokenTask_opensTheNewTaskSheetFilledIn_andSavesNothing() {
        say("create a task call the bank tomorrow")

        waitFor("Call the bank")
        composeRule.onNodeWithText("Create task").assertIsDisplayed()
        // What TalkBack reads for the due date chip.
        val tomorrow = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.getDefault()).format(LocalDate.now().plusDays(1))
        composeRule.onNodeWithContentDescription("Due date: $tomorrow").assertExists()
        assertTrue(runBlocking { tasks.observeTasks().first() }.isEmpty())
    }

    @Test
    fun aSpokenEvent_opensTheNewEventSheetFilledIn_withTheTimeAsItsStartAndItsReminder() {
        say("create an event camping trip tomorrow at 5 pm")

        waitFor("Camping trip")
        composeRule.onNodeWithText(formatDate(LocalDate.now().plusDays(1), LocalDate.now(), "EEEE, MMMM d")).assertIsDisplayed()
        assertItStartsAndRemindsAtFive()
        composeRule.onNodeWithText("Save event").assertIsDisplayed()
        assertTrue(runBlocking { events.observeEvents().first() }.isEmpty())
    }

    @Test
    fun aSpokenEvent_opensItsSheetOnlyOnce() {
        val scenario = say("create an event camping trip tomorrow at 5 pm")
        waitFor("Camping trip")
        composeRule.onNodeWithText("Discard").tap()
        composeRule.waitUntilDoesNotExist(hasText("Save event"), TIMEOUT_MS)

        scenario.recreate() // As when Android brings the app back.
        waitFor("No events yet")
        composeRule.onNodeWithText("Camping trip").assertDoesNotExist()

        composeRule.onNodeWithText("Event").tap()
        waitFor("Save event")
        waitFor("Event title") // What an empty title says.
        composeRule.onNodeWithText("Camping trip").assertDoesNotExist()
    }

    @Test
    fun aGuessedDate_isFlaggedOnTheEventSheet_untilTheEventRepeatsOnWeekdays() {
        val date = LocalDate.now().plusDays(3)
        val said = date.dayOfWeek.plus(1)
        val name = { day: DayOfWeek -> day.getDisplayName(TextStyle.FULL, Locale.ENGLISH) }
        say("create an event camping on ${name(said)} the ${date.dayOfMonth}")

        val month = date.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        val note = "You said ${name(said)}, but $month ${date.dayOfMonth} is a ${name(date.dayOfWeek)}. Check the date."
        waitFor(note)
        composeRule.onNodeWithText("Doesn't repeat").tap()
        waitFor("Repeats")
        composeRule.onNodeWithText("Repeats").tap()
        composeRule.onNodeWithText("OK").tap()
        composeRule.waitUntilDoesNotExist(hasText(note), TIMEOUT_MS)
    }

    @Test
    fun aSentenceThatDoesNotSayWhatToMake_asksFirst() {
        say("dentist tomorrow at 5")

        waitFor("What should AI Multi make?")
        composeRule.onNodeWithText("“dentist tomorrow at 5”").assertIsDisplayed()
        composeRule.onNodeWithText("Event").tap()

        waitFor("Dentist")
        assertItStartsAndRemindsAtFive()
    }

    @Test
    fun onASpanishPhone_aRequestInSpanishIsUnderstood() {
        say("crea una tarea llamar al banco mañana", Locale.forLanguageTag("es-ES"))

        waitFor("Llamar al banco")
        val tomorrow = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.getDefault()).format(LocalDate.now().plusDays(1))
        composeRule.onNodeWithContentDescription("Due date: $tomorrow").assertExists()
        assertTrue(runBlocking { tasks.observeTasks().first() }.isEmpty())
    }

    /** A recognizer that reports what the test [hear]s. */
    private class TestSpeechToText : SpeechToText {
        @Volatile
        private var session: Channel<SpeechEvent>? = null

        override fun isAvailable() = true

        override fun listen(): Flow<SpeechEvent> = flow {
            val events = Channel<SpeechEvent>(Channel.UNLIMITED)
            session = events
            for (event in events) {
                emit(event)
                if (event is SpeechEvent.Final || event is SpeechEvent.Failed) break
            }
        }

        override fun stop() = Unit

        fun hear(event: SpeechEvent) {
            checkNotNull(session) { "Not listening" }.trySend(event)
        }
    }

    private companion object {
        const val DRAFTS_FILE = "voice-command-home-test"
    }
}

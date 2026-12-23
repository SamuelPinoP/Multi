package com.example.multi

import android.Manifest
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionCollection
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.example.multi.data.AudioPlayer
import com.example.multi.data.AudioRecorder
import com.example.multi.data.EventDatabase
import com.example.multi.data.PrivateAudioFiles
import com.example.multi.data.RecordingEvent
import com.example.multi.data.RecordingException
import com.example.multi.data.RecordingProblem
import com.example.multi.data.RoomNotesRepository
import com.example.multi.data.SpeechEvent
import com.example.multi.data.SpeechToText
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.linkIntent
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Audio notes on a phone (#737), from the notes list's button: recording with
 * its words, the note that opens with its player, Discard, a problem, and the
 * text-only choice of older phones. The microphone and the recognizer are
 * scripted; the notes, their files and the pages are real.
 */
@RunWith(AndroidJUnit4::class)
class AudioNoteTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val folder = File(context.cacheDir, "audio-note-test")
    private lateinit var database: EventDatabase
    private lateinit var repository: RoomNotesRepository
    private val files = PrivateAudioFiles(folder)
    private var recorder = TestAudioRecorder()
    private val speech = TestSpeechToText()

    @Before
    fun setUp() {
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
        folder.deleteRecursively()
        context.getSharedPreferences("audio_notes", Context.MODE_PRIVATE).edit().clear().commit()
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        repository = RoomNotesRepository(database, files, ServiceLocator.provideAttachedFiles(context))
        ServiceLocator.setNotesRepository(repository)
        ServiceLocator.setAudioFiles(files)
        ServiceLocator.setSpeechToText(speech)
        ServiceLocator.setAudioRecorder(recorder)
        ServiceLocator.setAudioPlayer { TestAudioPlayer() }
    }

    @After
    fun tearDown() {
        ServiceLocator.setNotesRepository(null)
        ServiceLocator.setAudioFiles(null)
        ServiceLocator.setSpeechToText(null)
        ServiceLocator.setAudioRecorder(null)
        ServiceLocator.setAudioPlayer(null)
        database.close()
        folder.deleteRecursively()
    }

    private fun openNotes() = ActivityScenario.launch<MainActivity>(linkIntent(context, Screen.Notes))

    private fun waitFor(text: String) = composeRule.waitUntil(TIMEOUT_MS) { shows { onAllNodesWithText(text) } }

    /** Whether [nodes] finds anything, and false while one page has closed and the next hasn't drawn yet. */
    private fun shows(nodes: ComposeTestRule.() -> SemanticsNodeInteractionCollection): Boolean = try {
        composeRule.nodes().fetchSemanticsNodes().isNotEmpty()
    } catch (e: IllegalStateException) {
        false
    }

    /** Opens the recording page from the notes list and starts recording, with the microphone on. */
    private fun startRecording() {
        composeRule.onNodeWithContentDescription("New audio note").performClick()
        waitFor("Record")
        composeRule.onNodeWithText("Record").performClick()
        composeRule.waitUntil(TIMEOUT_MS) { recorder.recording }
        recorder.startMicrophone()
        waitFor("Recording")
    }

    /**
     * Android's Back, as the page in front gets it. Espresso's key press needs the app's window to
     * have the focus, which an emulator doesn't promise, and goes to the keyboard instead while the
     * keyboard is still opening (#796).
     */
    private fun pressBack() = instrumentation.runOnMainSync {
        ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
            .filterIsInstance<ComponentActivity>()
            .single()
            .onBackPressedDispatcher.onBackPressed()
    }

    private fun notes() = runBlocking { repository.getNotes() }

    @Test
    fun anAudioNote_showsItsWords_thenOpensWithItsPlayer_andIsListedAsAudio() {
        openNotes().use {
            startRecording()
            recorder.say("buy milk and eggs")
            waitFor("buy milk and eggs")

            composeRule.onNodeWithText("Stop").performClick()
            composeRule.waitUntil(TIMEOUT_MS) { recorder.stops == 1 }
            recorder.finish()

            // The note opens in the editor, with its player above its words. While the player opens the
            // recording, it has the play button, but no position yet.
            composeRule.waitUntil(TIMEOUT_MS) { shows { onAllNodesWithContentDescription("Position in the recording") } }
            composeRule.onNodeWithContentDescription("Play the recording").assertIsDisplayed()
            composeRule.onNodeWithText("Buy milk and eggs").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Position in the recording")
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "0 seconds of 3 seconds"))

            pressBack()
            waitFor("Audio")
            composeRule.onNodeWithText("Buy milk and eggs").assertIsDisplayed()
        }
        val note = notes().single()
        assertEquals("Buy milk and eggs", note.content)
        assertTrue(files.exists(checkNotNull(note.audioFile)))
    }

    @Test
    fun discard_asksFirst_thenLeavesNoNoteAndNoRecording() {
        openNotes().use {
            startRecording()
            recorder.say("never mind")

            composeRule.onNodeWithText("Discard").performClick()
            composeRule.onNodeWithText("Discard this recording?").assertIsDisplayed()
            composeRule.onNodeWithText("Keep recording").performClick()
            composeRule.onNodeWithText("Recording").assertIsDisplayed()

            composeRule.onNodeWithText("Discard").performClick()
            composeRule.onNode(hasText("Discard") and hasAnyAncestor(isDialog())).performClick()

            waitFor("No notes yet")
            composeRule.waitUntil(TIMEOUT_MS) { folder.list().orEmpty().isEmpty() }
        }
        assertTrue(notes().isEmpty())
        assertEquals(emptyList<String>(), folder.list().orEmpty().toList())
    }

    @Test
    fun aRecordingThatFails_saysWhy_andCanBeTriedAgain() {
        openNotes().use {
            startRecording()

            recorder.fail(RecordingProblem.MICROPHONE)

            waitFor("The microphone didn't work, so nothing was recorded. Try again.")
            composeRule.onNodeWithText("Record").assertIsDisplayed()
            composeRule.waitUntil(TIMEOUT_MS) { folder.list().orEmpty().isEmpty() }
        }
        assertTrue(notes().isEmpty())
        assertEquals(emptyList<String>(), folder.list().orEmpty().toList())
    }

    @Test
    fun onAnOlderPhone_textOnly_makesANoteOfTheWordsWithoutARecording() {
        recorder = TestAudioRecorder(transcribes = false)
        ServiceLocator.setAudioRecorder(recorder)

        openNotes().use {
            composeRule.onNodeWithContentDescription("New audio note").performClick()
            waitFor("Keep audio")
            composeRule.onNodeWithText("Keeps the recording. This phone can't type what's said while it records.")
                .assertIsDisplayed()

            composeRule.onNodeWithText("Text only").performClick()
            composeRule.onNodeWithText("Types what you say as the note's text, and keeps no recording.").assertIsDisplayed()
            composeRule.onNodeWithText("Record").performClick()
            composeRule.waitUntil(TIMEOUT_MS) { speech.listening }
            speech.hear(SpeechEvent.Ready)
            speech.hear(SpeechEvent.Final("call the plumber"))
            waitFor("Listening")
            waitFor("call the plumber")

            composeRule.onNodeWithText("Stop").performClick()
            composeRule.waitUntil(TIMEOUT_MS) { speech.listening }
            speech.hear(SpeechEvent.Final(""))

            waitFor("Call the plumber")
            composeRule.onNodeWithContentDescription("Play the recording").assertDoesNotExist()
        }
        assertNull(notes().single().audioFile)
        assertTrue(recorder.never)
    }

    /** A microphone the test scripts: it reports what the test says, and ends when the test says. */
    private class TestAudioRecorder(private val transcribes: Boolean = true) : AudioRecorder {
        @Volatile
        private var events: Channel<RecordingEvent>? = null

        @Volatile
        var recording = false
            private set

        @Volatile
        var stops = 0
            private set

        /** Whether nothing was ever recorded. */
        @Volatile
        var never = true
            private set

        override fun isAvailable() = true

        override fun transcribesWhileRecording() = transcribes

        override fun record(file: File, transcribe: Boolean): Flow<RecordingEvent> = flow {
            val channel = Channel<RecordingEvent>(Channel.UNLIMITED)
            events = channel
            never = false
            recording = true
            try {
                for (event in channel) emit(event)
            } finally {
                recording = false
            }
        }

        override fun stop() {
            stops++
        }

        fun startMicrophone() = send(RecordingEvent.Started)

        fun say(words: String) = send(RecordingEvent.Words(words))

        fun finish() {
            checkNotNull(events) { "Not recording" }.close()
        }

        fun fail(problem: RecordingProblem) {
            checkNotNull(events) { "Not recording" }.close(RecordingException(problem))
        }

        private fun send(event: RecordingEvent) {
            checkNotNull(events) { "Not recording" }.trySend(event)
        }
    }

    /** A recognizer that reports what the test [hear]s, one session at a time. */
    private class TestSpeechToText : SpeechToText {
        @Volatile
        private var session: Channel<SpeechEvent>? = null

        /** Whether a session is listening and hasn't heard anything yet. */
        val listening: Boolean get() = session != null

        override fun isAvailable() = true

        override fun listen(): Flow<SpeechEvent> = flow {
            val events = Channel<SpeechEvent>(Channel.UNLIMITED)
            session = events
            try {
                for (event in events) {
                    emit(event)
                    if (event is SpeechEvent.Final || event is SpeechEvent.Failed) break
                }
            } finally {
                if (session === events) session = null
            }
        }

        override fun stop() = Unit

        fun hear(event: SpeechEvent) {
            val events = checkNotNull(session) { "Not listening" }
            if (event is SpeechEvent.Final || event is SpeechEvent.Failed) session = null
            events.trySend(event)
        }
    }

    /** A player whose recording is 3 seconds long. */
    private class TestAudioPlayer : AudioPlayer {
        override suspend fun open(file: File): Long = 3_000L
        override fun play() = Unit
        override fun pause() = Unit
        override fun seekTo(millis: Long) = Unit
        override fun position(): Long = 0L
        override fun setOnCompletion(listener: () -> Unit) = Unit
        override fun release() = Unit
    }
}

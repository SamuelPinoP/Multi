package com.example.multi

import android.Manifest
import android.content.Context
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.multi.data.AudioPlayer
import com.example.multi.data.EventDatabase
import com.example.multi.data.PrivateAudioFiles
import com.example.multi.data.RecordingEvent
import com.example.multi.data.RecordingProblem
import com.example.multi.data.RoomNotesRepository
import com.example.multi.data.SpeechError
import com.example.multi.data.SpeechEvent
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.linkIntent
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Voice notes on a phone (#737, #905): a recording with the words as they're
 * said, its note, which has the player over them, Discard, Pause, a call that
 * takes the microphone, words that can't be written, the switch of older
 * phones, the player, and a recording added to a note. The microphone, the
 * recognizer and the player are scripted; the notes, their files and the pages
 * are real.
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
    private val files = PrivateAudioFiles(folder) { 36_400L }
    private var recorder = ScriptedAudioRecorder()
    private val speech = ScriptedSpeech()
    private val player = ScriptedPlayer()

    private val newVoiceNote = hasContentDescription("New voice note")
    private val play = hasContentDescription("Play the recording")
    private val writing = hasText("Writing the words…")
    private val aTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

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
        ServiceLocator.setAudioPlayer { player }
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

    private fun open(screen: Screen) = ActivityScenario.launch<MainActivity>(linkIntent(context, screen))

    /** Whether [node] is there, and false while one page has closed and the next hasn't drawn yet. */
    private fun shows(node: SemanticsMatcher): Boolean = try {
        composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty()
    } catch (e: IllegalStateException) {
        false
    }

    private fun waitFor(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) { shows(node) }

    private fun waitFor(text: String) = waitFor(hasText(text))

    private fun waitUntilGone(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) {
        composeRule.onAllNodes(node).fetchSemanticsNodes().isEmpty()
    }

    private fun tap(node: SemanticsMatcher) {
        waitFor(node)
        composeRule.onNode(node).tap()
    }

    private fun tap(text: String) = tap(hasText(text) and hasClickAction())

    /** Taps [button], which opens the recording page, where it records at once: the tap asked for it. */
    private fun startRecording(button: SemanticsMatcher = newVoiceNote) {
        tap(button)
        composeRule.waitUntil(TIMEOUT_MS) { recorder.isRecording }
        recorder.hear(RecordingEvent.Started)
        waitFor("Recording")
    }

    /** Stops the recording, whose file is then finished. Its last words can still come. */
    private fun stopRecording() {
        tap("Stop and save")
        composeRule.waitUntil(TIMEOUT_MS) { recorder.isStopped }
        recorder.finishFile()
    }

    /** Android's Back, as the page in front gets it: a key press can go to the keyboard instead (#796). */
    private fun pressBack() {
        val activity = activityInFront()
        instrumentation.runOnMainSync { activity.onBackPressedDispatcher.onBackPressed() }
    }

    private fun notes() = runBlocking { repository.getNotes() }

    private fun recordings() = folder.list().orEmpty().toList()

    @Test
    fun aVoiceNote_isSavedAtOnce_getsItsLastWords_andIsListedWithItsLength() {
        open(Screen.Notes).use {
            startRecording()
            recorder.hear(RecordingEvent.Words("buy milk", changing = "and"))
            waitFor("buy milk and…")
            composeRule.onNode(aTab).assertDoesNotExist()

            stopRecording()

            // The sound is safe before its last words are in, and until then the text waits for them.
            waitFor(writing)
            waitFor("Buy milk and")
            assertEquals(listOf("Buy milk and"), notes().map { it.content })
            assertTrue(files.exists(checkNotNull(notes().single().audioFile)))
            recorder.hear(RecordingEvent.Words("buy milk and eggs"))
            recorder.end()
            waitUntilGone(writing)
            waitFor(hasText("Buy milk and eggs") and hasSetTextAction())
            waitFor(play)
            composeRule.onNode(hasContentDescription("Position in the recording"))
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "0 seconds of 36 seconds"))

            pressBack()
            waitFor(hasText("Buy milk and eggs") and hasContentDescription("Voice note, 36 seconds"))
        }
        assertEquals(listOf("Buy milk and eggs"), notes().map { it.content })
    }

    @Test
    fun discard_asksFirst_whenThereIsMoreThanAFewSeconds() {
        open(Screen.Notes).use {
            startRecording()
            tap("Discard")
            waitFor("No notes yet")
            composeRule.waitUntil(TIMEOUT_MS) { !recorder.isRecording && recordings().isEmpty() }

            startRecording()
            recorder.hear(RecordingEvent.Words("never mind"))
            waitFor(hasContentDescription("5 seconds"))
            tap("Discard")
            waitFor("Discard this recording?")
            tap("Keep recording")
            waitUntilGone(isDialog())
            assertTrue(recorder.isRecording)

            tap("Discard")
            tap(hasText("Discard") and hasAnyAncestor(isDialog()) and hasClickAction())
            waitFor("No notes yet")
            composeRule.waitUntil(TIMEOUT_MS) { !recorder.isRecording && recordings().isEmpty() }
        }
        assertTrue(notes().isEmpty())
    }

    @Test
    fun aRecordingThatFails_saysWhy_andCanBeTriedAgain() {
        open(Screen.Notes).use {
            startRecording()

            recorder.fail(RecordingProblem.MICROPHONE)

            waitFor("The microphone didn't work, so nothing was recorded. Try again.")
            composeRule.waitUntil(TIMEOUT_MS) { recordings().isEmpty() }
            startRecording(hasText("Record") and hasClickAction())
        }
        assertEquals(2, recorder.recordings)
        assertTrue(notes().isEmpty())
    }

    @Test
    fun pause_andACallThatTakesTheMicrophone_stopTheTime_andTheRecordingGoesOn() {
        open(Screen.Notes).use {
            startRecording()
            tap("Pause")
            waitFor("Paused")
            assertTrue(recorder.isPaused)
            tap("Resume")
            waitFor("Recording")
            assertFalse(recorder.isPaused)

            // It goes on by itself once the call is over.
            recorder.hear(RecordingEvent.MicrophoneTaken(true))
            waitFor("Waiting for the microphone")
            waitFor("A call or another app is using the microphone. The recording goes on once it’s free.")
            recorder.hear(RecordingEvent.MicrophoneTaken(false))
            waitFor("Recording")

            stopRecording()
            recorder.end()
            waitFor(play)
        }
        assertEquals(1, notes().size)
    }

    /** The page can close while it records: the recording belongs to the app, and its notification brings the page back. */
    @Test
    fun whenTheWordsCantBeWritten_theRecordingGoesOn_andTheNoteSaysSo() {
        open(Screen.Notes).use {
            startRecording()
            recorder.hear(RecordingEvent.WordsStopped(SpeechError.OTHER))
            waitFor("The words stopped, but the recording goes on.")
            pressBack()
            waitFor("No notes yet")
            assertTrue(recorder.isRecording)
            tap(newVoiceNote)
            waitFor("Recording")

            stopRecording()
            recorder.end()
            waitFor("Its words couldn’t be written.")
            composeRule.onNode(play).assertIsDisplayed()

            pressBack()
            waitUntilGone(play)
            tap(hasText("Voice note") and hasClickAction())
            waitFor("Its words couldn’t be written.")
            // A note without words can get some by hand.
            composeRule.onNode(hasText("Start writing…")).assertIsDisplayed()
        }
        assertEquals(1, recorder.recordings)
        assertEquals(listOf(""), notes().map { it.content })
    }

    @Test
    fun onAnOlderPhone_theSwitchComesFirst_andWordsKeepNoSound() {
        recorder = ScriptedAudioRecorder(writes = false)
        ServiceLocator.setAudioRecorder(recorder)
        open(Screen.Notes).use {
            tap(newVoiceNote)
            waitFor("Play it again any time.\nThe words aren’t written.")
            composeRule.onNode(hasText("Sound") and aTab).assertIsSelected()
            assertFalse(recorder.isRecording)

            tap(hasText("Words") and aTab)
            waitFor("Read and correct them any time.\nThe sound isn’t kept.")
            tap("Record")
            composeRule.waitUntil(TIMEOUT_MS) { speech.isListening }
            speech.hear(SpeechEvent.Ready)
            waitFor("Listening")
            speech.hear(SpeechEvent.Partial("call the plumber"))
            waitFor("call the plumber…")
            tap("Stop and save")
            waitFor(hasText("Call the plumber") and hasSetTextAction())
            composeRule.onNode(play).assertDoesNotExist()

            // The next time, the last choice is there, and Sound writes no words.
            pressBack()
            tap(newVoiceNote)
            waitFor(hasText("Words") and aTab)
            composeRule.onNode(hasText("Words") and aTab).assertIsSelected()
            tap(hasText("Sound") and aTab)
            startRecording(hasText("Record") and hasClickAction())
            waitFor("The words aren’t written.")
            stopRecording()
            recorder.end()
            waitFor(play)
            composeRule.onNode(hasText("Its words couldn’t be written.")).assertDoesNotExist()
        }
        assertEquals(listOf(true, false), notes().map { it.audioFile != null })
    }

    @Test
    fun theSound_playsFaster_andGoesOnItsOwn_whileTheWordsStay() {
        val recording = files.create()
        val id = runBlocking { repository.insert(Note(header = "Lisbon", content = "Ask Leo.", audioFile = recording)) }
        open(Screen.Note(id)).use {
            waitFor(play)
            listOf("normal" to 1.5f, "1.5 times" to 2f, "2 times" to 1f).forEach { (speed, next) ->
                tap(hasContentDescription("Speed, $speed") and hasClickAction())
                composeRule.waitUntil(TIMEOUT_MS) { player.speed == next }
            }
            waitFor(hasContentDescription("Speed, normal"))
            tap(play)
            waitFor(hasContentDescription("Pause the recording"))

            tap(hasContentDescription("More for the sound"))
            waitFor("Share the sound")
            composeRule.onNode(hasText("Save the sound")).assertIsDisplayed()
            tap(hasText("Delete the sound") and hasText("The words stay in the note") and hasClickAction())
            tap("Cancel")
            waitUntilGone(isDialog())
            assertTrue(files.exists(recording))

            tap(hasContentDescription("More for the sound"))
            tap(hasText("Delete the sound") and hasText("The words stay in the note") and hasClickAction())
            tap(hasText("Delete the sound") and hasAnyAncestor(isDialog()) and hasClickAction())
            waitUntilGone(hasContentDescription("Pause the recording") or play)
            waitFor(hasText("Voice note") and hasClickAction()) // Another recording can take its place.
            composeRule.onNode(hasText("Ask Leo.") and hasSetTextAction()).assertIsDisplayed()
        }
        val note = notes().single()
        assertNull(note.audioFile)
        assertEquals("Ask Leo.", note.content)
        assertEquals(emptyList<String>(), recordings())
    }

    @Test
    fun voiceNote_insideANote_addsItsSoundAndItsWords_toThatNote() {
        val id = runBlocking { repository.insert(Note(header = "Groceries", content = "Milk")) }
        val voiceNote = hasText("Voice note") and hasClickAction()
        open(Screen.Note(id)).use {
            startRecording(voiceNote)
            tap("Discard")
            waitFor(voiceNote) // Back in the note, which is as it was.

            startRecording(voiceNote)
            recorder.hear(RecordingEvent.Words("and two lemons"))
            waitFor("and two lemons")
            stopRecording()
            recorder.end()

            waitFor(play)
            waitFor(hasText("Milk\n\nAnd two lemons") and hasSetTextAction())
            composeRule.onNode(voiceNote).assertDoesNotExist()
            composeRule.onNode(hasText("Groceries") and hasSetTextAction()).assertIsDisplayed()
        }
        val note = notes().single()
        assertEquals("Milk\n\nAnd two lemons", note.content)
        assertEquals(listOf(note.audioFile), recordings())
    }

    /** A player whose recording is 36 seconds long, and plays as fast as it's told. */
    private class ScriptedPlayer : AudioPlayer {
        @Volatile
        var speed = 0f
            private set

        override suspend fun open(file: File): Long = 36_400L
        override fun play() = Unit
        override fun pause() = Unit
        override fun seekTo(millis: Long) = Unit
        override fun setSpeed(speed: Float) {
            this.speed = speed
        }

        override fun position(): Long = 0L
        override fun setOnCompletion(listener: () -> Unit) = Unit
        override fun release() = Unit
    }
}

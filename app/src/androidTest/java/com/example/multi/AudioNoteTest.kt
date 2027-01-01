package com.example.multi

import android.Manifest
import android.content.Context
import android.text.format.DateFormat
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
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.multi.data.AudioPlayer
import com.example.multi.data.EventDatabase
import com.example.multi.data.ListeningException
import com.example.multi.data.RecordingEvent
import com.example.multi.data.RecordingListener
import com.example.multi.data.RecordingProblem
import com.example.multi.data.RoomNotesRepository
import com.example.multi.data.SpeechError
import com.example.multi.data.SpeechEvent
import com.example.multi.data.attachments.AttachmentEntity
import com.example.multi.data.attachments.ContentPickedFiles
import com.example.multi.data.attachments.FilesStatus
import com.example.multi.data.attachments.PrivateAttachedFiles
import com.example.multi.data.attachments.RecordingWords
import com.example.multi.data.attachments.RoomAttachmentsRepository
import com.example.multi.data.attachments.SmallPreviews
import com.example.multi.data.attachments.WordsEnd
import com.example.multi.data.newUuid
import com.example.multi.di.ServiceLocator
import com.example.multi.testutil.FakeAiMultiFiles
import com.example.multi.testutil.record
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.linkIntent
import com.example.multi.util.timeOfDay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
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

/**
 * Voice notes on a phone (#737, #905): a recording with the words as they're
 * said, its note, which has the player over them, Discard, Pause, a call that
 * takes the microphone, words that can't be written, the switch of older
 * phones, the player, and a recording added to a note, also to one that has
 * one already; the words of a recording that came without them, and one that
 * is still on another device (#907). The microphone, the recognizer and the
 * player are scripted; the notes, their files and the pages are real.
 */
@RunWith(AndroidJUnit4::class)
class AudioNoteTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val folder = File(context.cacheDir, "audio-note-test")
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var database: EventDatabase
    private lateinit var repository: RoomNotesRepository
    private val files = PrivateAttachedFiles(folder) { Long.MAX_VALUE }
    private val aiMulti = FakeAiMultiFiles()
    private var recorder = ScriptedAudioRecorder()
    private val speech = ScriptedSpeech()
    private val listener = ScriptedListener()
    private val player = ScriptedPlayer()

    private val newVoiceNote = hasContentDescription("New voice note")
    private val voiceNote = hasText("Voice note") and hasClickAction()
    private val play = hasContentDescription("Play the recording")
    private val pause = hasContentDescription("Pause the recording")
    private val writing = hasText("Writing the words…")
    private val writeTheWords = hasText("Write the words") and hasClickAction()
    private val aTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    @Before
    fun setUp() {
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
        folder.deleteRecursively()
        context.getSharedPreferences("audio_notes", Context.MODE_PRIVATE).edit().clear().commit()
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        repository = RoomNotesRepository(database, files)
        ServiceLocator.setAttachedFiles(files)
        ServiceLocator.setAiMultiFiles(aiMulti) // The app's own deletes the files that aren't in the app's own database.
        ServiceLocator.setAttachmentsRepository(
            RoomAttachmentsRepository(database, files, ContentPickedFiles(context), SmallPreviews(), aiMulti, background)
        )
        ServiceLocator.setNotesRepository(repository)
        ServiceLocator.setSpeechToText(speech)
        ServiceLocator.setAudioRecorder(recorder)
        ServiceLocator.setRecordingListener(listener)
        ServiceLocator.setAudioPlayer { player }
    }

    @After
    fun tearDown() {
        ServiceLocator.reset()
        background.cancel()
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

    /** Makes a note with this title and text, and with a recording on it. */
    private fun insertVoiceNote(header: String, content: String = "", end: WordsEnd = WordsEnd.ALL_IN): Long = runBlocking {
        repository.insert(Note(header = header, content = content)).also { repository.record(files, on = it, end = end) }
    }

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
            assertEquals(1, recordings().size)
            assertTrue(notes().single().run { hasRecording && isWriting })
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
            tap(voiceNote)
            waitFor("Its words couldn’t be written.")
            // A note without words can get some by hand.
            composeRule.onNode(hasText("Start writing")).assertIsDisplayed()
        }
        assertEquals(1, recorder.recordings)
        assertEquals("AI Multi keeps no note without a title or a text", listOf("Voice note" to ""), notes().map { it.header to it.content })
    }

    @Test
    fun onAnOlderPhone_theSwitchComesFirst_andWordsKeepNoSound() {
        recorder = ScriptedAudioRecorder(writes = false)
        listener.isThere = false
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
            waitFor("Its words aren’t written. They can be written on the web or on a newer phone.")
            composeRule.onNode(writeTheWords).assertDoesNotExist()
        }
        assertEquals(listOf(true, false), notes().map { it.hasRecording })
    }

    @Test
    fun theSound_playsFaster_andGoesOnItsOwn_whileTheWordsStay() {
        val id = insertVoiceNote("Lisbon", "Ask Leo.")
        open(Screen.Note(id)).use {
            waitFor(play)
            listOf("normal" to 1.5f, "1.5 times" to 2f, "2 times" to 1f).forEach { (speed, next) ->
                tap(hasContentDescription("Speed, $speed") and hasClickAction())
                composeRule.waitUntil(TIMEOUT_MS) { player.speed == next }
            }
            waitFor(hasContentDescription("Speed, normal"))
            tap(play)
            waitFor(pause)

            tap(hasContentDescription("More for the sound"))
            waitFor("Share the sound")
            composeRule.onNode(hasText("Save the sound")).assertIsDisplayed()
            tap(hasText("Delete the sound") and hasText("The words stay in the note") and hasClickAction())
            tap("Cancel")
            waitUntilGone(isDialog())
            assertEquals(1, recordings().size)

            tap(hasContentDescription("More for the sound"))
            tap(hasText("Delete the sound") and hasText("The words stay in the note") and hasClickAction())
            tap(hasText("Delete the sound") and hasAnyAncestor(isDialog()) and hasClickAction())
            waitUntilGone(pause or play)
            composeRule.onNode(hasText("Ask Leo.") and hasSetTextAction()).assertIsDisplayed()
            // What keeps the files in step with AI Multi, which is made up here, deletes it from the phone.
            composeRule.waitUntil(TIMEOUT_MS) { "changed" in aiMulti.asked }
        }
        assertEquals(listOf("Ask Leo." to false), notes().map { it.content to it.hasRecording })
    }

    @Test
    fun voiceNote_insideANote_addsItsSoundAndItsWords_toThatNote() {
        val id = runBlocking { repository.insert(Note(header = "Groceries", content = "Milk")) }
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
            composeRule.onNode(hasText("Groceries") and hasSetTextAction()).assertIsDisplayed()
        }
        assertEquals(listOf("Milk\n\nAnd two lemons" to true), notes().map { it.content to it.hasRecording })
        assertEquals(1, recordings().size)
    }

    /** What each player and the words of the second recording say of when it was made, and that one plays at a time (#907). */
    @Test
    fun aSecondRecording_hasAPlayerOfItsOwn_andItsNameOverItsWords() {
        val id = insertVoiceNote("Trip", "Pack the bags.")
        fun name(number: Int, at: Long) = hasText("Recording $number · ${timeOfDay(at, DateFormat.is24HourFormat(context))}")
        open(Screen.Note(id)).use {
            waitFor(play)
            composeRule.onNode(hasText("Recording 1", substring = true)).assertDoesNotExist()

            startRecording(voiceNote)
            recorder.hear(RecordingEvent.Words("ask Leo"))
            waitFor("ask Leo")
            stopRecording()
            recorder.end()

            composeRule.waitUntil(TIMEOUT_MS) { composeRule.onAllNodes(play).fetchSemanticsNodes().size == 2 }
            val made = runBlocking { database.attachmentDao().getRecordingsOf(checkNotNull(repository.filesOf(id)).uuid) }.map { it.recordedAt!! }
            // The one there was is from later than now, so the new one is before it, with the number that its name says.
            val new = made.min()
            waitFor(name(2, new))
            waitFor(hasText("Pack the bags.\n\nRecording 2, ${timeOfDay(new, is24Hour = false)}\nAsk Leo") and hasSetTextAction())

            fun playing() = composeRule.onAllNodes(play or pause).fetchSemanticsNodes()
                .map { it.config[SemanticsProperties.ContentDescription].single().startsWith("Pause") }
            composeRule.onAllNodes(play or pause)[0].performScrollTo().tap()
            composeRule.waitUntil(TIMEOUT_MS) { playing() == listOf(true, false) }
            composeRule.onAllNodes(play or pause)[1].performScrollTo().tap()
            composeRule.waitUntil(TIMEOUT_MS) { playing() == listOf(false, true) }
        }
    }

    /** One that was made in a phone's browser, say, which writes none (#907). */
    @Test
    fun writeTheWords_putsThemInTheNote_orSaysWhyNot() {
        val id = insertVoiceNote("Ideas", end = WordsEnd.NOT_ASKED)
        open(Screen.Note(id)).use {
            waitFor("Its words aren’t written.")
            tap(writeTheWords)
            waitFor(writing)
            composeRule.onNode(writeTheWords).assertDoesNotExist()
            // Lines stand there for the words that come.
            composeRule.onNodeWithText("Start writing").assertDoesNotExist()
            listener.fail()
            waitFor("Its words couldn’t be written.")

            tap(writeTheWords)
            waitFor(writing)
            listener.hear("ask Leo about the apartment")
            waitFor(hasText("Ask Leo about the apartment") and hasSetTextAction())
            waitUntilGone(writing)
            composeRule.onNode(writeTheWords).assertDoesNotExist()
            composeRule.onNode(play).assertIsDisplayed()
        }
        assertEquals(listOf("Ideas" to "Ask Leo about the apartment"), notes().map { it.header to it.content })
        assertTrue("AI Multi hears of it", "changed" in aiMulti.asked)
    }

    /** Its player would stay, over a sound that isn't there any more. */
    @Test
    fun aSoundThatAnotherDeviceDeletes_leavesThePage_alsoAfterThisPhoneWroteItsWords() {
        val id = insertVoiceNote("Ideas", end = WordsEnd.NOT_ASKED)
        open(Screen.Note(id)).use {
            tap(writeTheWords)
            waitFor(writing)
            listener.hear("ask Leo about the apartment")
            waitUntilGone(writing)
            waitFor(hasText("Ask Leo about the apartment") and hasSetTextAction())

            val recording = recordings().single()
            runBlocking { database.attachmentDao().forget(recording) }
            files.delete(recording)
            waitUntilGone(play)
        }
    }

    @Test
    fun aRecordingInWhichNothingIsHeard_saysSo_andStays() {
        val id = insertVoiceNote("Ideas", end = WordsEnd.NOT_ASKED)
        open(Screen.Note(id)).use {
            tap(writeTheWords)
            waitFor(writing)
            listener.hear("")
            waitFor("No words were heard in it.")
            composeRule.onNode(writeTheWords).assertDoesNotExist()
            composeRule.onNode(play).assertIsDisplayed()
        }
        assertEquals(listOf("Ideas" to ""), notes().map { it.header to it.content })
    }

    /** As a recording of more than 10 MB, which is about 40 minutes of it. */
    @Test
    fun aRecordingThatAiMultiDidntTake_saysWhy_andCanGoAgain() {
        val id = insertVoiceNote("Ideas", "Ask Leo.")
        val recording = recordings().single()
        val why = "“Voice note.m4a” is 12 MB. It can be up to 10 MB."
        runBlocking { database.attachmentDao().setProblem(recording, why) }
        open(Screen.Note(id)).use {
            waitFor(why)
            composeRule.onNode(play).assertIsDisplayed()
            tap(hasContentDescription("More for the sound"))
            tap("Try again")
            waitUntilGone(hasText(why))
            composeRule.onNode(play).assertIsDisplayed()
        }
        assertTrue("It goes to AI Multi again", "changed" in aiMulti.asked)
    }

    /** It was made on another device, and its sound hasn't come yet (#907). */
    @Test
    fun aRecordingThatIsntHere_hasAButtonThatGetsIt_andThenItPlays() {
        val id = runBlocking { repository.insert(Note(header = "Ideas", content = "Ask Leo.")) }
        val recording = newUuid()
        runBlocking {
            database.attachmentDao().save(
                listOf(
                    AttachmentEntity(
                        uuid = recording, kind = "note", itemUuid = checkNotNull(repository.filesOf(id)).uuid, position = 0, name = "Voice note.webm",
                        type = "audio/webm", size = 5, checksum = "c0ffee", attached = true, recordedAt = 1_766_000_000_000L,
                        recordingSeconds = 24, recordingWords = RecordingWords.WRITTEN,
                    )
                )
            )
        }
        open(Screen.Note(id)).use {
            waitFor("Not on this phone yet. Tap to get it")
            composeRule.onNode(play).assertDoesNotExist()
            tap(hasContentDescription("Get the recording"))
            composeRule.waitUntil(TIMEOUT_MS) { "get $recording" in aiMulti.asked }
            aiMulti.status.value = FilesStatus(coming = mapOf(recording to 0.45f))
            waitFor("Getting the recording… 45%")

            files.start(recording).writeText("sound")
            files.finish(recording)
            aiMulti.status.value = FilesStatus()
            waitFor(play)
        }
    }

    /** A recording is one of the 20 files that a note can have, so it's said before anything is recorded (#907). */
    @Test
    fun aFullNote_hasNoRoomForAnotherRecording() {
        val id = insertVoiceNote("Ideas", "Ask Leo.")
        runBlocking {
            val note = checkNotNull(repository.filesOf(id)).uuid
            repeat(19) {
                val file = newUuid()
                files.start(file).writeText("$it")
                files.finish(file)
                database.attachmentDao().add(
                    AttachmentEntity(
                        uuid = file, kind = "note", itemUuid = note, position = 0, name = "$it.txt", type = "text/plain", size = 1, checksum = "c0ffee",
                    )
                )
            }
        }
        open(Screen.Note(id)).use {
            waitFor(hasText("18.txt"))
            tap(voiceNote)
            composeRule.waitForIdle()
            composeRule.onNode(hasText("Ask Leo.") and hasSetTextAction()).assertExists()
            assertEquals("The page to record on didn't open", 0, recorder.recordings)
        }
        assertEquals(20, recordings().size)
    }

    /** Listens to a recording for as long as the test takes to say what is in it. */
    private class ScriptedListener : RecordingListener {
        @Volatile
        var isThere = true
        private val heard = Channel<String?>(Channel.UNLIMITED)

        fun hear(words: String) {
            heard.trySend(words)
        }

        fun fail() {
            heard.trySend(null)
        }

        override fun isAvailable() = isThere

        override suspend fun listenTo(recording: File): String = heard.receive() ?: throw ListeningException("The words stopped")
    }

    /** A player whose recordings are 36 seconds long, and play as fast as it's told. */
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

package com.example.multi.data

import com.example.multi.Note
import com.example.multi.TrashedNote
import com.example.multi.testutil.FakeAudioFiles
import com.example.multi.testutil.FakeAudioRecorder
import com.example.multi.testutil.FakeNotesRepository
import com.example.multi.testutil.FakeSpeechToText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Making an audio note with a fake recorder and recognizer: what the page
 * sees while it records, the note it saves, and that a recording discarded or
 * failed leaves no file and no note.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AudioNoteRecorderTest {

    private val recorder = FakeAudioRecorder()
    private val speech = FakeSpeechToText()
    private val files = FakeAudioFiles()
    private val notes = FakeNotesRepository()
    private var foregroundStarts = 0

    private fun TestScope.audioNotes(
        recorder: AudioRecorder = this@AudioNoteRecorderTest.recorder,
        speech: SpeechToText = this@AudioNoteRecorderTest.speech,
        notes: NotesRepository = this@AudioNoteRecorderTest.notes,
    ) = AudioNoteRecorder(
        recorder = recorder,
        speech = speech,
        files = files,
        notes = notes,
        foreground = { foregroundStarts++ },
        // Not the test's background scope, whose work advanceUntilIdle doesn't wait for.
        scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)),
        ioDispatcher = StandardTestDispatcher(testScheduler),
        clock = { testScheduler.currentTime },
        now = { NOW },
    )

    @Test
    fun theWaysToMakeANote_dependOnThePhone() = runTest {
        assertEquals(listOf(RecordingMode.AUDIO_AND_TEXT), audioNotes().modes)
        assertEquals(
            listOf(RecordingMode.AUDIO, RecordingMode.TEXT),
            audioNotes(recorder = FakeAudioRecorder(transcribes = false)).modes,
        )
        assertEquals(
            listOf(RecordingMode.AUDIO),
            audioNotes(recorder = FakeAudioRecorder(transcribes = false), speech = FakeSpeechToText(available = false)).modes,
        )
        assertEquals(emptyList<RecordingMode>(), audioNotes(recorder = FakeAudioRecorder(available = false)).modes)
    }

    @Test
    fun leftovers_areDeleted_andTheRecordingsOfNotesInUseOrInTheTrashKept() = runTest {
        val notes = FakeNotesRepository(
            initial = listOf(Note(id = 1, header = "In use", content = "", audioFile = "in-use.m4a")),
            initialTrash = listOf(TrashedNote(id = 2, header = "Trashed", content = "", created = 0, audioFile = "in-trash.m4a")),
        )
        files.names += listOf("in-use.m4a", "left-over.m4a", "in-trash.m4a")

        audioNotes(notes = notes).deleteLeftovers()
        advanceUntilIdle()

        assertEquals(listOf("left-over.m4a"), files.deleted)
        assertEquals(setOf("in-use.m4a", "in-trash.m4a"), files.names)
    }

    @Test
    fun aNoteStartedWhileLeftoversGo_waitsForThem_andKeepsItsRecording() = runTest {
        files.names += "left-over.m4a"
        val audio = audioNotes()

        audio.deleteLeftovers()
        audio.start(RecordingMode.AUDIO_AND_TEXT)
        advanceUntilIdle()

        assertEquals(listOf("left-over.m4a"), files.deleted)
        assertEquals(setOf("recording-1.m4a"), files.names)
        assertEquals(listOf(File("recordings", "recording-1.m4a") to true), recorder.recordings)
    }

    @Test
    fun leftovers_stayWhileANoteRecords() = runTest {
        val audio = audioNotes()
        audio.start(RecordingMode.AUDIO_AND_TEXT)
        runCurrent()

        audio.deleteLeftovers()
        advanceUntilIdle()

        assertTrue(files.deleted.isEmpty())
        assertEquals(setOf("recording-1.m4a"), files.names)
    }

    @Test
    fun aRecording_showsItsTimeAndWords_thenIsSavedWithTheWordsAsItsText() = runTest {
        val audio = audioNotes()

        audio.start(RecordingMode.AUDIO_AND_TEXT)
        runCurrent()

        assertEquals(1, foregroundStarts)
        assertEquals(listOf(File("recordings", "recording-1.m4a") to true), recorder.recordings)
        assertEquals(AudioNoteState.Recording(RecordingMode.AUDIO_AND_TEXT), audio.state.value)

        advanceTimeBy(300)
        recorder.startMicrophone()
        runCurrent()
        val startedAt = testScheduler.currentTime
        assertEquals(AudioNoteState.Recording(RecordingMode.AUDIO_AND_TEXT, startedAt = startedAt), audio.state.value)
        assertEquals(0L, audio.elapsedMillis())

        advanceTimeBy(4_000)
        recorder.say("buy milk")
        runCurrent()
        assertEquals("buy milk", (audio.state.value as AudioNoteState.Recording).transcript)
        assertEquals(4_000L, audio.elapsedMillis())

        audio.stop()
        assertEquals(1, recorder.stops)
        assertEquals(AudioNoteState.Saving(RecordingMode.AUDIO_AND_TEXT, 4_000L, "buy milk"), audio.state.value)

        // The last words come in after Stop, before the file is done.
        recorder.say("buy milk. and eggs")
        runCurrent()
        assertEquals("buy milk. and eggs", (audio.state.value as AudioNoteState.Saving).transcript)

        recorder.finish()
        advanceUntilIdle()

        val saved = (audio.state.value as AudioNoteState.Saved).note
        assertEquals("", saved.header)
        assertEquals("Buy milk. And eggs", saved.content)
        assertEquals("recording-1.m4a", saved.audioFile)
        assertEquals(NOW, saved.created)
        assertEquals(listOf(saved), notes.currentNotes)
        assertEquals(setOf("recording-1.m4a"), files.names)
        assertTrue(files.deleted.isEmpty())

        audio.acknowledge()
        assertEquals(AudioNoteState.Idle, audio.state.value)
    }

    @Test
    fun aNoteIsBeingMade_fromRecordUntilItIsSaved() = runTest {
        val audio = audioNotes()
        assertFalse(audio.isMakingNote)

        audio.start(RecordingMode.AUDIO_AND_TEXT)
        runCurrent()
        assertTrue(audio.isMakingNote)

        recorder.startMicrophone()
        audio.stop()
        assertTrue(audio.isMakingNote)

        recorder.finish()
        advanceUntilIdle()
        assertTrue(audio.state.value is AudioNoteState.Saved)
        assertFalse(audio.isMakingNote)
    }

    @Test
    fun keepingOnlyTheAudio_recordsWithoutWords_andSavesANoteWithNoText() = runTest {
        val audio = audioNotes(recorder = recorder)

        audio.start(RecordingMode.AUDIO)
        runCurrent()
        recorder.startMicrophone()
        audio.stop()
        recorder.finish()
        advanceUntilIdle()

        assertEquals(listOf(File("recordings", "recording-1.m4a") to false), recorder.recordings)
        val saved = (audio.state.value as AudioNoteState.Saved).note
        assertEquals("", saved.content)
        assertEquals("recording-1.m4a", saved.audioFile)
    }

    @Test
    fun wordsThatStop_sayWhy_whileTheRecordingGoesOn() = runTest {
        val audio = audioNotes()
        audio.start(RecordingMode.AUDIO_AND_TEXT)
        runCurrent()
        recorder.startMicrophone()
        recorder.say("first words")
        recorder.stopWords(SpeechError.NO_CONNECTION)
        runCurrent()

        val recording = audio.state.value as AudioNoteState.Recording
        assertEquals("first words", recording.transcript)
        assertEquals(SpeechError.NO_CONNECTION, recording.wordsStopped)

        audio.stop()
        recorder.finish()
        advanceUntilIdle()

        assertEquals("First words", (audio.state.value as AudioNoteState.Saved).note.content)
    }

    @Test
    fun discard_stopsRecording_andLeavesNoFileAndNoNote() = runTest {
        val audio = audioNotes()
        audio.start(RecordingMode.AUDIO_AND_TEXT)
        runCurrent()
        recorder.startMicrophone()
        recorder.say("never mind")
        runCurrent()

        audio.discard()
        advanceUntilIdle()

        assertEquals(AudioNoteState.Idle, audio.state.value)
        assertFalse(recorder.recording)
        assertEquals(listOf("recording-1.m4a"), files.deleted)
        assertTrue(files.names.isEmpty())
        assertTrue(notes.currentNotes.isEmpty())
    }

    @Test
    fun aRecordingThatFails_saysWhy_andLeavesNoFileAndNoNote() = runTest {
        val audio = audioNotes()
        audio.start(RecordingMode.AUDIO_AND_TEXT)
        runCurrent()

        recorder.fail(RecordingProblem.MICROPHONE)
        advanceUntilIdle()

        assertEquals(AudioNoteState.Failed(problem = RecordingProblem.MICROPHONE), audio.state.value)
        assertEquals(listOf("recording-1.m4a"), files.deleted)
        assertTrue(notes.currentNotes.isEmpty())

        audio.acknowledge()
        assertEquals(AudioNoteState.Idle, audio.state.value)
    }

    @Test
    fun aRecordingTooShortToKeep_saysSo() = runTest {
        val audio = audioNotes()
        audio.start(RecordingMode.AUDIO)
        runCurrent()
        audio.stop()

        recorder.fail(RecordingProblem.TOO_SHORT)
        advanceUntilIdle()

        assertEquals(AudioNoteState.Failed(problem = RecordingProblem.TOO_SHORT), audio.state.value)
        assertTrue(files.names.isEmpty())
    }

    @Test
    fun aRecordingWithNowhereToGo_failsBeforeRecording() = runTest {
        files.failCreate = true
        val audio = audioNotes()

        audio.start(RecordingMode.AUDIO_AND_TEXT)
        advanceUntilIdle()

        assertEquals(AudioNoteState.Failed(problem = RecordingProblem.FILE), audio.state.value)
        assertTrue(recorder.recordings.isEmpty())
    }

    @Test
    fun aNoteThatCantBeSaved_deletesItsRecording() = runTest {
        val audio = audioNotes()
        audio.start(RecordingMode.AUDIO_AND_TEXT)
        runCurrent()
        recorder.say("lost words")
        audio.stop()
        notes.failWrites = true

        recorder.finish()
        advanceUntilIdle()

        assertEquals(AudioNoteState.Failed(), audio.state.value)
        assertEquals(listOf("recording-1.m4a"), files.deleted)
    }

    @Test
    fun startingAgain_whileRecordingOrSaving_doesNothing() = runTest {
        val audio = audioNotes()
        audio.start(RecordingMode.AUDIO_AND_TEXT)
        runCurrent()
        audio.start(RecordingMode.AUDIO_AND_TEXT)
        runCurrent()
        audio.stop()
        audio.start(RecordingMode.AUDIO_AND_TEXT)
        runCurrent()

        assertEquals(1, recorder.recordings.size)
        assertEquals(1, foregroundStarts)
        assertTrue(audio.state.value is AudioNoteState.Saving)

        // Neither stop nor discard does anything once saving.
        audio.stop()
        audio.discard()
        assertEquals(1, recorder.stops)
        assertTrue(audio.state.value is AudioNoteState.Saving)
    }

    @Test
    fun textOnly_listensAgainAfterEachPause_andSavesTheWordsWithoutARecording() = runTest {
        val audio = audioNotes(recorder = FakeAudioRecorder(transcribes = false))
        audio.start(RecordingMode.TEXT)
        runCurrent()

        assertEquals(1, speech.listens)
        speech.hear(SpeechEvent.Ready)
        speech.hear(SpeechEvent.Partial("buy"))
        speech.hear(SpeechEvent.Level(0.5f)) // How loud it is changes nothing here.
        runCurrent()
        val listening = audio.state.value as AudioNoteState.Recording
        assertEquals(testScheduler.currentTime, listening.startedAt)
        assertEquals("buy", listening.transcript)

        speech.hear(SpeechEvent.Final("buy milk."))
        runCurrent()
        assertEquals(2, speech.listens)
        speech.hear(SpeechEvent.Failed(SpeechError.NOTHING_HEARD))
        runCurrent()
        assertEquals(3, speech.listens)
        speech.hear(SpeechEvent.Partial("and eggs"))
        runCurrent()
        assertEquals("buy milk. and eggs", (audio.state.value as AudioNoteState.Recording).transcript)

        audio.stop()
        assertEquals(1, speech.stops)
        speech.hear(SpeechEvent.Final("and eggs"))
        advanceUntilIdle()

        assertEquals(3, speech.listens)
        val saved = (audio.state.value as AudioNoteState.Saved).note
        assertEquals("Buy milk. And eggs", saved.content)
        assertNull(saved.audioFile)
        assertTrue(files.names.isEmpty())
        assertEquals(1, foregroundStarts)
    }

    @Test
    fun textOnly_thatHeardNothing_savesNoNote() = runTest {
        val audio = audioNotes()
        audio.start(RecordingMode.TEXT)
        runCurrent()
        audio.stop()
        speech.hear(SpeechEvent.Failed(SpeechError.NOTHING_HEARD))
        advanceUntilIdle()

        assertEquals(AudioNoteState.Failed(speechError = SpeechError.NOTHING_HEARD), audio.state.value)
        assertTrue(notes.currentNotes.isEmpty())
    }

    @Test
    fun textOnly_stopsAtAProblem_andKeepsWhatWasSaid() = runTest {
        val audio = audioNotes()
        audio.start(RecordingMode.TEXT)
        runCurrent()
        speech.hear(SpeechEvent.Final("call the plumber"))
        runCurrent()

        speech.hear(SpeechEvent.Failed(SpeechError.NO_CONNECTION))
        advanceUntilIdle()

        assertEquals(2, speech.listens)
        assertEquals("Call the plumber", (audio.state.value as AudioNoteState.Saved).note.content)
    }

    @Test
    fun textOnly_withARecognizerThatGoesAway_saysSo() = runTest {
        val audio = audioNotes()
        audio.start(RecordingMode.TEXT)
        runCurrent()

        speech.closeWithoutResult()
        advanceUntilIdle()

        assertEquals(AudioNoteState.Failed(speechError = SpeechError.OTHER), audio.state.value)
        assertEquals(1, speech.listens)
    }

    @Test
    fun textOnly_discarded_savesNothing() = runTest {
        val audio = audioNotes()
        audio.start(RecordingMode.TEXT)
        runCurrent()
        speech.hear(SpeechEvent.Final("never mind"))
        runCurrent()

        audio.discard()
        advanceUntilIdle()

        assertEquals(AudioNoteState.Idle, audio.state.value)
        assertFalse(speech.listening)
        assertTrue(notes.currentNotes.isEmpty())
    }

    private companion object {
        const val NOW = 1_765_000_000_000L
    }
}

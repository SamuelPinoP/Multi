package com.example.multi.data

import com.example.multi.Note
import com.example.multi.data.attachments.NewRecording
import com.example.multi.data.attachments.PrivateAttachedFiles
import com.example.multi.data.attachments.WordsEnd
import com.example.multi.testutil.FakeAudioNotePreferences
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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Making a voice note with a fake recorder and recognizer: what the page
 * sees while it records, the note it saves, and that a recording discarded or
 * failed leaves no file and no note.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AudioNoteRecorderTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val recorder = FakeAudioRecorder()
    private val speech = FakeSpeechToText()
    private val files by lazy { PrivateAttachedFiles(folder.root) }
    private val notes = FakeNotesRepository(now = { NOW })
    private val preferences = FakeAudioNotePreferences()
    private var foregroundStarts = 0

    /** How often it said that there's something for the person's other devices. */
    private var finished = 0

    /** The uuid of the recording that was started at this [index]. */
    private fun recorded(index: Int = 0): String = recorder.recordings[index].first.name.substringBefore('.')

    /** Everything on the phone's storage, also what isn't finished. */
    private fun stored(): List<String> = folder.root.list().orEmpty().toList()

    private fun TestScope.audioNotes(
        recorder: AudioRecorder = this@AudioNoteRecorderTest.recorder,
        speech: SpeechToText = this@AudioNoteRecorderTest.speech,
        notes: NotesRepository = this@AudioNoteRecorderTest.notes,
        files: PrivateAttachedFiles = this@AudioNoteRecorderTest.files,
    ) = AudioNoteRecorder(
        recorder = recorder,
        speech = speech,
        files = files,
        notes = notes,
        preferences = preferences,
        foreground = { foregroundStarts++ },
        // Not the test's background scope, whose work advanceUntilIdle doesn't wait for.
        scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)),
        ioDispatcher = StandardTestDispatcher(testScheduler),
        clock = { testScheduler.currentTime },
        now = { NOW + testScheduler.currentTime },
        onFinished = { finished++ },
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

    // What the last run of the app left (#907).

    @Test
    fun whatTheLastRunLeftUnfinished_isFinishedAtTheNextStart_andCanGoToTheOtherDevicesThen() = runTest {
        preferences.withoutWords = setOf("a.m4a")
        notes.hadUnfinished = true
        val audio = audioNotes()

        audio.finishLeftovers()
        audio.finishLeftovers()
        advanceUntilIdle()

        assertEquals("Once, with what this phone knew of the words", listOf(setOf("a.m4a") to true), notes.finishes)
        assertEquals("The notes' files know it now", emptySet<String>(), preferences.withoutWords)
        assertEquals(1, finished)
    }

    @Test
    fun withNothingUnfinished_nobodyIsTold() = runTest {
        audioNotes(recorder = FakeAudioRecorder(transcribes = false)).finishLeftovers()
        advanceUntilIdle()

        assertEquals(listOf(emptySet<String>() to false), notes.finishes)
        assertEquals(0, finished)
    }

    @Test
    fun whatCantBeFinishedNow_keepsWhatThePhoneKnewOfItsWords_forTheNextStart() = runTest {
        preferences.withoutWords = setOf("a.m4a")
        notes.failWrites = true

        audioNotes().finishLeftovers()
        advanceUntilIdle()

        assertEquals(setOf("a.m4a"), preferences.withoutWords)
        assertEquals(0, finished)
    }

    @Test
    fun aNoteStartedMeanwhile_waitsForThat() = runTest {
        val audio = audioNotes()

        audio.finishLeftovers()
        audio.start(RecordingMode.AUDIO_AND_TEXT)
        runCurrent()
        assertTrue(recorder.recordings.isEmpty())
        advanceUntilIdle()

        assertEquals(1, notes.finishes.size)
        assertEquals(listOf(true), recorder.recordings.map { it.second })
    }

    @Test
    fun whileANoteRecords_nothingIsFinished() = runTest {
        val audio = audioNotes()
        audio.start(RecordingMode.AUDIO_AND_TEXT)
        runCurrent()

        audio.finishLeftovers()
        advanceUntilIdle()

        assertTrue(notes.finishes.isEmpty())
    }

    @Test
    fun aRecording_showsItsTimeAndWords_thenIsSavedWithTheWordsAsItsText() = runTest {
        val audio = audioNotes()

        audio.start(RecordingMode.AUDIO_AND_TEXT)
        runCurrent()

        assertEquals(1, foregroundStarts)
        assertEquals(listOf(true), recorder.recordings.map { it.second })
        assertTrue("It isn't among the files until all of it is there", files.isStarted(recorded()) && files.list().isEmpty())
        assertEquals(AudioNoteState.Recording(RecordingMode.AUDIO_AND_TEXT), audio.state.value)

        advanceTimeBy(300)
        recorder.startMicrophone()
        runCurrent()
        val startedAt = testScheduler.currentTime
        assertEquals(AudioNoteState.Recording(RecordingMode.AUDIO_AND_TEXT, runningSince = startedAt), audio.state.value)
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
        assertEquals(4L, saved.recordingSeconds)
        assertEquals(listOf(saved.copy(isWriting = false)), notes.currentNotes)
        assertEquals("Made when the microphone came on", NewRecording(recorded(), 4, NOW + startedAt), notes.recordings[recorded()])
        assertEquals(setOf(recorded()), files.list())
        assertEquals(1, finished)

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

        assertEquals(listOf(false), recorder.recordings.map { it.second })
        val saved = (audio.state.value as AudioNoteState.Saved).note
        assertEquals("", saved.content)
        assertTrue(saved.hasRecording)
        assertEquals("Nobody couldn't write them", WordsEnd.NOT_ASKED, notes.wordsEnds[recorded()])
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
        assertEquals(emptyList<String>(), stored())
        assertTrue(notes.currentNotes.isEmpty())
        assertEquals(0, finished)
    }

    @Test
    fun aRecordingThatFails_saysWhy_andLeavesNoFileAndNoNote() = runTest {
        val audio = audioNotes()
        audio.start(RecordingMode.AUDIO_AND_TEXT)
        runCurrent()

        recorder.fail(RecordingProblem.MICROPHONE)
        advanceUntilIdle()

        assertEquals(AudioNoteState.Failed(problem = RecordingProblem.MICROPHONE), audio.state.value)
        assertEquals(emptyList<String>(), stored())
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
        assertEquals(emptyList<String>(), stored())
    }

    @Test
    fun aRecordingWithNowhereToGo_failsBeforeRecording() = runTest {
        val audio = audioNotes(files = PrivateAttachedFiles(folder.newFile("not a folder")))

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
        assertEquals(emptyList<String>(), stored())
        assertTrue(audio.writing.value.isEmpty())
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
        speech.hear(SpeechEvent.Level(0.5f))
        runCurrent()
        assertEquals(0.5f, audio.level.value)
        val listening = audio.state.value as AudioNoteState.Recording
        assertEquals(testScheduler.currentTime, listening.runningSince)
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
        assertFalse(saved.hasRecording)
        assertEquals(emptyList<String>(), stored())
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

    // The sound comes first, then its last words (#905).

    /** Records "Buy milk" for four seconds and stops: the file isn't finished yet. */
    private fun TestScope.recordAndStop(audio: AudioNoteRecorder, noteId: Long? = null, before: String = "") {
        audio.start(audio.modes.first(), before = before, noteId = noteId)
        runCurrent()
        recorder.startMicrophone()
        runCurrent()
        advanceTimeBy(4_000)
        recorder.say("buy milk")
        runCurrent()
        audio.stop()
    }

    @Test
    fun theSound_isSavedAsSoonAsItsFileIs_andTheLastWordsJoinIt() = runTest {
        val audio = audioNotes()
        recordAndStop(audio)
        assertTrue(notes.currentNotes.isEmpty())

        recorder.finishFile()
        advanceUntilIdle()

        val saved = (audio.state.value as AudioNoteState.Saved).note
        assertEquals("Buy milk" to 4L, saved.content to saved.recordingSeconds)
        assertTrue(saved.isWriting)
        assertEquals(listOf(saved), notes.currentNotes)
        assertEquals(setOf(recorded()), files.list())
        assertFalse(audio.isMakingNote)
        assertEquals("The app has to stay a moment longer", setOf(recorded()), audio.writing.value)
        assertEquals("It stays on the phone until its words are in", 0, finished)

        audio.acknowledge()
        recorder.say("buy milk. and eggs")
        recorder.finish()
        advanceUntilIdle()

        assertEquals("Buy milk. And eggs", notes.currentNotes.single().content)
        assertEquals("The page that showed the note isn't called back", AudioNoteState.Idle, audio.state.value)
        assertEquals(WordsEnd.ALL_IN, notes.wordsEnds[recorded()])
        assertTrue(audio.writing.value.isEmpty())
        assertEquals(1, finished)
    }

    @Test
    fun whenTheLastWordsFail_theSoundStays_andItsWordsAreMissing() = runTest {
        val audio = audioNotes()
        recordAndStop(audio)
        recorder.finishFile()
        advanceUntilIdle()

        recorder.fail(RecordingProblem.FILE)
        advanceUntilIdle()

        assertTrue(audio.state.value is AudioNoteState.Saved)
        assertEquals("Buy milk", notes.currentNotes.single().content)
        assertEquals(setOf(recorded()), files.list())
        assertEquals(WordsEnd.STOPPED, notes.wordsEnds[recorded()])
        assertEquals("The sound goes to the other devices without them", 1, finished)
    }

    @Test
    fun lastWordsThatCantBeSaved_leaveTheSound_forTheNextStartToFinish() = runTest {
        val audio = audioNotes()
        recordAndStop(audio)
        recorder.finishFile()
        advanceUntilIdle()
        notes.failWrites = true

        recorder.finish()
        advanceUntilIdle()

        assertEquals(setOf(recorded()), files.list())
        assertTrue(audio.writing.value.isEmpty())
        assertEquals(0, finished)
    }

    @Test
    fun lastWordsThatAreCancelled_neverTakeTheSoundWithThem() = runTest {
        val audio = audioNotes()
        recordAndStop(audio)
        recorder.finishFile()
        advanceUntilIdle()

        recorder.cancel()
        advanceUntilIdle()

        assertTrue(notes.currentNotes.single().hasRecording)
        assertEquals(setOf(recorded()), files.list())
        assertEquals(WordsEnd.STOPPED, notes.wordsEnds[recorded()])
        assertTrue(audio.writing.value.isEmpty())
    }

    @Test
    fun wordsThatStopped_areMissing() = runTest {
        val audio = audioNotes()
        audio.start(RecordingMode.AUDIO_AND_TEXT)
        runCurrent()
        recorder.startMicrophone()
        recorder.stopWords(SpeechError.NO_CONNECTION)
        runCurrent()
        audio.stop()
        recorder.finish()
        advanceUntilIdle()

        assertEquals("", notes.currentNotes.single().content)
        assertEquals(WordsEnd.STOPPED, notes.wordsEnds[recorded()])
    }

    @Test
    fun aNewRecording_isntTouchedByTheLastWordsOfTheOneBefore() = runTest {
        val first = FakeAudioRecorder()
        val second = FakeAudioRecorder()
        val audio = audioNotes(recorder = oneAfterTheOther(first, second))
        audio.start(RecordingMode.AUDIO_AND_TEXT)
        runCurrent()
        first.say("first")
        first.finishFile()
        advanceUntilIdle()

        audio.start(RecordingMode.AUDIO_AND_TEXT)
        runCurrent()
        second.startMicrophone()
        second.say("second")
        first.say("first note")
        first.finish()
        advanceUntilIdle()

        assertEquals("second", (audio.state.value as AudioNoteState.Recording).transcript)
        assertEquals("First note", notes.currentNotes.single().content)
        assertEquals(listOf(WordsEnd.ALL_IN), notes.wordsEnds.values.toList())
    }

    /** A phone's recorder whose recordings are [recorders], in order. */
    private fun oneAfterTheOther(vararg recorders: FakeAudioRecorder) = object : AudioRecorder by recorders.first() {
        private var next = 0
        override fun record(file: File, transcribe: Boolean) = recorders[next++].record(file, transcribe)
    }

    @Test
    fun aMicrophoneThatFailsPartway_keepsWhatWasRecorded() = runTest {
        val audio = audioNotes()
        audio.start(RecordingMode.AUDIO_AND_TEXT)
        runCurrent()
        recorder.startMicrophone()
        recorder.say("buy milk")
        runCurrent()

        // Android's recorder finishes the file by itself then.
        recorder.finishFile()
        runCurrent()
        audio.discard()
        recorder.finish()
        advanceUntilIdle()

        assertEquals("Buy milk", (audio.state.value as AudioNoteState.Saved).note.content)
        assertEquals(setOf(recorded()), files.list())
    }

    @Test
    fun whatWasSaidBefore_isTheStartOfTheText() = runTest {
        val audio = audioNotes()
        audio.start(RecordingMode.AUDIO_AND_TEXT, before = " create a task ")
        runCurrent()
        recorder.startMicrophone()
        recorder.say("to paint", changing = "the fence")
        runCurrent()

        val recording = audio.state.value as AudioNoteState.Recording
        assertEquals("create a task to paint the fence", recording.transcript)
        assertEquals("create a task" to "to paint", recording.before to recording.said)

        audio.stop()
        recorder.finishFile()
        recorder.say("to paint the fence on Saturday")
        recorder.finish()
        advanceUntilIdle()

        assertEquals("Create a task to paint the fence on Saturday", notes.currentNotes.single().content)
    }

    @Test
    fun theText_startsItsSentencesWithACapital_andLeavesNumbersAndLinksAsTheyAre() = runTest {
        val audio = audioNotes()
        audio.start(RecordingMode.AUDIO_AND_TEXT)
        runCurrent()
        recorder.startMicrophone()
        recorder.say("it's 3.5 km to example.com; really. 2 hours")
        audio.stop()
        recorder.finish()
        advanceUntilIdle()

        assertEquals("It's 3.5 km to example.com; Really. 2 hours", notes.currentNotes.single().content)
    }

    @Test
    fun whatWasSaidBefore_isSaved_evenWhenNothingMoreIs() = runTest {
        val older = FakeAudioRecorder(transcribes = false)
        for (mode in listOf(RecordingMode.AUDIO, RecordingMode.TEXT)) {
            val audio = audioNotes(recorder = older)
            audio.start(mode, before = "call Leo")
            runCurrent()
            audio.stop()
            if (mode == RecordingMode.TEXT) speech.hear(SpeechEvent.Failed(SpeechError.NOTHING_HEARD)) else older.finish()
            advanceUntilIdle()

            assertEquals("$mode", "Call Leo", (audio.state.value as AudioNoteState.Saved).note.content)
        }
    }

    // Pausing, and a call or another app that takes the microphone (#905).

    @Test
    fun aPause_stopsTheTime_untilThePersonGoesOn() = runTest {
        val audio = audioNotes()
        audio.start(RecordingMode.AUDIO_AND_TEXT)
        runCurrent()
        recorder.startMicrophone()
        recorder.hear(0.6f)
        runCurrent()
        assertEquals(0.6f, audio.level.value)
        advanceTimeBy(3_000)

        audio.pause()
        advanceTimeBy(60_000)

        assertTrue(recorder.paused)
        assertEquals(RecordingPause.PERSON, (audio.state.value as AudioNoteState.Recording).pause)
        assertEquals(3_000L, audio.elapsedMillis())
        assertEquals(0f, audio.level.value)

        audio.resume()
        advanceTimeBy(2_000)

        assertFalse(recorder.paused)
        assertNull((audio.state.value as AudioNoteState.Recording).pause)
        assertEquals(5_000L, audio.elapsedMillis())

        audio.pause()
        audio.stop()
        assertEquals(5_000L, (audio.state.value as AudioNoteState.Saving).duration)
        recorder.finish()
        advanceUntilIdle()
        assertTrue(audio.state.value is AudioNoteState.Saved)
    }

    @Test
    fun aMicrophoneTakenByACall_pausesTheRecording_whichGoesOnByItself() = runTest {
        val audio = audioNotes()
        audio.start(RecordingMode.AUDIO_AND_TEXT)
        runCurrent()
        recorder.startMicrophone()
        runCurrent()
        advanceTimeBy(3_000)

        recorder.takeMicrophone(true)
        runCurrent()
        advanceTimeBy(60_000)
        assertEquals(RecordingPause.MICROPHONE_TAKEN, (audio.state.value as AudioNoteState.Recording).pause)
        assertEquals(3_000L, audio.elapsedMillis())

        recorder.takeMicrophone(false)
        runCurrent()
        advanceTimeBy(1_000)
        assertNull((audio.state.value as AudioNoteState.Recording).pause)
        assertEquals(4_000L, audio.elapsedMillis())
    }

    @Test
    fun thePersonsPause_staysWhenTheMicrophoneIsBack() = runTest {
        val audio = audioNotes()
        audio.start(RecordingMode.AUDIO_AND_TEXT)
        runCurrent()
        recorder.startMicrophone()
        recorder.takeMicrophone(true)
        runCurrent()

        audio.pause()
        recorder.takeMicrophone(false)
        runCurrent()
        assertTrue(recorder.paused)
        assertEquals(RecordingPause.PERSON, (audio.state.value as AudioNoteState.Recording).pause)

        // It's told of late: the time that went on meanwhile stays.
        audio.resume()
        advanceTimeBy(1_000)
        recorder.takeMicrophone(false)
        runCurrent()
        assertEquals(1_000L, audio.elapsedMillis())
    }

    @Test
    fun textOnly_paused_listensAgainOnceThePersonGoesOn() = runTest {
        val audio = audioNotes(recorder = FakeAudioRecorder(transcribes = false))
        audio.start(RecordingMode.TEXT)
        runCurrent()
        speech.hear(SpeechEvent.Ready)
        speech.hear(SpeechEvent.Partial("buy milk"))
        runCurrent()
        advanceTimeBy(2_000)

        audio.pause()
        assertEquals(1, speech.stops)
        speech.hear(SpeechEvent.Final("buy milk."))
        advanceTimeBy(60_000)
        assertEquals("Nobody listens while it's paused", 1, speech.listens)
        assertEquals(2_000L, audio.elapsedMillis())

        audio.resume()
        runCurrent()
        assertEquals(2, speech.listens)
        speech.hear(SpeechEvent.Ready)
        speech.hear(SpeechEvent.Partial("and eggs"))
        runCurrent()
        assertEquals("buy milk. and eggs", (audio.state.value as AudioNoteState.Recording).transcript)

        audio.pause()
        speech.hear(SpeechEvent.Final("and eggs"))
        runCurrent()
        audio.stop()
        advanceUntilIdle()
        assertEquals("Buy milk. And eggs", (audio.state.value as AudioNoteState.Saved).note.content)
        assertEquals(2, speech.listens)
    }

    // A voice note in a note there is already (#905).

    @Test
    fun aRecordingForANote_joinsIt_withItsWordsAtTheEndOfTheText() = runTest {
        val notes = FakeNotesRepository(initial = listOf(Note(id = 7, header = "Trip", content = "Pack the bags.")))
        val audio = audioNotes(notes = notes)
        recordAndStop(audio, noteId = 7)
        recorder.finishFile()
        advanceUntilIdle()

        val saved = (audio.state.value as AudioNoteState.Saved).note
        assertEquals(listOf(saved), notes.currentNotes)
        assertEquals(7L, saved.id)
        assertEquals("Trip" to "Pack the bags.\n\nBuy milk", saved.header to saved.content)
        assertTrue(saved.hasRecording)

        recorder.say("buy milk and eggs")
        recorder.finish()
        advanceUntilIdle()

        assertEquals("Pack the bags.\n\nBuy milk and eggs", notes.currentNotes.single().content)
    }

    /** The words of the second one go under its name, and what came late takes the place of what was there of them (#907). */
    @Test
    fun aSecondRecording_joinsTheNoteToo_withItsNameOverItsWords() = runTest {
        val audio = audioNotes()
        recordAndStop(audio)
        recorder.finish()
        advanceUntilIdle()
        val id = notes.currentNotes.single().id

        recordAndStop(audio, noteId = id)
        recorder.finishFile()
        advanceUntilIdle()
        assertEquals("Buy milk\n\nRecording 2, 3:15 PM\nBuy milk", notes.currentNotes.single().content)

        recorder.say("buy milk and eggs")
        recorder.finish()
        advanceUntilIdle()

        assertEquals("Buy milk\n\nRecording 2, 3:15 PM\nBuy milk and eggs", notes.currentNotes.single().content)
        assertEquals(8L, notes.currentNotes.single().recordingSeconds)
        assertEquals(setOf(recorded(0), recorded(1)), files.list())
    }

    @Test
    fun aRecordingForANoteThatIsGone_becomesANoteOfItsOwn() = runTest {
        val audio = audioNotes()
        recordAndStop(audio, noteId = 99)
        recorder.finish()
        advanceUntilIdle()

        val saved = notes.currentNotes.single()
        assertTrue(saved.id != 99L)
        assertEquals("Buy milk", saved.content)
    }

    private companion object {
        const val NOW = 1_765_000_000_000L
    }
}

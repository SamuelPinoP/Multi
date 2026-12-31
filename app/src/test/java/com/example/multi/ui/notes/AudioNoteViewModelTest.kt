package com.example.multi.ui.notes

import com.example.multi.data.AudioNoteRecorder
import com.example.multi.data.AudioNoteState
import com.example.multi.data.AudioRecorder
import com.example.multi.data.RecordingMode
import com.example.multi.data.RecordingProblem
import com.example.multi.data.SpeechError
import com.example.multi.data.attachments.PrivateAttachedFiles
import com.example.multi.testutil.FakeAudioNotePreferences
import com.example.multi.testutil.FakeAudioRecorder
import com.example.multi.testutil.FakeNotesRepository
import com.example.multi.testutil.FakeSpeechToText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The recording page: the choice of how to make the note, remembered, the time while it records, and what it says. */
@OptIn(ExperimentalCoroutinesApi::class)
class AudioNoteViewModelTest {

    private val recorder = FakeAudioRecorder()
    private val speech = FakeSpeechToText()

    @get:Rule
    val folder = TemporaryFolder()
    private val files by lazy { PrivateAttachedFiles(folder.root) }
    private val notes = FakeNotesRepository()
    private val preferences = FakeAudioNotePreferences()

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.audioNotes(recorder: AudioRecorder = this@AudioNoteViewModelTest.recorder) = AudioNoteRecorder(
        recorder = recorder,
        speech = speech,
        files = files,
        notes = notes,
        preferences = preferences,
        foreground = {},
        // Not the test's background scope, whose work advanceUntilIdle doesn't wait for.
        scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)),
        ioDispatcher = StandardTestDispatcher(testScheduler),
        clock = { testScheduler.currentTime },
    )

    @Test
    fun onAPhoneThatTypesWhileRecording_thereIsNoChoice() = runTest {
        val viewModel = AudioNoteViewModel(audioNotes(), preferences)

        assertEquals(listOf(RecordingMode.AUDIO_AND_TEXT), viewModel.modes)
        assertEquals(RecordingMode.AUDIO_AND_TEXT, viewModel.mode.value)
    }

    @Test
    fun onAnOlderPhone_keepingTheAudioComesFirst_andTheChoiceIsRemembered() = runTest {
        val audio = audioNotes(FakeAudioRecorder(transcribes = false))
        val viewModel = AudioNoteViewModel(audio, preferences)
        assertEquals(listOf(RecordingMode.AUDIO, RecordingMode.TEXT), viewModel.modes)
        assertEquals(RecordingMode.AUDIO, viewModel.mode.value)

        viewModel.choose(RecordingMode.TEXT)

        assertEquals(RecordingMode.TEXT, viewModel.mode.value)
        assertEquals(RecordingMode.TEXT, preferences.mode)
        assertEquals(RecordingMode.TEXT, AudioNoteViewModel(audio, preferences).mode.value)
    }

    @Test
    fun aChoiceThisPhoneCantMake_isNotTaken() = runTest {
        preferences.mode = RecordingMode.TEXT
        val viewModel = AudioNoteViewModel(audioNotes(), preferences)

        assertEquals(RecordingMode.AUDIO_AND_TEXT, viewModel.mode.value)

        viewModel.choose(RecordingMode.AUDIO)

        assertEquals(RecordingMode.AUDIO_AND_TEXT, viewModel.mode.value)
        assertEquals(RecordingMode.TEXT, preferences.mode)
    }

    @Test
    fun record_makesTheNoteTheChosenWay() = runTest {
        val viewModel = AudioNoteViewModel(audioNotes(FakeAudioRecorder(transcribes = false)), preferences)
        viewModel.choose(RecordingMode.TEXT)

        viewModel.record()
        runCurrent()

        assertEquals(AudioNoteState.Recording(RecordingMode.TEXT), viewModel.state.value)
        assertEquals(1, speech.listens)
    }

    @Test
    fun withoutAMicrophone_recordDoesNothing() = runTest {
        val viewModel = AudioNoteViewModel(audioNotes(FakeAudioRecorder(available = false)), preferences)

        assertNull(viewModel.mode.value)
        viewModel.record()

        assertEquals(AudioNoteState.Idle, viewModel.state.value)
    }

    @Test
    fun theTime_countsEachSecondWhileRecording_andStopsWithTheRecording() = runTest {
        val viewModel = AudioNoteViewModel(audioNotes(), preferences)
        val shown = mutableListOf<Long>()
        backgroundScope.launch { viewModel.elapsed.collect { shown += it } }
        viewModel.record()
        runCurrent()
        recorder.startMicrophone()
        runCurrent()

        advanceTimeBy(2_500)
        runCurrent()

        assertEquals(2_000L, viewModel.elapsed.value)
        assertEquals(listOf(0L, 1_000L, 2_000L), shown.distinct())

        viewModel.stop()
        runCurrent()
        assertEquals(2_500L, viewModel.elapsed.value)

        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(2_500L, viewModel.elapsed.value)
    }

    @Test
    fun stopAndDiscard_reachTheRecording() = runTest {
        val audio = audioNotes()
        val viewModel = AudioNoteViewModel(audio, preferences)
        viewModel.record()
        runCurrent()

        viewModel.discard()
        advanceUntilIdle()
        assertEquals(AudioNoteState.Idle, viewModel.state.value)
        assertEquals(emptyList<String>(), folder.root.list().orEmpty().toList())

        viewModel.record()
        runCurrent()
        viewModel.stop()
        recorder.finish()
        advanceUntilIdle()
        assertTrue((viewModel.state.value as AudioNoteState.Saved).note.hasRecording)
        assertEquals(1, files.list().size)

        viewModel.acknowledge()
        assertEquals(AudioNoteState.Idle, viewModel.state.value)
    }

    @Test
    fun aNoteSavedWithNoPageOpen_isNotShownByTheNextButton_whichStartsANewOne() = runTest {
        val audio = audioNotes()
        audio.start(RecordingMode.AUDIO_AND_TEXT)
        runCurrent()
        audio.stop()
        recorder.finish()
        advanceUntilIdle()

        audio.startAtOnce()
        runCurrent()

        assertEquals(AudioNoteState.Recording(RecordingMode.AUDIO_AND_TEXT), AudioNoteViewModel(audio, preferences).state.value)
        assertEquals(1, notes.currentNotes.size)
    }

    @Test
    fun onAPhoneWithAChoice_theButtonStartsNothing_beforeRecordIsTapped() = runTest {
        val audio = audioNotes(FakeAudioRecorder(transcribes = false))

        audio.startAtOnce(before = "Ask Leo", noteId = 4)
        advanceUntilIdle()

        val viewModel = AudioNoteViewModel(audio, preferences, before = "Ask Leo", noteId = 4)
        assertEquals(AudioNoteState.Idle, viewModel.state.value)

        viewModel.record()
        runCurrent()
        assertEquals(AudioNoteState.Recording(RecordingMode.AUDIO, noteId = 4, before = "Ask Leo"), viewModel.state.value)
    }

    @Test
    fun whilePaused_theTimeStandsStill_andGoesOnFromThere() = runTest {
        val viewModel = AudioNoteViewModel(audioNotes(), preferences)
        backgroundScope.launch { viewModel.elapsed.collect { } }
        viewModel.record()
        runCurrent()
        recorder.startMicrophone()
        advanceTimeBy(2_500)
        runCurrent()

        viewModel.pause()
        advanceTimeBy(60_000)
        runCurrent()
        assertTrue(recorder.paused)
        assertEquals(2_500L, viewModel.elapsed.value)

        viewModel.resume()
        advanceTimeBy(1_600)
        runCurrent()
        assertFalse(recorder.paused)
        assertEquals(4L, viewModel.elapsed.value / 1_000)
    }

    @Test
    fun aRecordingStillGoing_isShownByANewPage() = runTest {
        val audio = audioNotes()
        audio.start(RecordingMode.AUDIO_AND_TEXT)
        runCurrent()

        val viewModel = AudioNoteViewModel(audio, preferences)

        assertEquals(AudioNoteState.Recording(RecordingMode.AUDIO_AND_TEXT), viewModel.state.value)
    }

    @Test
    fun theProblems_sayWhatHappenedAndWhatToDo() {
        assertEquals(
            "The microphone didn't work, so nothing was recorded. Try again.",
            audioNoteProblem(AudioNoteState.Failed(problem = RecordingProblem.MICROPHONE)),
        )
        assertEquals(
            "That was too short to keep. Record a little longer.",
            audioNoteProblem(AudioNoteState.Failed(problem = RecordingProblem.TOO_SHORT)),
        )
        assertEquals(
            "The recording couldn't be saved. Check that the phone has space, then try again.",
            audioNoteProblem(AudioNoteState.Failed(problem = RecordingProblem.FILE)),
        )
        assertEquals(
            "Didn't catch anything, so there's no note. Try again.",
            audioNoteProblem(AudioNoteState.Failed(speechError = SpeechError.NOTHING_HEARD)),
        )
        assertEquals(
            "Speech to text needs a connection on this phone. Try again online.",
            audioNoteProblem(AudioNoteState.Failed(speechError = SpeechError.NO_CONNECTION)),
        )
        assertEquals("The voice note couldn't be saved. Try again.", audioNoteProblem(AudioNoteState.Failed()))
        assertEquals(
            "The words stopped: they need a connection on this phone. The recording goes on.",
            wordsStoppedMessage(SpeechError.NO_CONNECTION),
        )
        assertEquals("The words stopped, but the recording goes on.", wordsStoppedMessage(SpeechError.OTHER))
    }
}

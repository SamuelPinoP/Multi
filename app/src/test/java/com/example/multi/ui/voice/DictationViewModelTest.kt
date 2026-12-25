package com.example.multi.ui.voice

import com.example.multi.data.SpeechError
import com.example.multi.data.SpeechEvent
import com.example.multi.testutil.FakeSpeechToText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The listening states, idle, listening, result and error, with a fake recognizer. */
@OptIn(ExperimentalCoroutinesApi::class)
class DictationViewModelTest {

    private val speech = FakeSpeechToText()
    private lateinit var viewModel: DictationViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        viewModel = DictationViewModel(speech)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val state get() = viewModel.state.value

    @Test
    fun startsIdle_onAPhoneThatCanTurnSpeechIntoText() {
        assertTrue(viewModel.available)
        assertEquals(DictationState.Idle, state)
        assertEquals(0, speech.listens)
    }

    @Test
    fun isNotAvailable_withoutARecognizer() {
        assertFalse(DictationViewModel(FakeSpeechToText(available = false)).available)
    }

    @Test
    fun aTap_listens_andIsReadyOnceTheMicrophoneIsOn() {
        viewModel.toggle()

        assertEquals(DictationState.Listening(words = "", ready = false), state)
        assertTrue(speech.listening)

        speech.hear(SpeechEvent.Ready)

        assertEquals(DictationState.Listening(words = "", ready = true), state)
    }

    @Test
    fun theWordsShow_asThePersonSpeaks() {
        viewModel.toggle()
        speech.hear(SpeechEvent.Ready)

        speech.hear(SpeechEvent.Partial("buy"))
        assertEquals(DictationState.Listening(words = "buy", ready = true), state)

        speech.hear(SpeechEvent.Partial("buy milk and"))
        // "buy" came twice: it's settled, and the rest may still change.
        assertEquals(DictationState.Listening(words = "buy milk and", ready = true, settled = 3), state)
    }

    @Test
    fun theSoundLevel_followsThePerson_andGoesWithTheMicrophone() {
        viewModel.toggle()
        speech.hear(SpeechEvent.Level(0.2f))
        assertEquals("A sound doesn't say the microphone is on", DictationState.Listening(ready = false), state)
        speech.hear(SpeechEvent.Ready)
        speech.hear(SpeechEvent.Partial("buy"))

        speech.hear(SpeechEvent.Level(0.6f))

        assertEquals(0.6f, viewModel.level.value, 0f)
        assertEquals(DictationState.Listening(words = "buy", ready = true), state)

        speech.hear(SpeechEvent.Final("Buy milk"))
        assertEquals(0f, viewModel.level.value, 0f)

        viewModel.toggle()
        speech.hear(SpeechEvent.Level(1f))
        viewModel.cancel()
        assertEquals(0f, viewModel.level.value, 0f)
    }

    @Test
    fun aPause_endsWithTheResult_untilTheEditorPutsItIn() {
        viewModel.toggle()
        speech.hear(SpeechEvent.Ready)
        speech.hear(SpeechEvent.Partial("buy milk"))

        speech.hear(SpeechEvent.Final(" Buy milk and eggs. "))

        assertEquals(DictationState.Result("Buy milk and eggs."), state)
        assertFalse(speech.listening)

        viewModel.consumeResult()

        assertEquals(DictationState.Idle, state)
    }

    @Test
    fun aSecondTap_stopsListening_andKeepsWhatWasHeard() {
        viewModel.toggle()
        speech.hear(SpeechEvent.Ready)
        speech.hear(SpeechEvent.Partial("call the bank"))

        viewModel.toggle()

        assertEquals(1, speech.stops)
        // The recognizer still has to say what it heard.
        assertEquals(DictationState.Listening(words = "call the bank", ready = true), state)

        speech.hear(SpeechEvent.Final("Call the bank"))

        assertEquals(DictationState.Result("Call the bank"), state)
        assertEquals(1, speech.listens)
    }

    @Test
    fun aSecondTap_beforeTheMicrophoneIsOn_dropsListening() {
        viewModel.toggle()

        viewModel.toggle()

        assertEquals(DictationState.Idle, state)
        assertFalse(speech.listening)
        assertEquals(0, speech.stops)
    }

    @Test
    fun aRecognizerError_showsWhatWentWrong_untilItIsDismissed() {
        viewModel.toggle()
        speech.hear(SpeechEvent.Ready)

        speech.hear(SpeechEvent.Failed(SpeechError.NO_CONNECTION))

        assertEquals(DictationState.Error(dictationMessage(SpeechError.NO_CONNECTION)), state)
        assertFalse(speech.listening)

        viewModel.dismissError()

        assertEquals(DictationState.Idle, state)
    }

    @Test
    fun nothingHeard_isAnError_whetherTheRecognizerSaysSoOrGivesBlankText() {
        viewModel.toggle()
        speech.hear(SpeechEvent.Failed(SpeechError.NOTHING_HEARD))
        assertEquals(DictationState.Error("Didn't catch that. Tap the microphone and try again."), state)

        viewModel.toggle()
        speech.hear(SpeechEvent.Ready)
        speech.hear(SpeechEvent.Final("  "))
        assertEquals(DictationState.Error("Didn't catch that. Tap the microphone and try again."), state)
    }

    @Test
    fun aTapAfterAnError_listensAgain() {
        viewModel.toggle()
        speech.hear(SpeechEvent.Failed(SpeechError.BUSY))

        viewModel.toggle()

        assertEquals(DictationState.Listening(), state)
        assertEquals(2, speech.listens)
        assertTrue(speech.listening)
    }

    @Test
    fun cancel_dropsWhatWasHeard() {
        viewModel.toggle()
        speech.hear(SpeechEvent.Ready)
        speech.hear(SpeechEvent.Partial("buy milk"))

        viewModel.cancel()

        assertEquals(DictationState.Idle, state)
        assertFalse(speech.listening)
        assertEquals(0, speech.stops)
    }

    @Test
    fun cancel_dropsAResultTheEditorHasNotPutIn() {
        viewModel.toggle()
        speech.hear(SpeechEvent.Final("Buy milk"))

        viewModel.cancel()

        assertEquals(DictationState.Idle, state)
    }

    @Test
    fun stop_keepsWhatWasHeard_asTheEditorGoesToTheBackground() {
        viewModel.stop()
        assertEquals(0, speech.stops)
        assertEquals(DictationState.Idle, state)

        viewModel.toggle()
        viewModel.stop()
        // The microphone wasn't on yet: there's nothing to keep.
        assertEquals(DictationState.Idle, state)
        assertEquals(0, speech.stops)

        viewModel.toggle()
        speech.hear(SpeechEvent.Ready)
        speech.hear(SpeechEvent.Partial("water the plants"))
        viewModel.stop()
        assertEquals(1, speech.stops)
        speech.hear(SpeechEvent.Final("Water the plants"))
        assertEquals(DictationState.Result("Water the plants"), state)
    }

    @Test
    fun consumeAndDismiss_changeOnlyTheirOwnState() {
        viewModel.toggle()
        speech.hear(SpeechEvent.Partial("buy"))

        viewModel.consumeResult()
        viewModel.dismissError()

        assertEquals(DictationState.Listening(words = "buy", ready = true), state)
    }

    @Test
    fun aRecognizerThatGoesAwayWithoutAResult_leavesNothingToShow() {
        viewModel.toggle()
        speech.hear(SpeechEvent.Ready)

        speech.closeWithoutResult()

        assertEquals(DictationState.Idle, state)
    }

    @Test
    fun aRecognizerThatCannotStart_showsAnError() {
        speech.failure = IllegalStateException("No recognizer")

        viewModel.toggle()

        assertEquals(DictationState.Error(dictationMessage(SpeechError.OTHER)), state)
    }

    @Test
    fun everyProblem_hasItsOwnMessage() {
        val messages = SpeechError.entries.map { dictationMessage(it) }

        assertTrue(messages.all { it.isNotBlank() })
        assertEquals(messages.size, messages.toSet().size)
    }
}

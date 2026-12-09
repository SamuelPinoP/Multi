package com.example.multi.ui.voice

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.data.SpeechError
import com.example.multi.data.SpeechEvent
import com.example.multi.data.SpeechToText
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

/**
 * Speech to text for the note editor and the task editor: the microphone
 * button starts and stops listening, the words show while the person speaks,
 * and what was said waits as [DictationState.Result] until the editor puts it
 * in at the cursor.
 *
 * Listening stops on its own when the person pauses, or when the button is
 * tapped again, and what was heard is kept. A tap before the microphone is on,
 * and [cancel], drop it instead.
 */
class DictationViewModel(private val speech: SpeechToText) : ViewModel(), Dictation {

    /** Whether the phone can turn speech into text: without it, the editors show no microphone button. */
    val available: Boolean = speech.isAvailable()

    private val _state = MutableStateFlow<DictationState>(DictationState.Idle)
    override val state: StateFlow<DictationState> = _state.asStateFlow()

    private var listening: Job? = null

    override fun toggle() {
        val now = _state.value
        if (now is DictationState.Listening) stopOrCancel(now) else listen()
    }

    /** Stops listening and keeps what was heard, as when the editor goes to the background. */
    fun stop() {
        (_state.value as? DictationState.Listening)?.let { stopOrCancel(it) }
    }

    override fun cancel() {
        listening?.cancel()
        listening = null
        _state.value = DictationState.Idle
    }

    override fun consumeResult() {
        if (_state.value is DictationState.Result) _state.value = DictationState.Idle
    }

    override fun dismissError() {
        if (_state.value is DictationState.Error) _state.value = DictationState.Idle
    }

    /** Once the microphone is on, what was heard becomes the result; before that there's nothing to keep. */
    private fun stopOrCancel(now: DictationState.Listening) {
        if (now.ready) speech.stop() else cancel()
    }

    private fun listen() {
        listening?.cancel()
        _state.value = DictationState.Listening()
        listening = viewModelScope.launch {
            speech.listen()
                .catch { emit(SpeechEvent.Failed(SpeechError.OTHER)) }
                .collect { event -> _state.value = after(event) }
            // The recognizer closed without a result: there's nothing to show.
            if (_state.value is DictationState.Listening) _state.value = DictationState.Idle
        }
    }

    private fun after(event: SpeechEvent): DictationState = when (event) {
        SpeechEvent.Ready -> (_state.value as? DictationState.Listening ?: DictationState.Listening()).copy(ready = true)
        is SpeechEvent.Partial -> DictationState.Listening(words = event.words, ready = true)
        is SpeechEvent.Final ->
            if (event.text.isBlank()) {
                DictationState.Error(dictationMessage(SpeechError.NOTHING_HEARD))
            } else {
                DictationState.Result(event.text.trim())
            }
        is SpeechEvent.Failed -> DictationState.Error(dictationMessage(event.error))
    }

    companion object {
        /** Factory so the Activity can hand in the recognizer from the [com.example.multi.di.ServiceLocator]. */
        fun factory(speech: SpeechToText): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(DictationViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return DictationViewModel(speech) as T
                }
            }
    }
}

package com.example.multi.ui.notes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.data.AudioNotePreferences
import com.example.multi.data.AudioNoteRecorder
import com.example.multi.data.AudioNoteState
import com.example.multi.data.RecordingMode
import com.example.multi.data.RecordingProblem
import com.example.multi.data.SpeechError
import com.example.multi.ui.voice.dictationMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * The recording page (#737): on older phones, the choice between the sound
 * and its words, remembered for next time (#905); then Record, Pause, Stop
 * and Discard for the voice note that [recorder] makes.
 *
 * The recording belongs to [recorder], not to the page, so it goes on when
 * the page closes, and a page opened again shows it. The button that opens
 * the page starts it ([AudioNoteRecorder.startAtOnce]), never the page itself,
 * which Android can bring back long after.
 *
 * @param before what was said to the AI bar, which a note recorded here starts with.
 * @param noteId the note that a recording made here goes to, or null for a note of its own.
 */
class AudioNoteViewModel(
    private val recorder: AudioNoteRecorder,
    private val preferences: AudioNotePreferences,
    private val before: String = "",
    private val noteId: Long? = null,
) : ViewModel() {

    /** The ways this phone can make a voice note. The page offers a choice only when there are two. */
    val modes: List<RecordingMode> = recorder.modes

    private val _mode = MutableStateFlow(preferences.mode?.takeIf { it in modes } ?: modes.firstOrNull())

    /** How the next note is made: the last choice, or the first way this phone has. Null without a microphone. */
    val mode: StateFlow<RecordingMode?> = _mode.asStateFlow()

    val state: StateFlow<AudioNoteState> = recorder.state

    /** How loud the person speaks now, from 0 to 1. */
    val level: StateFlow<Float> = recorder.level

    /** How long the note has recorded, in milliseconds, counting on while it records. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val elapsed: StateFlow<Long> = recorder.state
        .map { (it as? AudioNoteState.Recording)?.runningSince }
        .distinctUntilChanged()
        .flatMapLatest { running -> if (running != null) counting() else flowOf(recorder.elapsedMillis()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), recorder.elapsedMillis())

    /** Makes the next notes in [mode], one of [modes]. */
    fun choose(mode: RecordingMode) {
        if (mode !in modes) return
        _mode.value = mode
        preferences.mode = mode
    }

    /** Starts a note in the chosen way. The microphone must be allowed already. */
    fun record() {
        val mode = _mode.value ?: return
        recorder.start(mode, before, noteId)
    }

    /** Turns the microphone off until [resume]. */
    fun pause() = recorder.pause()

    fun resume() = recorder.resume()

    /** Stops recording and saves the note. */
    fun stop() = recorder.stop()

    /** Stops recording and throws it away. */
    fun discard() = recorder.discard()

    /** The page showed the saved note or the problem. */
    fun acknowledge() = recorder.acknowledge()

    /** The time recorded now, then again each time a second passes. */
    private fun counting(): Flow<Long> = flow {
        while (true) {
            val elapsed = recorder.elapsedMillis()
            emit(elapsed)
            delay(SECOND_MS - elapsed % SECOND_MS)
        }
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L
        private const val SECOND_MS = 1_000L

        /** Factory so the screen can hand in the recorder from the [com.example.multi.di.ServiceLocator]. */
        fun factory(
            recorder: AudioNoteRecorder,
            preferences: AudioNotePreferences,
            before: String,
            noteId: Long?,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(AudioNoteViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return AudioNoteViewModel(recorder, preferences, before, noteId) as T
                }
            }
    }
}

/** What the recording page says when a voice note couldn't be made. */
fun audioNoteProblem(failed: AudioNoteState.Failed): String {
    val speechError = failed.speechError
    return when {
        failed.problem == RecordingProblem.MICROPHONE -> "The microphone didn't work, so nothing was recorded. Try again."
        failed.problem == RecordingProblem.TOO_SHORT -> "That was too short to keep. Record a little longer."
        failed.problem == RecordingProblem.FILE ->
            "The recording couldn't be saved. Check that the phone has space, then try again."
        speechError == SpeechError.NOTHING_HEARD -> "Didn't catch anything, so there's no note. Try again."
        speechError != null -> dictationMessage(speechError)
        else -> "The voice note couldn't be saved. Try again."
    }
}

/** What the recording page says when the words stop while the recording goes on. */
fun wordsStoppedMessage(error: SpeechError): String = when (error) {
    SpeechError.NO_CONNECTION -> "The words stopped: they need a connection on this phone. The recording goes on."
    SpeechError.LANGUAGE -> "The words stopped: this phone can't type your language. The recording goes on."
    SpeechError.BUSY -> "The words stopped: another app is using speech to text. The recording goes on."
    else -> "The words stopped, but the recording goes on."
}

package com.example.multi.data

import kotlinx.coroutines.flow.Flow
import java.io.File

/** What a recording reports while it goes (#737). */
sealed interface RecordingEvent {
    /** The microphone is on, and the file is being written. */
    data object Started : RecordingEvent

    /** The [transcript] so far: what was said, then the words still being recognized. */
    data class Words(val transcript: String) : RecordingEvent

    /** Turning speech into text stopped, because of [error]. The recording goes on. */
    data class WordsStopped(val error: SpeechError) : RecordingEvent
}

/** Why a recording couldn't be made. */
enum class RecordingProblem {
    /** The microphone couldn't be opened or stopped recording. */
    MICROPHONE,

    /** It was stopped before there was anything to keep. */
    TOO_SHORT,

    /** The file couldn't be written. */
    FILE,
}

/** A recording that couldn't be made, because of [problem]. */
class RecordingException(val problem: RecordingProblem, cause: Throwable? = null) :
    Exception("Recording failed: $problem", cause)

/**
 * Records audio notes into `.m4a` files (AAC), and on Android 13 and later
 * also turns what is said into text from the same recording (#737).
 */
interface AudioRecorder {

    /** Whether the phone has a microphone to record with. */
    fun isAvailable(): Boolean

    /**
     * Whether it can turn speech into text while it records: Android 13 and
     * later, with a speech recognizer. Before Android 13, a recording and the
     * recognizer can't share the microphone.
     */
    fun transcribesWhileRecording(): Boolean

    /**
     * Records into [file] until [stop], and turns what is said into text as
     * well when [transcribe] is set and [transcribesWhileRecording].
     *
     * The flow emits [RecordingEvent.Started] once the microphone is on, then
     * the transcript as it grows, and completes once the file is finished and
     * the last words are in. It fails with [RecordingException] when the
     * microphone or the file fails. Cancelling its collection stops recording
     * and leaves the file unfinished, for the caller to delete.
     */
    fun record(file: File, transcribe: Boolean): Flow<RecordingEvent>

    /** Stops recording: the file is finished, and the last words come in. */
    fun stop()
}

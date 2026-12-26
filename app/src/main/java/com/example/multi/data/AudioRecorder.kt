package com.example.multi.data

import kotlinx.coroutines.flow.Flow
import java.io.File
import kotlin.math.log10
import kotlin.math.sqrt

/** What a recording reports while it goes (#737). */
sealed interface RecordingEvent {
    /** The microphone is on, and the file is being written. */
    data object Started : RecordingEvent

    /** How loud the person speaks now, from 0 in silence to 1 (#905). Many of these come each second. */
    data class Level(val level: Float) : RecordingEvent

    /** What was [said] so far, and the words still [changing] while they're being recognized. */
    data class Words(val said: String, val changing: String = "") : RecordingEvent

    /** Turning speech into text stopped, because of [error]. The recording goes on. */
    data class WordsStopped(val error: SpeechError) : RecordingEvent

    /**
     * A call or another app has the microphone, so Android gives Multi silence, which the recording leaves
     * out (#905). When it's no longer [taken], the recording goes on by itself.
     */
    data class MicrophoneTaken(val taken: Boolean) : RecordingEvent

    /** The file is finished and safe, with [duration] milliseconds of sound (#905). Only the last words still come. */
    data class Finished(val duration: Long) : RecordingEvent
}

/** Why a recording couldn't be made. */
enum class RecordingProblem {
    /** The microphone couldn't be opened, or stopped before there was anything to keep. */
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
 * Records voice notes into `.m4a` files (AAC), and on Android 13 and later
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
     * the words as they come, [RecordingEvent.Finished] as soon as the file
     * is, and the last words, which can take a few seconds more; then it
     * completes. It fails with [RecordingException] when the microphone or the
     * file fails before there's anything to keep; later, what was recorded is
     * finished as with [stop]. Cancelling its collection stops recording and
     * leaves the file unfinished, for the caller to delete.
     */
    fun record(file: File, transcribe: Boolean): Flow<RecordingEvent>

    /** Turns the microphone off until [resume]. The file then goes on from there (#905). */
    fun pause()

    /** Goes on after [pause]. */
    fun resume()

    /** Stops recording: the file is finished, and the last words come in. */
    fun stop()
}

/** What was [said], then the [words] after it. */
internal fun joinWords(said: String, words: String): String =
    listOf(said.trim(), words.trim()).filter { it.isNotEmpty() }.joinToString(" ")

/** How loud the first [length] bytes of 16-bit [pcm] are, from 0 in a quiet room to 1 for a loud voice (#905). */
internal fun soundLevel(pcm: ByteArray, length: Int): Float {
    val samples = length / 2
    if (samples == 0) return 0f
    var squares = 0.0
    for (sample in 0 until samples) {
        val value = (pcm[2 * sample].toInt() and 0xff) or (pcm[2 * sample + 1].toInt() shl 8)
        squares += value.toDouble() * value
    }
    val loudness = sqrt(squares / samples)
    if (loudness < 1) return 0f
    val decibels = 20 * log10(loudness / Short.MAX_VALUE)
    return ((decibels - QUIET_DB) / (LOUD_DB - QUIET_DB)).coerceIn(0.0, 1.0).toFloat()
}

/** A quiet room, in decibels below the loudest a phone records. */
private const val QUIET_DB = -50.0

/** Someone speaking up close to the phone. */
private const val LOUD_DB = -15.0

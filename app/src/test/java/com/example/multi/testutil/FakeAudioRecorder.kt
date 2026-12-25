package com.example.multi.testutil

import com.example.multi.data.AudioRecorder
import com.example.multi.data.RecordingEvent
import com.example.multi.data.RecordingException
import com.example.multi.data.RecordingProblem
import com.example.multi.data.SpeechError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.io.File

/**
 * A recorder for tests on the JVM: each [record] is a recording the test
 * drives, turning the microphone on, saying words and ending it, like
 * Android's recorder reporting. As with the real one, [stop] only asks it to
 * end: the test finishes its file with [finishFile], and ends it with [finish]
 * once the last words are in.
 */
class FakeAudioRecorder(
    private val available: Boolean = true,
    private val transcribes: Boolean = true,
) : AudioRecorder {

    private var events: Channel<RecordingEvent>? = null
    private var fileFinished = false

    /** Each recording, in order: its file, and whether its words were asked for. */
    val recordings = mutableListOf<Pair<File, Boolean>>()

    /** How many times [stop] was called. */
    var stops = 0
        private set

    /** Whether [pause] was called, and not [resume] since. */
    var paused = false
        private set

    /** Whether a recording is being collected. */
    var recording = false
        private set

    override fun isAvailable(): Boolean = available

    override fun transcribesWhileRecording(): Boolean = transcribes

    override fun record(file: File, transcribe: Boolean): Flow<RecordingEvent> = flow {
        val channel = Channel<RecordingEvent>(Channel.UNLIMITED)
        events = channel
        fileFinished = false
        paused = false
        recordings += file to transcribe
        recording = true
        try {
            for (event in channel) emit(event)
        } finally {
            recording = false
            if (events === channel) events = null
        }
    }

    override fun pause() {
        paused = true
    }

    override fun resume() {
        paused = false
    }

    override fun stop() {
        stops++
    }

    /** The microphone is on. */
    fun startMicrophone() = send(RecordingEvent.Started)

    /** The words so far are [said], and the ones after them are still [changing]. */
    fun say(said: String, changing: String = "") = send(RecordingEvent.Words(said, changing))

    /** The person speaks this loud. */
    fun hear(level: Float) = send(RecordingEvent.Level(level))

    /** A call or another app takes the microphone, or gives it back. */
    fun takeMicrophone(taken: Boolean) = send(RecordingEvent.MicrophoneTaken(taken))

    /** The words stop because of [error], while the recording goes on. */
    fun stopWords(error: SpeechError) = send(RecordingEvent.WordsStopped(error))

    /** The recording's file is finished, with [duration] milliseconds of sound. The last words can still come. */
    fun finishFile(duration: Long = 4_000L) {
        fileFinished = true
        send(RecordingEvent.Finished(duration))
    }

    /** The recording ends, with its file finished and its last words in. */
    fun finish() {
        if (!fileFinished) finishFile()
        checkNotNull(events) { "Not recording" }.close()
    }

    /** The recording fails because of [problem]. */
    fun fail(problem: RecordingProblem) {
        checkNotNull(events) { "Not recording" }.close(RecordingException(problem))
    }

    /** Something the recording waits for is cancelled, as by a time limit. */
    fun cancel() {
        checkNotNull(events) { "Not recording" }.close(CancellationException())
    }

    private fun send(event: RecordingEvent) {
        checkNotNull(events) { "Not recording" }.trySend(event)
    }
}

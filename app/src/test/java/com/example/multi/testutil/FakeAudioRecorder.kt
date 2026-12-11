package com.example.multi.testutil

import com.example.multi.data.AudioRecorder
import com.example.multi.data.RecordingEvent
import com.example.multi.data.RecordingException
import com.example.multi.data.RecordingProblem
import com.example.multi.data.SpeechError
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.io.File

/**
 * A recorder for tests on the JVM: each [record] is a recording the test
 * drives, turning the microphone on, saying words and ending it, like
 * Android's recorder reporting. As with the real one, [stop] only asks it to
 * end: the test ends it with [finish] once the last words are in.
 */
class FakeAudioRecorder(
    private val available: Boolean = true,
    private val transcribes: Boolean = true,
) : AudioRecorder {

    private var events: Channel<RecordingEvent>? = null

    /** Each recording, in order: its file, and whether its words were asked for. */
    val recordings = mutableListOf<Pair<File, Boolean>>()

    /** How many times [stop] was called. */
    var stops = 0
        private set

    /** Whether a recording is being collected. */
    var recording = false
        private set

    override fun isAvailable(): Boolean = available

    override fun transcribesWhileRecording(): Boolean = transcribes

    override fun record(file: File, transcribe: Boolean): Flow<RecordingEvent> = flow {
        val channel = Channel<RecordingEvent>(Channel.UNLIMITED)
        events = channel
        recordings += file to transcribe
        recording = true
        try {
            for (event in channel) emit(event)
        } finally {
            recording = false
            if (events === channel) events = null
        }
    }

    override fun stop() {
        stops++
    }

    /** The microphone is on. */
    fun startMicrophone() = send(RecordingEvent.Started)

    /** The words so far are [transcript]. */
    fun say(transcript: String) = send(RecordingEvent.Words(transcript))

    /** The words stop because of [error], while the recording goes on. */
    fun stopWords(error: SpeechError) = send(RecordingEvent.WordsStopped(error))

    /** The recording ends with its file finished. */
    fun finish() {
        checkNotNull(events) { "Not recording" }.close()
    }

    /** The recording fails because of [problem]. */
    fun fail(problem: RecordingProblem) {
        checkNotNull(events) { "Not recording" }.close(RecordingException(problem))
    }

    private fun send(event: RecordingEvent) {
        checkNotNull(events) { "Not recording" }.trySend(event)
    }
}

package com.example.multi

import com.example.multi.data.AudioRecorder
import com.example.multi.data.RecordingEvent
import com.example.multi.data.RecordingException
import com.example.multi.data.RecordingProblem
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.io.File

/** A microphone that reports what the test [hear]s, on a phone that [writes] the words of a recording or not. */
internal class ScriptedAudioRecorder(private val writes: Boolean = true) : AudioRecorder {

    @Volatile
    private var session: Channel<RecordingEvent>? = null

    /** How many recordings were started. */
    @Volatile
    var recordings = 0
        private set

    /** Whether the person paused the recording. */
    @Volatile
    var isPaused = false
        private set

    /** Whether the person stopped it, so its file is being finished. */
    @Volatile
    var isStopped = false
        private set

    val isRecording: Boolean get() = session != null

    override fun isAvailable() = true

    override fun transcribesWhileRecording() = writes

    override fun record(file: File, transcribe: Boolean): Flow<RecordingEvent> = flow {
        val events = Channel<RecordingEvent>(Channel.UNLIMITED)
        isPaused = false
        isStopped = false
        file.writeText("sound")
        recordings++
        session = events
        try {
            for (event in events) emit(event)
        } finally {
            session = null
        }
    }

    override fun pause() {
        isPaused = true
    }

    override fun resume() {
        isPaused = false
    }

    override fun stop() {
        isStopped = true
    }

    fun hear(event: RecordingEvent) {
        checkNotNull(session) { "Not recording" }.trySend(event)
    }

    /** The file is finished, [duration] milliseconds long. The last words can still come. */
    fun finishFile(duration: Long = 36_000) = hear(RecordingEvent.Finished(duration))

    /** The recording ends, with no more words. */
    fun end() {
        checkNotNull(session) { "Not recording" }.close()
    }

    fun fail(problem: RecordingProblem) {
        checkNotNull(session) { "Not recording" }.close(RecordingException(problem))
    }
}

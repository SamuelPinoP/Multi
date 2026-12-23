package com.example.multi.testutil

import com.example.multi.data.SpeechEvent
import com.example.multi.data.SpeechToText
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * A speech recognizer for tests on the JVM: each [listen] is a session that
 * the test speaks into with [hear], like Android's recognizer reporting.
 */
class FakeSpeechToText(private val available: Boolean = true) : SpeechToText {

    private var session: Channel<SpeechEvent>? = null

    /** How many times listening started. */
    var listens = 0
        private set

    /** How many times [stop] was called. */
    var stops = 0
        private set

    /** Whether the microphone is on: a [listen] is being collected. */
    var listening = false
        private set

    /** When set, [listen] fails with it, as a recognizer that couldn't start. */
    var failure: Exception? = null

    override fun isAvailable(): Boolean = available

    override fun listen(): Flow<SpeechEvent> = flow {
        failure?.let { throw it }
        val events = Channel<SpeechEvent>(Channel.UNLIMITED)
        session = events
        listens++
        listening = true
        try {
            for (event in events) {
                emit(event)
                if (event is SpeechEvent.Final || event is SpeechEvent.Failed) break
            }
        } finally {
            listening = false
            if (session === events) session = null
        }
    }

    override fun stop() {
        stops++
    }

    /** The recognizer reports [event]. */
    fun hear(event: SpeechEvent) {
        checkNotNull(session) { "Not listening" }.trySend(event)
    }

    /** The recognizer goes away without a result. */
    fun closeWithoutResult() {
        session?.close()
    }
}

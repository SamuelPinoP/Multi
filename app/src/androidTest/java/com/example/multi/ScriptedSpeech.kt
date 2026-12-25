package com.example.multi

import com.example.multi.data.SpeechEvent
import com.example.multi.data.SpeechToText
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** A recognizer that reports what the test [hear]s, or a phone without one when it [isThere] not. */
internal class ScriptedSpeech(private val isThere: Boolean = true) : SpeechToText {

    @Volatile
    private var session: Channel<SpeechEvent>? = null

    private var words = ""

    /** How many times it listened. */
    @Volatile
    var listens = 0
        private set

    /** Whether the microphone is on. */
    val isListening: Boolean get() = session != null

    override fun isAvailable() = isThere

    override fun listen(): Flow<SpeechEvent> = flow {
        val events = Channel<SpeechEvent>(Channel.UNLIMITED)
        words = ""
        session = events
        listens++
        try {
            for (event in events) {
                emit(event)
                if (event is SpeechEvent.Final || event is SpeechEvent.Failed) break
            }
        } finally {
            session = null
        }
    }

    /** What was heard so far is what was said, as Android's recognizer has it. */
    override fun stop() {
        session?.trySend(SpeechEvent.Final(words))
    }

    fun hear(event: SpeechEvent) {
        if (event is SpeechEvent.Partial) words = event.words
        checkNotNull(session) { "Not listening" }.trySend(event)
    }
}

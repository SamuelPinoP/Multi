package com.example.multi.data.sync

/** Has Android call [AiMultiSync.sendWaiting] for what isn't on AI Multi yet, also when the app is closed by then (#998). */
interface SyncOutbox {

    /** Whether Android has been asked to, and still has it before it. */
    val isWaiting: Boolean

    /**
     * Something waits. Without a connection, it goes as soon as there is one. With one, the app is about to send it (#1002),
     * or AI Multi didn't answer: then it goes after a pause, or after the one that Android is at already.
     */
    fun sendWhenConnected()

    /** Nothing waits any more. */
    fun cancel()
}

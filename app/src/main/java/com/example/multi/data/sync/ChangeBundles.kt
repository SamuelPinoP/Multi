package com.example.multi.data.sync

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * When what a person changes while the app is open goes to AI Multi (#856): in
 * one request once nothing has changed for [quietMs], and never less than
 * [apartMs] after the one before, because every request uses up some of AI
 * Multi's free plan. Only a change leads to a request: what one that failed
 * was about goes with the next change, or once Android says so ([SyncOutbox]).
 *
 * @param scope where it waits, on one thread. It outlives the screens.
 */
internal class ChangeBundles(
    private val scope: CoroutineScope,
    private val quietMs: Long = 3_000L,
    private val apartMs: Long = 10_000L,
) {
    private var watching: Job? = null

    /** Over once the last request is, and once [apartMs] have gone by since it started. */
    private var last: Job? = null

    /** Whether something has changed that is still to go out. */
    @Volatile
    var isWaiting = false
        private set

    /**
     * From now on, [send] starts a request for each bundle of [changes], and
     * returns the request's job. [onChange] hears of each change at once.
     */
    fun start(changes: Flow<Unit>, onChange: () -> Unit = {}, send: () -> Job) {
        stop()
        watching = scope.launch {
            // The next change starts the wait over, but doesn't stop a request that is under way.
            changes.collectLatest {
                isWaiting = true
                onChange()
                delay(quietMs)
                last?.join()
                isWaiting = false
                val request = send()
                last = scope.launch {
                    delay(apartMs)
                    request.join()
                }
            }
        }
    }

    /** No more requests, also not for what has just changed. */
    fun stop() {
        watching?.cancel()
        watching = null
        isWaiting = false
    }
}

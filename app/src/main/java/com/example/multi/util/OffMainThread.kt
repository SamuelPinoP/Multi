package com.example.multi.util

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Does an effect's [work] with [dispatcher], off the main thread. The effect then continues on the main thread.
 *
 * In the app, `withContext(dispatcher)` alone does that too. In a test of a screen it doesn't: with Compose's test
 * dispatcher, the effect continues on the thread that did the work. Compose can then lose what the main thread changes
 * at that moment: now and then, a tap on a video opened nothing (#816).
 */
internal suspend fun <T> offMainThread(dispatcher: CoroutineDispatcher, work: () -> T): T =
    withContext(Dispatchers.Main.immediate) { withContext(dispatcher) { work() } }

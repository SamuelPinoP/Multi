package com.example.multi

import android.util.Log
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.DefaultTaskExecutor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import org.junit.runner.Description
import org.junit.runner.notification.RunListener
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Makes the app's background work late in a test run, so that a test that
 * doesn't wait for it fails every time instead of now and then: every read and
 * write of the database, and all work on [Dispatchers.IO], starts at least
 * [LATE_MS] late.
 *
 * Give it to the test runner as its `listener`, as CI does for the test classes
 * that a pull request adds or changes: see CONTRIBUTING.md.
 */
class SlowBackgroundWork : RunListener() {

    override fun testRunStarted(description: Description) {
        Log.i("SlowBackgroundWork", "The app's background work starts $LATE_MS ms late")
        ArchTaskExecutor.getInstance().setDelegate(LateDatabase)
        // One nap on each thread of Dispatchers.IO and as many in its queue, so the app's work always waits behind one.
        val naps = CoroutineScope(Dispatchers.IO)
        repeat(2 * IO_THREADS) {
            naps.launch {
                while (true) {
                    Thread.sleep(LATE_MS)
                    yield()
                }
            }
        }
    }

    /** Runs Room's queries as always, only later. */
    private object LateDatabase : DefaultTaskExecutor() {
        private val timer = Executors.newSingleThreadScheduledExecutor()

        override fun executeOnDiskIO(runnable: Runnable) {
            timer.schedule({ super.executeOnDiskIO(runnable) }, LATE_MS, TimeUnit.MILLISECONDS)
        }
    }

    private companion object {
        /** Longer than the app's animations: `waitForIdle()` waits for those, which gives a test time it can't count on. */
        const val LATE_MS = 500L

        /** The threads of [Dispatchers.IO], on a device with no more processor cores than that. */
        const val IO_THREADS = 64
    }
}

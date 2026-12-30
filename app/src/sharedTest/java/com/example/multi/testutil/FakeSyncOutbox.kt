package com.example.multi.testutil

import com.example.multi.data.sync.SyncOutbox

/** Android for tests. It only remembers whether it has something to do once there's a connection: the test does that. */
class FakeSyncOutbox : SyncOutbox {

    @Volatile
    override var isWaiting = false

    /** How often Android was asked. It stops listening to an app that asks too often. */
    @Volatile
    var timesAsked = 0

    override fun sendWhenConnected() {
        isWaiting = true
        timesAsked++
    }

    override fun cancel() {
        isWaiting = false
    }
}

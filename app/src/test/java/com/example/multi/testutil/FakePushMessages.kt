package com.example.multi.testutil

import com.example.multi.data.sync.PushMessages

/** Firebase for tests. It takes its time: the test gives its answer to sync's `onPushAddress()`. */
class FakePushMessages : PushMessages {

    override var address: String? = null

    /** What was asked of it, in order: "register" or "unregister". */
    val asked = mutableListOf<String>()

    override fun register() {
        asked += "register"
    }

    override fun unregister() {
        asked += "unregister"
    }
}

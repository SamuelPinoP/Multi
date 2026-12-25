package com.example.multi.testutil

import com.example.multi.data.sync.AiMultiSync
import com.example.multi.data.sync.SyncProblem
import com.example.multi.data.sync.SyncStatus
import kotlinx.coroutines.flow.MutableStateFlow

/** Sync for tests: it only notes what asked for one. */
class FakeAiMultiSync : AiMultiSync {

    override val status = MutableStateFlow(SyncStatus())
    override val accountId = MutableStateFlow<String?>(null)

    /**
     * What asked for a sync, in order: "open", "leave", "connect", "upload", "sign out", "address <it>",
     * "changed at <when>", "sync" or "send changes".
     */
    val asked = mutableListOf<String>()

    /** Why what changed on the phone can't be sent, or null when it can. */
    var problem: SyncProblem? = null

    override fun onOpen() {
        asked += "open"
    }

    override fun onLeave() {
        asked += "leave"
    }

    override fun onConnect() {
        asked += "connect"
    }

    override fun onUpload() {
        asked += "upload"
    }

    override fun onSignOut() {
        asked += "sign out"
    }

    override fun onPushAddress(address: String) {
        asked += "address $address"
    }

    override suspend fun onChanged(sentAt: Long) {
        asked += "changed at $sentAt"
    }

    override suspend fun sync() {
        asked += "sync"
    }

    override suspend fun sendChanges(): SyncProblem? {
        asked += "send changes"
        return problem
    }
}

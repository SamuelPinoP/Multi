package com.example.multi.testutil

import com.example.multi.data.sync.AiMultiSync
import com.example.multi.data.sync.ApartItem
import com.example.multi.data.sync.SyncProblem
import com.example.multi.data.sync.SyncStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow

/** Sync for tests: it only notes what asked for one. */
class FakeAiMultiSync : AiMultiSync {

    override val status = MutableStateFlow(SyncStatus())
    override val accountId = MutableStateFlow<String?>(null)
    override val apart = MutableStateFlow(emptyList<ApartItem>())

    /**
     * What asked for a sync, in order: "open", "leave", "connect", "try again", "upload", "upload <item>", "leave out",
     * "added told", "sign out", "address <it>", "changed at <when>", "sync", "send changes" or "send waiting".
     */
    val asked = mutableListOf<String>()

    /** Why what changed on the phone can't be sent, or null when it can. */
    var problem: SyncProblem? = null

    /** Holds [sendWaiting] until it completes. */
    var gate: CompletableDeferred<Unit>? = null

    override fun onOpen() {
        asked += "open"
    }

    override fun onLeave() {
        asked += "leave"
    }

    override fun onConnect() {
        asked += "connect"
    }

    override fun onTryAgain() {
        asked += "try again"
    }

    override fun onUpload(uuid: String?) {
        asked += if (uuid == null) "upload" else "upload $uuid"
    }

    override fun onLeaveOut() {
        asked += "leave out"
    }

    override fun onAddedTold() {
        asked += "added told"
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

    override suspend fun sendWaiting(): Boolean {
        asked += "send waiting"
        gate?.await()
        return problem == null
    }
}

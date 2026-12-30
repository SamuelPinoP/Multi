package com.example.multi.testutil

import com.example.multi.data.attachments.AiMultiFiles
import com.example.multi.data.attachments.FilesException
import com.example.multi.data.attachments.FilesStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow

/** The files on tasks and notes for tests, without AI Multi: it only notes what it was asked. */
class FakeAiMultiFiles : AiMultiFiles {

    override val status = MutableStateFlow(FilesStatus())
    override val isPhoneFull = MutableStateFlow(false)

    /** What was asked, in order: "synced <version>", "changed", "go on", "settle", "get <file>" or "remove <file>". */
    val asked = mutableListOf<String>()

    /** The files that only this phone has, by their names, or null when AI Multi can't say. */
    var onlyHere: List<String>? = emptyList()

    /** The files that stay when the person removes them from the phone, since they are the last ones. */
    var last: Set<String> = emptySet()

    /** Holds [settle] until it completes, as files on their way do. */
    var gate: CompletableDeferred<Unit>? = null

    /** Why AI Multi can't say whether another device has a file, or null when it can. */
    var problem: FilesException? = null

    override fun onSynced(version: String?) {
        asked += "synced $version"
    }

    override fun onChanged() {
        asked += "changed"
    }

    override suspend fun goOn() {
        asked += "go on"
    }

    override suspend fun settle() {
        asked += "settle"
        gate?.await()
    }

    override fun get(uuid: String) {
        asked += "get $uuid"
    }

    override suspend fun removeFromPhone(uuid: String): Boolean {
        asked += "remove $uuid"
        problem?.let { throw it }
        return uuid !in last
    }

    override suspend fun attachedOnlyHere(): List<String>? = onlyHere
}

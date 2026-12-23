package com.example.multi.testutil

import com.example.multi.data.attachments.Attachment
import com.example.multi.data.attachments.AttachmentsRepository
import com.example.multi.data.attachments.FileState
import com.example.multi.data.attachments.FilesException
import com.example.multi.data.attachments.FilesOf
import com.example.multi.data.attachments.MissingReason
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/** The files on tasks and notes for tests, in memory. A file that's added is called what the person picked. */
class FakeAttachmentsRepository : AttachmentsRepository {

    val files = MutableStateFlow<Map<FilesOf, List<Attachment>>>(emptyMap())

    /** What was asked, in order: "get <file>", "remove <file>", "delete <file>" or "clear <file>". */
    val asked = mutableListOf<String>()

    /** Why files can't be added, by what the person picked. */
    val refusals = mutableMapOf<String, String>()

    /** Adding files waits for this one, when there is one. */
    var addingWaitsFor: CompletableDeferred<Unit>? = null

    /** Why a file doesn't come when the person asks for it, or null when it does. */
    var missing: MissingReason? = null

    /** The files that stay when the person removes them from the phone, since they are the last ones. */
    var last: Set<String> = emptySet()

    /** Why AI Multi can't say whether another device has a file, or null when it can. */
    var problem: FilesException? = null

    /** When true, everything fails. */
    var fails = false

    fun on(item: FilesOf): List<Attachment> = files.value[item].orEmpty()

    fun put(item: FilesOf, vararg files: Attachment) {
        this.files.value += item to on(item) + files
    }

    override fun observeFilesOn(item: FilesOf): Flow<List<Attachment>> =
        if (fails) flow { throw IllegalStateException("boom") } else files.map { it[item].orEmpty() }

    override suspend fun add(item: FilesOf, picked: List<String>): List<String> {
        work()
        addingWaitsFor?.await()
        val added = picked - refusals.keys
        put(item, *added.map { Attachment(uuid = it, name = it, type = "image/jpeg", size = 1, state = FileState.Here()) }.toTypedArray())
        return picked.mapNotNull { refusals[it] }
    }

    override suspend fun get(uuid: String): MissingReason? {
        asked += "get $uuid"
        work()
        return missing
    }

    override suspend fun removeFromPhone(uuid: String): Boolean {
        asked += "remove $uuid"
        work()
        problem?.let { throw it }
        return uuid !in last
    }

    override suspend fun delete(uuid: String) {
        asked += "delete $uuid"
        work()
        files.value = files.value.mapValues { (_, files) -> files.filterNot { it.uuid == uuid } }
    }

    override suspend fun clearProblem(uuid: String) {
        asked += "clear $uuid"
        work()
    }

    /** Takes (virtual) time like the real one, so code that doesn't wait for it fails tests. */
    private suspend fun work() {
        delay(1)
        if (fails) throw IllegalStateException("boom")
    }
}

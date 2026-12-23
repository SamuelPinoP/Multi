package com.example.multi.data.chats

import com.example.multi.data.attachments.FileToGet
import com.example.multi.data.attachments.MissingReason
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Gets the files of the chats to this phone (#859), a few at a time. AI Multi
 * only says where they are, once for all the photos that come on the screen
 * together. The files themselves come straight from the cloud.
 *
 * @param scope outlives the screens, and runs on one thread, the one that everything here is called on.
 * @param links asks AI Multi for links to files, by their IDs. One that's gone has none.
 * @param download gets a file over its link into another one, and says how many bytes have come so far.
 */
internal class ChatDownloads(
    private val files: ChatFiles,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val links: suspend (projectId: String, ids: List<String>) -> Map<String, String>,
    private val download: (file: FileToGet, to: File, onBytes: (Long) -> Unit) -> Unit,
) {
    private class Wanted(val projectId: String, val file: ChatFile) {
        var job: Job? = null

        /** How many wait for it. */
        var waiting = 0

        /** Whether AI Multi has said where it is, or that it's gone. */
        var isAskedFor = false
        var link: String? = null
    }

    /** The files that are on their way or wait for their turn, by their IDs. */
    private val wanted = linkedMapOf<String, Wanted>()

    private val turns = Semaphore(AT_ONCE)
    private val asking = Mutex()

    private val _coming = MutableStateFlow<Map<String, Float?>>(emptyMap())

    /** How much of each file that's on its way has come, from 0 to 1, or null before its first byte. */
    val coming: StateFlow<Map<String, Float?>> = _coming

    private val _missing = MutableStateFlow<Map<String, MissingReason>>(emptyMap())

    /** Why files didn't come, by their IDs. */
    val missing: StateFlow<Map<String, MissingReason>> = _missing

    /**
     * Gets [file], unless it's here. Returns whether it is, once that's clear. When nobody waits for it any more before its
     * turn, such as for a photo that the person has scrolled past, it doesn't come.
     */
    suspend fun get(projectId: String, file: ChatFile): Boolean {
        if (withContext(io) { files.find(file.id) } != null) return true
        val want = wanted.getOrPut(file.id) { Wanted(projectId, file) }
        want.waiting++
        if (want.job == null) want.job = scope.launch { bring(want) }
        try {
            want.job?.join()
        } finally {
            want.waiting--
        }
        return withContext(io) { files.find(file.id) } != null
    }

    private suspend fun bring(want: Wanted) {
        val id = want.file.id
        _missing.update { it - id }
        _coming.update { it + (id to null) }
        try {
            val reason = turns.withPermit { if (want.waiting > 0) attempt(want) else null }
            if (reason != null) _missing.update { it + (id to reason) }
        } finally {
            wanted.remove(id, want)
            _coming.update { it - id }
        }
    }

    /** Returns why the file didn't come, or null once it's here. */
    private suspend fun attempt(want: Wanted): MissingReason? {
        val file = want.file
        if (!withContext(io) { files.hasRoomFor(file.size) }) return MissingReason.PhoneFull
        return try {
            val link = linkTo(want) ?: return MissingReason.Gone
            withContext(io) {
                files.bring(want.projectId, file, isUnsent = false) { part ->
                    download(FileToGet(file.id, file.type, file.size, checksum = null, link), part) { bytes ->
                        ensureActive()
                        _coming.update { it + (file.id to progress(bytes, file.size)) }
                    }
                }
            }
            null
        } catch (e: ChatException) {
            MissingReason.Failed
        } catch (e: IOException) {
            MissingReason.Failed
        }
    }

    /** Where the file is, or null when it's gone. */
    private suspend fun linkTo(want: Wanted): String? = asking.withLock {
        if (!want.isAskedFor) {
            // The other photos on the screen come here in the same moment.
            delay(GATHER_MS)
            val together = wanted.values.filter { it.projectId == want.projectId && it.waiting > 0 && !it.isAskedFor && it !== want }
            val asked = listOf(want) + together.take(MOST_LINKS - 1)
            val found = links(want.projectId, asked.map { it.file.id })
            asked.forEach {
                it.isAskedFor = true
                it.link = found[it.file.id]
            }
        }
        want.link
    }

    /** Nothing of a chat comes any more, or of any chat. */
    fun stop(projectId: String? = null) {
        val stopped = wanted.values.filter { projectId == null || it.projectId == projectId }
        stopped.forEach { it.job?.cancel() }
        val ids = stopped.map { it.file.id }.toSet()
        wanted -= ids
        _coming.update { it - ids }
        if (projectId == null) _missing.value = emptyMap()
    }

    private companion object {
        const val AT_ONCE = 3

        /** AI Multi's limit for one request. */
        const val MOST_LINKS = 50
        const val GATHER_MS = 50L
    }
}

/** How much [bytes] are of [size], in steps of a hundredth, so that a screen doesn't draw every chunk. */
internal fun progress(bytes: Long, size: Long): Float = if (size > 0) (bytes * 100 / size).coerceAtMost(100) / 100f else 0f

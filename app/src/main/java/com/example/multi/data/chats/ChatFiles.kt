package com.example.multi.data.chats

import android.annotation.SuppressLint
import android.content.Context
import com.example.multi.data.attachments.PrivateAttachedFiles
import com.example.multi.data.attachments.fileExtension
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.IOException

/**
 * The files of the project chats on this phone (#859), in the app's private
 * storage, which other apps can't read:
 *
 * - [unsent] has the ones that the person adds to a message, until AI Multi
 *   has it. Only the person takes one of these away.
 * - [copies] has the ones from AI Multi that were seen or opened here, so that
 *   they open again without a download. Past [maxCopies] bytes, those that
 *   weren't opened for longest go. Android may empty this folder, too.
 *
 * Each chat has a folder of its own in both, so that it can go at once. A file
 * is only here once all of it is. Everything here reads or writes the storage,
 * so it has to run off the main thread, but for [here].
 *
 * @param freeSpace how many bytes the phone has left.
 * @param now the time in epoch milliseconds, a fixed clock in tests.
 */
@SuppressLint("UsableSpace") // Lint would also count what Android can free by emptying other apps' caches.
internal class ChatFiles(
    private val unsent: File,
    private val copies: File,
    private val maxCopies: Long = MAX_COPIES,
    private val freeSpace: () -> Long = { unsent.apply { mkdirs() }.usableSpace },
    private val now: () -> Long = System::currentTimeMillis,
) {
    constructor(context: Context) : this(File(context.filesDir, DIRECTORY), File(context.cacheDir, DIRECTORY))

    private val _here = MutableStateFlow<Map<String, File>?>(null)

    /** The files that are here, by their IDs, or null while nobody has read the storage yet, which [list] does. */
    val here: StateFlow<Map<String, File>?> = _here

    /** The files whose bytes are on their way, by their IDs, with their chats. One that's taken out doesn't come any more. */
    private val arriving = mutableMapOf<String, String>()

    /** The files that are here, by their IDs. Read once: nothing else puts files there. */
    @Synchronized
    fun list(): Map<String, File> = _here.value ?: run {
        val files = listOf(unsent, copies).flatMap { folder -> folder.walk().filter { it.isFile } }
        val (parts, whole) = files.partition { it.name.endsWith(PART) }
        // The app ended before all of these were here.
        parts.forEach { it.delete() }
        whole.associateBy { it.name.substringBefore('.') }.also { _here.value = it }
    }

    /** The file [id], or null when it isn't here, also because Android has taken it away since. */
    @Synchronized
    fun find(id: String): File? {
        val file = list()[id] ?: return null
        if (file.isFile) return file
        _here.value = list() - id
        return null
    }

    /**
     * Puts a file here, whose bytes [write] writes to the file that it gets.
     *
     * @param isUnsent whether the person adds it, or else it's a copy of one on AI Multi.
     * @throws IOException when the storage doesn't take it, or when it was deleted before all of it was here.
     */
    fun bring(projectId: String, file: ChatFile, isUnsent: Boolean, write: (File) -> Unit) {
        val to = place(if (isUnsent) unsent else copies, projectId, file)
        val part = File(to.path + PART)
        synchronized(this) {
            list()
            arriving[file.id] = projectId
            to.parentFile?.mkdirs()
        }
        try {
            write(part)
            synchronized(this) {
                if (file.id !in arriving || !part.renameTo(to)) throw IOException("Couldn't keep a chat's file")
                to.setLastModified(now())
                _here.value = list() + (file.id to to)
                if (!isUnsent) dropOldest(but = to)
            }
        } finally {
            synchronized(this) { arriving -= file.id }
            part.delete()
        }
    }

    /** AI Multi has the message with the file [sent], and calls it [file] there. What's here of it becomes the copy of that one. */
    @Synchronized
    fun move(projectId: String, sent: ChatFile, file: ChatFile) {
        val from = find(sent.id) ?: return
        val to = place(copies, projectId, file)
        to.parentFile?.mkdirs()
        if (!from.renameTo(to)) return delete(listOf(sent.id))
        to.setLastModified(now())
        // Under both, so that the message on the screen has it at every moment.
        _here.value = list() + (sent.id to to) + (file.id to to)
        dropOldest(but = to)
    }

    private fun dropOldest(but: File) {
        val files = copies.walk().filter { it.isFile && !it.name.endsWith(PART) }.sortedBy { it.lastModified() }.toList()
        var size = files.sumOf { it.length() }
        for (file in files) {
            if (size <= maxCopies) break
            if (file == but) continue
            size -= file.length()
            drop { it == file }
        }
    }

    /** The person has opened the file [id], so it's one of the last to go. */
    @Synchronized
    fun touch(id: String) {
        find(id)?.setLastModified(now())
    }

    @Synchronized
    fun delete(ids: Collection<String>) {
        arriving -= ids.toSet()
        val files = ids.mapNotNull { list()[it] }.toSet()
        drop { it in files }
    }

    /** Deletes every file of a chat. */
    @Synchronized
    fun forget(projectId: String) {
        arriving.values.removeAll { it == projectId }
        listOf(unsent, copies).map { File(it, projectId) }.forEach { folder ->
            drop { it.parentFile == folder }
            folder.deleteRecursively()
        }
    }

    /** Deletes every file of every chat. */
    @Synchronized
    fun clear() {
        arriving.clear()
        unsent.deleteRecursively()
        copies.deleteRecursively()
        _here.value = emptyMap()
    }

    /** The chats that have files here, by their projects. */
    fun chats(): Set<String> = listOf(unsent, copies).flatMap { it.list().orEmpty().toList() }.toSet()

    /**
     * Deletes the files that the person added, but for these, which a message or a box has: the app may have ended at a bad
     * moment. One that's less than an hour old stays, since it may be on its way from a box to a message.
     */
    @Synchronized
    fun keepUnsent(ids: Set<String>) {
        val old = now() - LOOSE_MS
        delete(list().filter { (id, file) -> id !in ids && file.startsWith(unsent) && file.lastModified() < old }.keys)
    }

    /** Whether [size] more bytes leave the phone enough room for everything else. */
    fun hasRoomFor(size: Long): Boolean = freeSpace() - size >= PrivateAttachedFiles.KEPT_FREE

    private fun drop(isDropped: (File) -> Boolean) {
        val (gone, kept) = list().entries.partition { isDropped(it.value) }
        gone.forEach { it.value.delete() }
        if (gone.isNotEmpty()) _here.value = kept.associate { it.key to it.value }
    }

    /** Named after its ID, so nobody can choose where it goes, with its extension, by which other apps know what it is. */
    private fun place(folder: File, projectId: String, file: ChatFile): File {
        if (!isChatId(projectId) || !isChatId(file.id)) throw IOException("Not a chat's file")
        val extension = fileExtension(file.name).takeIf { EXTENSION.matches(it) }
        return File(File(folder, projectId), if (extension == null) file.id else "${file.id}.$extension")
    }

    companion object {
        /** The folder in the app's files, which `backup_rules.xml` and `data_extraction_rules.xml` name too, and in its cache. */
        const val DIRECTORY = "chat-files"

        /** How many bytes of files from AI Multi the phone keeps. */
        const val MAX_COPIES = 200L * 1024 * 1024

        private const val LOOSE_MS = 60 * 60 * 1000L
        private const val PART = ".part"
        private val EXTENSION = Regex("[a-z0-9]{1,10}")
    }
}

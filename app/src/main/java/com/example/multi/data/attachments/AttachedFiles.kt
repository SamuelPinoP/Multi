package com.example.multi.data.attachments

import android.annotation.SuppressLint
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Where the files attached to tasks and notes are on this phone (#864): in the
 * app's private storage, which other apps can't read, each under its
 * attachment's uuid.
 *
 * A file is only there once all of it is. Until then its bytes go to another
 * file beside it, from [start] to [finish]; what the app left halfway when it
 * ended is deleted. Everything here reads or writes the storage, so it has to
 * run off the main thread, but for [here].
 */
interface AttachedFiles {

    /** The uuids of the files that are here, or null while nobody has read the storage yet, which [list] does. */
    val here: StateFlow<Set<String>?>

    /**
     * The uuids of the files that are here.
     *
     * @throws IOException when the storage can't be read, which isn't the same as having no files.
     */
    fun list(): Set<String>

    /** The file [uuid], to read. It may not be here. */
    fun file(uuid: String): File

    /** An empty file for the bytes of the file [uuid]. They count once [finish] says that they are all there. */
    fun start(uuid: String): File

    /** Whether the bytes of the file [uuid] are on their way, from [start] to [finish] or [cancel]. */
    fun isStarted(uuid: String): Boolean

    fun finish(uuid: String)

    /** Deletes what [start] gave, if [finish] didn't take it. */
    fun cancel(uuid: String)

    /** Gives the file [from] the uuid [to]. Nothing happens if it isn't here, such as when it has it already. */
    fun rename(from: String, to: String)

    /** Deletes the file [uuid]. Nothing happens when it's gone already. */
    fun delete(uuid: String)

    /** Whether [size] more bytes leave the phone enough room for everything else. */
    fun hasRoomFor(size: Long): Boolean
}

/**
 * [AttachedFiles] in [directory], which is `files/attachments/` in the app's private storage.
 *
 * @param freeSpace how many bytes the phone has left.
 */
class PrivateAttachedFiles(
    private val directory: File,
    // Without what Android could make free by emptying other apps' caches.
    @SuppressLint("UsableSpace")
    private val freeSpace: () -> Long = { directory.usableSpace },
) : AttachedFiles {

    constructor(context: Context) : this(File(context.filesDir, DIRECTORY))

    private val _here = MutableStateFlow<Set<String>?>(null)
    override val here: StateFlow<Set<String>?> = _here

    /** Read once: nothing else changes what's in [directory]. */
    @Synchronized
    override fun list(): Set<String> = _here.value ?: run {
        directory.mkdirs()
        val names = directory.list() ?: throw IOException("Can't read the attached files")
        names.filter { it.endsWith(PART) }.forEach { File(directory, it).delete() }
        names.filterTo(HashSet(), ::isUuid).also { _here.value = it }
    }

    override fun file(uuid: String): File {
        require(isUuid(uuid)) { "Not an attached file: $uuid" }
        return File(directory, uuid)
    }

    private fun part(uuid: String) = File(directory, file(uuid).name + PART)

    @Synchronized
    override fun start(uuid: String): File {
        list()
        return part(uuid).also { it.writeBytes(ByteArray(0)) }
    }

    @Synchronized
    override fun isStarted(uuid: String): Boolean {
        list()
        return part(uuid).isFile
    }

    @Synchronized
    override fun finish(uuid: String) {
        if (!part(uuid).renameTo(file(uuid))) throw IOException("Couldn't keep an attached file")
        _here.value = list() + uuid
    }

    override fun cancel(uuid: String) {
        part(uuid).delete()
    }

    @Synchronized
    override fun rename(from: String, to: String) {
        if (from !in list()) return
        if (!file(from).renameTo(file(to))) throw IOException("Couldn't rename an attached file")
        _here.value = list() - from + to
    }

    @Synchronized
    override fun delete(uuid: String) {
        if (uuid !in list()) return
        file(uuid).delete()
        _here.value = list() - uuid
    }

    override fun hasRoomFor(size: Long): Boolean {
        directory.mkdirs()
        return freeSpace() - size >= KEPT_FREE
    }

    companion object {
        /** The folder in the app's files, which `backup_rules.xml` and `data_extraction_rules.xml` name too. */
        const val DIRECTORY = "attachments"

        /** Android calls a phone's storage low from about here on, and things stop working. */
        const val KEPT_FREE = 500L * 1024 * 1024

        private const val PART = ".part"

        /** AI Multi's IDs and the phone's own, so that a name can never reach outside [directory]. */
        private val UUID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

        private fun isUuid(name: String): Boolean = UUID.matches(name)
    }
}

/** The SHA-256 of this file, in lower-case hex. */
internal fun File.checksum(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    inputStream().use { input ->
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.toHex()
}

/** What the digest comes to, in lower-case hex. */
internal fun MessageDigest.toHex(): String =
    digest().joinToString("") { byte -> (byte.toInt() and 0xff).toString(16).padStart(2, '0') }

internal const val BUFFER_SIZE = 64 * 1024

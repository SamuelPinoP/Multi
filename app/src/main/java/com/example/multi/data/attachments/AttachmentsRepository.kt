package com.example.multi.data.attachments

import com.example.multi.data.EventDatabase
import com.example.multi.data.newUuid
import com.example.multi.data.sync.SyncKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64

/** What files are on: a task or a note, by its [uuid]. The [kind] is the one that `sync_items` has. */
data class FilesOf(val kind: String, val uuid: String) {

    companion object {
        fun task(uuid: String) = FilesOf(SyncKind.TASK.key, uuid)

        fun note(uuid: String) = FilesOf(SyncKind.NOTE.key, uuid)
    }
}

/**
 * A file on a task or a note, as their pages show it (#865).
 *
 * @property type what it is, as in `image/jpeg`.
 * @property size in bytes.
 * @property file the file itself, or null while it isn't here.
 * @property preview a small picture of it in base64, to show while it isn't here, or null.
 * @property isShared whether AI Multi has it, so that it can be on other devices too.
 * @property problem why AI Multi didn't take it, or didn't delete it, in its own words for the person, or null.
 * @property recording what makes it a voice note's recording (#907), or null for any other file.
 */
data class Attachment(
    val uuid: String,
    val name: String,
    val type: String,
    val size: Long,
    val state: FileState,
    val file: File? = null,
    val preview: String? = null,
    val isShared: Boolean = false,
    val problem: String? = null,
    val recording: Recording? = null,
) {
    val isPhoto: Boolean get() = isPhoto(type)
    val isVideo: Boolean get() = isVideo(type)
}

/** Where a file is, for the person. Progress goes from 0 to 1, and is null while nobody knows it. */
sealed interface FileState {

    /**
     * It's on this phone.
     *
     * @property sending how much of it has gone to the other devices, while it's on its way there.
     * @property waitsForRoom whether other devices need it, and AI Multi's cloud has no room for it yet.
     */
    data class Here(val sending: Float? = null, val waitsForRoom: Boolean = false) : FileState

    /** The person has just picked it, and it's being copied to the app. */
    data class Adding(val progress: Float?) : FileState

    data class Coming(val progress: Float?) : FileState

    /** It isn't here, for this [reason], or for one that this run of the app doesn't know. */
    data class Missing(val reason: MissingReason?) : FileState

    /** The person removed it from this phone only. */
    data object Removed : FileState

    /** The phone's storage hasn't said yet what's here. */
    data object Unknown : FileState
}

/**
 * The files on tasks and notes, for their pages (#865).
 *
 * They're on the phone first, with AI Multi or without. [AiMultiFiles] keeps
 * them in step with the person's other devices, in builds and on phones that
 * connect to it.
 */
interface AttachmentsRepository {

    /** Emits the files on [item], in order, with the ones being added last, and again on every change to them and to how far they've come. */
    fun observeFilesOn(item: FilesOf): Flow<List<Attachment>>

    /**
     * Adds the files that the person [picked], by their URIs, to [item]. They show there at once, and go on being added if
     * the page closes meanwhile.
     *
     * @return why some of them weren't added, in words for the person.
     */
    suspend fun add(item: FilesOf, picked: List<String>): List<String>

    /**
     * Gets the file [uuid] from another device.
     *
     * @return null once it's here, or why it doesn't come now.
     */
    suspend fun get(uuid: String): MissingReason?

    /**
     * Removes the file [uuid] from this phone only.
     *
     * @return false if it's still here, because no other device has it.
     * @throws FilesException when AI Multi can't say whether another device has it.
     */
    suspend fun removeFromPhone(uuid: String): Boolean

    /** Deletes the file [uuid] from every device of everyone. */
    suspend fun delete(uuid: String)

    /** Forgets the [Attachment.problem] of the file [uuid]. One that AI Multi didn't take goes to it again. */
    suspend fun clearProblem(uuid: String)
}

/**
 * [AttachmentsRepository] with the database and the [files] on this phone.
 *
 * A file that's being added is in the database from the start, so that it has
 * its place among the others, and nothing attaches it before all of it is here.
 *
 * @param sync tells the person's other devices, or null in a build without AI Multi.
 * @param scope outlives the screens, so that leaving one doesn't stop what it started.
 */
class RoomAttachmentsRepository(
    database: EventDatabase,
    private val files: AttachedFiles,
    private val picked: PickedFiles,
    private val previews: Previews,
    private val sync: AiMultiFiles?,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : AttachmentsRepository {

    private val dao = database.attachmentDao()

    /** The files being added, by their uuids, each with how many of its bytes are here. */
    private val adding = MutableStateFlow<Map<String, Long>>(emptyMap())

    /** Held while the files on an item are counted, so that two times twenty files don't both fit. */
    private val counting = Mutex()

    /** Why a file isn't added, in [words] for the person, or null when they don't have to hear it. */
    private class RefusedException(val words: String?) : Exception()

    override fun observeFilesOn(item: FilesOf): Flow<List<Attachment>> = combine(
        dao.observeFilesOf(item.kind, item.uuid), files.here, sync?.status ?: flowOf(FilesStatus()), adding,
    ) { saved, _, status, _ ->
        // Read in this order: a file is here just before it isn't being added any more, and it would be gone in between.
        val adding = adding.value
        val here = files.here.value
        saved.mapNotNull { it.toAttachment(adding[it.uuid], here, status) }
    }.onStart {
        // Reads the storage if nobody has yet. When it can't be read, the files still show, without what's in them.
        runCatching { files.list() }
    }.distinctUntilChanged().flowOn(io)

    /**
     * This file as its page shows it, or null when it isn't anywhere: the app ended before all of it was here.
     *
     * @param added how many of its bytes are here, while it's being added.
     */
    private fun AttachmentEntity.toAttachment(added: Long?, here: Set<String>?, status: FilesStatus): Attachment? {
        val stored = here?.let(::storedAs)
        val state = when {
            added != null -> FileState.Adding(if (size > 0) (added.toFloat() / size).coerceAtMost(1f) else null)
            here == null -> FileState.Unknown
            stored != null -> FileState.Here(sending = status.going[uuid], waitsForRoom = uuid in status.noRoom)
            !attached -> return null
            uuid in status.coming -> FileState.Coming(status.coming[uuid])
            removed -> FileState.Removed
            else -> FileState.Missing(status.missing[uuid])
        }
        return Attachment(
            uuid, name, type, size, state, stored?.let(files::file), preview, isShared = attached, problem = problem,
            recording = recordingSeconds?.let { Recording(madeAt = recordedAt ?: 0, seconds = it, news = newsOfWords()) },
        )
    }

    private fun AttachmentEntity.newsOfWords(): WordsNews? = when {
        recordingWords != RecordingWords.PENDING -> null
        isUnfinished -> WordsNews.WRITING
        wordsHere == WordsHere.MISSING -> WordsNews.MISSING
        wordsHere == WordsHere.SOME_MISSING -> WordsNews.SOME_MISSING
        else -> WordsNews.NOT_WRITTEN
    }

    override suspend fun add(item: FilesOf, picked: List<String>): List<String> = toTheEnd {
        val refusals = mutableListOf<String>()
        accept(item, picked, refusals).forEach { (uuid, file) ->
            refusals += listOfNotNull(attempt(uuid, file.name) { bring(uuid, file) })
        }
        refusals
    }

    /**
     * Puts those of the [picked] files that can be there on [item], without their bytes yet, and says of the others in
     * [refusals] why they can't.
     *
     * @return them by their new uuids.
     */
    private suspend fun accept(item: FilesOf, picked: List<String>, refusals: MutableList<String>): Map<String, PickedFile> =
        counting.withLock {
            // In this order, as in [observeFilesOn].
            val adding = adding.value
            val here = files.list()
            val saved = dao.getFilesOf(item.kind, item.uuid).filterNot { it.deleted }
            // The app may have ended while some were being added. A recording can be done just now (#907).
            val (known, lost) = saved.partition {
                it.attached || it.uuid in adding || it.storedAs(here) != null || files.isStarted(it.uuid) || it.uuid in files.list()
            }
            lost.forEach { dao.forget(it.uuid) }

            val accepted = mutableMapOf<String, PickedFile>()
            for (uri in picked) {
                val file = try {
                    this.picked.look(uri)
                } catch (e: IOException) {
                    refusals += unreadable(name = null)
                    continue
                }
                val refusal = if (known.size + accepted.size >= MAX_FILES) tooMany(file.name) else refusalOf(file.name, file.size)
                if (refusal != null) {
                    refusals += refusal
                    continue
                }
                val uuid = newUuid()
                refusals += listOfNotNull(
                    attempt(uuid, file.name) {
                        // In this order: what's in the database and neither here nor on its way is deleted.
                        files.start(uuid)
                        this.adding.update { it + (uuid to 0L) }
                        dao.add(
                            AttachmentEntity(
                                uuid = uuid, kind = item.kind, itemUuid = item.uuid, position = 0, name = file.name,
                                type = fileType(file.name), size = file.size ?: 0, checksum = "",
                            )
                        )
                        accepted[uuid] = file
                    }
                )
            }
            accepted
        }

    /**
     * Does [step] to add the file [uuid], which is called [name]. If it fails, nothing is left of the file, and the ones
     * after it still have their turn.
     *
     * @return why it failed, in words for the person, or null.
     */
    private suspend fun attempt(uuid: String, name: String, step: suspend () -> Unit): String? {
        val why = try {
            step()
            return null
        } catch (e: CancellationException) {
            throw e
        } catch (e: RefusedException) {
            e.words
        } catch (e: IOException) {
            if (files.hasRoomFor(0)) unreadable(name) else noRoomFor(name)
        } catch (e: Exception) {
            "“$name” couldn't be attached. Try again."
        }
        files.cancel(uuid)
        // This fails too when the phone is full. Nothing shows a file that is neither here nor on its way, and it goes later.
        runCatching { dao.forget(uuid) }
        adding.update { it - uuid }
        return why
    }

    /** Copies [from] to the app, as the file [uuid] that [accept] made. */
    private suspend fun bring(uuid: String, from: PickedFile) {
        if (!files.hasRoomFor(from.size ?: 0)) throw RefusedException(noRoomFor(from.name))
        val file = files.start(uuid)
        val digest = MessageDigest.getInstance("SHA-256")
        val size = copy(uuid, from, file, digest)
        refusalOf(from.name, size)?.let { throw RefusedException(it) }
        val preview = previews.of(file, fileType(from.name))?.let { Base64.getEncoder().encodeToString(it) }
        val rows = dao.finishAdding(uuid, size, digest.toHex(), previewType = preview?.let { SmallPreviews.TYPE }, preview = preview)
        // Its task or note was deleted for good meanwhile.
        if (rows == 0) throw RefusedException(null)
        files.finish(uuid)
        adding.update { it - uuid }
        sync?.onChanged()
    }

    /** @return how many bytes there were. */
    private fun copy(uuid: String, from: PickedFile, to: File, digest: MessageDigest): Long = picked.open(from.uri).use { input ->
        to.outputStream().use { output ->
            val buffer = ByteArray(BUFFER_SIZE)
            var size = 0L
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                size += read
                // The app that it's in may not have said how big it is, or not the truth.
                if (size > maxFileSize(from.name)) throw RefusedException(tooBig(from.name))
                digest.update(buffer, 0, read)
                output.write(buffer, 0, read)
                adding.update { it + (uuid to size) }
            }
            size
        }
    }

    override suspend fun get(uuid: String): MissingReason? {
        if (sync == null) return MissingReason.NotConnected
        sync.get(uuid)
        return sync.status.first { uuid !in it.coming }.missing[uuid]
    }

    override suspend fun removeFromPhone(uuid: String): Boolean = toTheEnd { sync?.removeFromPhone(uuid) ?: false }

    override suspend fun delete(uuid: String): Unit = toTheEnd {
        if (sync != null) {
            dao.setDeleted(uuid)
            sync.onChanged()
        } else {
            files.delete(uuid)
            dao.forget(uuid)
        }
    }

    override suspend fun clearProblem(uuid: String): Unit = toTheEnd {
        dao.setProblem(uuid, null)
        sync?.onChanged()
    }

    /** Does what a screen asked for, also if the screen closes meanwhile. */
    private suspend fun <T> toTheEnd(block: suspend () -> T): T = scope.async(io) { block() }.await()
}

package com.example.multi.data.chats

import com.example.multi.data.DraftStore
import com.example.multi.data.attachments.Attachment
import com.example.multi.data.attachments.BUFFER_SIZE
import com.example.multi.data.attachments.FileState
import com.example.multi.data.attachments.PickedFile
import com.example.multi.data.attachments.PickedFiles
import com.example.multi.data.attachments.fileType
import com.example.multi.data.attachments.maxFileSize
import com.example.multi.data.attachments.noRoomFor
import com.example.multi.data.attachments.refusalOf
import com.example.multi.data.attachments.tooBig
import com.example.multi.data.attachments.unreadable
import com.example.multi.data.newUuid
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** The most files that AI Multi takes in one message. */
const val MAX_MESSAGE_FILES = 5

/** The name that a chat's box has in the app's drafts for its files, next to its text's [chatDraftBox]. */
internal fun chatFilesDraftBox(projectId: String) = "chat-files:$projectId"

/**
 * The files in the chats' boxes (#859), which go with the next message. Each
 * one is copied to the app as the person picks it, since Android lets the app
 * read it only for a while. Like the text, they stay in the box when the app
 * closes.
 *
 * All of it is called on one thread.
 */
internal class ChatBoxFiles(
    private val files: ChatFiles,
    private val picked: PickedFiles,
    private val drafts: DraftStore,
    private val io: CoroutineDispatcher,
) {
    /** The files in each box that was looked at, by its project. */
    private val boxes = MutableStateFlow<Map<String, List<Attachment>>>(emptyMap())

    /** Why a file isn't added, in words for the person. */
    private class RefusedException(val words: String) : IOException()

    fun observe(projectId: String): Flow<List<Attachment>> = flow {
        open(projectId)
        emitAll(boxes.map { it[projectId].orEmpty() })
    }.distinctUntilChanged()

    /** Finds what was left in a box, once. */
    private suspend fun open(projectId: String) {
        if (projectId in boxes.value) return
        val here = withContext(io) { files.list() }
        boxes.update { boxes ->
            if (projectId in boxes) return@update boxes
            boxes + (projectId to kept(projectId).mapNotNull { file -> here[file.id]?.let { file.added(it) } })
        }
    }

    private fun kept(projectId: String): List<ChatFile> =
        drafts.draft(chatFilesDraftBox(projectId))?.get(FILES)?.let(::filesFromJson).orEmpty()

    /** The files that were left in the boxes of these chats, by their IDs. */
    fun keptIds(projectIds: Collection<String>): Set<String> = projectIds.flatMap(::kept).map { it.id }.toSet()

    private fun change(projectId: String, change: (List<Attachment>) -> List<Attachment>) {
        boxes.update { it + (projectId to change(it[projectId].orEmpty())) }
        val added = boxes.value.getValue(projectId).filter { it.state is FileState.Here }.map { it.toFile() }
        drafts.keep(chatFilesDraftBox(projectId), if (added.isEmpty()) emptyMap() else mapOf(FILES to added.toJson()))
    }

    /** Adds the files that the person picked, by their [uris]. Returns why some can't be, in words for the person. */
    suspend fun add(projectId: String, uris: List<String>): List<String> {
        open(projectId)
        val refusals = mutableListOf<String>()
        // All of them show at once. Then they come one after the other.
        val accepted = uris.mapNotNull { uri ->
            try {
                val found = withContext(io) { picked.look(uri) }
                // The person may have signed out meanwhile.
                val box = boxes.value[projectId] ?: return emptyList()
                if (box.size >= MAX_MESSAGE_FILES) throw RefusedException(TOO_MANY)
                refusalOf(found.name, found.size)?.let { throw RefusedException(it) }
                val file = ChatFile(newUuid(), found.name, fileType(found.name), found.size ?: 0)
                change(projectId) { it + file.toAttachment(FileState.Adding(null)) }
                file to found
            } catch (e: IOException) {
                refusals += (e as? RefusedException)?.words ?: unreadable(name = null)
                null
            }
        }
        accepted.forEach { (file, found) ->
            if (!isIn(projectId, file)) return@forEach
            try {
                val added = bring(projectId, file, found)
                change(projectId) { box -> box.map { if (it.uuid == file.id) added else it } }
            } catch (e: IOException) {
                // Unless the person has taken it out meanwhile.
                if (isIn(projectId, file)) {
                    refusals += (e as? RefusedException)?.words ?: unreadable(file.name)
                    change(projectId) { box -> box.filter { it.uuid != file.id } }
                }
            }
        }
        return refusals.distinct()
    }

    private fun isIn(projectId: String, file: ChatFile) = boxes.value[projectId].orEmpty().any { it.uuid == file.id }

    /** Copies a picked file to the app. */
    private suspend fun bring(projectId: String, file: ChatFile, from: PickedFile): Attachment = withContext(io) {
        if (!files.hasRoomFor(from.size ?: 0)) throw RefusedException(noRoomFor(from.name))
        var size = 0L
        files.bring(projectId, file, isUnsent = true) { to ->
            picked.open(from.uri).use { input ->
                to.outputStream().use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        ensureActive()
                        if (!isIn(projectId, file)) throw IOException("The file was taken out")
                        size += read
                        // The app that it's in may not have said how big it is, or not the truth.
                        if (size > maxFileSize(from.name)) throw RefusedException(tooBig(from.name))
                        output.write(buffer, 0, read)
                        from.size?.let { showProgress(projectId, file.id, progress(size, it)) }
                    }
                }
            }
            refusalOf(from.name, size)?.let { throw RefusedException(it) }
        }
        val here = files.find(file.id) ?: throw IOException("A picked file is gone")
        file.copy(size = size).added(here)
    }

    private fun showProgress(projectId: String, id: String, progress: Float) = boxes.update { boxes ->
        val box = boxes[projectId] ?: return@update boxes
        boxes + (projectId to box.map { if (it.uuid == id) it.copy(state = FileState.Adding(progress)) else it })
    }

    /** Takes a file out of a box, also while it's still being added. */
    suspend fun remove(projectId: String, id: String) {
        change(projectId) { box -> box.filter { it.uuid != id } }
        withContext(io) { files.delete(listOf(id)) }
    }

    /** Empties a box into a message, and returns the files that were in it. */
    fun take(projectId: String): List<ChatFile> {
        val (added, coming) = boxes.value[projectId].orEmpty().partition { it.state is FileState.Here }
        if (added.isNotEmpty()) change(projectId) { coming }
        return added.map { it.toFile() }
    }

    /** Empties a box whose chat has left the phone, with its files. */
    fun forget(projectId: String) {
        boxes.update { it - projectId }
        drafts.drop(chatFilesDraftBox(projectId))
    }

    private fun ChatFile.added(here: File) = toAttachment(FileState.Here(), here)

    private fun Attachment.toFile() = ChatFile(uuid, name, type, size)

    private companion object {
        /** What the draft store keeps of a box's files. */
        const val FILES = "files"

        /** AI Multi's own words. */
        const val TOO_MANY = "Please attach $MAX_MESSAGE_FILES files or fewer per message."
    }
}

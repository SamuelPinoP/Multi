package com.example.multi.data.sync

import androidx.room.withTransaction
import com.example.multi.Event
import com.example.multi.Label
import com.example.multi.Note
import com.example.multi.Project
import com.example.multi.Task
import com.example.multi.data.AudioFiles
import com.example.multi.data.EventDatabase
import com.example.multi.data.EventReminders
import com.example.multi.data.attachments.AttachedFiles
import com.example.multi.data.toModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** All there is to read of an item that is apart from the account: the [note], the [event] or the [task], and what the task has. */
data class ApartDetails(
    val note: Note? = null,
    val event: Event? = null,
    val task: Task? = null,
    val project: Project? = null,
    val labels: List<Label> = emptyList(),
)

/**
 * What is on the phone but not in the account (#908), for the person to read
 * and to delete. [AiMultiSync] lists it ([AiMultiSync.apart]) and adds it to
 * their account ([AiMultiSync.onUpload]). Only the person deletes any of it.
 */
interface ApartWork {

    /** What there is to read of the item [uuid], or null when it isn't apart any more. */
    suspend fun read(uuid: String): ApartDetails?

    /**
     * Deletes these items from this phone for good, with their recordings and
     * files. A project's labels go with it, and its tasks stay without it. One
     * that isn't apart any more stays, as it's in the person's lists by now.
     */
    suspend fun delete(uuids: List<String>)
}

/** [ApartWork] with the database. AI Multi never hears of what is deleted here: it doesn't have it, or it's another account's. */
internal class RoomApartWork(
    private val database: EventDatabase,
    private val audioFiles: AudioFiles,
    private val attachedFiles: AttachedFiles,
    private val reminders: EventReminders,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ApartWork {

    private val dao = database.syncDao()

    override suspend fun read(uuid: String): ApartDetails? = withContext(io) {
        database.withTransaction {
            when (SyncKind.of(dao.getApart(uuid)?.kind.orEmpty())) {
                SyncKind.NOTE -> dao.getNote(uuid)?.let { ApartDetails(note = it.toModel()) }
                SyncKind.EVENT -> dao.getEvent(uuid)?.let { ApartDetails(event = it.toModel()) }
                SyncKind.TASK -> dao.getTask(uuid)?.let { task ->
                    val labels = database.taskDao().getLabelUuids(uuid)
                    ApartDetails(
                        task = task.toModel(labels.toSet()),
                        project = task.projectUuid?.let { dao.getProject(it) }?.takeIf { it.deletedAt == null }?.toModel(),
                        labels = labels.mapNotNull { dao.getLabel(it) }.filter { it.deletedAt == null }.map { it.toModel() },
                    )
                }
                SyncKind.PROJECT, SyncKind.LABEL -> ApartDetails()
                null -> null
            }
        }
    }

    override suspend fun delete(uuids: List<String>): Unit = withContext(io) {
        val recordings = mutableListOf<String>()
        val attached = mutableListOf<String>()
        val events = mutableListOf<Event>()
        database.withTransaction {
            val items = PhoneItems(database, knows = emptySet())
            for (uuid in uuids) {
                val kind = SyncKind.of(dao.getApart(uuid)?.kind.orEmpty()) ?: continue
                when (kind) {
                    SyncKind.PROJECT -> dao.getLabelsIn(uuid).forEach { items.remove(SyncKind.LABEL, it) }
                    SyncKind.NOTE -> dao.getNote(uuid)?.audioFile?.let { recordings += it }
                    SyncKind.EVENT -> dao.getEvent(uuid)?.let { events += it.toModel() }
                    SyncKind.TASK, SyncKind.LABEL -> Unit
                }
                if (kind == SyncKind.NOTE || kind == SyncKind.TASK) attached += database.attachmentDao().takeFilesOf(kind.key, uuid)
                items.remove(kind, uuid)
            }
            database.taskDao().freeSubtasksOfDeletedTasks()
        }
        // Once they are gone for sure: a delete that fails never leaves a note without its recording.
        recordings.forEach(audioFiles::delete)
        attached.forEach(attachedFiles::delete)
        events.filter { it.hasValidNotificationTime() }.forEach(reminders::cancel)
    }
}

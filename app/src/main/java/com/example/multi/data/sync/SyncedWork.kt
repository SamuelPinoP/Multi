package com.example.multi.data.sync

import androidx.room.withTransaction
import com.example.multi.Event
import com.example.multi.data.AudioFiles
import com.example.multi.data.EventDatabase
import com.example.multi.data.EventReminders
import com.example.multi.data.attachments.AttachedFiles
import com.example.multi.data.isReminderPast
import com.example.multi.data.toModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What of the account's work AI Multi doesn't have, so that logging out would
 * lose it for good (#909).
 *
 * @property changes what the person made, changed or deleted, one for each item, file and chat message.
 * @property recordings the recordings of voice notes, which never leave the phone.
 * @property reminders the events' reminders that are still to ring, which don't either.
 * @property files the names of the files on tasks and notes that no other device has.
 * @property unsureFiles the names of the ones that another device may have, when AI Multi couldn't say.
 */
data class LostWork(
    val changes: Int = 0,
    val recordings: Int = 0,
    val reminders: Int = 0,
    val files: List<String> = emptyList(),
    val unsureFiles: List<String> = emptyList(),
) {
    val isNothing: Boolean get() = this == LostWork()
}

/**
 * The work of the account that the phone syncs with, which leaves the phone
 * when the person logs out (#909). What isn't in the account stays: what they
 * left out of it ([ApartWork]), and what can't go there, such as an event that
 * repeats.
 */
internal class SyncedWork(
    private val database: EventDatabase,
    private val audioFiles: AudioFiles,
    private val attachedFiles: AttachedFiles,
    private val reminders: EventReminders,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
) {

    private val dao = database.syncDao()
    private val attachments = database.attachmentDao()
    private val chats = database.chatDao()

    /** The items that stay although nobody left them out, what belongs to the ones that leave, and what would be lost with them. */
    private class Found(val staying: List<ApartItemEntity>, val recordings: List<NoteRecording>, val events: List<Event>, val lost: LostWork)

    /**
     * Has the next sync also send what the person made and deleted before AI Multi had it, which otherwise only the phone's
     * trash has. What was in there before they signed in, at the time [since], is the phone's own and stays.
     */
    suspend fun letTrashGo(since: Long) = dao.letTrashGoUp(since)

    /**
     * What would be lost if the work left the phone now.
     *
     * @param canWrite whether what is made on the phone goes to the account.
     * @param filesOnlyHere which files AI Multi says that no other device has, or null if it couldn't say.
     */
    suspend fun lost(canWrite: Boolean, filesOnlyHere: List<String>?): LostWork = withContext(io) {
        val filesHere = attachedFiles.list()
        database.withTransaction { find(canWrite, filesOnlyHere, filesHere).lost }
    }

    /**
     * Removes the account's work from the phone, all or nothing, with its
     * recordings, files and reminders, and what sync knows about it. What
     * stays is back in the app's lists, as no account is left to keep it apart
     * from. The chats go with [com.example.multi.data.chats.ProjectChats.forgetAccount].
     *
     * If something would be lost, it changes nothing, unless the person logs
     * out [anyway]. The caller holds the lock that a sync holds.
     *
     * @return what would be lost, or null when the work is gone.
     */
    suspend fun remove(canWrite: Boolean, filesOnlyHere: List<String>?, anyway: Boolean): LostWork? = withContext(io) {
        val filesHere = attachedFiles.list()
        val files = mutableListOf<String>()
        val back = mutableListOf<Event>()
        var isGone = false
        val found = database.withTransaction {
            val found = find(canWrite, filesOnlyHere, filesHere)
            if (!found.lost.isNothing && !anyway) return@withTransaction found
            val silentBefore = dao.getSilentEvents()
            dao.setApart(found.staying)
            files += attachments.takeFilesInAccount()
            attachments.clearState()
            dao.removeEverythingInAccount()
            dao.clearItems()
            dao.clearState()
            database.taskDao().freeSubtasksOfDeletedTasks()
            dao.bringBack(null)
            val stillSilent = dao.getSilentEvents().mapTo(HashSet()) { it.uuid }
            back += silentBefore.filterNot { it.uuid in stillSilent }.map { it.toModel() }
            isGone = true
            found
        }
        if (!isGone) return@withContext found.lost
        // Once the rows are gone for sure: if this fails, or the app ends here, no note is without its recording.
        found.recordings.forEach { audioFiles.delete(it.name) }
        files.forEach(attachedFiles::delete)
        found.events.forEach(reminders::cancel)
        reminders.clearShown()
        back.filter { it.hasValidNotificationTime() && !it.isReminderPast(now()) }.forEach { reminders.schedule(it) }
        null
    }

    private suspend fun find(canWrite: Boolean, filesOnlyHere: List<String>?, filesHere: Set<String>): Found {
        val staying = dao.getOnlyOnPhone(canWrite)
        val stays = staying.mapTo(HashSet()) { it.uuid }
        val recordings = dao.getRecordings().filterNot { it.uuid in stays }
        val events = dao.getEventsWithReminder().filterNot { it.uuid in stays }.map { it.toModel() }.filter { it.hasValidNotificationTime() }
        val lost = LostWork(
            changes = countChanges(stays) + attachments.countDeletedOnlyHere() + chats.countUnsent(),
            recordings = recordings.count { !it.isDeleted },
            reminders = events.count { !it.isReminderPast(now()) },
            files = filesOnlyHere.orEmpty() + attachments.getUnattachedInAccount().filterNot { it.itemUuid in stays }.map { it.name },
            unsureFiles = if (filesOnlyHere != null) emptyList() else {
                attachments.getAttachedInAccount().filter { it.storedAs(filesHere) != null }.map { it.name }
            },
        )
        return Found(staying, recordings, events, lost)
    }

    /** How many of the account's items AI Multi doesn't have as they are here. */
    private suspend fun countChanges(stays: Set<String>): Int {
        val items = PhoneItems(database, dao.getState()?.known.orEmpty())
        return dao.getMaybeUnsent().count { it.uuid !in stays && isUnsent(items, checkNotNull(SyncKind.of(it.kind)), it.uuid) }
    }

    private suspend fun isUnsent(items: PhoneItems, kind: SyncKind, uuid: String): Boolean {
        val known = dao.getItem(kind.key, uuid)
        val copy = known?.copy?.let(ItemCopy::of) ?: return true
        // Refused, or sent without an answer, so that nobody knows.
        if (known.problem != null || known.sent != null) return true
        val item = items.get(kind, uuid) ?: return false
        return item.deleted != copy.deleted || kind.changes(copy, items.taken(item.fields)).isNotEmpty() ||
            // AI Multi has it on one day, but here it repeats, or has no day any more.
            (kind == SyncKind.EVENT && !item.deleted && DATE !in item.fields)
    }
}

package com.example.multi.data.attachments

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import com.example.multi.data.IN_USE
import com.example.multi.data.newUuid
import kotlinx.coroutines.flow.Flow

/**
 * A file attached to a task or a note (#864): what there is to know about it,
 * with a small picture to show while the file itself isn't here. The files are
 * in [AttachedFiles], each under its [uuid]. A file that was attached never
 * changes: it's only added and deleted.
 */
@Entity(tableName = "attachments", indices = [Index(value = ["kind", "itemUuid"])])
data class AttachmentEntity(
    /** Its ID, which is AI Multi's too once it has it. */
    @PrimaryKey val uuid: String,
    /** What it's on, as in `sync_items`: `task` or `note`. */
    val kind: String,
    /** The uuid of that task or note. */
    val itemUuid: String,
    /** Its place among the item's files. */
    val position: Int,
    val name: String,
    val type: String,
    /** In bytes. */
    val size: Long,
    /** The file's SHA-256, in lower-case hex. Empty while the file is being added, when its [size] may not be known either. */
    val checksum: String,
    /** The type of [preview], also when AI Multi left the picture itself out. Null for a file without one. */
    val previewType: String? = null,
    /** In base64. */
    val preview: String? = null,
    /** Whether it's attached on AI Multi. Until then only this phone has it. */
    @ColumnInfo(defaultValue = "0") val attached: Boolean = false,
    /**
     * What its file here is still called, or null. AI Multi deletes the files of an item that it deletes for good, so if
     * the phone still has the item, its files are attached again as new ones.
     */
    val formerUuid: String? = null,
    /** Whether the person asked for the file, which then comes on any connection. Until it's here. */
    @ColumnInfo(defaultValue = "0") val wanted: Boolean = false,
    /** Whether the person removed the file from this phone only, so it doesn't come back until they want it. */
    @ColumnInfo(defaultValue = "0") val removed: Boolean = false,
    /** Whether the person deleted it for everyone. Nothing shows it, and it goes once AI Multi knows. */
    @ColumnInfo(defaultValue = "0") val deleted: Boolean = false,
    /** Why AI Multi can't have it, or can't delete it, in its own words for the person. */
    val problem: String? = null,
    /** When a voice note's recording was started (#907), in UTC epoch milliseconds. Null for any other file. */
    val recordedAt: Long? = null,
    /** How many whole seconds a recording is long. This is what makes it one: null for any other file. */
    val recordingSeconds: Long? = null,
    /** What became of a recording's words. Null for any other file, and for a recording from before version 29 until [isUnfinished] is over. */
    val recordingWords: RecordingWords? = null,
    /** What AI Multi doesn't know of a recording's words, or null. */
    val wordsHere: WordsHere? = null,
) {
    /** Whether it's a recording whose words are still coming in, or were when the app ended. It doesn't go to AI Multi yet. */
    internal val isUnfinished: Boolean get() = recordingSeconds != null && checksum.isEmpty()

    /** What the file is called among the ones that are [here], or null when it isn't. */
    internal fun storedAs(here: Set<String>): String? = listOfNotNull(uuid, formerUuid).find { it in here }
}

/** What the last check-in with AI Multi answered (#864), and what's left to do. The table has this one row, and none before the first. */
@Entity(tableName = "attachment_state")
data class AttachmentStateEntity(
    @PrimaryKey val id: Int = 1,
    /** AI Multi's version of the files, or null to check in after the next sync whatever that says. */
    val version: String? = null,
    /** When to check in again even if the version stays the same, or null. */
    val againAt: Long? = null,
    /** How many times in a row something went wrong, so the phone waits longer each time. */
    @ColumnInfo(defaultValue = "0") val failures: Int = 0,
    /** Whether videos wait for Wi-Fi. */
    @ColumnInfo(defaultValue = "0") val forWifi: Boolean = false,
    /** The size of the smallest file that the phone has no room for, or null when there's room for all of them. */
    val noRoomFor: Long? = null,
)

/** The recordings (#907), which are on notes. The deleted ones are among them. */
internal const val IS_RECORDING = "kind = 'note' AND recordingSeconds IS NOT NULL"

/** Whether AI Multi has the text of the note `itemUuid` as it is here: that goes before anything about its recordings. */
private const val TEXT_HAS_GONE = "EXISTS (SELECT 1 FROM notes JOIN sync_items AS sync ON sync.kind = 'note' AND sync.uuid = notes.uuid " +
    "WHERE notes.uuid = itemUuid AND sync.rowUpdatedAt = notes.updatedAt)"

/** The files on what is in the account that the phone syncs with, or on what is only here (#908): nothing changes for the others. */
private const val NOT_ON_APART = "itemUuid NOT IN (SELECT uuid FROM apart_items)"

/** Whether the task or note that a file is on is deleted for good here. */
private const val ITEM_IS_PURGED = "((kind = 'task' AND itemUuid IN (SELECT uuid FROM tasks WHERE purged = 1)) OR " +
    "(kind = 'note' AND itemUuid IN (SELECT uuid FROM notes WHERE purged = 1)))"

/** A file's [name], and the task or note it's on. */
data class FileOnItem(val itemUuid: String, val name: String)

/** How many [files] the note with this ID has. */
data class FilesOnNote(val noteId: Long, val files: Int)

@Dao
interface AttachmentDao {

    /** The files on a task or a note, in order. The ones that AI Multi doesn't have yet come last. */
    @Query("SELECT * FROM attachments WHERE kind = :kind AND itemUuid = :itemUuid AND deleted = 0 ORDER BY attached DESC, position")
    fun observeFilesOf(kind: String, itemUuid: String): Flow<List<AttachmentEntity>>

    /** The same, once, and with those the person deleted that AI Multi still has. */
    @Query("SELECT * FROM attachments WHERE kind = :kind AND itemUuid = :itemUuid ORDER BY attached DESC, position")
    suspend fun getFilesOf(kind: String, itemUuid: String): List<AttachmentEntity>

    @Query("SELECT * FROM attachments WHERE uuid = :uuid")
    suspend fun getFile(uuid: String): AttachmentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(files: List<AttachmentEntity>)

    /** Puts a new [file] after the others on its task or note. */
    @Transaction
    suspend fun add(file: AttachmentEntity) {
        val last = getLastPosition(file.kind, file.itemUuid) ?: -1
        save(listOf(file.copy(position = last + 1)))
    }

    /** How many files each note has that has any, besides its recordings. Those still being added don't count yet. */
    @Query(
        "SELECT notes.id AS noteId, COUNT(*) AS files FROM attachments JOIN notes ON notes.uuid = attachments.itemUuid " +
            "WHERE attachments.kind = 'note' AND attachments.deleted = 0 AND attachments.checksum != '' AND " +
            "attachments.recordingSeconds IS NULL GROUP BY notes.id"
    )
    fun observeCountsOnNotes(): Flow<List<FilesOnNote>>

    @Query("SELECT MAX(position) FROM attachments WHERE kind = :kind AND itemUuid = :itemUuid")
    suspend fun getLastPosition(kind: String, itemUuid: String): Int?

    /**
     * The file [uuid] has been added, and this is what there is to know about it.
     *
     * @return how many files that was: none when its task or note was deleted for good meanwhile.
     */
    @Query("UPDATE attachments SET size = :size, checksum = :checksum, previewType = :previewType, preview = :preview WHERE uuid = :uuid")
    suspend fun finishAdding(uuid: String, size: Long, checksum: String, previewType: String?, preview: String?): Int

    @Query("DELETE FROM attachments WHERE uuid = :uuid")
    suspend fun forget(uuid: String)

    /** The names that files can have in [AttachedFiles] while a task or a note has them. */
    @Query(
        "SELECT uuid FROM attachments WHERE deleted = 0 UNION " +
            "SELECT formerUuid FROM attachments WHERE deleted = 0 AND formerUuid IS NOT NULL"
    )
    suspend fun getKnown(): List<String>

    // Files that AI Multi doesn't have yet.

    @Query("SELECT * FROM attachments WHERE attached = 0 ORDER BY itemUuid, position")
    suspend fun getUnattached(): List<AttachmentEntity>

    /** The files on the account's tasks and notes that only this phone has: AI Multi hasn't heard of them yet. */
    @Query("SELECT itemUuid, name FROM attachments WHERE attached = 0 AND deleted = 0 AND $NOT_ON_APART ORDER BY itemUuid, position")
    suspend fun getUnattachedInAccount(): List<FileOnItem>

    /** How many files the person deleted for everyone that AI Multi still has. */
    @Query("SELECT COUNT(*) FROM attachments WHERE attached = 1 AND deleted = 1 AND $NOT_ON_APART")
    suspend fun countDeletedOnlyHere(): Int

    /** The files on the account's tasks and notes that AI Multi knows. They may not be here. */
    @Query("SELECT * FROM attachments WHERE attached = 1 AND deleted = 0 AND $NOT_ON_APART ORDER BY itemUuid, position")
    suspend fun getAttachedInAccount(): List<AttachmentEntity>

    /** The files on tasks and notes of another account (#908), which AI Multi would only say that it doesn't have. */
    @Query("SELECT uuid FROM attachments WHERE attached = 1 AND itemUuid IN (SELECT uuid FROM apart_items)")
    suspend fun getOfAnotherAccount(): List<String>

    /**
     * The files that can be attached now: all of each is here, AI Multi has its task or note, which is in use here too, and
     * hasn't refused it. A recording waits until its note's text has gone, which has its words (#907).
     */
    @Query(
        "SELECT * FROM attachments WHERE attached = 0 AND deleted = 0 AND checksum != '' AND formerUuid IS NULL AND problem IS NULL AND " +
            "EXISTS (SELECT 1 FROM sync_items AS sync " +
            "WHERE sync.kind = attachments.kind AND sync.uuid = itemUuid AND sync.version IS NOT NULL) AND (" +
            "(kind = 'task' AND itemUuid IN (SELECT uuid FROM tasks WHERE $IN_USE)) OR " +
            "(kind = 'note' AND itemUuid IN (SELECT uuid FROM notes WHERE $IN_USE))) AND " +
            "(recordingSeconds IS NULL OR $TEXT_HAS_GONE) ORDER BY itemUuid, position"
    )
    suspend fun getToAttach(): List<AttachmentEntity>

    /**
     * AI Multi has the file [uuid] now, with this [name] and [type], after the others that it has on the same item. It has
     * heard that a recording's words are [words].
     */
    @Transaction
    suspend fun setAttached(uuid: String, name: String, type: String, words: RecordingWords?) {
        setAttached(uuid, name, type)
        if (words != null) setWordsSaid(uuid, words)
    }

    @Query(
        "UPDATE attachments SET attached = 1, name = :name, type = :type, position = (SELECT IFNULL(MAX(position) + 1, 0) " +
            "FROM attachments AS others WHERE others.kind = attachments.kind AND others.itemUuid = attachments.itemUuid AND others.attached = 1) " +
            "WHERE uuid = :uuid"
    )
    suspend fun setAttached(uuid: String, name: String, type: String)

    /** The file [uuid] has its own name in [AttachedFiles] now. */
    @Query("UPDATE attachments SET formerUuid = NULL WHERE uuid = :uuid")
    suspend fun finishRename(uuid: String)

    // Recordings (#907).

    /** The recordings on the note [noteUuid], in the order they were made. */
    @Query("SELECT * FROM attachments WHERE $IS_RECORDING AND itemUuid = :noteUuid AND deleted = 0 ORDER BY recordedAt, position")
    suspend fun getRecordingsOf(noteUuid: String): List<AttachmentEntity>

    /** The recordings whose words are coming in, or were when the app ended, and those from before version 29 that nobody looked at yet. */
    @Query("SELECT * FROM attachments WHERE $IS_RECORDING AND attached = 0 AND checksum = ''")
    suspend fun getUnfinishedRecordings(): List<AttachmentEntity>

    /**
     * No more words come of the recording [uuid], whose file is all here: what became of them is [words], and [here] what
     * only this phone knows of them. From now on it can go to AI Multi.
     */
    @Query(
        "UPDATE attachments SET size = :size, checksum = :checksum, recordingWords = :words, wordsHere = :here " +
            "WHERE uuid = :uuid AND attached = 0"
    )
    suspend fun finishRecording(uuid: String, size: Long, checksum: String, words: RecordingWords, here: WordsHere?)

    /** How long the recording [uuid] from before version 29 is, and when it was started. */
    @Query("UPDATE attachments SET recordingSeconds = :seconds, recordedAt = :recordedAt WHERE uuid = :uuid")
    suspend fun describeRecording(uuid: String, seconds: Long, recordedAt: Long)

    /**
     * This phone listened to the recording [uuid], which had no words yet: what became of them is [words]. AI Multi hears of it next.
     *
     * @return how many recordings that was: none when another device was first.
     */
    @Query(
        "UPDATE attachments SET recordingWords = :words, wordsHere = 'UNSAID' " +
            "WHERE uuid = :uuid AND deleted = 0 AND recordingWords = 'PENDING' AND checksum != ''"
    )
    suspend fun writeWords(uuid: String, words: RecordingWords): Int

    /** The recordings whose words changed here, and AI Multi hasn't heard of it. It has their note's text already. */
    @Query(
        "SELECT * FROM attachments WHERE $IS_RECORDING AND attached = 1 AND deleted = 0 AND wordsHere = 'UNSAID' AND " +
            "$TEXT_HAS_GONE AND $NOT_ON_APART"
    )
    suspend fun getWordsToSay(): List<AttachmentEntity>

    /** AI Multi has heard that the words of the recording [uuid] are [words]. It hears of what became of them since later. */
    @Query("UPDATE attachments SET wordsHere = NULL WHERE uuid = :uuid AND recordingWords = :words AND wordsHere = 'UNSAID'")
    suspend fun setWordsSaid(uuid: String, words: RecordingWords)

    // Files of tasks and notes that AI Multi doesn't have any more.

    /**
     * Has the files of a task or a note attached again, as new ones, once AI Multi has it again: AI Multi deleted it for
     * good, and its files with it. The ones that the person deleted or removed from this phone are gone.
     */
    @Transaction
    suspend fun attachAgain(kind: String, itemUuid: String) {
        forgetGone(kind, itemUuid)
        getAttachedTo(kind, itemUuid).forEach { giveNewUuid(it, newUuid()) }
    }

    /** The same for all of them, for another AI Multi account, but for the files on what stays apart from it. */
    @Transaction
    suspend fun attachAllAgain() {
        forgetAllGone()
        getAttached().forEach { giveNewUuid(it, newUuid()) }
    }

    @Query("DELETE FROM attachments WHERE kind = :kind AND itemUuid = :itemUuid AND attached = 1 AND (deleted = 1 OR removed = 1)")
    suspend fun forgetGone(kind: String, itemUuid: String)

    @Query("DELETE FROM attachments WHERE attached = 1 AND (deleted = 1 OR removed = 1) AND $NOT_ON_APART")
    suspend fun forgetAllGone()

    @Query("SELECT uuid FROM attachments WHERE kind = :kind AND itemUuid = :itemUuid AND attached = 1")
    suspend fun getAttachedTo(kind: String, itemUuid: String): List<String>

    @Query("SELECT uuid FROM attachments WHERE attached = 1 AND $NOT_ON_APART")
    suspend fun getAttached(): List<String>

    @Query("UPDATE attachments SET formerUuid = uuid, uuid = :newUuid, attached = 0, wanted = 0, problem = NULL WHERE uuid = :uuid")
    suspend fun giveNewUuid(uuid: String, newUuid: String)

    /** Forgets the files of a task or a note that AI Multi has or had: it says itself when the files here can go. */
    @Query("DELETE FROM attachments WHERE kind = :kind AND itemUuid = :itemUuid AND attached = 1")
    suspend fun forgetAttachedTo(kind: String, itemUuid: String)

    /** Has the files of a task or a note deleted that AI Multi never had. */
    @Query("UPDATE attachments SET deleted = 1 WHERE kind = :kind AND itemUuid = :itemUuid AND attached = 0")
    suspend fun deleteUnattachedOf(kind: String, itemUuid: String)

    /**
     * Forgets the files of the tasks and notes that are deleted for good here.
     *
     * @return those that AI Multi never had, by the names they can have in [AttachedFiles], for the caller to delete. AI
     *   Multi says itself when the others can go: what's deleted here is in its own trash first, and it may come back.
     */
    @Transaction
    suspend fun takeFilesOfPurged(): List<String> = getUnattachedOfPurged().also { forgetFilesOfPurged() }

    @Query(
        "SELECT uuid FROM attachments WHERE attached = 0 AND $ITEM_IS_PURGED UNION " +
            "SELECT formerUuid FROM attachments WHERE attached = 0 AND formerUuid IS NOT NULL AND $ITEM_IS_PURGED"
    )
    suspend fun getUnattachedOfPurged(): List<String>

    @Query("DELETE FROM attachments WHERE $ITEM_IS_PURGED")
    suspend fun forgetFilesOfPurged()

    /**
     * Forgets the files on a task or a note that isn't in the account (#908).
     *
     * @return them, by the names they can have in [AttachedFiles], for the caller to delete.
     */
    @Transaction
    suspend fun takeFilesOf(kind: String, itemUuid: String): List<String> =
        getFilesOf(kind, itemUuid).flatMap { listOfNotNull(it.uuid, it.formerUuid) }.also { forgetFilesOf(kind, itemUuid) }

    @Query("DELETE FROM attachments WHERE kind = :kind AND itemUuid = :itemUuid")
    suspend fun forgetFilesOf(kind: String, itemUuid: String)

    /** The same for all the files on the account's tasks and notes, which leave the phone (#909). */
    @Transaction
    suspend fun takeFilesInAccount(): List<String> = getNamesInAccount().also { forgetFilesInAccount() }

    @Query(
        "SELECT uuid FROM attachments WHERE $NOT_ON_APART UNION " +
            "SELECT formerUuid FROM attachments WHERE formerUuid IS NOT NULL AND $NOT_ON_APART"
    )
    suspend fun getNamesInAccount(): List<String>

    @Query("DELETE FROM attachments WHERE $NOT_ON_APART")
    suspend fun forgetFilesInAccount()

    // What the person does with a file.

    /** The files that the person asked for. */
    @Query("SELECT uuid FROM attachments WHERE wanted = 1 AND attached = 1 AND deleted = 0 AND $NOT_ON_APART")
    suspend fun getWanted(): List<String>

    /** The person asks for the file [uuid], which so doesn't count as removed any more. */
    @Query("UPDATE attachments SET wanted = 1, removed = 0 WHERE uuid = :uuid")
    suspend fun setWanted(uuid: String)

    /** The file [uuid] is here, or no device has it any more. */
    @Query("UPDATE attachments SET wanted = 0, removed = 0 WHERE uuid = :uuid AND (wanted = 1 OR removed = 1)")
    suspend fun stopWanting(uuid: String)

    @Query("UPDATE attachments SET removed = 1, wanted = 0 WHERE uuid = :uuid")
    suspend fun setRemoved(uuid: String)

    @Query("UPDATE attachments SET deleted = 1 WHERE uuid = :uuid")
    suspend fun setDeleted(uuid: String)

    /** The files the person deleted that AI Multi still has. */
    @Query("SELECT uuid FROM attachments WHERE attached = 1 AND deleted = 1 AND $NOT_ON_APART")
    suspend fun getToDelete(): List<String>

    /** AI Multi refused what the person did with the file [uuid], so it shows again, with the [problem]. Null tries again. */
    @Query("UPDATE attachments SET problem = :problem, deleted = 0 WHERE uuid = :uuid")
    suspend fun setProblem(uuid: String, problem: String?)

    // How far the files have come.

    @Query("SELECT * FROM attachment_state")
    suspend fun getState(): AttachmentStateEntity?

    @Query("SELECT * FROM attachment_state")
    fun observeState(): Flow<AttachmentStateEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveState(state: AttachmentStateEntity)

    @Query("DELETE FROM attachment_state")
    suspend fun clearState()
}

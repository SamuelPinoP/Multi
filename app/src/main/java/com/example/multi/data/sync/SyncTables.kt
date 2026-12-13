package com.example.multi.data.sync

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import com.example.multi.data.EventEntity
import com.example.multi.data.LabelEntity
import com.example.multi.data.NoteEntity
import com.example.multi.data.ProjectEntity
import com.example.multi.data.TaskEntity
import kotlinx.coroutines.flow.Flow

/*
 * What sync with AI Multi (#741) keeps on the phone. It has tables of its own,
 * so the repositories write their rows without knowing about sync: a row whose
 * `updatedAt` isn't the one in `sync_items` may have something to send.
 */

/** What sync knows about one project, label, task, note or event. An item made since the last sync has no row yet. */
@Entity(tableName = "sync_items", primaryKeys = ["kind", "uuid"])
data class SyncItemEntity(
    /** A [SyncKind]'s key, such as `note`. */
    val kind: String,
    val uuid: String,
    /** AI Multi's version of the item, or null while AI Multi doesn't have it. */
    val version: String? = null,
    /** The item as AI Multi last had it, as JSON, which shows what each side changed since. Null when [version] is. */
    val copy: String? = null,
    /** What the phone last sent, as JSON, until the answer comes. If it never does, AI Multi may have it or not. */
    val sent: String? = null,
    /** The item's `updatedAt` when the phone last had nothing to send, or null when it has something. */
    val rowUpdatedAt: Long? = null,
    /** Whether the item was on the phone before it was connected: it stays there until the first upload (#743). */
    @ColumnInfo(defaultValue = "0") val waiting: Boolean = false,
    /** Whether the full sync under way has had the item from AI Multi. See [SyncStateEntity.full]. */
    @ColumnInfo(defaultValue = "0") val seen: Boolean = false,
    /** Why AI Multi doesn't have the item as it is on the phone, for the person to read: in its own words if it refused it. */
    val problem: String? = null,
)

/** How far sync has come. The table has this one row, and none before the first sync. */
@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val id: Int = 1,
    /** AI Multi's ID of the account the phone syncs with. */
    val account: String,
    /** How far the phone has read AI Multi's changes, in AI Multi's own terms, or null to read everything. */
    val cursor: String?,
    /** When a sync last finished, or null if none has. */
    val syncedAt: Long? = null,
    /** Whether the phone is reading everything again, to find out what AI Multi no longer has. */
    @ColumnInfo(defaultValue = "0") val full: Boolean = false,
)

/** An item that AI Multi can't have as it is on the phone, for the person to read: its [title] and the [reason]. */
data class RefusedItem(val title: String, val reason: String)

/** Finds the items of a table that may have something to send, and tombstones that only the phone knows about. */
private const val MAY_BE_UNSENT = "LEFT JOIN sync_items AS sync ON sync.uuid = item.uuid AND sync.kind = "
private const val IS_UNSENT = "WHERE sync.rowUpdatedAt IS NOT item.updatedAt AND (sync.waiting IS NOT 1 OR item.purged = 1) " +
    "ORDER BY item.updatedAt, item.id"

/** The sync rows of tasks that aren't waiting, or of tasks that have none yet. */
private const val SYNCING_TASKS = "tasks LEFT JOIN sync_items AS sync ON sync.kind = 'task' AND sync.uuid = tasks.uuid " +
    "WHERE sync.waiting IS NOT 1"

@Dao
interface SyncDao {

    @Query("SELECT * FROM sync_state")
    suspend fun getState(): SyncStateEntity?

    @Query("SELECT * FROM sync_state")
    fun observeState(): Flow<SyncStateEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveState(state: SyncStateEntity)

    @Query("UPDATE sync_state SET syncedAt = :time")
    suspend fun finish(time: Long)

    @Query("DELETE FROM sync_state")
    suspend fun clearState()

    @Query("SELECT * FROM sync_items WHERE kind = :kind AND uuid = :uuid")
    suspend fun getItem(kind: String, uuid: String): SyncItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveItem(item: SyncItemEntity)

    @Query("DELETE FROM sync_items WHERE kind = :kind AND uuid = :uuid")
    suspend fun forgetItem(kind: String, uuid: String)

    @Query("DELETE FROM sync_items")
    suspend fun clearItems()

    /** Everything that is on the phone now waits for the first upload (#743). */
    @Query(
        "INSERT OR IGNORE INTO sync_items (kind, uuid, waiting) " +
            "SELECT 'project', uuid, 1 FROM projects UNION ALL SELECT 'label', uuid, 1 FROM labels UNION ALL " +
            "SELECT 'task', uuid, 1 FROM tasks UNION ALL SELECT 'note', uuid, 1 FROM notes UNION ALL " +
            "SELECT 'event', uuid, 1 FROM events"
    )
    suspend fun makeEverythingWait()

    /** Labels stop waiting once a task that syncs has them. */
    @Query(
        "UPDATE sync_items SET waiting = 0 WHERE kind = 'label' AND waiting = 1 AND uuid IN " +
            "(SELECT labelUuid FROM task_labels WHERE taskUuid IN (SELECT tasks.uuid FROM $SYNCING_TASKS))"
    )
    suspend fun stopWaitingForLabelsInUse()

    /** Projects stop waiting once a task or a label that syncs is in them. */
    @Query(
        "UPDATE sync_items SET waiting = 0 WHERE kind = 'project' AND waiting = 1 AND (" +
            "uuid IN (SELECT tasks.projectUuid FROM $SYNCING_TASKS) OR " +
            "uuid IN (SELECT labels.projectUuid FROM labels LEFT JOIN sync_items AS sync " +
            "ON sync.kind = 'label' AND sync.uuid = labels.uuid WHERE sync.waiting IS NOT 1))"
    )
    suspend fun stopWaitingForProjectsInUse()

    /** Starts looking for what AI Multi no longer has. */
    @Query("UPDATE sync_items SET seen = 0")
    suspend fun forgetWhatWasSeen()

    /** The items AI Multi had and that a full sync didn't come across. */
    @Query("SELECT * FROM sync_items WHERE version IS NOT NULL AND seen = 0")
    suspend fun getUnseen(): List<SyncItemEntity>

    /** Whether anything in use was on the phone before it was connected, and isn't on AI Multi yet. */
    @Query(
        "SELECT EXISTS (SELECT 1 FROM sync_items WHERE waiting = 1 AND (" +
            "uuid IN (SELECT uuid FROM notes WHERE deletedAt IS NULL) OR uuid IN (SELECT uuid FROM tasks WHERE deletedAt IS NULL) OR " +
            "uuid IN (SELECT uuid FROM events WHERE deletedAt IS NULL) OR uuid IN (SELECT uuid FROM labels WHERE deletedAt IS NULL) OR " +
            "uuid IN (SELECT uuid FROM projects WHERE deletedAt IS NULL)))"
    )
    fun observeWaiting(): Flow<Boolean>

    /** What AI Multi can't have, without what is deleted here and was never there. A note without a title has its first words. */
    @Query(
        "SELECT SUBSTR(item.title, 1, 100) AS title, sync.problem AS reason FROM sync_items AS sync JOIN (" +
            "SELECT 'project' AS kind, uuid, name AS title, deletedAt FROM projects UNION ALL " +
            "SELECT 'label', uuid, name, deletedAt FROM labels UNION ALL " +
            "SELECT 'task', uuid, title, deletedAt FROM tasks UNION ALL " +
            "SELECT 'event', uuid, title, deletedAt FROM events UNION ALL " +
            "SELECT 'note', uuid, CASE WHEN header = '' THEN content ELSE header END, deletedAt FROM notes" +
            ") AS item ON item.kind = sync.kind AND item.uuid = sync.uuid " +
            "WHERE sync.problem IS NOT NULL AND (item.deletedAt IS NULL OR sync.version IS NOT NULL) ORDER BY item.title"
    )
    fun observeRefused(): Flow<List<RefusedItem>>

    @Query("SELECT item.* FROM projects AS item $MAY_BE_UNSENT 'project' $IS_UNSENT")
    suspend fun getUnsentProjects(): List<ProjectEntity>

    @Query("SELECT item.* FROM labels AS item $MAY_BE_UNSENT 'label' $IS_UNSENT")
    suspend fun getUnsentLabels(): List<LabelEntity>

    @Query("SELECT item.* FROM tasks AS item $MAY_BE_UNSENT 'task' $IS_UNSENT")
    suspend fun getUnsentTasks(): List<TaskEntity>

    @Query("SELECT item.* FROM notes AS item $MAY_BE_UNSENT 'note' $IS_UNSENT")
    suspend fun getUnsentNotes(): List<NoteEntity>

    @Query("SELECT item.* FROM events AS item $MAY_BE_UNSENT 'event' $IS_UNSENT")
    suspend fun getUnsentEvents(): List<EventEntity>

    // The rows below are read whether they are in use, in the trash or tombstones.

    @Query("SELECT * FROM projects WHERE uuid = :uuid")
    suspend fun getProject(uuid: String): ProjectEntity?

    @Query("SELECT * FROM labels WHERE uuid = :uuid")
    suspend fun getLabel(uuid: String): LabelEntity?

    @Query("SELECT * FROM tasks WHERE uuid = :uuid")
    suspend fun getTask(uuid: String): TaskEntity?

    @Query("SELECT * FROM notes WHERE uuid = :uuid")
    suspend fun getNote(uuid: String): NoteEntity?

    @Query("SELECT * FROM events WHERE uuid = :uuid")
    suspend fun getEvent(uuid: String): EventEntity?

    @Update
    suspend fun updateProject(project: ProjectEntity)

    @Update
    suspend fun updateLabel(label: LabelEntity)

    @Query("DELETE FROM projects WHERE uuid = :uuid")
    suspend fun removeProject(uuid: String)

    @Query("DELETE FROM labels WHERE uuid = :uuid")
    suspend fun removeLabel(uuid: String)

    @Query("DELETE FROM tasks WHERE uuid = :uuid")
    suspend fun removeTask(uuid: String)

    @Query("DELETE FROM notes WHERE uuid = :uuid")
    suspend fun removeNote(uuid: String)

    @Query("DELETE FROM events WHERE uuid = :uuid")
    suspend fun removeEvent(uuid: String)

    @Query("SELECT uuid FROM tasks WHERE projectUuid = :projectUuid")
    suspend fun getTasksInProject(projectUuid: String): List<String>

    @Query("SELECT taskUuid FROM task_labels WHERE labelUuid = :labelUuid")
    suspend fun getTasksWithLabel(labelUuid: String): List<String>

    /** Takes every task out of the project [projectUuid]. */
    @Query("UPDATE tasks SET projectUuid = NULL WHERE projectUuid = :projectUuid")
    suspend fun emptyProject(projectUuid: String)

    /** Gives every task that has the label [from] the label [to] instead. */
    @Query("UPDATE OR REPLACE task_labels SET labelUuid = :to WHERE labelUuid = :from")
    suspend fun replaceLabel(from: String, to: String)
}

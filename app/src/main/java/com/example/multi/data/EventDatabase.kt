package com.example.multi.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Dao
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Insert
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteQuery
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import com.example.multi.DailyCompletionDao
import com.example.multi.DailyCompletionEntity
import com.example.multi.Event
import com.example.multi.Label
import com.example.multi.Note
import com.example.multi.Project
import com.example.multi.ProjectMember
import com.example.multi.ProjectStatus
import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.TaskStatus
import com.example.multi.TrashedNote
import com.example.multi.TrashedEvent
import com.example.multi.TrashedTask
import com.example.multi.WeeklyGoal
import com.example.multi.WeeklyGoalRecord
import com.example.multi.data.attachments.AttachmentDao
import com.example.multi.data.attachments.AttachmentEntity
import com.example.multi.data.attachments.AttachmentStateEntity
import com.example.multi.data.attachments.IS_RECORDING
import com.example.multi.data.attachments.PrivateAttachedFiles
import com.example.multi.data.chats.ChatDao
import com.example.multi.data.chats.ChatEntity
import com.example.multi.data.chats.ChatMessageEntity
import com.example.multi.data.sync.ApartItemEntity
import com.example.multi.data.sync.OF_ANOTHER_ACCOUNT
import com.example.multi.data.sync.SyncDao
import com.example.multi.data.sync.SyncItemEntity
import com.example.multi.data.sync.SyncStateEntity
import com.example.multi.util.toTimeOrNull
import kotlinx.coroutines.flow.Flow
import org.json.JSONException
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

/*
 * Every table has two more columns, so that sync with AI Multi can match items
 * across devices and ask only for what changed:
 *
 * - `uuid`: the ID that the row keeps for good, even through the trash and
 *   back, and that syncs: a random UUID v4 for what is made on the phone, and
 *   AI Multi's own ID for what comes from there. The `Long` `id` stays the
 *   local primary key, which intents, reminders and the widget use.
 * - `updatedAt`: when the row last changed, in UTC epoch milliseconds. Of two
 *   changes to the same thing, sync keeps the later.
 *
 * Only the repositories and sync write them: a new row gets [newUuid] and the
 * repository's clock, every change sets `updatedAt` again, and a row's uuid is
 * always read back from the database, never taken from a model. What stays on
 * the phone is no change: where a note was read to, when it was opened, and an
 * event's reminder.
 *
 * Deleting a note, event, task, goal, past week, label or project doesn't
 * remove its row, so that the delete can sync too. Two more columns say what
 * was deleted:
 *
 * - `deletedAt`: null while the row is in use, and when it was deleted once it
 *   is. A deleted note, event or task is in the trash, from which it can come
 *   back.
 * - `purged`: true once the row is deleted for good, by "Delete forever",
 *   "Empty trash", the 30-day purge, or deleting it without the trash. The row
 *   is then a tombstone: it keeps its `uuid` and `deletedAt`, its `updatedAt`
 *   is when it became one, its text and attachment link are cleared, and
 *   nothing shows it. Sync removes it once AI Multi knows about the delete, or
 *   if AI Multi never had the item.
 *
 * So every list, count and reminder reads only rows that aren't deleted
 * ([NOT_DELETED]), the trash reads [IN_TRASH], and every write checks where
 * the row is in the same statement or transaction, so a row deleted meanwhile
 * is never brought back.
 *
 * What is on the phone but not in the account that it syncs with (#908), such
 * as what the person left out of it, keeps its row just as it is, and
 * `apart_items` lists it: what lists the kinds that sync passes over it
 * ([IN_USE], [IN_TRASH]), as if it weren't there. What reads or changes one
 * row by its ID doesn't: a page may still be open on it.
 *
 * `task_labels` is part of its task: which labels a task has syncs with the
 * task, whose `updatedAt` changes whenever they do, as AI Multi sets a task's
 * labels with the task. So its rows have no uuid of their own (AI Multi's
 * `TaskLabel` has none either) and are removed when a task loses a label.
 * Tasks refer to their project, labels and parent by uuid, the IDs that sync.
 *
 * `project_members` is part of its project in the same way. Only sync writes
 * it: the phone doesn't change who is in a project.
 *
 * What sync itself remembers is in tables of its own: see `SyncTables.kt`. So
 * are the files attached to tasks and notes, a voice note's recordings among
 * them (#907), which AI Multi lists with their item but which come and go by
 * themselves: see `AttachmentTables.kt`. So is
 * the phone's copy of AI Multi's project chats, which don't sync: see
 * `ChatTables.kt`.
 */

/** A new random UUID v4, in lowercase, for a new row's `uuid`. */
internal fun newUuid(): String = UUID.randomUUID().toString()

/** The rows that are neither in the trash nor deleted for good. */
internal const val NOT_DELETED = "deletedAt IS NULL"

/** The rows that were deleted, but not for good yet. */
internal const val TRASHED = "deletedAt IS NOT NULL AND purged = 0"

/** The rows of the account that the phone syncs with, or all of them without one (#908). See [ApartItemEntity]. */
internal const val NOT_APART = "uuid NOT IN (SELECT uuid FROM apart_items)"

/** The rows in use, of the kinds that sync: [NOT_DELETED], and not apart from the account either. */
internal const val IN_USE = "$NOT_DELETED AND $NOT_APART"

/** The rows in the phone's trash: [TRASHED], and not another account's (#908). */
private const val IN_TRASH = "$TRASHED AND uuid NOT IN (SELECT uuid FROM apart_items WHERE why = $OF_ANOTHER_ACCOUNT)"

/**
 * Makes a note a tombstone: clears its text, its attachment link and where it
 * was scrolled to. [RoomNotesRepository] deletes the files on it.
 */
private const val NOTE_TOMBSTONE =
    "header = '', content = '', attachmentUri = NULL, audioFile = NULL, scroll = 0, cursor = 0, purged = 1"

/** Makes an event a tombstone: clears its text, its date and time, its place and its reminder. */
private const val EVENT_TOMBSTONE = "title = '', description = '', date = NULL, startTime = NULL, address = NULL, " +
    "notificationHour = NULL, notificationMinute = NULL, notificationEnabled = 0, purged = 1"

/** Makes a goal or a past week a tombstone: clears its name. */
private const val GOAL_TOMBSTONE = "header = '', purged = 1"

/** Makes a task a tombstone: clears its text, due date, project, parent and assignee, and sets its status and priority back. */
private const val TASK_TOMBSTONE = "title = '', description = '', status = 'TODO', priority = 'NONE', " +
    "dueDate = NULL, completedAt = NULL, projectUuid = NULL, parentUuid = NULL, assigneeId = NULL, purged = 1"

/** Makes a label a tombstone: clears its name. */
private const val LABEL_TOMBSTONE = "name = '', purged = 1"

@Entity(tableName = "events", indices = [Index(value = ["uuid"], unique = true)])
data class EventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val description: String,
    val date: String?,
    val address: String?,
    val notificationHour: Int? = null,  // Hour for notification (0-23)
    val notificationMinute: Int? = null, // Minute for notification (0-59)
    val notificationEnabled: Boolean = false, // Whether notification is enabled for this event
    val uuid: String,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    @ColumnInfo(defaultValue = "0") val purged: Boolean = false,
    /** When it starts, as HH:mm, or null for all day. */
    val startTime: String? = null,
)

@Entity(tableName = "weekly_goals", indices = [Index(value = ["uuid"], unique = true)])
data class WeeklyGoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val header: String,
    val frequency: Int,
    val remaining: Int,
    val lastCheckedDate: String?,
    val weekNumber: Int,
    val dayStates: String,
    val uuid: String,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    @ColumnInfo(defaultValue = "0") val purged: Boolean = false,
)

@Entity(tableName = "weekly_goal_records", indices = [Index(value = ["uuid"], unique = true)])
data class WeeklyGoalRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val header: String,
    val completed: Int,
    val frequency: Int,
    val weekStart: String,
    val weekEnd: String,
    val dayStates: String,
    val overageCount: Int = 0,
    val uuid: String,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    @ColumnInfo(defaultValue = "0") val purged: Boolean = false,
)

@Entity(tableName = "notes", indices = [Index(value = ["uuid"], unique = true)])
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val header: String,
    val content: String,
    val created: Long,
    val lastOpened: Long,
    val scroll: Int = 0,
    val cursor: Int = 0,
    val attachmentUri: String? = null,
    val uuid: String,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    @ColumnInfo(defaultValue = "0") val purged: Boolean = false,
    /** The recording of a voice note from before version 29, which is one of the note's files by now (#907). Nothing reads this any more. */
    val audioFile: String? = null,
)

/**
 * A note, and what there is to say of its recordings (#907), which are among
 * the files on it.
 */
data class NoteRow(
    @Embedded val note: NoteEntity,
    /** How many seconds they're long together, or null when it has none. */
    val recordingSeconds: Long?,
    /** Whether the words of one are still coming in. */
    val isWriting: Boolean,
)

/**
 * A task. [status] and [priority] are stored with AI Multi's names (`TODO`,
 * `IN_PROGRESS`, `DONE`; `NONE` to `URGENT`), [dueDate] as `yyyy-MM-dd`, and
 * [completedAt] and [createdAt] in UTC epoch milliseconds. [projectUuid] is
 * the uuid of the project it is in, or null. [parentUuid] is the uuid of the
 * task it is a subtask of, or null, and it can be of one that was deleted.
 * [assigneeId] is the ID of one of its project's members, or null.
 */
@Entity(tableName = "tasks", indices = [Index(value = ["uuid"], unique = true)])
data class TaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val description: String,
    val status: TaskStatus,
    val priority: TaskPriority,
    val dueDate: String?,
    val completedAt: Long?,
    val createdAt: Long,
    val uuid: String,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    @ColumnInfo(defaultValue = "0") val purged: Boolean = false,
    val projectUuid: String? = null,
    val parentUuid: String? = null,
    val assigneeId: String? = null,
)

/** A task with the uuids of its labels, as the task list reads them in one go. */
data class TaskWithLabels(
    @Embedded val task: TaskEntity,
    @Relation(parentColumn = "uuid", entityColumn = "taskUuid", entity = TaskLabelEntity::class, projection = ["labelUuid"])
    val labelUuids: List<String>,
)

/**
 * A label, as AI Multi's: a [name], a [color] from its palette, stored as the
 * value AI Multi stores, and the [projectUuid] of the project whose label it
 * is, or null for a personal label. [createdAt] is in UTC epoch milliseconds.
 */
@Entity(tableName = "labels", indices = [Index(value = ["uuid"], unique = true)])
data class LabelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val color: String,
    val projectUuid: String?,
    val createdAt: Long,
    val uuid: String,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    @ColumnInfo(defaultValue = "0") val purged: Boolean = false,
)

/** The task [taskUuid] has the label [labelUuid]. Part of its task: see the top of this file. */
@Entity(tableName = "task_labels", primaryKeys = ["taskUuid", "labelUuid"], indices = [Index(value = ["labelUuid"])])
data class TaskLabelEntity(
    val taskUuid: String,
    val labelUuid: String,
)

/**
 * A project, as AI Multi's. [status] and [priority] are stored with AI Multi's
 * names, and [color] as the value it stores, or null for none. The phone
 * doesn't edit [description] and [priority] yet; they are kept for sync.
 */
@Entity(tableName = "projects", indices = [Index(value = ["uuid"], unique = true)])
data class ProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val description: String,
    val color: String?,
    val status: ProjectStatus,
    val priority: TaskPriority,
    val createdAt: Long,
    val uuid: String,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    @ColumnInfo(defaultValue = "0") val purged: Boolean = false,
)

/**
 * Someone in the project [projectUuid], when it is shared on AI Multi:
 * [memberId] is their ID in that project, and [name] what AI Multi shows. Part
 * of its project: see the top of this file.
 */
@Entity(tableName = "project_members", primaryKeys = ["projectUuid", "memberId"])
data class ProjectMemberEntity(
    val projectUuid: String,
    val memberId: String,
    val name: String,
)

/** A project with the people in it, as the project list reads them in one go. */
data class ProjectWithMembers(
    @Embedded val project: ProjectEntity,
    @Relation(parentColumn = "uuid", entityColumn = "projectUuid")
    val members: List<ProjectMemberEntity>,
)

@Dao
interface EventDao {
    @Query("SELECT * FROM events WHERE $IN_USE")
    suspend fun getEvents(): List<EventEntity>

    @Query("SELECT * FROM events WHERE $IN_USE")
    fun observeEvents(): Flow<List<EventEntity>>

    /** The events a [query] of [SearchWords.query] finds (#765). */
    @RawQuery(observedEntities = [EventEntity::class, ApartItemEntity::class])
    fun search(query: SupportSQLiteQuery): Flow<List<EventEntity>>

    /** The event with this [id], or null if there is none or it is deleted. */
    @Query("SELECT * FROM events WHERE id = :id AND $NOT_DELETED")
    suspend fun getEvent(id: Long): EventEntity?

    @Insert
    suspend fun insert(event: EventEntity): Long

    @Update
    suspend fun update(event: EventEntity)

    /** Deletes the event [id] for good at [time], without the trash: it becomes a tombstone. */
    @Query("UPDATE events SET $EVENT_TOMBSTONE, deletedAt = :time, updatedAt = :time WHERE id = :id AND $NOT_DELETED")
    suspend fun delete(id: Long, time: Long)

    /** The trash, most recently deleted first. */
    @Query("SELECT * FROM events WHERE $IN_TRASH ORDER BY deletedAt DESC")
    fun observeTrash(): Flow<List<EventEntity>>

    /** Takes the event [id] out of the trash. Returns 0 if it wasn't in the trash. */
    @Query("UPDATE events SET deletedAt = NULL, updatedAt = :time WHERE id = :id AND $IN_TRASH")
    suspend fun restore(id: Long, time: Long): Int

    /** Deletes the event [id] in the trash for good: it becomes a tombstone. */
    @Query("UPDATE events SET $EVENT_TOMBSTONE, updatedAt = :time WHERE id = :id AND $IN_TRASH")
    suspend fun purge(id: Long, time: Long)

    /** Deletes for good every event in the trash that was deleted before [deletedBefore]. */
    @Query("UPDATE events SET $EVENT_TOMBSTONE, updatedAt = :time WHERE $IN_TRASH AND deletedAt < :deletedBefore")
    suspend fun purgeTrash(deletedBefore: Long, time: Long)
}

@Dao
interface WeeklyGoalDao {
    @Query("SELECT * FROM weekly_goals WHERE $NOT_DELETED")
    suspend fun getGoals(): List<WeeklyGoalEntity>

    @Query("SELECT * FROM weekly_goals WHERE $NOT_DELETED")
    fun observeGoals(): Flow<List<WeeklyGoalEntity>>

    /** The goal with this [id], or null if there is none or it is deleted. */
    @Query("SELECT * FROM weekly_goals WHERE id = :id AND $NOT_DELETED")
    suspend fun getGoal(id: Long): WeeklyGoalEntity?

    @Insert
    suspend fun insert(goal: WeeklyGoalEntity): Long

    @Update
    suspend fun update(goal: WeeklyGoalEntity)

    /** Deletes the goal [id] for good at [time]: it becomes a tombstone. */
    @Query("UPDATE weekly_goals SET $GOAL_TOMBSTONE, deletedAt = :time, updatedAt = :time WHERE id = :id AND $NOT_DELETED")
    suspend fun delete(id: Long, time: Long)
}

@Dao
interface WeeklyGoalRecordDao {
    @Query("SELECT * FROM weekly_goal_records WHERE $NOT_DELETED ORDER BY weekStart DESC, id ASC")
    suspend fun getRecords(): List<WeeklyGoalRecordEntity>

    @Query("SELECT * FROM weekly_goal_records WHERE $NOT_DELETED ORDER BY weekStart DESC, id ASC")
    fun observeRecords(): Flow<List<WeeklyGoalRecordEntity>>

    @Insert
    suspend fun insert(record: WeeklyGoalRecordEntity)

    /** Deletes the past week [id] for good at [time]: it becomes a tombstone. */
    @Query(
        "UPDATE weekly_goal_records SET $GOAL_TOMBSTONE, deletedAt = :time, updatedAt = :time " +
            "WHERE id = :id AND $NOT_DELETED"
    )
    suspend fun delete(id: Long, time: Long)
}

/** The recordings on the note of a [NOTE_ROWS]. */
private const val RECORDINGS_ON_NOTE = "FROM attachments WHERE $IS_RECORDING AND itemUuid = notes.uuid AND deleted = 0"

/** Notes as [NoteRow]s. */
private const val NOTE_ROWS = "SELECT *, (SELECT SUM(recordingSeconds) $RECORDINGS_ON_NOTE) AS recordingSeconds, " +
    "EXISTS (SELECT 1 $RECORDINGS_ON_NOTE AND checksum = '' AND recordingWords IS NOT NULL) AS isWriting FROM notes"

@Dao
interface NoteDao {
    @Query("$NOTE_ROWS WHERE $IN_USE ORDER BY lastOpened DESC")
    suspend fun getNotes(): List<NoteRow>

    @Query("$NOTE_ROWS WHERE $IN_USE ORDER BY lastOpened DESC")
    fun observeNotes(): Flow<List<NoteRow>>

    /** The [limit] notes whose title or text changed last, the latest first. */
    @Query("$NOTE_ROWS WHERE $IN_USE ORDER BY updatedAt DESC, id DESC LIMIT :limit")
    fun observeLastEdited(limit: Int): Flow<List<NoteRow>>

    /** The IDs of the notes a [query] of [SearchWords.query] finds, in its order (#765). */
    @RawQuery(observedEntities = [NoteEntity::class, ApartItemEntity::class, AttachmentEntity::class])
    fun search(query: SupportSQLiteQuery): Flow<List<Long>>

    /** Those of the notes [ids] that are in use, in no particular order. */
    @Query("$NOTE_ROWS WHERE id IN (:ids) AND $IN_USE")
    suspend fun getNotes(ids: List<Long>): List<NoteRow>

    @Query("SELECT COUNT(*) FROM notes WHERE $IN_USE")
    fun observeCount(): Flow<Int>

    /** The note with this [id], or null if there is none or it is deleted. */
    @Query("$NOTE_ROWS WHERE id = :id AND $NOT_DELETED")
    suspend fun getNote(id: Long): NoteRow?

    @Query("$NOTE_ROWS WHERE id = :id AND $NOT_DELETED")
    fun observeNote(id: Long): Flow<NoteRow?>

    /** The note [uuid], in use, in the trash or a tombstone, or null if there is none. */
    @Query("$NOTE_ROWS WHERE uuid = :uuid")
    suspend fun getByUuid(uuid: String): NoteRow?

    /** The uuid of the note [id], in use or in the trash, or null if there is none any more. */
    @Query("SELECT uuid FROM notes WHERE id = :id AND purged = 0")
    suspend fun getUuid(id: Long): String?

    /** Leaves `updatedAt`: opening a note isn't a change to it. */
    @Query("UPDATE notes SET lastOpened = :time WHERE id = :id AND $NOT_DELETED")
    suspend fun markOpened(id: Long, time: Long)

    @Insert
    suspend fun insert(note: NoteEntity): Long

    @Update
    suspend fun update(note: NoteEntity)

    /** Deletes the note [id] for good at [time], without the trash: it becomes a tombstone. */
    @Query("UPDATE notes SET $NOTE_TOMBSTONE, deletedAt = :time, updatedAt = :time WHERE id = :id AND $NOT_DELETED")
    suspend fun delete(id: Long, time: Long)

    /** The trash, most recently deleted first. */
    @Query("$NOTE_ROWS WHERE $IN_TRASH ORDER BY deletedAt DESC")
    fun observeTrash(): Flow<List<NoteRow>>

    /** Takes the note [id] out of the trash as opened at [time]. */
    @Query("UPDATE notes SET deletedAt = NULL, lastOpened = :time, updatedAt = :time WHERE id = :id AND $IN_TRASH")
    suspend fun restore(id: Long, time: Long)

    /** Deletes the note [id] in the trash for good: it becomes a tombstone. */
    @Query("UPDATE notes SET $NOTE_TOMBSTONE, updatedAt = :time WHERE id = :id AND $IN_TRASH")
    suspend fun purge(id: Long, time: Long)

    /** Deletes for good every note in the trash that was deleted before [deletedBefore]. */
    @Query("UPDATE notes SET $NOTE_TOMBSTONE, updatedAt = :time WHERE $IN_TRASH AND deletedAt < :deletedBefore")
    suspend fun purgeTrash(deletedBefore: Long, time: Long)
}

@Dao
interface TaskDao {
    /** The tasks in use with their labels, in no particular order: the list sorts them. */
    @Transaction
    @Query("SELECT * FROM tasks WHERE $IN_USE")
    fun observeTasks(): Flow<List<TaskWithLabels>>

    /** The tasks a [query] of [SearchWords.query] finds, with their labels (#765). */
    @Transaction
    @RawQuery(observedEntities = [TaskEntity::class, TaskLabelEntity::class, ApartItemEntity::class])
    fun search(query: SupportSQLiteQuery): Flow<List<TaskWithLabels>>

    /** The task with this [id], or null if there is none or it is deleted. */
    @Query("SELECT * FROM tasks WHERE id = :id AND $NOT_DELETED")
    suspend fun getTask(id: Long): TaskEntity?

    /** The task with this [uuid], in use or in the trash, or null if there is none any more. */
    @Query("SELECT * FROM tasks WHERE uuid = :uuid AND purged = 0")
    suspend fun getKept(uuid: String): TaskEntity?

    /**
     * Takes their labels off the subtasks of [parentUuid] that [moveSubtasks]
     * is about to move: a task only has its own project's.
     */
    @Query(
        "DELETE FROM task_labels WHERE taskUuid IN " +
            "(SELECT uuid FROM tasks WHERE parentUuid = :parentUuid AND projectUuid IS NOT :projectUuid)"
    )
    suspend fun clearLabelsOfSubtasks(parentUuid: String, projectUuid: String?)

    /**
     * Puts the subtasks of [parentUuid], in use or in the trash, in its
     * project, [projectUuid]. The ones that weren't there are assigned to
     * nobody, and changed at [time], or stay as old as they were without one.
     */
    @Query(
        "UPDATE tasks SET projectUuid = :projectUuid, assigneeId = NULL, updatedAt = COALESCE(:time, updatedAt) " +
            "WHERE parentUuid = :parentUuid AND projectUuid IS NOT :projectUuid AND purged = 0"
    )
    suspend fun moveSubtasks(parentUuid: String, projectUuid: String?, time: Long?)

    /** The uuids of the labels the task [taskUuid] has. */
    @Query("SELECT labelUuid FROM task_labels WHERE taskUuid = :taskUuid")
    suspend fun getLabelUuids(taskUuid: String): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertLabels(rows: List<TaskLabelEntity>)

    /** Takes every label off the task [taskUuid]. */
    @Query("DELETE FROM task_labels WHERE taskUuid = :taskUuid")
    suspend fun clearLabels(taskUuid: String)

    /** Marks every task that has the label [labelUuid], in use or in the trash, as changed at [time]. */
    @Query("UPDATE tasks SET updatedAt = :time WHERE purged = 0 AND uuid IN (SELECT taskUuid FROM task_labels WHERE labelUuid = :labelUuid)")
    suspend fun touchTasksWithLabel(labelUuid: String, time: Long)

    /** Takes the label [labelUuid] off every task. */
    @Query("DELETE FROM task_labels WHERE labelUuid = :labelUuid")
    suspend fun removeLabelFromTasks(labelUuid: String)

    /** Takes its labels off the task [id] in the trash, which [purge] is about to delete for good. */
    @Query("DELETE FROM task_labels WHERE taskUuid IN (SELECT uuid FROM tasks WHERE id = :id AND $IN_TRASH)")
    suspend fun clearLabelsInTrash(id: Long)

    /** Takes their labels off the tasks that [purgeTrash] is about to delete for good. */
    @Query("DELETE FROM task_labels WHERE taskUuid IN (SELECT uuid FROM tasks WHERE $IN_TRASH AND deletedAt < :deletedBefore)")
    suspend fun clearLabelsOfTrash(deletedBefore: Long)

    @Insert
    suspend fun insert(task: TaskEntity): Long

    @Update
    suspend fun update(task: TaskEntity)

    /** Moves the task [id] to the trash at [time]. A task already deleted stays as it is. */
    @Query("UPDATE tasks SET deletedAt = :time, updatedAt = :time WHERE id = :id AND $NOT_DELETED")
    suspend fun moveToTrash(id: Long, time: Long)

    /** The trash with the tasks' labels, most recently deleted first. */
    @Transaction
    @Query("SELECT * FROM tasks WHERE $IN_TRASH ORDER BY deletedAt DESC")
    fun observeTrash(): Flow<List<TaskWithLabels>>

    /** Takes the task [id] out of the trash. A task no longer in the trash stays as it is. */
    @Query("UPDATE tasks SET deletedAt = NULL, updatedAt = :time WHERE id = :id AND $IN_TRASH")
    suspend fun restore(id: Long, time: Long)

    /** Deletes the task [id] in the trash for good: it becomes a tombstone. */
    @Query("UPDATE tasks SET $TASK_TOMBSTONE, updatedAt = :time WHERE id = :id AND $IN_TRASH")
    suspend fun purge(id: Long, time: Long)

    /** Deletes for good every task in the trash that was deleted before [deletedBefore]. */
    @Query("UPDATE tasks SET $TASK_TOMBSTONE, updatedAt = :time WHERE $IN_TRASH AND deletedAt < :deletedBefore")
    suspend fun purgeTrash(deletedBefore: Long, time: Long)

    /**
     * The subtasks of a task that was deleted for good are tasks of their own from now on. The ones AI Multi has wait
     * for what it says: it deletes them with their task.
     */
    @Query(
        "UPDATE tasks SET parentUuid = NULL WHERE parentUuid IS NOT NULL AND " +
            "parentUuid NOT IN (SELECT uuid FROM tasks WHERE purged = 0) AND " +
            "uuid NOT IN (SELECT uuid FROM sync_items WHERE kind = 'task' AND version IS NOT NULL)"
    )
    suspend fun freeSubtasksOfDeletedTasks()
}

@Dao
interface LabelDao {
    /** The labels in use, by name ignoring case. */
    @Query("SELECT * FROM labels WHERE $IN_USE ORDER BY name COLLATE NOCASE, id")
    fun observeLabels(): Flow<List<LabelEntity>>

    /** The label with this [uuid], or null if there is none or it is deleted. */
    @Query("SELECT * FROM labels WHERE uuid = :uuid AND $NOT_DELETED")
    suspend fun getLabel(uuid: String): LabelEntity?

    /** The labels in use in one scope: the project [projectUuid]'s, or the personal ones when it is null. */
    @Query("SELECT * FROM labels WHERE projectUuid IS :projectUuid AND $IN_USE")
    suspend fun getLabelsInScope(projectUuid: String?): List<LabelEntity>

    /** The labels that a task in that scope can have: also those that are apart, as it may be too (#908). */
    @Query("SELECT uuid FROM labels WHERE projectUuid IS :projectUuid AND $NOT_DELETED")
    suspend fun getLabelsForTask(projectUuid: String?): List<String>

    @Insert
    suspend fun insert(label: LabelEntity): Long

    @Query("UPDATE labels SET name = :name, updatedAt = :time WHERE uuid = :uuid AND $NOT_DELETED")
    suspend fun rename(uuid: String, name: String, time: Long)

    @Query("UPDATE labels SET color = :color, updatedAt = :time WHERE uuid = :uuid AND $NOT_DELETED")
    suspend fun recolor(uuid: String, color: String, time: Long)

    /** Deletes the label [uuid] for good at [time]: it becomes a tombstone. */
    @Query("UPDATE labels SET $LABEL_TOMBSTONE, deletedAt = :time, updatedAt = :time WHERE uuid = :uuid AND $NOT_DELETED")
    suspend fun delete(uuid: String, time: Long)
}

@Dao
interface ProjectDao {
    /** The projects in use with the people in them, by name ignoring case. */
    @Transaction
    @Query("SELECT * FROM projects WHERE $IN_USE ORDER BY name COLLATE NOCASE, id")
    fun observeProjects(): Flow<List<ProjectWithMembers>>

    /** The project with this [uuid], or null if there is none or it is deleted. */
    @Query("SELECT * FROM projects WHERE uuid = :uuid AND $NOT_DELETED")
    suspend fun getProject(uuid: String): ProjectEntity?

    /** Whether [memberId] is someone in the project [projectUuid]. */
    @Query("SELECT EXISTS (SELECT 1 FROM project_members WHERE projectUuid = :projectUuid AND memberId = :memberId)")
    suspend fun hasMember(projectUuid: String, memberId: String): Boolean

    /** The colors of the projects in use, for the next project's. */
    @Query("SELECT color FROM projects WHERE $IN_USE ORDER BY id")
    suspend fun getColors(): List<String?>

    @Insert
    suspend fun insert(project: ProjectEntity): Long

    /** Saves the project [uuid]'s name, color and status at [time]. A deleted project stays as it is. */
    @Query("UPDATE projects SET name = :name, color = :color, status = :status, updatedAt = :time WHERE uuid = :uuid AND $NOT_DELETED")
    suspend fun update(uuid: String, name: String, color: String?, status: String, time: Long)
}

@Database(
    entities = [
        EventEntity::class,
        WeeklyGoalEntity::class,
        WeeklyGoalRecordEntity::class,
        NoteEntity::class,
        DailyCompletionEntity::class,
        TaskEntity::class,
        LabelEntity::class,
        TaskLabelEntity::class,
        ProjectEntity::class,
        ProjectMemberEntity::class,
        SyncItemEntity::class,
        SyncStateEntity::class,
        ApartItemEntity::class,
        AttachmentEntity::class,
        AttachmentStateEntity::class,
        ChatEntity::class,
        ChatMessageEntity::class,
    ],
    version = EventDatabase.LATEST_VERSION
)
abstract class EventDatabase : RoomDatabase() {
    abstract fun eventDao(): EventDao
    abstract fun weeklyGoalDao(): WeeklyGoalDao
    abstract fun weeklyGoalRecordDao(): WeeklyGoalRecordDao
    abstract fun noteDao(): NoteDao
    abstract fun dailyCompletionDao(): DailyCompletionDao
    abstract fun taskDao(): TaskDao
    abstract fun labelDao(): LabelDao
    abstract fun projectDao(): ProjectDao
    abstract fun syncDao(): SyncDao
    abstract fun attachmentDao(): AttachmentDao
    abstract fun chatDao(): ChatDao

    companion object {
        /**
         * The schema version. Changing the schema means bumping this, adding a
         * [Migration] to [ALL_MIGRATIONS], committing the schema Room exports to
         * app/schemas/, and testing the migration (see CONTRIBUTING.md).
         */
        const val LATEST_VERSION = 29

        /** The oldest version a migration exists from; older databases start over. */
        internal const val FIRST_MIGRATABLE_VERSION = 15

        internal const val DATABASE_NAME = "events.db"

        @Volatile
        private var INSTANCE: EventDatabase? = null

        internal val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE weekly_goal_records ADD COLUMN overageCount INTEGER NOT NULL DEFAULT 0")
            }
        }

        internal val MIGRATION_16_17: Migration = Migration16To17(now = System::currentTimeMillis)

        internal val MIGRATION_17_18: Migration = Migration17To18()

        /** Version 19 adds the `tasks` table, empty, and changes nothing else. */
        internal val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`title` TEXT NOT NULL, `description` TEXT NOT NULL, `status` TEXT NOT NULL, " +
                        "`priority` TEXT NOT NULL, `dueDate` TEXT, `completedAt` INTEGER, `createdAt` INTEGER NOT NULL, " +
                        "`uuid` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, `deletedAt` INTEGER, " +
                        "`purged` INTEGER NOT NULL DEFAULT 0)"
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_tasks_uuid` ON `tasks` (`uuid`)")
            }
        }

        /**
         * Version 20 adds labels, the labels each task has and projects, all
         * empty, and each task's project, none, and changes nothing else.
         */
        internal val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `labels` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, `color` TEXT NOT NULL, `projectUuid` TEXT, `createdAt` INTEGER NOT NULL, " +
                        "`uuid` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, `deletedAt` INTEGER, " +
                        "`purged` INTEGER NOT NULL DEFAULT 0)"
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_labels_uuid` ON `labels` (`uuid`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `task_labels` (`taskUuid` TEXT NOT NULL, `labelUuid` TEXT NOT NULL, " +
                        "PRIMARY KEY(`taskUuid`, `labelUuid`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_task_labels_labelUuid` ON `task_labels` (`labelUuid`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `projects` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, `description` TEXT NOT NULL, `color` TEXT, `status` TEXT NOT NULL, " +
                        "`priority` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `uuid` TEXT NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, `deletedAt` INTEGER, `purged` INTEGER NOT NULL DEFAULT 0)"
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_projects_uuid` ON `projects` (`uuid`)")
                db.execSQL("ALTER TABLE `tasks` ADD COLUMN `projectUuid` TEXT")
            }
        }

        /**
         * Version 21 gives notes a recording (#737): `audioFile`, the name of
         * a voice note's file, none for every note so far. It changes nothing
         * else.
         */
        internal val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `notes` ADD COLUMN `audioFile` TEXT")
            }
        }

        /**
         * Version 22 adds what sync with AI Multi remembers (#741):
         * `sync_items` and `sync_state`, both empty. It changes nothing else.
         */
        internal val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `sync_items` (`kind` TEXT NOT NULL, `uuid` TEXT NOT NULL, `version` TEXT, " +
                        "`copy` TEXT, `sent` TEXT, `rowUpdatedAt` INTEGER, `waiting` INTEGER NOT NULL DEFAULT 0, " +
                        "`seen` INTEGER NOT NULL DEFAULT 0, `problem` TEXT, PRIMARY KEY(`kind`, `uuid`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `sync_state` (`id` INTEGER NOT NULL, `account` TEXT NOT NULL, `cursor` TEXT, " +
                        "`syncedAt` INTEGER, `full` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`))"
                )
            }
        }

        /**
         * Version 23 adds subtasks and assignees (#855): each task's parent and
         * assignee, none for every task so far, `project_members`, empty, and
         * what the AI Multi that the phone syncs with knows, nothing yet. It
         * changes nothing else.
         */
        internal val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `tasks` ADD COLUMN `parentUuid` TEXT")
                db.execSQL("ALTER TABLE `tasks` ADD COLUMN `assigneeId` TEXT")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `project_members` (`projectUuid` TEXT NOT NULL, `memberId` TEXT NOT NULL, " +
                        "`name` TEXT NOT NULL, PRIMARY KEY(`projectUuid`, `memberId`))"
                )
                db.execSQL("ALTER TABLE `sync_state` ADD COLUMN `knows` TEXT NOT NULL DEFAULT ''")
            }
        }

        /**
         * Version 24 adds what the phone knows about the files attached to
         * tasks and notes (#864): `attachments`, and `attachment_state`, which
         * says how far the phone has come with them. Both are empty. It
         * changes nothing else.
         */
        internal val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `attachments` (`uuid` TEXT NOT NULL, `kind` TEXT NOT NULL, `itemUuid` TEXT NOT NULL, " +
                        "`position` INTEGER NOT NULL, `name` TEXT NOT NULL, `type` TEXT NOT NULL, `size` INTEGER NOT NULL, " +
                        "`checksum` TEXT NOT NULL, `previewType` TEXT, `preview` TEXT, `attached` INTEGER NOT NULL DEFAULT 0, " +
                        "`formerUuid` TEXT, `wanted` INTEGER NOT NULL DEFAULT 0, `removed` INTEGER NOT NULL DEFAULT 0, " +
                        "`deleted` INTEGER NOT NULL DEFAULT 0, `problem` TEXT, PRIMARY KEY(`uuid`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_attachments_kind_itemUuid` ON `attachments` (`kind`, `itemUuid`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `attachment_state` (`id` INTEGER NOT NULL, `version` TEXT, `againAt` INTEGER, " +
                        "`failures` INTEGER NOT NULL DEFAULT 0, `forWifi` INTEGER NOT NULL DEFAULT 0, `noRoomFor` INTEGER, " +
                        "PRIMARY KEY(`id`))"
                )
            }
        }

        /**
         * Version 25 adds the phone's copy of the project chats (#858):
         * `chats` and `chat_messages`, both empty. It changes nothing else.
         */
        internal val MIGRATION_24_25 = object : Migration(24, 25) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `chats` (`projectId` TEXT NOT NULL, `name` TEXT NOT NULL, `color` TEXT, " +
                        "`unread` INTEGER NOT NULL, `cursor` TEXT, `older` TEXT, " +
                        "`upToDateAt` INTEGER NOT NULL, `last_author` TEXT, `last_isMine` INTEGER, `last_text` TEXT, " +
                        "`last_files` INTEGER, `last_at` INTEGER, PRIMARY KEY(`projectId`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `chat_messages` (`id` TEXT NOT NULL, `projectId` TEXT NOT NULL, " +
                        "`authorId` TEXT NOT NULL, `author` TEXT NOT NULL, `isMine` INTEGER NOT NULL, `text` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, `isEdited` INTEGER NOT NULL DEFAULT 0, " +
                        "`files` TEXT NOT NULL DEFAULT '[]', `state` TEXT NOT NULL, `mayBeThere` INTEGER NOT NULL DEFAULT 0, " +
                        "`problem` TEXT, PRIMARY KEY(`id`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_chat_messages_projectId` ON `chat_messages` (`projectId`)")
            }
        }

        internal val MIGRATION_25_26: Migration = Migration25To26()

        /**
         * Version 27 adds what is on the phone but not in the account that it
         * syncs with (#908): `apart_items`, empty, and how many items the
         * person has added to their account, none so far. It changes nothing
         * else.
         */
        internal val MIGRATION_26_27 = object : Migration(26, 27) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `apart_items` (`uuid` TEXT NOT NULL, `kind` TEXT NOT NULL, `why` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`uuid`))"
                )
                db.execSQL("ALTER TABLE `sync_state` ADD COLUMN `added` INTEGER NOT NULL DEFAULT 0")
            }
        }

        internal val MIGRATION_27_28: Migration = Migration27To28()

        /**
         * Version 29 has the recordings of voice notes among the files on them
         * (#907), so that they sync like those. Every note with a recording
         * gets a file for it, after the ones it has, which AI Multi doesn't
         * have yet. The file has no checksum so far, so nothing sends it
         * before [RoomNotesRepository.finishRecordings] has looked at the sound
         * itself, how long it is and what became of its words, which only the
         * phone's storage and settings know. Every other file stays as it was, and so
         * does `audioFile`, which nothing reads any more.
         *
         * [PrivateAttachedFiles] takes the sound itself to the other files, under
         * the same uuid, which is the one it was recorded with.
         */
        internal val MIGRATION_28_29 = object : Migration(28, 29) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `attachments` ADD COLUMN `recordedAt` INTEGER")
                db.execSQL("ALTER TABLE `attachments` ADD COLUMN `recordingSeconds` INTEGER")
                db.execSQL("ALTER TABLE `attachments` ADD COLUMN `recordingWords` TEXT")
                db.execSQL("ALTER TABLE `attachments` ADD COLUMN `wordsHere` TEXT")
                db.execSQL(
                    "INSERT INTO `attachments` (`uuid`, `kind`, `itemUuid`, `position`, `name`, `type`, `size`, `checksum`, " +
                        "`recordedAt`, `recordingSeconds`) SELECT SUBSTR(`audioFile`, 1, 36), 'note', `uuid`, " +
                        "(SELECT IFNULL(MAX(`position`) + 1, 0) FROM `attachments` WHERE `kind` = 'note' AND `itemUuid` = `notes`.`uuid`), " +
                        "'Voice note.m4a', 'audio/mp4', 0, '', `created`, 0 FROM `notes` WHERE `audioFile` IS NOT NULL AND `purged` = 0"
                )
            }
        }

        /** Every migration, oldest first. The app's builder and the migration tests both use this list. */
        internal val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21, MIGRATION_21_22,
            MIGRATION_22_23, MIGRATION_23_24, MIGRATION_24_25, MIGRATION_25_26, MIGRATION_26_27, MIGRATION_27_28, MIGRATION_28_29,
        )

        fun getInstance(context: Context): EventDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: build(context.applicationContext, DATABASE_NAME).also { INSTANCE = it }
            }
        }

        /** Test hook: what [getInstance] gives from now on, or null for the app's own again. */
        internal fun setInstance(database: EventDatabase?) = synchronized(this) { INSTANCE = database }

        /**
         * Builds the database the way the app opens it. There is deliberately no
         * `fallbackToDestructiveMigration()`: with a missing migration, the
         * pages must say that they can't load (#1018) instead of the app
         * silently deleting every note, event and goal. Only databases from
         * before [FIRST_MIGRATABLE_VERSION], for which no migrations were ever
         * written, still start over, as they always have.
         */
        internal fun build(context: Context, name: String): EventDatabase =
            Room.databaseBuilder(context, EventDatabase::class.java, name)
                .addMigrations(*ALL_MIGRATIONS)
                .fallbackToDestructiveMigrationFrom(*(1 until FIRST_MIGRATABLE_VERSION).toList().toIntArray())
                .openHelperFactory { OpenTogether(FrameworkSQLiteOpenHelperFactory().create(it)) }
                .build()
    }
}

/**
 * Version 17 gives every row a `uuid` and an `updatedAt` time (see [newUuid]),
 * and each day a goal was done its goal's uuid, without changing anything
 * else. Each row gets a new random uuid, and its `updatedAt` starts from the
 * best time it has: when a note was last opened, when a trashed note or event
 * was deleted, and otherwise the time of the migration, from [now]. A day done
 * for a goal that was deleted before version 17 gets no goal uuid (null).
 */
internal class Migration16To17(private val now: () -> Long) : Migration(16, 17) {

    override fun migrate(db: SupportSQLiteDatabase) {
        val migratedAt = now()
        UPDATED_AT_FROM.forEach { (table, column) ->
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `uuid` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `updatedAt` INTEGER NOT NULL DEFAULT 0")
            db.giveEveryRowAUuid(table)
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_${table}_uuid` ON `$table` (`uuid`)")
            if (column != null) {
                db.execSQL("UPDATE `$table` SET `updatedAt` = `$column`")
            } else {
                db.execSQL("UPDATE `$table` SET `updatedAt` = ?", arrayOf<Any?>(migratedAt))
            }
        }
        db.execSQL("ALTER TABLE `daily_completions` ADD COLUMN `goalUuid` TEXT")
        db.execSQL(
            "UPDATE `daily_completions` SET `goalUuid` = " +
                "(SELECT `uuid` FROM `weekly_goals` WHERE `weekly_goals`.`id` = `daily_completions`.`goalId`)"
        )
    }

    private fun SupportSQLiteDatabase.giveEveryRowAUuid(table: String) {
        // Every ID is read first, so no row changes while the query is still reading them.
        val ids = query("SELECT `id` FROM `$table`").use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getLong(0)) }
        }
        ids.forEach { id ->
            execSQL("UPDATE `$table` SET `uuid` = ? WHERE `id` = ?", arrayOf<Any?>(newUuid(), id))
        }
    }

    private companion object {
        /** Every table, with the column its `updatedAt` starts from, or null for the time of the migration. */
        val UPDATED_AT_FROM = listOf(
            "notes" to "lastOpened",
            "trashed_notes" to "deleted",
            "events" to null,
            "trashed_events" to "deleted",
            "weekly_goals" to null,
            "weekly_goal_records" to null,
            "daily_completions" to null,
        )
    }
}

/**
 * Version 18 marks deleted rows instead of removing them (see the top of this
 * file). Notes, events, goals and past weeks get `deletedAt`, null for every
 * row so far, and `purged`, 0. Then every note and event in the trash moves
 * into `notes` and `events` with its text, its `uuid`, its `updatedAt`, and
 * the time it was deleted as `deletedAt`, and `trashed_notes` and
 * `trashed_events` are dropped. A moved note was last opened when it was
 * deleted, as far as anyone knows; a moved event has no reminder, as the trash
 * never kept one. Room runs it in one transaction, so nothing is dropped
 * unless every row was copied.
 */
internal class Migration17To18 : Migration(17, 18) {

    override fun migrate(db: SupportSQLiteDatabase) {
        listOf("notes", "events", "weekly_goals", "weekly_goal_records").forEach { table ->
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `deletedAt` INTEGER")
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `purged` INTEGER NOT NULL DEFAULT 0")
        }
        db.execSQL(
            "INSERT INTO `notes` (`header`, `content`, `created`, `lastOpened`, `scroll`, `cursor`, " +
                "`attachmentUri`, `uuid`, `updatedAt`, `deletedAt`, `purged`) " +
                "SELECT `header`, `content`, `created`, `deleted`, 0, 0, " +
                "`attachmentUri`, `uuid`, `updatedAt`, `deleted`, 0 FROM `trashed_notes` ORDER BY `id`"
        )
        db.execSQL(
            "INSERT INTO `events` (`title`, `description`, `date`, `address`, `notificationHour`, " +
                "`notificationMinute`, `notificationEnabled`, `uuid`, `updatedAt`, `deletedAt`, `purged`) " +
                "SELECT `title`, `description`, `date`, `address`, NULL, " +
                "NULL, 0, `uuid`, `updatedAt`, `deleted`, 0 FROM `trashed_events` ORDER BY `id`"
        )
        db.execSQL("DROP TABLE `trashed_notes`")
        db.execSQL("DROP TABLE `trashed_events`")
    }
}

/**
 * Version 26 gives events a start time (#769), null for every event so far. It
 * changes nothing else.
 *
 * Only an event that sync has read a start time for gets one: AI Multi's,
 * which the phone kept in its copy of the item while it had no place to show
 * it. Without it, sync would take the event's empty start time for one that
 * the person cleared, and clear it on AI Multi too.
 */
internal class Migration25To26 : Migration(25, 26) {

    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `events` ADD COLUMN `startTime` TEXT")
        // Every copy is read first, so no row changes while the query is still reading.
        val startTimes = db.query("SELECT `uuid`, `copy` FROM `sync_items` WHERE `kind` = 'event' AND `copy` IS NOT NULL").use { cursor ->
            buildMap { while (cursor.moveToNext()) startTimeIn(cursor.getString(1))?.let { put(cursor.getString(0), it) } }
        }
        startTimes.forEach { (uuid, startTime) ->
            db.execSQL("UPDATE `events` SET `startTime` = ? WHERE `uuid` = ? AND `purged` = 0", arrayOf<Any?>(startTime, uuid))
        }
    }

    /** The start time in [copy], an event as AI Multi last had it, or null when it lasts all day there. */
    private fun startTimeIn(copy: String): String? = try {
        JSONObject(copy).optString("startTime").toTimeOrNull()?.toString()
    } catch (e: JSONException) {
        // The app has to open, whatever is in there.
        null
    }
}

/**
 * Version 28 gives notes their links back (#1010). It changes no table.
 *
 * Until #1004, opening a note put a capital after every period in it, also
 * inside a link, and saved that on the phone only. Sync keeps each note as AI
 * Multi last had it. Where those capitals are all that sets a title or a text
 * apart from that, it gets AI Multi's letters back, with a capital where a
 * sentence starts, as if it was opened only now. The note's `updatedAt` stays:
 * the person changed nothing, so there is nothing to send.
 */
internal class Migration27To28 : Migration(27, 28) {

    override fun migrate(db: SupportSQLiteDatabase) {
        // Every uuid is read first, so no row changes while the query is still reading. The notes come one at a time, as
        // their texts may not all fit in memory.
        val uuids = db.query("SELECT `uuid` FROM `sync_items` WHERE `kind` = 'note' AND `copy` IS NOT NULL").use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }
        uuids.forEach { uuid ->
            try {
                db.putLettersBack(uuid)
            } catch (e: Exception) {
                // The app has to open, whatever is in there: half a copy, or a text that is too long to read.
            }
        }
    }

    private fun SupportSQLiteDatabase.putLettersBack(uuid: String) {
        val copy = JSONObject(textIn("SELECT `copy` FROM `sync_items` WHERE `kind` = 'note' AND `uuid` = ?", uuid) ?: return)
        for ((column, field) in TEXTS) {
            if (copy.isNull(field)) continue
            val text = textIn("SELECT `$column` FROM `notes` WHERE `uuid` = ?", uuid) ?: return
            val opened = noteTextKey(copy.getString(field))
            if (text.trim() != opened && hasOnlyOldCapitals(text, from = opened)) {
                execSQL("UPDATE `notes` SET `$column` = ? WHERE `uuid` = ?", arrayOf<Any?>(opened, uuid))
            }
        }
    }

    /** The text that [query] finds for the note [uuid], or null when there is none. */
    private fun SupportSQLiteDatabase.textIn(query: String, uuid: String): String? =
        query(query, arrayOf<Any?>(uuid)).use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }

    private companion object {
        /** The columns with a note's texts, and AI Multi's names for them. */
        val TEXTS = listOf("header" to "title", "content" to "content")
    }
}

// Updated extension functions to handle notification fields
fun EventEntity.toModel() = Event(
    id = id,
    title = title,
    description = description,
    date = date,
    address = address,
    notificationHour = notificationHour,
    notificationMinute = notificationMinute,
    notificationEnabled = notificationEnabled,
    startTime = startTime?.toTimeOrNull(),
)

/**
 * The row for this event, with the [uuid] and [updatedAt] its repository gives
 * it, and [deletedAt] if it is going to the trash.
 */
fun Event.toEntity(uuid: String, updatedAt: Long, deletedAt: Long? = null) = EventEntity(
    id = id,
    title = title,
    description = description,
    date = date,
    address = address,
    notificationHour = notificationHour,
    notificationMinute = notificationMinute,
    notificationEnabled = notificationEnabled,
    uuid = uuid,
    updatedAt = updatedAt,
    deletedAt = deletedAt,
    startTime = startTime?.toString(),
)

/** This event in the trash. Only for rows in the trash, which always have a `deletedAt`. */
fun EventEntity.toTrashedEvent() =
    TrashedEvent(
        id, title, description, date, address,
        deleted = checkNotNull(deletedAt) { "Event $id isn't deleted" },
        startTime = startTime?.toTimeOrNull(),
    )

fun WeeklyGoalEntity.toModel() =
    WeeklyGoal(id, header, frequency, remaining, lastCheckedDate, weekNumber, dayStates)

/** The row for this goal, with the [uuid] and [updatedAt] its repository gives it. */
fun WeeklyGoal.toEntity(uuid: String, updatedAt: Long) =
    WeeklyGoalEntity(id, header, frequency, remaining, lastCheckedDate, weekNumber, dayStates, uuid, updatedAt)

fun WeeklyGoalRecordEntity.toModel() =
    WeeklyGoalRecord(id, header, completed, frequency, weekStart, weekEnd, dayStates, overageCount)

/** The row for this past week, with the [uuid] and [updatedAt] its repository gives it. */
fun WeeklyGoalRecord.toEntity(uuid: String, updatedAt: Long) = WeeklyGoalRecordEntity(
    id, header, completed, frequency, weekStart, weekEnd, dayStates, overageCount, uuid, updatedAt
)

fun NoteRow.toModel() = with(note) {
    Note(id, header, content, created, lastOpened, scroll, cursor, attachmentUri, recordingSeconds, isWriting, updatedAt)
}

/**
 * The row for this note, with the [uuid] and [updatedAt] its repository gives
 * it, and [deletedAt] if it is going to the trash.
 */
fun Note.toEntity(uuid: String, updatedAt: Long, deletedAt: Long? = null) =
    NoteEntity(id, header, content, created, lastOpened, scroll, cursor, attachmentUri, uuid, updatedAt, deletedAt)

/** This note in the trash. Only for rows in the trash, which always have a `deletedAt`. */
fun NoteRow.toTrashedNote() = with(note) {
    TrashedNote(
        id, header, content, created, deleted = checkNotNull(deletedAt) { "Note $id isn't deleted" }, attachmentUri,
        recordingSeconds,
    )
}

/** This task, with the uuids of its [labelUuids]. */
fun TaskEntity.toModel(labelUuids: Collection<String> = emptyList()) = Task(
    id = id,
    title = title,
    description = description,
    status = status,
    priority = priority,
    dueDate = dueDate?.let(LocalDate::parse),
    completedAt = completedAt,
    createdAt = createdAt,
    projectUuid = projectUuid,
    labelUuids = labelUuids.toSet(),
    uuid = uuid,
    parentUuid = parentUuid,
    assigneeId = assigneeId,
    updatedAt = updatedAt,
)

fun TaskWithLabels.toModel() = task.toModel(labelUuids)

/** This task in the trash. Only for rows in the trash, which always have a `deletedAt`. */
fun TaskWithLabels.toTrashedTask() =
    TrashedTask(toModel(), deleted = checkNotNull(task.deletedAt) { "Task ${task.id} isn't deleted" })

/**
 * The row for this task, with the [uuid], [createdAt], [completedAt],
 * [updatedAt], [projectUuid], [parentUuid] and [assigneeId] its repository
 * gives it.
 */
fun Task.toEntity(
    uuid: String,
    createdAt: Long,
    completedAt: Long?,
    updatedAt: Long,
    projectUuid: String?,
    parentUuid: String?,
    assigneeId: String?,
) = TaskEntity(
    id = id,
    title = title,
    description = description,
    status = status,
    priority = priority,
    dueDate = dueDate?.toString(),
    completedAt = completedAt,
    createdAt = createdAt,
    uuid = uuid,
    updatedAt = updatedAt,
    projectUuid = projectUuid,
    parentUuid = parentUuid,
    assigneeId = assigneeId,
)

fun LabelEntity.toModel() = Label(uuid = uuid, name = name, color = color, projectUuid = projectUuid)

/** This project, with the [members] in it by name ignoring case. */
fun ProjectEntity.toModel(members: List<ProjectMemberEntity> = emptyList()) = Project(
    uuid = uuid,
    name = name,
    color = color,
    status = status,
    members = members.map { ProjectMember(it.memberId, it.name) }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, ProjectMember::name).thenBy { it.id }),
    updatedAt = updatedAt,
)

fun ProjectWithMembers.toModel() = project.toModel(members)

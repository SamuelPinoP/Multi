package com.example.multi.data.sync

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.multi.data.EventEntity
import com.example.multi.data.IN_USE
import com.example.multi.data.LabelEntity
import com.example.multi.data.NOT_APART
import com.example.multi.data.NOT_DELETED
import com.example.multi.data.NoteEntity
import com.example.multi.data.ProjectEntity
import com.example.multi.data.ProjectMemberEntity
import com.example.multi.data.TRASHED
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
    /**
     * 0, but for an item that was on the phone before the person signed in and isn't on AI Multi yet (#743): that is
     * [WAITING] until the first sync is done, which asks about it ([ApartItemEntity]), and [GOING_UP] once they said yes.
     */
    @ColumnInfo(defaultValue = "0") val waiting: Int = 0,
    /** Whether the full sync under way has had the item from AI Multi. See [SyncStateEntity.full]. */
    @ColumnInfo(defaultValue = "0") val seen: Boolean = false,
    /** Why AI Multi doesn't have the item as it is on the phone, for the person to read: in its own words if it refused it. */
    val problem: String? = null,
)

/** The item stays on the phone until the person is asked, or, if it's in the trash, until they answer. */
internal const val WAITING = 1

/** The person let the item go up, so it is sent like any other new one, also from the trash. */
internal const val GOING_UP = 2

/**
 * An item that is on the phone but not in the account that it syncs with (#908): in none of the app's lists, nor in its
 * trash, and it never goes to AI Multi. Its own row stays just as it was, so that nothing is lost, and it's back once this
 * one is gone.
 */
@Entity(tableName = "apart_items")
data class ApartItemEntity(
    @PrimaryKey val uuid: String,
    /** A [SyncKind]'s key, such as `note`. */
    val kind: String,
    /** [ASKED], [LEFT_OUT] or [OF_ANOTHER_ACCOUNT]. */
    val why: Int,
)

/** It was on the phone before the person signed in, and they haven't said yet whether it goes to their account. */
internal const val ASKED = 1

/** The person left it out of their account. */
internal const val LEFT_OUT = 2

/** It's of the account that the phone synced with before, which has it too. */
internal const val OF_ANOTHER_ACCOUNT = 3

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
    /**
     * Which of [SUBTASKS], [ASSIGNEES], [ATTACHMENTS], [START_TIMES] and [RECORDINGS] AI Multi syncs, with a space between
     * them: the phone has read those up to [cursor], and sends them.
     */
    @ColumnInfo(defaultValue = "") val knows: String = "",
    /** How many items AI Multi has got since the person let them go up, until the app has told them (#908). */
    @ColumnInfo(defaultValue = "0") val added: Int = 0,
) {
    /** [knows], one by one. */
    val known: Set<String> get() = knows.split(' ').filterTo(LinkedHashSet()) { it.isNotEmpty() }

    /** Whether AI Multi hasn't answered yet since the person signed in: what it doesn't have of the phone's is asked about. */
    val isNew: Boolean get() = cursor == null && syncedAt == null
}

/** An item that AI Multi can't have as it is on the phone, for the person to read: its [title] and the [reason]. */
data class RefusedItem(val title: String, val reason: String)

/**
 * What the person made, changed or deleted on the phone and goes to AI Multi with the next sync (#900).
 *
 * @property kind a [SyncKind]'s key, such as `note`.
 * @property title a note without one has its first words. Empty once the item is deleted for good.
 * @property isNew whether AI Multi has never had it.
 */
data class WaitingItem(val kind: String, val title: String, val isNew: Boolean = false, val isDeleted: Boolean = false)

/**
 * An item that is on the phone but not in the account (#908).
 *
 * @property kind a [SyncKind]'s key, such as `note`.
 * @property title a note without one has its first words.
 * @property why see [ApartItemEntity].
 */
data class ApartItem(val uuid: String, val kind: String, val title: String, val why: Int) {
    val isOfAnotherAccount: Boolean get() = why == OF_ANOTHER_ACCOUNT
}

/** An item that AI Multi may not have as it is here. */
data class MaybeUnsent(val kind: String, val uuid: String)

/** How many of these items there are of each kind. */
internal fun List<ApartItem>.counts(): ItemCounts {
    val counts = groupingBy { it.kind }.eachCount()
    fun of(kind: SyncKind) = counts[kind.key] ?: 0
    return ItemCounts(of(SyncKind.NOTE), of(SyncKind.EVENT), of(SyncKind.TASK), of(SyncKind.PROJECT), of(SyncKind.LABEL))
}

/** How many items in use there are of each kind that syncs, and how many more of them all are [inTrash]. */
data class ItemCounts(
    val notes: Int = 0,
    val events: Int = 0,
    val tasks: Int = 0,
    val projects: Int = 0,
    val labels: Int = 0,
    val inTrash: Int = 0,
) {
    val total: Int get() = notes + events + tasks + projects + labels
}

/**
 * What the person let go to AI Multi.
 *
 * @property left what isn't there yet.
 * @property added how many items are, until the app has told them ([SyncStateEntity.added]).
 * @property refused how many items AI Multi can't have as they are here.
 * @property waitingInTrash how many items in the phone's trash would go with their yes.
 */
data class FirstUploadItems(@Embedded val left: ItemCounts, val added: Int, val refused: Int, val waitingInTrash: Int)

/** An item as it is since the person changed it at [updatedAt]. */
data class PhoneChange(val uuid: String, val updatedAt: Long)

/** Finds the items of a table that may have something to send, and tombstones that only the phone knows about. */
private const val MAY_BE_UNSENT = "LEFT JOIN sync_items AS sync ON sync.uuid = item.uuid AND sync.kind = "
private const val IS_UNSENT = "WHERE sync.rowUpdatedAt IS NOT item.updatedAt AND (sync.waiting IS NOT $WAITING OR item.purged = 1) " +
    "AND (item.purged = 1 OR item.uuid NOT IN (SELECT uuid FROM apart_items))"
private const val OLDEST_FIRST = "ORDER BY item.updatedAt, item.id"

/** How one of [SyncDao.observeWaiting]'s items waits, after its kind and its title. */
private const val HOW_IT_WAITS = "sync.version IS NULL AS isNew, item.deletedAt IS NOT NULL AS isDeleted, item.updatedAt AS changedAt"

/** Finds the items of a table that go with the next sync, but for what [PhoneItem.canBeSent] says of the ones in use. */
private const val GOES_NEXT = "$IS_UNSENT AND COALESCE(sync.waiting, 0) = 0 AND (sync.version IS NOT NULL OR item.deletedAt IS NULL)"

/** The sync rows of tasks that aren't waiting, or of tasks that have none yet. */
private const val SYNCING_TASKS = "tasks LEFT JOIN sync_items AS sync ON sync.kind = 'task' AND sync.uuid = tasks.uuid " +
    "WHERE sync.waiting IS NOT $WAITING"

/** What a text without any words may have in it. */
private const val BLANKS = "' ' || char(9, 10, 13, 160)"

/** Whether AI Multi knows the task `item`: one from before subtasks (#855) doesn't have those. */
private const val KNOWS_TASK = "(parentUuid IS NULL OR EXISTS (SELECT 1 FROM sync_state WHERE knows LIKE '%$SUBTASKS%'))"

/**
 * Finds the items that were on the phone before the person signed in, without
 * the ones that AI Multi can't have: the same as [PhoneItem.canBeSent] for a
 * new item, so that the app doesn't promise more than goes up.
 */
private const val FIRST_UPLOAD = "FROM sync_items AS sync JOIN (" +
    "SELECT 'project' AS kind, uuid, deletedAt, purged FROM projects UNION ALL " +
    "SELECT 'label', uuid, deletedAt, purged FROM labels UNION ALL " +
    "SELECT 'task', uuid, deletedAt, purged FROM tasks WHERE $KNOWS_TASK UNION ALL " +
    "SELECT 'event', uuid, deletedAt, purged FROM events WHERE date LIKE '____-__-__' UNION ALL " +
    "SELECT 'note', uuid, deletedAt, purged FROM notes WHERE TRIM(header, $BLANKS) <> '' OR TRIM(content, $BLANKS) <> ''" +
    ") AS item ON item.kind = sync.kind AND item.uuid = sync.uuid WHERE sync.waiting <> 0 AND item.purged = 0"

private const val GOES_UP = "sync.waiting = $GOING_UP AND item.deletedAt IS NULL"

/** [FirstUploadItems], in one row. */
/** Finds what AI Multi can't have, without what was deleted here since and was never there. A note without a title has its first words. */
private const val REFUSED = "FROM sync_items AS sync JOIN (" +
    "SELECT 'project' AS kind, uuid, name AS title, updatedAt, deletedAt FROM projects UNION ALL " +
    "SELECT 'label', uuid, name, updatedAt, deletedAt FROM labels UNION ALL " +
    "SELECT 'task', uuid, title, updatedAt, deletedAt FROM tasks UNION ALL " +
    "SELECT 'event', uuid, title, updatedAt, deletedAt FROM events UNION ALL " +
    "SELECT 'note', uuid, CASE WHEN header = '' THEN content ELSE header END, updatedAt, deletedAt FROM notes" +
    ") AS item ON item.kind = sync.kind AND item.uuid = sync.uuid WHERE sync.problem IS NOT NULL AND " +
    "(item.deletedAt IS NULL OR sync.version IS NOT NULL OR sync.rowUpdatedAt = item.updatedAt)"

private const val COUNT_FIRST_UPLOAD = "SELECT " +
    "COUNT(CASE WHEN sync.kind = 'note' AND $GOES_UP THEN 1 END) AS notes, COUNT(CASE WHEN sync.kind = 'event' AND $GOES_UP THEN 1 END) AS events, " +
    "COUNT(CASE WHEN sync.kind = 'task' AND $GOES_UP THEN 1 END) AS tasks, COUNT(CASE WHEN sync.kind = 'project' AND $GOES_UP THEN 1 END) AS projects, " +
    "COUNT(CASE WHEN sync.kind = 'label' AND $GOES_UP THEN 1 END) AS labels, " +
    "COUNT(CASE WHEN sync.waiting = $GOING_UP AND item.deletedAt IS NOT NULL THEN 1 END) AS inTrash, " +
    "COALESCE((SELECT added FROM sync_state), 0) AS added, (SELECT COUNT(*) $REFUSED) AS refused, " +
    "COUNT(CASE WHEN sync.waiting = $WAITING AND item.deletedAt IS NOT NULL THEN 1 END) AS waitingInTrash $FIRST_UPLOAD"

private const val EVERYTHING_IN_USE = "SELECT uuid FROM projects WHERE $NOT_DELETED UNION ALL SELECT uuid FROM labels WHERE $NOT_DELETED UNION ALL " +
    "SELECT uuid FROM tasks WHERE $NOT_DELETED UNION ALL SELECT uuid FROM notes WHERE $NOT_DELETED UNION ALL SELECT uuid FROM events WHERE $NOT_DELETED"

/** Every item on the phone, and whether AI Multi can have it as a new one: the same as [PhoneItem.canBeSent]. */
private const val EVERYTHING = "(" +
    "SELECT 'project' AS kind, uuid, updatedAt, deletedAt, purged, TRIM(name, $BLANKS) <> '' AS canBeSent FROM projects UNION ALL " +
    "SELECT 'label', uuid, updatedAt, deletedAt, purged, TRIM(name, $BLANKS) <> '' FROM labels UNION ALL " +
    "SELECT 'task', uuid, updatedAt, deletedAt, purged, $KNOWS_TASK AND TRIM(title, $BLANKS) <> '' FROM tasks UNION ALL " +
    "SELECT 'event', uuid, updatedAt, deletedAt, purged, COALESCE(date, '') LIKE '____-__-__' AND TRIM(title, $BLANKS) <> '' FROM events UNION ALL " +
    "SELECT 'note', uuid, updatedAt, deletedAt, purged, TRIM(header, $BLANKS) <> '' OR TRIM(content, $BLANKS) <> '' FROM notes" +
    ") AS item LEFT JOIN sync_items AS sync ON sync.kind = item.kind AND sync.uuid = item.uuid WHERE item.$NOT_APART"

/** The items that are apart and in use, of a table, after its kind and its title. */
private const val FROM_APART = "item.updatedAt AS changedAt, apart.why FROM apart_items AS apart JOIN "
private const val IS_APART = "AS item ON item.uuid = apart.uuid WHERE item.deletedAt IS NULL AND apart.kind = "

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

    /** Everything on the phone that sync knows nothing about waits until the person is asked about it (#743, #908). */
    @Query(
        "INSERT OR IGNORE INTO sync_items (kind, uuid, waiting) SELECT kind, uuid, $WAITING FROM (" +
            "SELECT 'project' AS kind, uuid FROM projects UNION ALL SELECT 'label', uuid FROM labels UNION ALL " +
            "SELECT 'task', uuid FROM tasks UNION ALL SELECT 'note', uuid FROM notes UNION ALL SELECT 'event', uuid FROM events" +
            ") WHERE uuid NOT IN (SELECT uuid FROM apart_items)"
    )
    suspend fun makeEverythingWait()

    /**
     * The item [uuid] waits for the person's answer too, once AI Multi can have it: it was here before they signed in, or from
     * before the app could send it (#907). Nothing changes for one that sync knows about already, nor for a phone that
     * nobody signed in on, where everything waits once somebody does.
     */
    @Query(
        "INSERT OR IGNORE INTO sync_items (kind, uuid, waiting) SELECT :kind, :uuid, $WAITING FROM sync_state " +
            "WHERE :uuid NOT IN (SELECT uuid FROM apart_items)"
    )
    suspend fun waitForAnAnswer(kind: String, uuid: String)

    /** Everything that waits goes up with the next sync. */
    @Query("UPDATE sync_items SET waiting = $GOING_UP WHERE waiting = $WAITING")
    suspend fun startFirstUpload()

    @Query(COUNT_FIRST_UPLOAD)
    fun observeFirstUpload(): Flow<FirstUploadItems>

    // What is on the phone but not in the account (#908).

    /**
     * The person is asked about what waits and is in use, which until then is apart: a subtask that AI Multi doesn't know
     * yet too, as its task is.
     */
    @Query(
        "INSERT OR IGNORE INTO apart_items (uuid, kind, why) SELECT sync.uuid, sync.kind, $ASKED $FIRST_UPLOAD " +
            "AND sync.waiting = $WAITING AND item.deletedAt IS NULL UNION ALL " +
            "SELECT uuid, 'task', $ASKED FROM tasks WHERE parentUuid IS NOT NULL AND deletedAt IS NULL AND " +
            "uuid IN (SELECT uuid FROM sync_items WHERE waiting = $WAITING)"
    )
    suspend fun askAboutWhatWaits()

    /** What else waits is like anything that is made now, but for what goes from the phone's trash if the person says yes. */
    @Query(
        "DELETE FROM sync_items WHERE waiting = $WAITING AND (NOT EXISTS (SELECT 1 FROM apart_items WHERE why = $ASKED) OR uuid NOT IN (" +
            "SELECT uuid FROM notes WHERE $TRASHED UNION ALL SELECT uuid FROM tasks WHERE $TRASHED UNION ALL SELECT uuid FROM events WHERE $TRASHED))"
    )
    suspend fun stopWaitingForAnAnswer()

    /** Nothing waits any more: what is in the phone's trash stays there. */
    @Query("DELETE FROM sync_items WHERE waiting = $WAITING")
    suspend fun forgetWhatWaits()

    /** The person leaves out what they were asked about. */
    @Query("UPDATE apart_items SET why = $LEFT_OUT WHERE why = $ASKED")
    suspend fun leaveOut()

    /** Everything that AI Multi had, or may have had, was in another account: the person is asked about what may not be there. */
    @Query(
        "INSERT OR REPLACE INTO apart_items (uuid, kind, why) SELECT uuid, kind, " +
            "CASE WHEN version IS NULL THEN $ASKED ELSE $OF_ANOTHER_ACCOUNT END FROM sync_items WHERE version IS NOT NULL OR " +
            "(sent IS NOT NULL AND uuid IN ($EVERYTHING_IN_USE))"
    )
    suspend fun keepApartFromOtherAccount()

    /** What is only on the phone goes up: the item [uuid], or all of it when that's null. */
    @Transaction
    suspend fun letGoUp(uuid: String? = null) {
        startSending(uuid)
        bringBack(uuid)
    }

    @Query(
        "INSERT OR REPLACE INTO sync_items (kind, uuid, waiting) " +
            "SELECT kind, uuid, $GOING_UP FROM apart_items WHERE why <> $OF_ANOTHER_ACCOUNT AND uuid = COALESCE(:uuid, uuid)"
    )
    suspend fun startSending(uuid: String?)

    /** What is only on the phone is back in the app's lists: the item [uuid], or all of it when that's null. */
    @Query("DELETE FROM apart_items WHERE why <> $OF_ANOTHER_ACCOUNT AND uuid = COALESCE(:uuid, uuid)")
    suspend fun bringBack(uuid: String?)

    @Query("SELECT * FROM apart_items WHERE uuid = :uuid")
    suspend fun getApart(uuid: String): ApartItemEntity?

    @Query("DELETE FROM apart_items WHERE uuid = :uuid")
    suspend fun forgetApart(uuid: String)

    /** AI Multi doesn't have the item [uuid] of the account that is back any more: the person is asked about it. */
    @Query("UPDATE apart_items SET why = $ASKED WHERE uuid = :uuid")
    suspend fun askAbout(uuid: String)

    /** The subtasks of the task [parentUuid] that are only on the phone too. */
    @Query(
        "SELECT uuid FROM apart_items WHERE why <> $OF_ANOTHER_ACCOUNT AND uuid IN (SELECT uuid FROM tasks WHERE parentUuid = :parentUuid)"
    )
    suspend fun getApartSubtasks(parentUuid: String): List<String>

    /** What is only on the phone and a task or a label in the account is in or has, such as a project. */
    @Query(
        "SELECT uuid FROM apart_items WHERE why <> $OF_ANOTHER_ACCOUNT AND (" +
            "uuid IN (SELECT parentUuid FROM tasks WHERE $IN_USE) OR uuid IN (SELECT projectUuid FROM tasks WHERE $IN_USE) OR " +
            "uuid IN (SELECT projectUuid FROM labels WHERE $IN_USE) OR " +
            "uuid IN (SELECT labelUuid FROM task_labels WHERE taskUuid IN (SELECT uuid FROM tasks WHERE $IN_USE)))"
    )
    suspend fun getApartButNeeded(): List<String>

    /** The events that are apart for as long as the person leaves them out: they don't ring then. */
    @Query("SELECT * FROM events WHERE deletedAt IS NULL AND uuid IN (SELECT uuid FROM apart_items WHERE why <> $ASKED)")
    suspend fun getSilentEvents(): List<EventEntity>

    /** What is apart and in use, the latest change of each kind first. */
    @Query(
        "SELECT uuid, kind, title, why FROM (" +
            "SELECT item.uuid, apart.kind, SUBSTR(item.title, 1, 200) AS title, 1 AS place, $FROM_APART tasks $IS_APART 'task' AND $KNOWS_TASK UNION ALL " +
            "SELECT item.uuid, apart.kind, SUBSTR(CASE WHEN TRIM(item.header, $BLANKS) = '' THEN TRIM(item.content, $BLANKS) ELSE item.header END, 1, 200), " +
            "2, $FROM_APART notes $IS_APART 'note' UNION ALL " +
            "SELECT item.uuid, apart.kind, SUBSTR(item.title, 1, 200), 3, $FROM_APART events $IS_APART 'event' UNION ALL " +
            "SELECT item.uuid, apart.kind, SUBSTR(item.name, 1, 200), 4, $FROM_APART projects $IS_APART 'project' UNION ALL " +
            "SELECT item.uuid, apart.kind, SUBSTR(item.name, 1, 200), 5, $FROM_APART labels $IS_APART 'label'" +
            ") ORDER BY place, changedAt DESC"
    )
    fun observeApart(): Flow<List<ApartItem>>

    /** The labels in the project [projectUuid], in use or not. */
    @Query("SELECT uuid FROM labels WHERE projectUuid = :projectUuid")
    suspend fun getLabelsIn(projectUuid: String): List<String>

    /** The app has told the person how many items they added. */
    @Query("UPDATE sync_state SET added = 0")
    suspend fun forgetAdded()

    /** The person signed out. The next sync reads everything again, and asks about what AI Multi doesn't have. */
    @Transaction
    suspend fun leaveAccount() {
        bringBack(null)
        forgetWhatWaits()
        forgetWhatWasSeen()
        startAnew()
    }

    @Query("UPDATE sync_state SET cursor = NULL, syncedAt = NULL, full = 1, added = 0")
    suspend fun startAnew()

    // What logging out does (#909): the account's work leaves the phone, and what is apart stays.

    /** What the person deleted since the time [since], before AI Multi had it, goes up as well, to its trash. */
    @Query(
        "INSERT OR REPLACE INTO sync_items (kind, uuid, waiting) SELECT item.kind, item.uuid, $GOING_UP FROM $EVERYTHING AND " +
            "item.deletedAt >= :since AND item.purged = 0 AND item.canBeSent AND sync.version IS NULL AND sync.sent IS NULL AND " +
            "COALESCE(sync.waiting, 0) = 0 AND EXISTS (SELECT 1 FROM sync_state WHERE syncedAt IS NOT NULL)"
    )
    suspend fun letTrashGoUp(since: Long)

    /**
     * What is only on this phone although nobody left it out: what the person hasn't been asked about yet, what AI Multi
     * can't have, such as an event that repeats, what was deleted before AI Multi had it, and, unless the phone [canWrite],
     * everything that was made here.
     */
    @Query(
        "SELECT item.uuid, item.kind, $LEFT_OUT AS why FROM $EVERYTHING AND sync.version IS NULL AND item.purged = 0 AND " +
            "(NOT :canWrite OR NOT item.canBeSent OR sync.waiting IS $WAITING OR " +
            "(item.deletedAt IS NOT NULL AND sync.waiting IS NOT $GOING_UP) OR " +
            "NOT EXISTS (SELECT 1 FROM sync_state WHERE syncedAt IS NOT NULL))"
    )
    suspend fun getOnlyOnPhone(canWrite: Boolean): List<ApartItemEntity>

    /** The account's items that AI Multi may not have as they are here. A look at each says whether it's so. */
    @Query(
        "SELECT item.kind, item.uuid FROM $EVERYTHING AND (sync.version IS NOT NULL OR sync.sent IS NOT NULL OR item.purged = 0) AND " +
            "(sync.rowUpdatedAt IS NOT item.updatedAt OR sync.problem IS NOT NULL OR NOT item.canBeSent)"
    )
    suspend fun getMaybeUnsent(): List<MaybeUnsent>

    /** The account's events that can have a reminder. */
    @Query("SELECT * FROM events WHERE notificationHour IS NOT NULL AND $IN_USE")
    suspend fun getEventsWithReminder(): List<EventEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun setApart(items: List<ApartItemEntity>)

    /** The account's items leave the phone, and what stays isn't in them any more. */
    @Transaction
    suspend fun removeEverythingInAccount() {
        removeProjects()
        removeLabels()
        removeTasks()
        removeNotes()
        removeEvents()
        leaveProjects()
        leaveProjectsOfLabels()
        forgetLabelsOfTasks()
        forgetMembers()
    }

    @Query("DELETE FROM projects WHERE $NOT_APART")
    suspend fun removeProjects()

    @Query("DELETE FROM labels WHERE $NOT_APART")
    suspend fun removeLabels()

    @Query("DELETE FROM tasks WHERE $NOT_APART")
    suspend fun removeTasks()

    @Query("DELETE FROM notes WHERE $NOT_APART")
    suspend fun removeNotes()

    @Query("DELETE FROM events WHERE $NOT_APART")
    suspend fun removeEvents()

    @Query("UPDATE tasks SET projectUuid = NULL, assigneeId = NULL WHERE projectUuid NOT IN (SELECT uuid FROM projects)")
    suspend fun leaveProjects()

    @Query("UPDATE labels SET projectUuid = NULL WHERE projectUuid NOT IN (SELECT uuid FROM projects)")
    suspend fun leaveProjectsOfLabels()

    @Query("DELETE FROM task_labels WHERE taskUuid NOT IN (SELECT uuid FROM tasks) OR labelUuid NOT IN (SELECT uuid FROM labels)")
    suspend fun forgetLabelsOfTasks()

    @Query("DELETE FROM project_members WHERE projectUuid NOT IN (SELECT uuid FROM projects)")
    suspend fun forgetMembers()

    /** Tasks stop waiting once a subtask of theirs syncs, which AI Multi only has with its parent. */
    @Query(
        "UPDATE sync_items SET waiting = 0 WHERE kind = 'task' AND waiting = $WAITING AND " +
            "uuid IN (SELECT tasks.parentUuid FROM $SYNCING_TASKS) AND uuid IN (SELECT uuid FROM tasks WHERE $IN_USE)"
    )
    suspend fun stopWaitingForParentsInUse()

    /** Labels stop waiting once a task that syncs has them. */
    @Query(
        "UPDATE sync_items SET waiting = 0 WHERE kind = 'label' AND waiting = $WAITING AND uuid IN " +
            "(SELECT labelUuid FROM task_labels WHERE taskUuid IN (SELECT tasks.uuid FROM $SYNCING_TASKS))"
    )
    suspend fun stopWaitingForLabelsInUse()

    /** Projects stop waiting once a task or a label that syncs is in them. */
    @Query(
        "UPDATE sync_items SET waiting = 0 WHERE kind = 'project' AND waiting = $WAITING AND (" +
            "uuid IN (SELECT tasks.projectUuid FROM $SYNCING_TASKS) OR " +
            "uuid IN (SELECT labels.projectUuid FROM labels LEFT JOIN sync_items AS sync " +
            "ON sync.kind = 'label' AND sync.uuid = labels.uuid WHERE sync.waiting IS NOT $WAITING))"
    )
    suspend fun stopWaitingForProjectsInUse()

    /** Starts looking for what AI Multi no longer has. */
    @Query("UPDATE sync_items SET seen = 0")
    suspend fun forgetWhatWasSeen()

    /** The items AI Multi had and that a full sync didn't come across. */
    @Query("SELECT * FROM sync_items WHERE version IS NOT NULL AND seen = 0")
    suspend fun getUnseen(): List<SyncItemEntity>

    /** What AI Multi can't have, with the reason. */
    @Query("SELECT SUBSTR(item.title, 1, 100) AS title, sync.problem AS reason $REFUSED ORDER BY item.title")
    fun observeRefused(): Flow<List<RefusedItem>>

    /**
     * What goes to AI Multi with the next sync, the latest change first, once the phone has synced a first time: the
     * same as [RoomAiMultiSync] sends, without what waits for the first upload (#743).
     */
    @Query(
        "SELECT kind, title, isNew, isDeleted FROM (" +
            "SELECT 'project' AS kind, SUBSTR(item.name, 1, 100) AS title, $HOW_IT_WAITS " +
            "FROM projects AS item $MAY_BE_UNSENT 'project' $GOES_NEXT " +
            "AND (item.deletedAt IS NOT NULL OR TRIM(item.name, $BLANKS) <> '') UNION ALL " +
            "SELECT 'label', SUBSTR(item.name, 1, 100), $HOW_IT_WAITS " +
            "FROM labels AS item $MAY_BE_UNSENT 'label' $GOES_NEXT " +
            "AND (item.deletedAt IS NOT NULL OR TRIM(item.name, $BLANKS) <> '') UNION ALL " +
            "SELECT 'task', SUBSTR(item.title, 1, 100), $HOW_IT_WAITS " +
            "FROM tasks AS item $MAY_BE_UNSENT 'task' $GOES_NEXT " +
            "AND (item.deletedAt IS NOT NULL OR ($KNOWS_TASK AND TRIM(item.title, $BLANKS) <> '')) UNION ALL " +
            "SELECT 'event', SUBSTR(item.title, 1, 100), $HOW_IT_WAITS " +
            "FROM events AS item $MAY_BE_UNSENT 'event' $GOES_NEXT AND (item.deletedAt IS NOT NULL OR " +
            "(TRIM(item.title, $BLANKS) <> '' AND (sync.version IS NOT NULL OR item.date LIKE '____-__-__'))) UNION ALL " +
            "SELECT 'note', SUBSTR(CASE WHEN TRIM(item.header, $BLANKS) = '' THEN item.content ELSE item.header END, 1, 100), $HOW_IT_WAITS " +
            "FROM notes AS item $MAY_BE_UNSENT 'note' $GOES_NEXT " +
            "AND (item.deletedAt IS NOT NULL OR TRIM(item.header, $BLANKS) <> '' OR TRIM(item.content, $BLANKS) <> '')" +
            ") WHERE EXISTS (SELECT 1 FROM sync_state WHERE syncedAt IS NOT NULL) ORDER BY changedAt DESC"
    )
    fun observeWaiting(): Flow<List<WaitingItem>>

    /** What changed on the phone since [time] and may have something to send. */
    @Query(
        "SELECT item.uuid, item.updatedAt FROM projects AS item $MAY_BE_UNSENT 'project' $IS_UNSENT AND item.updatedAt >= :time UNION ALL " +
            "SELECT item.uuid, item.updatedAt FROM labels AS item $MAY_BE_UNSENT 'label' $IS_UNSENT AND item.updatedAt >= :time UNION ALL " +
            "SELECT item.uuid, item.updatedAt FROM tasks AS item $MAY_BE_UNSENT 'task' $IS_UNSENT AND item.updatedAt >= :time UNION ALL " +
            "SELECT item.uuid, item.updatedAt FROM notes AS item $MAY_BE_UNSENT 'note' $IS_UNSENT AND item.updatedAt >= :time UNION ALL " +
            "SELECT item.uuid, item.updatedAt FROM events AS item $MAY_BE_UNSENT 'event' $IS_UNSENT AND item.updatedAt >= :time"
    )
    fun observeChangesSince(time: Long): Flow<List<PhoneChange>>

    @Query("SELECT item.uuid FROM projects AS item $MAY_BE_UNSENT 'project' $IS_UNSENT $OLDEST_FIRST")
    suspend fun getUnsentProjects(): List<String>

    @Query("SELECT item.uuid FROM labels AS item $MAY_BE_UNSENT 'label' $IS_UNSENT $OLDEST_FIRST")
    suspend fun getUnsentLabels(): List<String>

    /** Subtasks come after every other task, so none goes before its parent. */
    @Query(
        "SELECT item.uuid FROM tasks AS item $MAY_BE_UNSENT 'task' $IS_UNSENT " +
            "ORDER BY item.parentUuid IS NOT NULL, item.updatedAt, item.id"
    )
    suspend fun getUnsentTasks(): List<String>

    @Query("SELECT item.uuid FROM notes AS item $MAY_BE_UNSENT 'note' $IS_UNSENT $OLDEST_FIRST")
    suspend fun getUnsentNotes(): List<String>

    @Query("SELECT item.uuid FROM events AS item $MAY_BE_UNSENT 'event' $IS_UNSENT $OLDEST_FIRST")
    suspend fun getUnsentEvents(): List<String>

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

    /** The subtasks that aren't in their task's project, in use or in the trash. */
    @Query(
        "SELECT subtask.* FROM tasks AS subtask JOIN tasks AS parent ON parent.uuid = subtask.parentUuid " +
            "WHERE subtask.projectUuid IS NOT parent.projectUuid AND subtask.purged = 0 AND parent.purged = 0"
    )
    suspend fun getSubtasksElsewhere(): List<TaskEntity>

    @Query("SELECT taskUuid FROM task_labels WHERE labelUuid = :labelUuid")
    suspend fun getTasksWithLabel(labelUuid: String): List<String>

    /** Takes every task out of the project [projectUuid], and so from whoever it was assigned to there. */
    @Query("UPDATE tasks SET projectUuid = NULL, assigneeId = NULL WHERE projectUuid = :projectUuid")
    suspend fun emptyProject(projectUuid: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveMembers(members: List<ProjectMemberEntity>)

    @Query("DELETE FROM project_members WHERE projectUuid = :projectUuid")
    suspend fun clearMembers(projectUuid: String)

    /** The projects that [memberId] is in: one, or none that the phone knows of. */
    @Query("SELECT projectUuid FROM project_members WHERE memberId = :memberId")
    suspend fun getProjectsOfMember(memberId: String): List<String>

    /** The tasks of the project [projectUuid] that are assigned to someone who isn't in it any more. */
    @Query(
        "SELECT uuid FROM tasks WHERE projectUuid = :projectUuid AND assigneeId IS NOT NULL AND " +
            "assigneeId NOT IN (SELECT memberId FROM project_members WHERE projectUuid = :projectUuid)"
    )
    suspend fun getTasksOfWhoLeft(projectUuid: String): List<String>

    @Query("UPDATE tasks SET assigneeId = NULL WHERE uuid = :uuid")
    suspend fun clearAssignee(uuid: String)

    // What sync itself changes in a row leaves its `updatedAt`: that is when the person changed it. These have the next
    // look for something to send compare the row with AI Multi's copy, whatever its `updatedAt` says.

    @Query("UPDATE sync_items SET rowUpdatedAt = NULL WHERE kind = 'task' AND uuid = :uuid")
    suspend fun lookAgainAtTask(uuid: String)

    /** Every event that AI Multi has. */
    @Query("UPDATE sync_items SET rowUpdatedAt = NULL WHERE kind = 'event' AND version IS NOT NULL")
    suspend fun lookAgainAtEvents()

    @Query(
        "UPDATE sync_items SET rowUpdatedAt = NULL WHERE kind = 'task' AND " +
            "uuid IN (SELECT uuid FROM tasks WHERE parentUuid = :parentUuid)"
    )
    suspend fun lookAgainAtSubtasks(parentUuid: String)

    /** Gives every task that has the label [from] the label [to] instead. */
    @Query("UPDATE OR REPLACE task_labels SET labelUuid = :to WHERE labelUuid = :from")
    suspend fun replaceLabel(from: String, to: String)
}

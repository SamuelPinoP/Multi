package com.example.multi.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Dao
import androidx.room.Query
import androidx.room.Insert
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.multi.DailyCompletionDao
import com.example.multi.DailyCompletionEntity
import com.example.multi.Event
import com.example.multi.Note
import com.example.multi.TrashedNote
import com.example.multi.TrashedEvent
import com.example.multi.WeeklyGoal
import com.example.multi.WeeklyGoalRecord
import kotlinx.coroutines.flow.Flow
import java.util.UUID

/*
 * Every table has two more columns, so that sync with AI Multi can match items
 * across devices and ask only for what changed:
 *
 * - `uuid`: a random UUID v4 that the row keeps for good, even through the
 *   trash and back. The `Long` `id` stays the local primary key, which intents,
 *   reminders and the widget use; `uuid` is the ID that syncs.
 * - `updatedAt`: when the row last changed, in UTC epoch milliseconds.
 *
 * Only the repositories write them: a new row gets [newUuid] and the
 * repository's clock, every write sets `updatedAt` again, and a row's uuid is
 * always read back from the database, never taken from a model.
 */

/** A new random UUID v4, in lowercase, for a new row's `uuid`. */
internal fun newUuid(): String = UUID.randomUUID().toString()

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
)

@Entity(tableName = "trashed_notes", indices = [Index(value = ["uuid"], unique = true)])
data class TrashedNoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val header: String,
    val content: String,
    val created: Long,
    val deleted: Long,
    val attachmentUri: String? = null,
    val uuid: String,
    val updatedAt: Long,
)

@Entity(tableName = "trashed_events", indices = [Index(value = ["uuid"], unique = true)])
data class TrashedEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val description: String,
    val date: String?,
    val address: String?,
    val deleted: Long,
    val uuid: String,
    val updatedAt: Long,
)

@Dao
interface EventDao {
    @Query("SELECT * FROM events")
    suspend fun getEvents(): List<EventEntity>

    @Query("SELECT * FROM events")
    fun observeEvents(): Flow<List<EventEntity>>

    @Query("SELECT * FROM events WHERE id = :id")
    suspend fun getEvent(id: Long): EventEntity?

    @Insert
    suspend fun insert(event: EventEntity): Long

    @Update
    suspend fun update(event: EventEntity)

    @Query("DELETE FROM events WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface WeeklyGoalDao {
    @Query("SELECT * FROM weekly_goals")
    suspend fun getGoals(): List<WeeklyGoalEntity>

    @Query("SELECT * FROM weekly_goals")
    fun observeGoals(): Flow<List<WeeklyGoalEntity>>

    @Query("SELECT * FROM weekly_goals WHERE id = :id")
    suspend fun getGoal(id: Long): WeeklyGoalEntity?

    @Insert
    suspend fun insert(goal: WeeklyGoalEntity): Long

    @Update
    suspend fun update(goal: WeeklyGoalEntity)

    @Query("DELETE FROM weekly_goals WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface WeeklyGoalRecordDao {
    @Query("SELECT * FROM weekly_goal_records ORDER BY weekStart DESC, id ASC")
    suspend fun getRecords(): List<WeeklyGoalRecordEntity>

    @Query("SELECT * FROM weekly_goal_records ORDER BY weekStart DESC, id ASC")
    fun observeRecords(): Flow<List<WeeklyGoalRecordEntity>>

    @Insert
    suspend fun insert(record: WeeklyGoalRecordEntity)

    @Query("DELETE FROM weekly_goal_records WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY lastOpened DESC")
    suspend fun getNotes(): List<NoteEntity>

    @Query("SELECT * FROM notes ORDER BY lastOpened DESC")
    fun observeNotes(): Flow<List<NoteEntity>>

    @Query("SELECT COUNT(*) FROM notes")
    fun observeCount(): Flow<Int>

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun getNote(id: Long): NoteEntity?

    @Query("UPDATE notes SET lastOpened = :time, updatedAt = :updatedAt WHERE id = :id")
    suspend fun touch(id: Long, time: Long, updatedAt: Long)

    @Insert
    suspend fun insert(note: NoteEntity): Long

    @Update
    suspend fun update(note: NoteEntity)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface TrashedNoteDao {
    @Query("SELECT * FROM trashed_notes ORDER BY deleted DESC")
    suspend fun getNotes(): List<TrashedNoteEntity>

    @Query("SELECT * FROM trashed_notes ORDER BY deleted DESC")
    fun observeNotes(): Flow<List<TrashedNoteEntity>>

    @Query("SELECT * FROM trashed_notes WHERE id = :id")
    suspend fun getNote(id: Long): TrashedNoteEntity?

    @Query("DELETE FROM trashed_notes WHERE deleted < :threshold")
    suspend fun deleteExpired(threshold: Long)

    @Query("DELETE FROM trashed_notes")
    suspend fun deleteAll()

    @Insert
    suspend fun insert(note: TrashedNoteEntity): Long

    @Query("DELETE FROM trashed_notes WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface TrashedEventDao {
    @Query("SELECT * FROM trashed_events ORDER BY deleted DESC")
    suspend fun getEvents(): List<TrashedEventEntity>

    @Query("SELECT * FROM trashed_events ORDER BY deleted DESC")
    fun observeEvents(): Flow<List<TrashedEventEntity>>

    @Query("SELECT * FROM trashed_events WHERE id = :id")
    suspend fun getEvent(id: Long): TrashedEventEntity?

    @Query("DELETE FROM trashed_events WHERE deleted < :threshold")
    suspend fun deleteExpired(threshold: Long)

    @Query("DELETE FROM trashed_events")
    suspend fun deleteAll()

    @Insert
    suspend fun insert(event: TrashedEventEntity): Long

    @Query("DELETE FROM trashed_events WHERE id = :id")
    suspend fun delete(id: Long)
}

@Database(
    entities = [
        EventEntity::class,
        WeeklyGoalEntity::class,
        WeeklyGoalRecordEntity::class,
        NoteEntity::class,
        TrashedNoteEntity::class,
        TrashedEventEntity::class,
        DailyCompletionEntity::class
    ],
    version = EventDatabase.LATEST_VERSION
)
abstract class EventDatabase : RoomDatabase() {
    abstract fun eventDao(): EventDao
    abstract fun weeklyGoalDao(): WeeklyGoalDao
    abstract fun weeklyGoalRecordDao(): WeeklyGoalRecordDao
    abstract fun noteDao(): NoteDao
    abstract fun trashedNoteDao(): TrashedNoteDao
    abstract fun trashedEventDao(): TrashedEventDao
    abstract fun dailyCompletionDao(): DailyCompletionDao

    companion object {
        /**
         * The schema version. Changing the schema means bumping this, adding a
         * [Migration] to [ALL_MIGRATIONS], committing the schema Room exports to
         * app/schemas/, and testing the migration (see CONTRIBUTING.md).
         */
        const val LATEST_VERSION = 17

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

        /** Every migration, oldest first. The app's builder and the migration tests both use this list. */
        internal val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_15_16, MIGRATION_16_17)

        fun getInstance(context: Context): EventDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: build(context.applicationContext, DATABASE_NAME).also { INSTANCE = it }
            }
        }

        /**
         * Builds the database the way the app opens it. There is deliberately no
         * `fallbackToDestructiveMigration()`: a missing migration must stop the
         * app instead of silently deleting every note, event and goal. Only
         * databases from before [FIRST_MIGRATABLE_VERSION], for which no
         * migrations were ever written, still start over, as they always have.
         */
        internal fun build(context: Context, name: String): EventDatabase =
            Room.databaseBuilder(context, EventDatabase::class.java, name)
                .addMigrations(*ALL_MIGRATIONS)
                .fallbackToDestructiveMigrationFrom(*(1 until FIRST_MIGRATABLE_VERSION).toList().toIntArray())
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

// Updated extension functions to handle notification fields
fun EventEntity.toModel() = Event(
    id = id,
    title = title,
    description = description,
    date = date,
    address = address,
    notificationHour = notificationHour,
    notificationMinute = notificationMinute,
    notificationEnabled = notificationEnabled
)

/** The row for this event, with the [uuid] and [updatedAt] its repository gives it. */
fun Event.toEntity(uuid: String, updatedAt: Long) = EventEntity(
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

fun NoteEntity.toModel() =
    Note(id, header, content, created, lastOpened, scroll, cursor, attachmentUri)

/** The row for this note, with the [uuid] and [updatedAt] its repository gives it. */
fun Note.toEntity(uuid: String, updatedAt: Long) =
    NoteEntity(id, header, content, created, lastOpened, scroll, cursor, attachmentUri, uuid, updatedAt)

fun TrashedNoteEntity.toModel() =
    TrashedNote(id, header, content, created, deleted, attachmentUri)

/** The row for this trashed note, with the [uuid] and [updatedAt] its repository gives it. */
fun TrashedNote.toEntity(uuid: String, updatedAt: Long) =
    TrashedNoteEntity(id, header, content, created, deleted, attachmentUri, uuid, updatedAt)

fun TrashedEventEntity.toModel() = TrashedEvent(id, title, description, date, address, deleted)

/** The row for this trashed event, with the [uuid] and [updatedAt] its repository gives it. */
fun TrashedEvent.toEntity(uuid: String, updatedAt: Long) =
    TrashedEventEntity(id, title, description, date, address, deleted, uuid, updatedAt)

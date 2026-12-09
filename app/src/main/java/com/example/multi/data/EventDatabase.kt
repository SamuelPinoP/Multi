package com.example.multi.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Dao
import androidx.room.Query
import androidx.room.Insert
import androidx.room.Update
import androidx.room.Delete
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

@Entity(tableName = "events")
data class EventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val description: String,
    val date: String?,
    val address: String?,
    val notificationHour: Int? = null,  // Hour for notification (0-23)
    val notificationMinute: Int? = null, // Minute for notification (0-59)
    val notificationEnabled: Boolean = false // Whether notification is enabled for this event
)

@Entity(tableName = "weekly_goals")
data class WeeklyGoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val header: String,
    val frequency: Int,
    val remaining: Int,
    val lastCheckedDate: String?,
    val weekNumber: Int,
    val dayStates: String
)

@Entity(tableName = "weekly_goal_records")
data class WeeklyGoalRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val header: String,
    val completed: Int,
    val frequency: Int,
    val weekStart: String,
    val weekEnd: String,
    val dayStates: String,
    val overageCount: Int = 0
)

@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val header: String,
    val content: String,
    val created: Long,
    val lastOpened: Long,
    val scroll: Int = 0,
    val cursor: Int = 0,
    val attachmentUri: String? = null
)

@Entity(tableName = "trashed_notes")
data class TrashedNoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val header: String,
    val content: String,
    val created: Long,
    val deleted: Long,
    val attachmentUri: String? = null
)

@Entity(tableName = "trashed_events")
data class TrashedEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val description: String,
    val date: String?,
    val address: String?,
    val deleted: Long
)

@Dao
interface EventDao {
    @Query("SELECT * FROM events")
    suspend fun getEvents(): List<EventEntity>

    @Query("SELECT * FROM events")
    fun observeEvents(): Flow<List<EventEntity>>

    @Insert
    suspend fun insert(event: EventEntity): Long

    @Update
    suspend fun update(event: EventEntity)

    @Delete
    suspend fun delete(event: EventEntity)
}

@Dao
interface WeeklyGoalDao {
    @Query("SELECT * FROM weekly_goals")
    suspend fun getGoals(): List<WeeklyGoalEntity>

    @Query("SELECT * FROM weekly_goals")
    fun observeGoals(): Flow<List<WeeklyGoalEntity>>

    @Insert
    suspend fun insert(goal: WeeklyGoalEntity): Long

    @Update
    suspend fun update(goal: WeeklyGoalEntity)

    @Delete
    suspend fun delete(goal: WeeklyGoalEntity)
}

@Dao
interface WeeklyGoalRecordDao {
    @Query("SELECT * FROM weekly_goal_records ORDER BY weekStart DESC, id ASC")
    suspend fun getRecords(): List<WeeklyGoalRecordEntity>

    @Query("SELECT * FROM weekly_goal_records ORDER BY weekStart DESC, id ASC")
    fun observeRecords(): Flow<List<WeeklyGoalRecordEntity>>

    @Insert
    suspend fun insert(record: WeeklyGoalRecordEntity)

    @Delete
    suspend fun delete(record: WeeklyGoalRecordEntity)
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

    @Query("UPDATE notes SET lastOpened = :time WHERE id = :id")
    suspend fun touch(id: Long, time: Long)

    @Insert
    suspend fun insert(note: NoteEntity): Long

    @Update
    suspend fun update(note: NoteEntity)

    @Delete
    suspend fun delete(note: NoteEntity)
}

@Dao
interface TrashedNoteDao {
    @Query("SELECT * FROM trashed_notes ORDER BY deleted DESC")
    suspend fun getNotes(): List<TrashedNoteEntity>

    @Query("SELECT * FROM trashed_notes ORDER BY deleted DESC")
    fun observeNotes(): Flow<List<TrashedNoteEntity>>

    @Query("DELETE FROM trashed_notes WHERE deleted < :threshold")
    suspend fun deleteExpired(threshold: Long)

    @Query("DELETE FROM trashed_notes")
    suspend fun deleteAll()

    @Insert
    suspend fun insert(note: TrashedNoteEntity): Long

    @Delete
    suspend fun delete(note: TrashedNoteEntity)
}

@Dao
interface TrashedEventDao {
    @Query("SELECT * FROM trashed_events ORDER BY deleted DESC")
    suspend fun getEvents(): List<TrashedEventEntity>

    @Query("SELECT * FROM trashed_events ORDER BY deleted DESC")
    fun observeEvents(): Flow<List<TrashedEventEntity>>

    @Query("DELETE FROM trashed_events WHERE deleted < :threshold")
    suspend fun deleteExpired(threshold: Long)

    @Query("DELETE FROM trashed_events")
    suspend fun deleteAll()

    @Insert
    suspend fun insert(event: TrashedEventEntity): Long

    @Delete
    suspend fun delete(event: TrashedEventEntity)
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
        const val LATEST_VERSION = 16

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

        /** Every migration, oldest first. The app's builder and the migration tests both use this list. */
        internal val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_15_16)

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

fun Event.toEntity() = EventEntity(
    id = id,
    title = title,
    description = description,
    date = date,
    address = address,
    notificationHour = notificationHour,
    notificationMinute = notificationMinute,
    notificationEnabled = notificationEnabled
)

fun WeeklyGoalEntity.toModel() =
    WeeklyGoal(id, header, frequency, remaining, lastCheckedDate, weekNumber, dayStates)

fun WeeklyGoal.toEntity() =
    WeeklyGoalEntity(id, header, frequency, remaining, lastCheckedDate, weekNumber, dayStates)

fun WeeklyGoalRecordEntity.toModel() =
    WeeklyGoalRecord(id, header, completed, frequency, weekStart, weekEnd, dayStates, overageCount)

fun WeeklyGoalRecord.toEntity() =
    WeeklyGoalRecordEntity(id, header, completed, frequency, weekStart, weekEnd, dayStates, overageCount)

fun NoteEntity.toModel() =
    Note(id, header, content, created, lastOpened, scroll, cursor, attachmentUri)

fun Note.toEntity() =
    NoteEntity(id, header, content, created, lastOpened, scroll, cursor, attachmentUri)

fun TrashedNoteEntity.toModel() =
    TrashedNote(id, header, content, created, deleted, attachmentUri)

fun TrashedNote.toEntity() =
    TrashedNoteEntity(id, header, content, created, deleted, attachmentUri)

fun TrashedEventEntity.toModel() = TrashedEvent(id, title, description, date, address, deleted)
fun TrashedEvent.toEntity() = TrashedEventEntity(id, title, description, date, address, deleted)
package com.example.multi.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Proves that updating the app keeps people's notes, events and goals.
 *
 * The schemas come from app/schemas/, which Room exports at build time, so each
 * test runs against the exact schema a version shipped with. Every new
 * migration gets a test here that fills the old version with data, migrates it
 * and checks every row.
 */
@RunWith(RobolectricTestRunner::class)
class EventDatabaseMigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        EventDatabase::class.java,
    )

    private val context: Context = ApplicationProvider.getApplicationContext()

    @After
    fun deleteTestDatabase() {
        context.deleteDatabase(TEST_DB)
    }

    @Test
    fun migrate15To16_keepsEveryRow_andStartsOverageCountAtZero() {
        helper.createDatabase(TEST_DB, 15).use(::insertVersion15Rows)

        helper.runMigrationsAndValidate(TEST_DB, 16, true, EventDatabase.MIGRATION_15_16).use { db ->
            assertVersion15RowsUnchanged(db)
            assertEquals(listOf(listOf<Any?>(0L)), db.query("SELECT overageCount FROM weekly_goal_records").toRows())
        }
    }

    @Test
    fun everyMigratableVersion_reachesTheLatestSchema() {
        for (version in EventDatabase.FIRST_MIGRATABLE_VERSION until EventDatabase.LATEST_VERSION) {
            helper.createDatabase(TEST_DB, version).close()
            helper.runMigrationsAndValidate(
                TEST_DB, EventDatabase.LATEST_VERSION, true, *EventDatabase.ALL_MIGRATIONS
            ).close()
        }
    }

    @Test
    fun appDatabase_upgradesAVersion15Database_withoutLosingData() {
        helper.createDatabase(TEST_DB, 15).use(::insertVersion15Rows)

        // Opened exactly as the app opens it, so a migration that exists but
        // isn't registered in ALL_MIGRATIONS fails here.
        val database = EventDatabase.build(context, TEST_DB)
        try {
            runBlocking {
                val note = database.noteDao().getNotes().single()
                assertEquals("Groceries" to "Milk, eggs", note.header to note.content)
                assertEquals("Dentist", database.eventDao().getEvents().single().title)
                assertEquals("C-C----", database.weeklyGoalDao().getGoals().single().dayStates)
                val record = database.weeklyGoalRecordDao().getRecords().single()
                assertEquals("CC-C---" to 0, record.dayStates to record.overageCount)
                assertEquals("Old draft", database.trashedNoteDao().getNotes().single().header)
                assertEquals("Cancelled trip", database.trashedEventDao().getEvents().single().title)
                assertEquals(3L, database.dailyCompletionDao().getCompletionsForDate("2026-11-30").single().goalId)
            }
        } finally {
            database.close()
        }
    }

    @Test
    fun appDatabase_startsOverADatabaseOlderThanTheFirstMigration() {
        // Versions before 15 never had migrations or recorded schemas, so they
        // still start over, as they always have.
        rawDatabase { db ->
            db.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY, header TEXT)")
            db.execSQL("INSERT INTO notes (header) VALUES ('From an old build')")
            db.version = EventDatabase.FIRST_MIGRATABLE_VERSION - 1
        }

        val database = EventDatabase.build(context, TEST_DB)
        try {
            assertTrue(runBlocking { database.noteDao().getNotes() }.isEmpty())
        } finally {
            database.close()
        }
    }

    @Test
    fun appDatabase_refusesANewerDatabase_insteadOfDeletingIt() {
        // An older build installed over a newer database must stop, not erase it.
        helper.createDatabase(TEST_DB, EventDatabase.LATEST_VERSION).use { db ->
            db.execSQL(
                "INSERT INTO notes (header, content, created, lastOpened, scroll, cursor) " +
                    "VALUES ('Keep me', '', 1, 1, 0, 0)"
            )
            db.version = EventDatabase.LATEST_VERSION + 1
        }

        val database = EventDatabase.build(context, TEST_DB)
        try {
            assertThrows(IllegalStateException::class.java) { database.openHelper.writableDatabase }
        } finally {
            database.close()
        }
        rawDatabase { db ->
            assertEquals(listOf(listOf<Any?>("Keep me")), db.rawQuery("SELECT header FROM notes", null).toRows())
        }
    }

    /** One row in every version-15 table, with every column set. */
    private val version15Rows = listOf(
        Row(
            "notes", "id" to 1L, "header" to "Groceries", "content" to "Milk, eggs",
            "created" to 1_700_000_000_000L, "lastOpened" to 1_700_000_100_000L, "scroll" to 12L,
            "cursor" to 3L, "attachmentUri" to "content://com.example.multi.fileprovider/files/list.txt",
        ),
        Row(
            "events", "id" to 2L, "title" to "Dentist", "description" to "Check-up",
            "date" to "2026-12-12", "address" to "1 Main Street", "notificationHour" to 9L,
            "notificationMinute" to 30L, "notificationEnabled" to 1L,
        ),
        Row(
            "weekly_goals", "id" to 3L, "header" to "Run", "frequency" to 3L, "remaining" to 1L,
            "lastCheckedDate" to "2026-11-30", "weekNumber" to 49L, "dayStates" to "C-C----",
        ),
        Row(
            "weekly_goal_records", "id" to 4L, "header" to "Run", "completed" to 3L, "frequency" to 3L,
            "weekStart" to "2026-11-22", "weekEnd" to "2026-11-28", "dayStates" to "CC-C---",
        ),
        Row(
            "trashed_notes", "id" to 5L, "header" to "Old draft", "content" to "Not needed",
            "created" to 1_690_000_000_000L, "deleted" to 1_700_000_200_000L, "attachmentUri" to null,
        ),
        Row(
            "trashed_events", "id" to 6L, "title" to "Cancelled trip", "description" to "",
            "date" to null, "address" to null, "deleted" to 1_700_000_300_000L,
        ),
        Row(
            "daily_completions", "id" to 7L, "goalId" to 3L, "goalHeader" to "Run",
            "completionDate" to "2026-11-30", "weekStart" to "2026-11-29", "weekEnd" to "2026-12-05",
        ),
    )

    private fun insertVersion15Rows(db: SupportSQLiteDatabase) {
        version15Rows.forEach { row ->
            val values = ContentValues()
            row.values.forEach { (column, value) ->
                when (value) {
                    null -> values.putNull(column)
                    is Long -> values.put(column, value)
                    is String -> values.put(column, value)
                    else -> error("Unsupported test value for $column: $value")
                }
            }
            db.insert(row.table, SQLiteDatabase.CONFLICT_ABORT, values)
        }
    }

    private fun assertVersion15RowsUnchanged(db: SupportSQLiteDatabase) {
        version15Rows.forEach { row ->
            val columns = row.values.keys.joinToString { "`$it`" }
            assertEquals(
                "rows in ${row.table}",
                listOf(row.values.values.toList()),
                db.query("SELECT $columns FROM ${row.table}").toRows(),
            )
        }
    }

    private fun rawDatabase(block: (SQLiteDatabase) -> Unit) {
        val db = context.openOrCreateDatabase(TEST_DB, Context.MODE_PRIVATE, null)
        try {
            block(db)
        } finally {
            db.close()
        }
    }

    private fun Cursor.toRows(): List<List<Any?>> = use {
        buildList {
            while (moveToNext()) {
                add(
                    (0 until columnCount).map { i ->
                        when (getType(i)) {
                            Cursor.FIELD_TYPE_NULL -> null
                            Cursor.FIELD_TYPE_INTEGER -> getLong(i)
                            Cursor.FIELD_TYPE_FLOAT -> getDouble(i)
                            else -> getString(i)
                        }
                    }
                )
            }
        }
    }

    private class Row(val table: String, vararg columns: Pair<String, Any?>) {
        val values: Map<String, Any?> = linkedMapOf(*columns)
    }

    private companion object {
        const val TEST_DB = "migration-test.db"
    }
}

package com.example.multi.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.example.multi.data.attachments.AttachmentEntity
import com.example.multi.data.attachments.PrivateAttachedFiles
import com.example.multi.data.attachments.RecordingWords
import com.example.multi.data.attachments.checksum
import com.example.multi.testutil.UUID_V4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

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

    @get:Rule
    val temporary = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()

    @After
    fun deleteTestDatabase() {
        context.deleteDatabase(TEST_DB)
    }

    @Test
    fun migrate15To16_keepsEveryRow_andStartsOverageCountAtZero() {
        helper.createDatabase(TEST_DB, 15).use { db -> insertRows(db, version15Rows) }

        helper.runMigrationsAndValidate(TEST_DB, 16, true, EventDatabase.MIGRATION_15_16).use { db ->
            assertRowsUnchanged(db, version15Rows)
            assertEquals(listOf(listOf<Any?>(0L)), db.query("SELECT overageCount FROM weekly_goal_records").toRows())
        }
    }

    @Test
    fun migrate16To17_keepsEveryRow_andGivesEachAUuidAndAnUpdatedTime() {
        helper.createDatabase(TEST_DB, 16).use { db -> insertRows(db, version16Rows) }

        helper.runMigrationsAndValidate(TEST_DB, 17, true, Migration16To17 { MIGRATED_AT }).use { db ->
            assertRowsUnchanged(db, version16Rows)

            val tables = version16Rows.map { it.table }.distinct()
            val uuids = tables.flatMap { table -> db.query("SELECT uuid FROM $table").toRows().map { it.single() } }
            assertEquals("a uuid for every row", version16Rows.size, uuids.size)
            assertTrue("well-formed uuids: $uuids", uuids.all { it is String && UUID_V4.matches(it) })
            assertEquals("unique uuids: $uuids", uuids.size, uuids.toSet().size)

            assertEquals(
                mapOf(
                    "notes" to listOf(1_700_000_100_000L, 1_700_000_150_000L), // When each was last opened.
                    "events" to listOf(MIGRATED_AT),
                    "weekly_goals" to listOf(MIGRATED_AT, MIGRATED_AT),
                    "weekly_goal_records" to listOf(MIGRATED_AT, MIGRATED_AT),
                    "trashed_notes" to listOf(1_700_000_200_000L), // When it was deleted.
                    "trashed_events" to listOf(1_700_000_300_000L), // When it was deleted.
                    "daily_completions" to listOf(MIGRATED_AT, MIGRATED_AT),
                ),
                tables.associateWith { table ->
                    db.query("SELECT updatedAt FROM $table ORDER BY id").toRows().map { it.single() }
                },
            )

            val runUuid = db.query("SELECT uuid FROM weekly_goals WHERE id = 3").toRows().single().single()
            assertEquals(
                "each day done gets its goal's uuid, and none when its goal was deleted",
                listOf(listOf(7L, runUuid), listOf(12L, null)),
                db.query("SELECT id, goalUuid FROM daily_completions ORDER BY id").toRows(),
            )
        }
    }

    @Test
    fun migrate17To18_movesTheTrashIntoNotesAndEvents_deletedWhenTheyWere() {
        helper.createDatabase(TEST_DB, 17).use { db -> insertRows(db, version17Rows) }

        helper.runMigrationsAndValidate(TEST_DB, 18, true, EventDatabase.MIGRATION_17_18).use { db ->
            assertEquals(
                "the trash tables are gone",
                emptyList<List<Any?>>(),
                db.query("SELECT name FROM sqlite_master WHERE name IN ('trashed_notes', 'trashed_events')").toRows(),
            )

            // Every note, in use or in the trash, with its text, its uuid and its updatedAt. The notes in use
            // come first, as they were and not deleted, then the trash, in the order it was trashed in.
            val notes = version17Rows.filter { it.table == "notes" }
            val trashedNotes = version17Rows.filter { it.table == "trashed_notes" }
            assertEquals(
                notes.map { it.withoutId() + listOf(null, 0L) } + trashedNotes.map {
                    // Last opened when it was deleted, at the top of the note, and deleted when it was.
                    listOf(
                        it["header"], it["content"], it["created"], it["deleted"], 0L, 0L,
                        it["attachmentUri"], it["uuid"], it["updatedAt"], it["deleted"], 0L,
                    )
                },
                db.query(
                    "SELECT header, content, created, lastOpened, scroll, cursor, attachmentUri, uuid, updatedAt, " +
                        "deletedAt, purged FROM notes ORDER BY id"
                ).toRows(),
            )
            val events = version17Rows.filter { it.table == "events" }
            val trashedEvents = version17Rows.filter { it.table == "trashed_events" }
            assertEquals(
                events.map { it.withoutId() + listOf(null, 0L) } + trashedEvents.map {
                    // The trash kept no reminder, so it has none.
                    listOf(
                        it["title"], it["description"], it["date"], it["address"], null, null, 0L,
                        it["uuid"], it["updatedAt"], it["deleted"], 0L,
                    )
                },
                db.query(
                    "SELECT title, description, date, address, notificationHour, notificationMinute, " +
                        "notificationEnabled, uuid, updatedAt, deletedAt, purged FROM events ORDER BY id"
                ).toRows(),
            )
            assertEquals(
                "notes and events in use keep their IDs",
                listOf(listOf<Any?>(1L), listOf<Any?>(8L), listOf<Any?>(2L)),
                db.query(
                    "SELECT id FROM notes WHERE deletedAt IS NULL UNION ALL SELECT id FROM events WHERE deletedAt IS NULL"
                ).toRows(),
            )

            // Goals, past weeks and days done: every row as it was, and no goal or past week deleted.
            assertRowsUnchanged(
                db, version17Rows.filter { it.table in setOf("weekly_goals", "weekly_goal_records", "daily_completions") }
            )
            assertEquals(
                listOf(listOf<Any?>(null, 0L), listOf<Any?>(null, 0L)),
                db.query(
                    "SELECT deletedAt, purged FROM weekly_goals UNION ALL SELECT deletedAt, purged FROM weekly_goal_records"
                ).toRows(),
            )
        }
    }

    @Test
    fun migrate18To19_addsAnEmptyTasksTable_andKeepsEveryRow() {
        helper.createDatabase(TEST_DB, 18).use { db -> insertRows(db, version18Rows) }

        helper.runMigrationsAndValidate(TEST_DB, 19, true, EventDatabase.MIGRATION_18_19).use { db ->
            assertRowsUnchanged(db, version18Rows)
            assertEquals(emptyList<List<Any?>>(), db.query("SELECT * FROM tasks").toRows())
        }
    }

    @Test
    fun migrate19To20_addsEmptyLabelsAndProjects_andPutsEveryTaskInNoProject() {
        helper.createDatabase(TEST_DB, 19).use { db -> insertRows(db, version19Rows) }

        helper.runMigrationsAndValidate(TEST_DB, 20, true, EventDatabase.MIGRATION_19_20).use { db ->
            assertRowsUnchanged(db, version19Rows)
            assertEquals(listOf(listOf<Any?>(null), listOf<Any?>(null)), db.query("SELECT projectUuid FROM tasks ORDER BY id").toRows())
            for (table in listOf("labels", "task_labels", "projects")) {
                assertEquals(table, emptyList<List<Any?>>(), db.query("SELECT * FROM $table").toRows())
            }
        }
    }

    @Test
    fun migrate20To21_givesEveryNoteNoRecording_andKeepsEveryRow() {
        helper.createDatabase(TEST_DB, 20).use { db -> insertRows(db, version20Rows) }

        helper.runMigrationsAndValidate(TEST_DB, 21, true, EventDatabase.MIGRATION_20_21).use { db ->
            assertRowsUnchanged(db, version20Rows)
            val notes = version20Rows.count { it.table == "notes" }
            assertEquals(
                List(notes) { listOf<Any?>(null) },
                db.query("SELECT audioFile FROM notes ORDER BY id").toRows(),
            )
        }
    }

    @Test
    fun migrate21To22_addsEmptySyncTables_andKeepsEveryRow() {
        helper.createDatabase(TEST_DB, 21).use { db -> insertRows(db, version21Rows) }

        helper.runMigrationsAndValidate(TEST_DB, 22, true, EventDatabase.MIGRATION_21_22).use { db ->
            assertRowsUnchanged(db, version21Rows)
            for (table in listOf("sync_items", "sync_state")) {
                assertEquals(table, emptyList<List<Any?>>(), db.query("SELECT * FROM $table").toRows())
            }
        }
    }

    @Test
    fun migrate22To23_makesEveryTaskATaskOfItsOwn_forNobody_andKeepsEveryRow() {
        helper.createDatabase(TEST_DB, 22).use { db -> insertRows(db, version22Rows) }

        helper.runMigrationsAndValidate(TEST_DB, 23, true, EventDatabase.MIGRATION_22_23).use { db ->
            assertRowsUnchanged(db, version22Rows)
            assertEquals(
                version22Rows.filter { it.table == "tasks" }.map { listOf(null, null) },
                db.query("SELECT parentUuid, assigneeId FROM tasks").toRows(),
            )
            assertEquals(emptyList<List<Any?>>(), db.query("SELECT * FROM project_members").toRows())
            assertEquals("AI Multi hasn't said what it knows", listOf(listOf<Any?>("")), db.query("SELECT knows FROM sync_state").toRows())
        }
    }

    @Test
    fun migrate23To24_addsEmptyTablesForFiles_andKeepsEveryRow() {
        helper.createDatabase(TEST_DB, 23).use { db -> insertRows(db, version23Rows) }

        helper.runMigrationsAndValidate(TEST_DB, 24, true, EventDatabase.MIGRATION_23_24).use { db ->
            assertRowsUnchanged(db, version23Rows)
            for (table in listOf("attachments", "attachment_state")) {
                assertEquals(table, emptyList<List<Any?>>(), db.query("SELECT * FROM $table").toRows())
            }
        }
    }

    @Test
    fun migrate24To25_addsEmptyChatTables_andKeepsEveryRow() {
        helper.createDatabase(TEST_DB, 24).use { db -> insertRows(db, version23Rows) }

        helper.runMigrationsAndValidate(TEST_DB, 25, true, EventDatabase.MIGRATION_24_25).use { db ->
            assertRowsUnchanged(db, version23Rows)
            assertEquals(emptyList<List<Any?>>(), db.query("SELECT * FROM chats").toRows())
            assertEquals(emptyList<List<Any?>>(), db.query("SELECT * FROM chat_messages").toRows())
        }
    }

    @Test
    fun migrate25To26_givesNoEventAStartTime_butTheOnesThatHaveItOnAiMulti_andKeepsEveryRow() {
        helper.createDatabase(TEST_DB, 25).use { db -> insertRows(db, version25Rows) }

        helper.runMigrationsAndValidate(TEST_DB, 26, true, EventDatabase.MIGRATION_25_26).use { db ->
            assertRowsUnchanged(db, version25Rows)
            assertEquals(
                version25Rows.filter { it.table == "events" }.sortedBy { it["id"] as Long }
                    .map { listOf(it["title"], if (it["title"] in setOf("Team standup", "Old meeting")) "10:30" else null) },
                db.query("SELECT title, startTime FROM events ORDER BY id").toRows(),
            )
        }
    }

    @Test
    fun migrate26To27_addsThatNothingIsApart_andKeepsEveryRow() {
        helper.createDatabase(TEST_DB, 26).use { db -> insertRows(db, version25Rows) }

        helper.runMigrationsAndValidate(TEST_DB, 27, true, EventDatabase.MIGRATION_26_27).use { db ->
            assertRowsUnchanged(db, version25Rows)
            assertEquals(emptyList<List<Any?>>(), db.query("SELECT * FROM apart_items").toRows())
            assertEquals(listOf(listOf(0L)), db.query("SELECT added FROM sync_state").toRows())
        }
    }

    @Test
    fun migrate27To28_givesNotesThatWereOnlyOpenedTheirLinksBack_andKeepsEveryRow() {
        helper.createDatabase(TEST_DB, 27).use { db -> insertRows(db, version27Rows) }

        helper.runMigrationsAndValidate(TEST_DB, 28, true, EventDatabase.MIGRATION_27_28).use { db ->
            val lettersBack = mapOf(
                30L to listOf("header" to "5 km run", "content" to "See https://docs.python.org/3/library/os.path.html.\nIt's 3.5 km"),
                31L to listOf("content" to "The file is called notes.txt"),
                32L to listOf("content" to "See https://example.com/map.html"),
            )
            assertRowsUnchanged(db, version27Rows.map { row -> lettersBack[row.values["id"]].orEmpty().fold(row) { note, text -> note.with(text) } })
        }
    }

    @Test
    fun migrate28To29_putsEveryRecordingAmongTheFilesOfItsNote_andKeepsEveryRow() {
        helper.createDatabase(TEST_DB, 28).use { db -> insertRows(db, version28Rows) }

        helper.runMigrationsAndValidate(TEST_DB, 29, true, EventDatabase.MIGRATION_28_29).use { db ->
            assertRowsUnchanged(db, version28Rows, except = "attachments")
            val files = version28Rows.filter { it.table == "attachments" }
            val fileColumns = files.first().values.keys
            assertEquals(
                "Every file as it was, and none of them a recording",
                files.map { it.values.values.toList() + listOf(null, null, null, null) },
                db.query(
                    "SELECT ${fileColumns.joinToString()}, recordedAt, recordingSeconds, recordingWords, wordsHere FROM attachments " +
                        "WHERE recordingSeconds IS NULL ORDER BY uuid"
                ).toRows(),
            )
            // Every note that had one, in use or in the trash, after the files it had. What is in the file is read later.
            val afterItsFiles = mapOf(10L to 2L)
            assertEquals(
                version28Rows.filter { it.table == "notes" && it["audioFile"] != null && it["purged"] == 0L }.map {
                    listOf(
                        (it["audioFile"] as String).removeSuffix(".m4a"), "note", it["uuid"], afterItsFiles[it["id"]] ?: 0L,
                        "Voice note.m4a", "audio/mp4", 0L, "", null, null, 0L, null, 0L, 0L, 0L, null, it["created"], 0L, null, null,
                    )
                },
                db.query(
                    "SELECT ${fileColumns.joinToString()}, recordedAt, recordingSeconds, recordingWords, wordsHere FROM attachments " +
                        "WHERE recordingSeconds IS NOT NULL ORDER BY (SELECT id FROM notes WHERE notes.uuid = itemUuid)"
                ).toRows(),
            )
        }
    }

    /**
     * The whole way of the recordings that are on phones today (#907): the app opens the database of the version before, takes
     * the sounds to the other files and looks at them, and then every note that could be played can be.
     */
    @Test
    fun afterTheUpdate_everyVoiceNoteHasItsSound_andAiMultiCanHaveIt() {
        val storage = temporary.newFolder("files")
        val sounds = version28Rows.filter { it.table == "notes" && it["purged"] == 0L }
            .mapNotNull { it["audioFile"] as String? }.associateWith { "sound of $it" }
        File(storage, "audio").mkdir()
        sounds.forEach { (name, sound) -> File(storage, "audio/$name").writeText(sound) }
        helper.createDatabase(TEST_DB, 28).use { db -> insertRows(db, version28Rows) }

        val database = EventDatabase.build(context, TEST_DB)
        try {
            val files = PrivateAttachedFiles(File(storage, "attachments"), oldRecordings = File(storage, "audio"))
            val notes = RoomNotesRepository(database, files, Dispatchers.Unconfined, readLength = { 36_400 })
            runBlocking {
                assertTrue(notes.finishRecordings(withoutWords = emptySet(), writesWords = true))

                val dao = database.attachmentDao()
                val recordings = sounds.keys.map { checkNotNull(dao.getFile(it.removeSuffix(".m4a"))) }
                assertEquals(sounds.values.toList(), recordings.map { files.file(it.uuid).readText() })
                assertEquals(setOf(36L to RecordingWords.WRITTEN), recordings.map { it.recordingSeconds to it.recordingWords }.toSet())
                recordings.forEach { assertEquals(files.file(it.uuid).run { checksum() to length() }, it.checksum to it.size) }
                val plumber = notes.getNotes().single { it.content == "Call the plumber on Monday." }
                assertEquals(36L to false, plumber.recordingSeconds to plumber.isWriting)
                assertEquals(listOf("notes.Txt"), notes.observeTrash().first().filter { it.hasRecording }.map { it.content.takeLast(9) })
                assertEquals("None of them waits for more words", emptyList<AttachmentEntity>(), dao.getUnfinishedRecordings())
            }
            assertEquals("Nothing is left behind", false, File(storage, "audio").exists())
        } finally {
            database.close()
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
        helper.createDatabase(TEST_DB, 15).use { db -> insertRows(db, version15Rows) }

        // Opened exactly as the app opens it, so a migration that exists but
        // isn't registered in ALL_MIGRATIONS fails here.
        val database = EventDatabase.build(context, TEST_DB)
        try {
            runBlocking {
                val note = database.noteDao().getNotes().single().note
                assertEquals("Groceries" to "Milk, eggs", note.header to note.content)
                assertTrue(note.uuid, UUID_V4.matches(note.uuid))
                assertEquals(note.lastOpened, note.updatedAt)
                assertEquals("Dentist", database.eventDao().getEvents().single().title)
                val goal = database.weeklyGoalDao().getGoals().single()
                assertEquals("C-C----", goal.dayStates)
                val record = database.weeklyGoalRecordDao().getRecords().single()
                assertEquals("CC-C---" to 0, record.dayStates to record.overageCount)
                assertEquals("Old draft", database.noteDao().observeTrash().first().single().note.header)
                assertEquals("Cancelled trip", database.eventDao().observeTrash().first().single().title)
                val completion = database.dailyCompletionDao().getCompletionsForDate("2026-11-30").single()
                assertEquals(3L to goal.uuid, completion.goalId to completion.goalUuid)
                assertTrue(database.taskDao().observeTasks().first().isEmpty())
                assertTrue(database.labelDao().observeLabels().first().isEmpty())
                assertTrue(database.projectDao().observeProjects().first().isEmpty())
                assertNull(database.syncDao().getState())
                assertTrue(database.attachmentDao().getKnown().isEmpty())
                assertNull(database.attachmentDao().getState())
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
                "INSERT INTO notes (header, content, created, lastOpened, scroll, cursor, uuid, updatedAt) " +
                    "VALUES ('Keep me', '', 1, 1, 0, 0, '6f1c0b52-9d1e-4c57-8a3e-2b7d4f0c9e11', 1)"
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

    /**
     * Version 16's rows: version 15's, with the overage count version 16 gave
     * them, a second note, goal and past week, and a day done for a goal that
     * was deleted since.
     */
    private val version16Rows = version15Rows.map { row ->
        if (row.table == "weekly_goal_records") row.with("overageCount" to 0L) else row
    } + listOf(
        Row(
            "notes", "id" to 8L, "header" to "Ideas", "content" to "", "created" to 1_700_000_050_000L,
            "lastOpened" to 1_700_000_150_000L, "scroll" to 0L, "cursor" to 0L, "attachmentUri" to null,
        ),
        Row(
            "weekly_goals", "id" to 9L, "header" to "Read", "frequency" to 5L, "remaining" to 5L,
            "lastCheckedDate" to null, "weekNumber" to 49L, "dayStates" to "-------",
        ),
        Row(
            "weekly_goal_records", "id" to 10L, "header" to "Read", "completed" to 6L, "frequency" to 5L,
            "weekStart" to "2026-11-22", "weekEnd" to "2026-11-28", "dayStates" to "CCCCCC-", "overageCount" to 1L,
        ),
        Row(
            "daily_completions", "id" to 12L, "goalId" to 99L, "goalHeader" to "Swim",
            "completionDate" to "2026-11-29", "weekStart" to "2026-11-29", "weekEnd" to "2026-12-05",
        ),
    )

    /**
     * Version 17's rows: two notes and an event in use, two of each in the
     * trash, and a goal, a past week and a day done, every column set. One
     * trashed note's `updatedAt` differs from when it was deleted, to show
     * that each is kept from its own column.
     */
    private val version17Rows = listOf(
        Row(
            "notes", "id" to 1L, "header" to "Groceries", "content" to "Milk, eggs",
            "created" to 1_700_000_000_000L, "lastOpened" to 1_700_000_100_000L, "scroll" to 12L, "cursor" to 3L,
            "attachmentUri" to "content://com.example.multi.fileprovider/files/list.txt",
            "uuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d01", "updatedAt" to 1_700_000_100_000L,
        ),
        Row(
            "notes", "id" to 8L, "header" to "Ideas", "content" to "", "created" to 1_700_000_050_000L,
            "lastOpened" to 1_700_000_150_000L, "scroll" to 0L, "cursor" to 0L, "attachmentUri" to null,
            "uuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d02", "updatedAt" to 1_700_000_160_000L,
        ),
        Row(
            "trashed_notes", "id" to 5L, "header" to "Old draft", "content" to "Not needed",
            "created" to 1_690_000_000_000L, "deleted" to 1_700_000_200_000L, "attachmentUri" to null,
            "uuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d03", "updatedAt" to 1_700_000_200_000L,
        ),
        Row(
            "trashed_notes", "id" to 6L, "header" to "Recipe", "content" to "Flour, butter",
            "created" to 1_695_000_000_000L, "deleted" to 1_700_000_250_000L,
            "attachmentUri" to "content://com.example.multi.fileprovider/files/recipe.pdf",
            "uuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d04", "updatedAt" to 1_700_000_260_000L,
        ),
        Row(
            "events", "id" to 2L, "title" to "Dentist", "description" to "Check-up",
            "date" to "2026-12-12", "address" to "1 Main Street", "notificationHour" to 9L,
            "notificationMinute" to 30L, "notificationEnabled" to 1L,
            "uuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d05", "updatedAt" to MIGRATED_AT,
        ),
        Row(
            "trashed_events", "id" to 3L, "title" to "Cancelled trip", "description" to "",
            "date" to null, "address" to null, "deleted" to 1_700_000_300_000L,
            "uuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d06", "updatedAt" to 1_700_000_300_000L,
        ),
        Row(
            "trashed_events", "id" to 4L, "title" to "Book club", "description" to "Chapter 3",
            "date" to "2026-11-20", "address" to "Library", "deleted" to 1_700_000_350_000L,
            "uuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d07", "updatedAt" to 1_700_000_350_000L,
        ),
        Row(
            "weekly_goals", "id" to 3L, "header" to "Run", "frequency" to 3L, "remaining" to 1L,
            "lastCheckedDate" to "2026-11-30", "weekNumber" to 49L, "dayStates" to "C-C----",
            "uuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d08", "updatedAt" to MIGRATED_AT,
        ),
        Row(
            "weekly_goal_records", "id" to 4L, "header" to "Run", "completed" to 3L, "frequency" to 3L,
            "weekStart" to "2026-11-22", "weekEnd" to "2026-11-28", "dayStates" to "CC-C---", "overageCount" to 0L,
            "uuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d09", "updatedAt" to MIGRATED_AT,
        ),
        Row(
            "daily_completions", "id" to 7L, "goalId" to 3L, "goalHeader" to "Run",
            "completionDate" to "2026-11-30", "weekStart" to "2026-11-29", "weekEnd" to "2026-12-05",
            "uuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d10", "updatedAt" to MIGRATED_AT,
            "goalUuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d08",
        ),
    )

    /**
     * Version 18's rows: version 17's notes, events, goals, past weeks and day
     * done, the ones that can be deleted not deleted, with a note in the trash
     * and an event deleted for good, a tombstone.
     */
    private val version18Rows = version17Rows
        .filter { it.table !in setOf("trashed_notes", "trashed_events") }
        .map { row -> if (row.table == "daily_completions") row else row.with("deletedAt" to null).with("purged" to 0L) } +
        listOf(
            Row(
                "notes", "id" to 9L, "header" to "Old draft", "content" to "Not needed",
                "created" to 1_690_000_000_000L, "lastOpened" to 1_700_000_200_000L, "scroll" to 0L, "cursor" to 0L,
                "attachmentUri" to null, "uuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d11",
                "updatedAt" to 1_700_000_200_000L, "deletedAt" to 1_700_000_200_000L, "purged" to 0L,
            ),
            Row(
                "events", "id" to 6L, "title" to "", "description" to "", "date" to null, "address" to null,
                "notificationHour" to null, "notificationMinute" to null, "notificationEnabled" to 0L,
                "uuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d12", "updatedAt" to 1_700_000_400_000L,
                "deletedAt" to 1_700_000_300_000L, "purged" to 1L,
            ),
        )

    /**
     * Version 19's rows: version 18's, and two tasks with every column set, one
     * open and one done and in the trash.
     */
    private val version19Rows = version18Rows + listOf(
        Row(
            "tasks", "id" to 1L, "title" to "Pay the electricity bill", "description" to "Before the 10th",
            "status" to "IN_PROGRESS", "priority" to "URGENT", "dueDate" to "2026-12-10", "completedAt" to null,
            "createdAt" to 1_700_000_500_000L, "uuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d13",
            "updatedAt" to 1_700_000_600_000L, "deletedAt" to null, "purged" to 0L,
        ),
        Row(
            "tasks", "id" to 2L, "title" to "Buy groceries", "description" to "", "status" to "DONE",
            "priority" to "NONE", "dueDate" to null, "completedAt" to 1_700_000_700_000L,
            "createdAt" to 1_700_000_550_000L, "uuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d14",
            "updatedAt" to 1_700_000_800_000L, "deletedAt" to 1_700_000_800_000L, "purged" to 0L,
        ),
    )

    /**
     * Version 20's rows: version 19's, and a label, a project and a task in
     * it with the label, every column set.
     */
    private val version20Rows = version19Rows.map { row -> if (row.table == "tasks") row.with("projectUuid" to null) else row } +
        listOf(
            Row(
                "projects", "id" to 1L, "name" to "Home", "description" to "", "color" to "#0f9488", "status" to "ACTIVE",
                "priority" to "NONE", "createdAt" to 1_700_000_900_000L, "uuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d15",
                "updatedAt" to 1_700_000_900_000L, "deletedAt" to null, "purged" to 0L,
            ),
            Row(
                "labels", "id" to 1L, "name" to "Bills", "color" to "#2563eb", "projectUuid" to null,
                "createdAt" to 1_700_000_900_000L, "uuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d16",
                "updatedAt" to 1_700_000_900_000L, "deletedAt" to null, "purged" to 0L,
            ),
            Row(
                "tasks", "id" to 3L, "title" to "Fix the sink", "description" to "", "status" to "TODO",
                "priority" to "HIGH", "dueDate" to null, "completedAt" to null, "createdAt" to 1_700_000_950_000L,
                "uuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d17", "updatedAt" to 1_700_000_950_000L,
                "deletedAt" to null, "purged" to 0L, "projectUuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d15",
            ),
        )

    /** Version 21's rows: version 20's, with no recording, and a voice note with one. */
    private val version21Rows = version20Rows.map { row -> if (row.table == "notes") row.with("audioFile" to null) else row } +
        Row(
            "notes", "id" to 10L, "header" to "", "content" to "Call the plumber on Monday.",
            "created" to 1_700_001_000_000L, "lastOpened" to 1_700_001_000_000L, "scroll" to 0L, "cursor" to 0L,
            "attachmentUri" to null, "uuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d18", "updatedAt" to 1_700_001_000_000L,
            "deletedAt" to null, "purged" to 0L, "audioFile" to "3d2f6c1a-8b7e-4f5d-9a0b-1c2d3e4f5a6b.m4a",
        )

    /** Version 22's rows: version 21's, and what a sync with AI Multi left. */
    private val version22Rows = version21Rows + listOf(
        Row(
            "sync_items", "kind" to "task", "uuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d17", "version" to "v7",
            "copy" to "{\"title\":\"Fix the sink\",\"deleted\":false}", "sent" to "{\"title\":\"Fix the tap\",\"deleted\":false}",
            "rowUpdatedAt" to 1_700_000_950_000L, "waiting" to 0L, "seen" to 1L, "problem" to "It's too long to sync.",
        ),
        Row(
            "sync_state", "id" to 1L, "account" to "person-1", "cursor" to "12@34", "syncedAt" to 1_700_001_100_000L, "full" to 0L,
        ),
    )

    /** Version 23's rows: version 22's, with no subtasks and nobody assigned, and a subtask with someone on a shared project. */
    private val version23Rows = version22Rows.map { row ->
        when (row.table) {
            "tasks" -> row.with("parentUuid" to null).with("assigneeId" to null)
            "sync_state" -> row.with("knows" to "subtasks assignees")
            else -> row
        }
    } + listOf(
        Row(
            "tasks", "id" to 4L, "title" to "Buy a washer", "description" to "", "status" to "TODO",
            "priority" to "NONE", "dueDate" to null, "completedAt" to null, "createdAt" to 1_700_001_200_000L,
            "uuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d19", "updatedAt" to 1_700_001_200_000L,
            "deletedAt" to null, "purged" to 0L, "projectUuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d15",
            "parentUuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d17", "assigneeId" to "person-2",
        ),
        Row(
            "project_members", "projectUuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d18", "memberId" to "person-2", "name" to "Ana Ruiz",
        ),
    )

    /**
     * Version 25's rows: version 23's, and events that sync, each with the
     * copy of it that sync kept: two have a start time on AI Multi, one of them
     * in the trash, and the rest have none to take over.
     */
    private val version25Rows = version23Rows +
        syncedEvent(20, "Team standup", """{"title":"Team standup","startTime":"10:30","deleted":false}""") +
        syncedEvent(21, "Old meeting", """{"title":"Old meeting","startTime":"10:30","deleted":true}""", deletedAt = 1_700_001_300_000L) +
        syncedEvent(22, "Holiday", """{"title":"Holiday","startTime":null,"deleted":false}""") +
        syncedEvent(23, "Lunch", """{"title":"Lunch","startTime":"noon","deleted":false}""") +
        syncedEvent(24, "Half a copy", """{"title":"Half a co""") +
        syncedEvent(25, "Not there yet", copy = null) +
        syncedEvent(26, "", """{"title":"Deleted","startTime":"10:30","deleted":false}""", deletedAt = 1_700_001_300_000L, purged = true)

    /** An event with this [title], and what sync knows of it: the event as AI Multi last had it, or null while it isn't there. */
    private fun syncedEvent(id: Long, title: String, copy: String?, deletedAt: Long? = null, purged: Boolean = false): List<Row> {
        val uuid = "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d$id"
        return listOf(
            Row(
                "events", "id" to id, "title" to title, "description" to "", "date" to "2026-12-14", "address" to null,
                "notificationHour" to 10L, "notificationMinute" to 15L, "notificationEnabled" to 1L,
                "uuid" to uuid, "updatedAt" to 1_700_001_300_000L, "deletedAt" to deletedAt, "purged" to if (purged) 1L else 0L,
            ),
            Row(
                "sync_items", "kind" to "event", "uuid" to uuid, "version" to copy?.let { "v$id" }, "copy" to copy, "sent" to null,
                "rowUpdatedAt" to copy?.let { 1_700_001_300_000L }, "waiting" to if (copy == null) 1L else 0L, "seen" to 1L, "problem" to null,
            ),
        )
    }

    /**
     * Version 27's rows: version 25's, with no start times, a note that is only on the phone, and notes that sync, each with
     * the copy of it that sync kept. The first three have the capitals that opening a note put in its links until #1004: one
     * as it is on AI Multi but for those, one in the trash and without a title, and one with a new title that waits to be
     * sent. The others are as someone wrote them, here or on AI Multi.
     */
    private val version27Rows = version25Rows.map { row ->
        when (row.table) {
            "events" -> row.with("startTime" to null)
            "sync_state" -> row.with("added" to 0L)
            else -> row
        }
    } + Row("apart_items", "uuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d02", "kind" to "note", "why" to 2L) +
        syncedNote(
            30, "5 Km run", "See https://docs.Python.Org/3/library/os.Path.Html.\nIt's 3.5 Km",
            """{"title":"5 km run","content":"see https://docs.python.org/3/library/os.path.html.\nit's 3.5 km","deleted":false}""",
        ) +
        syncedNote(
            31, "", "The file is called notes.Txt",
            """{"title":null,"content":"the file is called notes.txt","deleted":true}""", deletedAt = 1_700_001_400_000L,
        ) +
        syncedNote(32, "New map", "See https://example.Com/map.Html", """{"title":"Map","content":"see https://example.com/map.html"}""") +
        syncedNote(33, "Changed here", "See https://example.Com. Bring water", """{"title":"Changed here","content":"see https://example.com"}""") +
        syncedNote(34, "The same there", "See https://example.Com", """{"title":"The same there","content":"See https://example.Com"}""") +
        syncedNote(35, "notes.Txt", "Not there yet", copy = null) +
        syncedNote(36, "Half a copy", "It's 3.5 Km", """{"title":"Half a co""") +
        syncedNote(37, "", "Milk. Eggs ", """{"title":null,"content":"milk. eggs","deleted":false}""") +
        syncedNote(38, "Not opened yet", "see https://example.com", """{"title":"Not opened yet","content":"see https://example.com"}""") +
        syncedNote(39, "", "", """{"title":"3.5 km","content":"3.5 km","deleted":false}""", deletedAt = 1_700_001_400_000L, purged = true)

    /** Version 28's rows, which are version 27's, and files on the voice note: one that AI Multi has and one that waits for it. */
    private val version28Rows = version27Rows + listOf(
        attachedFile("0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d61", position = 0, "roses.jpg", "image/jpeg", attached = 1),
        attachedFile("0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d62", position = 1, "plan.pdf", "application/pdf", attached = 0),
    )

    private fun attachedFile(uuid: String, position: Long, name: String, type: String, attached: Long) = Row(
        "attachments", "uuid" to uuid, "kind" to "note", "itemUuid" to "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d18", "position" to position,
        "name" to name, "type" to type, "size" to 2_048L, "checksum" to "c0ffee", "previewType" to "image/webp", "preview" to "UklGRg==",
        "attached" to attached, "formerUuid" to null, "wanted" to 0L, "removed" to 0L, "deleted" to 0L, "problem" to null,
    )

    /** A note with this [header] and [content], and what sync knows of it: the note as AI Multi last had it, or null while it isn't there. */
    private fun syncedNote(id: Long, header: String, content: String, copy: String?, deletedAt: Long? = null, purged: Boolean = false): List<Row> {
        val uuid = "0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d$id"
        return listOf(
            Row(
                "notes", "id" to id, "header" to header, "content" to content, "created" to 1_700_001_350_000L,
                "lastOpened" to 1_700_001_390_000L, "scroll" to 40L, "cursor" to 9L, "attachmentUri" to null, "uuid" to uuid,
                "updatedAt" to 1_700_001_380_000L, "deletedAt" to deletedAt, "purged" to if (purged) 1L else 0L,
                "audioFile" to "3d2f6c1a-8b7e-4f5d-9a0b-1c2d3e4f5a$id.m4a",
            ),
            Row(
                "sync_items", "kind" to "note", "uuid" to uuid, "version" to copy?.let { "v$id" }, "copy" to copy, "sent" to null,
                "rowUpdatedAt" to copy?.let { 1_700_001_380_000L }, "waiting" to if (copy == null) 1L else 0L, "seen" to 1L, "problem" to null,
            ),
        )
    }

    private fun insertRows(db: SupportSQLiteDatabase, rows: List<Row>) {
        rows.forEach { row ->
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

    /** Checks that every table, but for one called [except], has exactly its [rows], every column as it was. */
    private fun assertRowsUnchanged(db: SupportSQLiteDatabase, rows: List<Row>, except: String? = null) {
        rows.groupBy { it.table }.minus(except).forEach { (table, tableRows) ->
            val columns = tableRows.first().values.keys.joinToString { "`$it`" }
            val key = when (table) {
                "sync_items", "apart_items" -> "uuid"
                "project_members" -> "memberId"
                else -> "id"
            }
            assertEquals(
                "rows in $table",
                tableRows.sortedWith(compareBy { it.values[key] as Comparable<*> }).map { it.values.values.toList() },
                db.query("SELECT $columns FROM $table ORDER BY $key").toRows(),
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

        operator fun get(column: String): Any? = values.getValue(column)

        /** This row with one more column. */
        fun with(column: Pair<String, Any?>) = Row(table, *values.toList().toTypedArray(), column)

        /** Every value but the ID, in order. */
        fun withoutId(): List<Any?> = values.minus("id").values.toList()
    }

    private companion object {
        const val TEST_DB = "migration-test.db"

        /** When the migration to version 17 runs, in the tests that choose it, and the time some rows have since. */
        const val MIGRATED_AT = 1_765_000_000_000L
    }
}

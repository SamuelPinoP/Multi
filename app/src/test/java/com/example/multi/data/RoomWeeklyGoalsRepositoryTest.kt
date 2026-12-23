package com.example.multi.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.multi.DailyCompletion
import com.example.multi.WeeklyGoal
import com.example.multi.WeeklyGoalRecord
import com.example.multi.testutil.UUID_V4
import com.example.multi.testutil.row
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class RoomWeeklyGoalsRepositoryTest {

    private lateinit var db: EventDatabase
    private lateinit var repository: RoomWeeklyGoalsRepository
    private var clock = 1_000_000L

    /** In week 50, which runs from Sunday, December 6 to Saturday, December 12, 2026. */
    private val wednesday = LocalDate.of(2026, 12, 9)
    private val monday = LocalDate.of(2026, 12, 7)

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomWeeklyGoalsRepository(db, ioDispatcher = Dispatchers.Unconfined, now = { clock })
    }

    @After
    fun tearDown() = db.close()

    private fun goal(header: String, week: Int = 50, days: String = "-------", frequency: Int = 3) = WeeklyGoal(
        header = header,
        frequency = frequency,
        remaining = frequency,
        lastCheckedDate = "2026-12-08",
        weekNumber = week,
        dayStates = days,
    )

    private suspend fun records() = repository.observeRecords().first()

    /** The goal's row, with the uuid and updatedAt the models don't have. */
    private suspend fun saved(id: Long) = db.weeklyGoalDao().getGoal(id)!!

    @Test
    fun insert_keepsEveryField_andListsGoalsInTheOrderAdded() = runBlocking {
        val runId = repository.insert(goal("Run", days = "C-M----"))
        val readId = repository.insert(goal("Read", frequency = 5))

        val expected = listOf(
            goal("Run", days = "C-M----").copy(id = runId),
            goal("Read", frequency = 5).copy(id = readId),
        )
        assertEquals(expected, repository.getGoals())
        assertEquals(expected, repository.observeGoals().first())
    }

    @Test
    fun update_savesTheChanges() = runBlocking {
        val id = repository.insert(goal("Run"))
        val changed = goal("Run more", days = "CC-----", frequency = 5)
            .copy(id = id, remaining = 3, lastCheckedDate = "2026-12-09")

        repository.update(changed)

        assertEquals(listOf(changed), repository.getGoals())
    }

    @Test
    fun delete_deletesTheGoalForGood_butKeepsItsPastWeeksAndDays() = runBlocking {
        val id = repository.insert(goal("Run", week = 49, days = "C------"))
        val uuid = saved(id).uuid
        repository.closeFinishedWeeks(wednesday)
        repository.addCompletion(id, "Run", wednesday)
        clock = 2_000_000L

        repository.delete(repository.getGoals().single())

        assertTrue(repository.getGoals().isEmpty())
        assertTrue(repository.observeGoals().first().isEmpty())
        assertEquals(listOf("Run"), records().map { it.header })
        assertEquals(listOf(id), repository.observeCompletions(wednesday, wednesday).first().map { it.goalId })
        // A tombstone: its name cleared, and deleted when it was.
        assertEquals(
            mapOf("header" to "", "uuid" to uuid, "updatedAt" to 2_000_000L, "deletedAt" to 2_000_000L, "purged" to 1L),
            db.row("weekly_goals", id, "header", "uuid", "updatedAt", "deletedAt", "purged"),
        )
    }

    @Test
    fun aDeletedGoal_isNeitherChangedNorClosedIntoAPastWeek() = runBlocking {
        val id = repository.insert(goal("Run", week = 49, days = "C------"))
        repository.delete(repository.getGoals().single())

        repository.update(goal("Run again", week = 49).copy(id = id))
        repository.closeFinishedWeeks(wednesday)

        assertTrue(repository.getGoals().isEmpty())
        assertTrue(records().isEmpty())
        assertEquals("", db.row("weekly_goals", id, "header")["header"])
    }

    @Test
    fun closeFinishedWeeks_savesLastWeek_andStartsTheGoalOver() = runBlocking {
        val runId = repository.insert(goal("Run", week = 49, days = "CC-C---"))
        val readId = repository.insert(goal("Read", week = 50, days = "C------"))

        repository.closeFinishedWeeks(wednesday)

        val lastWeek = WeeklyGoalRecord(
            header = "Run",
            completed = 3,
            frequency = 3,
            weekStart = "2026-11-29",
            weekEnd = "2026-12-05",
            dayStates = "CC-C---",
            overageCount = 0,
        )
        assertEquals(listOf(lastWeek), records().map { it.copy(id = 0L) })
        val expectedGoals = listOf(
            goal("Run", week = 50).copy(id = runId, lastCheckedDate = null),
            goal("Read", week = 50, days = "C------").copy(id = readId),
        )
        assertEquals(expectedGoals, repository.getGoals())
    }

    @Test
    fun closeFinishedWeeks_againInTheSameWeek_savesNothingMore() = runBlocking {
        repository.insert(goal("Run", week = 49))

        repository.closeFinishedWeeks(wednesday)
        repository.closeFinishedWeeks(wednesday.plusDays(3))

        assertEquals(1, records().size)
    }

    @Test
    fun observeRecords_listsTheNewestWeekFirst_thenInTheOrderSaved() = runBlocking {
        repository.insert(goal("Run", week = 48))
        repository.insert(goal("Read", week = 48))

        repository.closeFinishedWeeks(LocalDate.of(2026, 12, 2)) // Week 49: saves November 22 to 28.
        repository.closeFinishedWeeks(wednesday) // Week 50: saves November 29 to December 5.

        assertEquals(
            listOf("2026-11-29" to "Run", "2026-11-29" to "Read", "2026-11-22" to "Run", "2026-11-22" to "Read"),
            records().map { it.weekStart to it.header },
        )
    }

    @Test
    fun deleteRecord_deletesOnlyThatOneForGood() = runBlocking {
        repository.insert(goal("Run", week = 49))
        repository.insert(goal("Read", week = 49))
        repository.closeFinishedWeeks(wednesday)
        val run = records().first { it.header == "Run" }
        val uuid = db.row("weekly_goal_records", run.id, "uuid")["uuid"]
        clock = 2_000_000L

        repository.deleteRecord(run)

        assertEquals(listOf("Read"), records().map { it.header })
        // A tombstone: its name cleared, and deleted when it was.
        assertEquals(
            mapOf("header" to "", "uuid" to uuid, "updatedAt" to 2_000_000L, "deletedAt" to 2_000_000L, "purged" to 1L),
            db.row("weekly_goal_records", run.id, "header", "uuid", "updatedAt", "deletedAt", "purged"),
        )
    }

    @Test
    fun addCompletion_savesTheDayAndItsWeek_andObserveCompletionsReadsADateRange() = runBlocking {
        repository.addCompletion(1, "Run", LocalDate.of(2026, 12, 5))
        repository.addCompletion(1, "Run", monday)
        repository.addCompletion(2, "Read", LocalDate.of(2026, 12, 12))
        repository.addCompletion(2, "Read", LocalDate.of(2026, 12, 13))

        val thisWeek = repository.observeCompletions(LocalDate.of(2026, 12, 6), LocalDate.of(2026, 12, 12)).first()

        val expected = listOf(
            DailyCompletion(1, "Run", "2026-12-07", "2026-12-06", "2026-12-12"),
            DailyCompletion(2, "Read", "2026-12-12", "2026-12-06", "2026-12-12"),
        )
        assertEquals(expected, thisWeek.sortedBy { it.completionDate })
    }

    @Test
    fun removeCompletion_forgetsOnlyThatGoalOnThatDay() = runBlocking {
        repository.addCompletion(1, "Run", monday)
        repository.addCompletion(1, "Run", wednesday)
        repository.addCompletion(2, "Read", monday)

        repository.removeCompletion(1, monday)

        assertEquals(
            listOf(1L to "2026-12-09", 2L to "2026-12-07"),
            repository.observeCompletions(monday, wednesday).first()
                .map { it.goalId to it.completionDate }.sortedBy { it.first },
        )
    }

    @Test
    fun insert_andUpdate_giveEachGoalItsOwnUuid_andSetUpdatedAt() = runBlocking {
        val runId = repository.insert(goal("Run"))
        val readId = repository.insert(goal("Read"))
        val runUuid = saved(runId).uuid
        assertTrue(runUuid, UUID_V4.matches(runUuid))
        assertNotEquals(runUuid, saved(readId).uuid)
        assertEquals(1_000_000L, saved(runId).updatedAt)

        clock = 2_000_000L
        repository.update(goal("Run more", days = "C------").copy(id = runId))

        assertEquals(runUuid to 2_000_000L, saved(runId).let { it.uuid to it.updatedAt })
    }

    @Test
    fun closeFinishedWeeks_keepsTheGoalsUuid_andGivesThePastWeekItsOwn() = runBlocking {
        val id = repository.insert(goal("Run", week = 49, days = "CC-C---"))
        val goalUuid = saved(id).uuid
        clock = 2_000_000L

        repository.closeFinishedWeeks(wednesday)

        assertEquals(goalUuid to 2_000_000L, saved(id).let { it.uuid to it.updatedAt })
        val lastWeek = db.weeklyGoalRecordDao().getRecords().single()
        assertTrue(lastWeek.uuid, UUID_V4.matches(lastWeek.uuid))
        assertNotEquals(goalUuid, lastWeek.uuid)
        assertEquals(2_000_000L, lastWeek.updatedAt)
    }

    @Test
    fun addCompletion_keepsItsGoalsUuid_andSetsItsOwn() = runBlocking {
        val id = repository.insert(goal("Run"))
        clock = 2_000_000L

        repository.addCompletion(id, "Run", monday)
        repository.addCompletion(99, "Gone", wednesday) // No goal has this ID.

        val done = db.dailyCompletionDao().getCompletionsForDate("2026-12-07").single()
        assertEquals(saved(id).uuid, done.goalUuid)
        assertTrue(done.uuid, UUID_V4.matches(done.uuid))
        assertNotEquals(done.goalUuid, done.uuid)
        assertEquals(2_000_000L, done.updatedAt)
        assertNull(db.dailyCompletionDao().getCompletionsForDate("2026-12-09").single().goalUuid)
    }
}

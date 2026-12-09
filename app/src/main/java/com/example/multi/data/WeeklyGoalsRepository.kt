package com.example.multi.data

import androidx.room.withTransaction
import com.example.multi.DailyCompletion
import com.example.multi.DailyCompletionEntity
import com.example.multi.WeeklyGoal
import com.example.multi.WeeklyGoalRecord
import com.example.multi.dailyCompletion
import com.example.multi.toEntity
import com.example.multi.toModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Single source of truth for weekly goals, the past weeks they were closed into
 * (`weekly_goal_records`) and the days they were done on (`daily_completions`).
 *
 * Like [EventsRepository], it hides Room from the rest of the app: callers work
 * with [WeeklyGoal], [WeeklyGoalRecord] and [DailyCompletion] and never see an
 * entity or a DAO, so the ViewModels can be tested against a fake.
 */
interface WeeklyGoalsRepository {

    /** Emits every goal, in the order they were added, and re-emits on every change. */
    fun observeGoals(): Flow<List<WeeklyGoal>>

    /** One-shot read, for background work such as the daily reminder. */
    suspend fun getGoals(): List<WeeklyGoal>

    /** Inserts [goal] and returns its new ID. */
    suspend fun insert(goal: WeeklyGoal): Long

    /** Saves changes to an existing [goal]. */
    suspend fun update(goal: WeeklyGoal)

    /** Deletes [goal] for good. Its past weeks and the days it was done stay. */
    suspend fun delete(goal: WeeklyGoal)

    /**
     * Starts a new week for every goal that isn't in [today]'s week yet: saves its
     * days as a past week and starts it over, all or nothing (see [rollOverWeek]).
     */
    suspend fun closeFinishedWeeks(today: LocalDate)

    /** Emits the past weeks, the newest week first, and re-emits on every change. */
    fun observeRecords(): Flow<List<WeeklyGoalRecord>>

    /** Deletes one goal's past week for good. */
    suspend fun deleteRecord(record: WeeklyGoalRecord)

    /** Saves that goal [goalId] was done on [date], with the goal's `uuid`. */
    suspend fun addCompletion(goalId: Long, goalHeader: String, date: LocalDate)

    /** Forgets that goal [goalId] was done on [date]. */
    suspend fun removeCompletion(goalId: Long, date: LocalDate)

    /**
     * Emits the days goals were done from [from] to [to], both included, and
     * re-emits on every change, for the goals calendar.
     */
    fun observeCompletions(from: LocalDate, to: LocalDate): Flow<List<DailyCompletion>>
}

/**
 * Room-backed [WeeklyGoalsRepository].
 *
 * It is the only code that writes the `uuid` and `updatedAt` of goals, past
 * weeks and days done (see [newUuid]): a new row gets a new uuid, every write
 * sets `updatedAt` from [now], and each day done keeps its goal's uuid. A
 * deleted goal or past week has no trash: it becomes a tombstone right away
 * (see the top of `EventDatabase.kt`), and nothing shows it.
 *
 * @param ioDispatcher injected so tests can run the work on a deterministic
 *   dispatcher; [Dispatchers.IO] in the app.
 * @param now injected clock, so `updatedAt` is testable.
 */
class RoomWeeklyGoalsRepository(
    private val database: EventDatabase,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
) : WeeklyGoalsRepository {

    private val goalDao = database.weeklyGoalDao()
    private val recordDao = database.weeklyGoalRecordDao()
    private val completionDao = database.dailyCompletionDao()

    override fun observeGoals(): Flow<List<WeeklyGoal>> =
        goalDao.observeGoals().map { entities -> entities.map(WeeklyGoalEntity::toModel) }

    override suspend fun getGoals(): List<WeeklyGoal> = withContext(ioDispatcher) {
        goalDao.getGoals().map(WeeklyGoalEntity::toModel)
    }

    override suspend fun insert(goal: WeeklyGoal): Long = withContext(ioDispatcher) {
        goalDao.insert(goal.toEntity(uuid = newUuid(), updatedAt = now()))
    }

    override suspend fun update(goal: WeeklyGoal): Unit = withContext(ioDispatcher) {
        // Read and written in one transaction, so a goal that is deleted meanwhile stays deleted.
        database.withTransaction {
            val saved = goalDao.getGoal(goal.id) ?: return@withTransaction
            goalDao.update(goal.toEntity(uuid = saved.uuid, updatedAt = now()))
        }
    }

    override suspend fun delete(goal: WeeklyGoal): Unit = withContext(ioDispatcher) {
        goalDao.delete(goal.id, time = now())
    }

    override suspend fun closeFinishedWeeks(today: LocalDate): Unit = withContext(ioDispatcher) {
        // One transaction, so a week is never saved twice or half started over.
        database.withTransaction {
            val saved = goalDao.getGoals()
            val rollover = rollOverWeek(saved.map(WeeklyGoalEntity::toModel), today)
            val uuids = saved.associate { it.id to it.uuid }
            val updatedAt = now()
            rollover.records.forEach { recordDao.insert(it.toEntity(uuid = newUuid(), updatedAt = updatedAt)) }
            rollover.restartedGoals.forEach {
                goalDao.update(it.toEntity(uuid = uuids.getValue(it.id), updatedAt = updatedAt))
            }
        }
    }

    override fun observeRecords(): Flow<List<WeeklyGoalRecord>> =
        recordDao.observeRecords().map { entities -> entities.map(WeeklyGoalRecordEntity::toModel) }

    override suspend fun deleteRecord(record: WeeklyGoalRecord): Unit = withContext(ioDispatcher) {
        recordDao.delete(record.id, time = now())
    }

    override suspend fun addCompletion(goalId: Long, goalHeader: String, date: LocalDate): Unit =
        withContext(ioDispatcher) {
            // The day keeps its goal's uuid, so it can follow the goal to another device.
            val goalUuid = goalDao.getGoal(goalId)?.uuid
            completionDao.insert(
                dailyCompletion(goalId, goalHeader, date)
                    .toEntity(uuid = newUuid(), updatedAt = now(), goalUuid = goalUuid)
            )
        }

    override suspend fun removeCompletion(goalId: Long, date: LocalDate): Unit = withContext(ioDispatcher) {
        completionDao.deleteCompletion(goalId, date.toString())
    }

    override fun observeCompletions(from: LocalDate, to: LocalDate): Flow<List<DailyCompletion>> =
        completionDao.observeCompletionsInRange(from.toString(), to.toString())
            .map { entities -> entities.map(DailyCompletionEntity::toModel) }
}

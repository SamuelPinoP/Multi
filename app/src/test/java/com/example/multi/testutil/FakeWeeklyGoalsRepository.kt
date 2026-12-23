package com.example.multi.testutil

import com.example.multi.DailyCompletion
import com.example.multi.WeeklyGoal
import com.example.multi.WeeklyGoalRecord
import com.example.multi.dailyCompletion
import com.example.multi.data.WeeklyGoalsRepository
import com.example.multi.data.rollOverWeek
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/**
 * In-memory [WeeklyGoalsRepository] for fast, deterministic unit tests:
 * [MutableStateFlow]s that behave like Room's change notifications. The new
 * week runs the real [rollOverWeek].
 */
class FakeWeeklyGoalsRepository(
    initialGoals: List<WeeklyGoal> = emptyList(),
    initialRecords: List<WeeklyGoalRecord> = emptyList(),
    initialCompletions: List<DailyCompletion> = emptyList(),
) : WeeklyGoalsRepository {

    private val goals = MutableStateFlow(initialGoals)
    private val records = MutableStateFlow(initialRecords)
    private val completions = MutableStateFlow(initialCompletions)
    private var nextGoalId = (initialGoals.maxOfOrNull { it.id } ?: 0L) + 1
    private var nextRecordId = (initialRecords.maxOfOrNull { it.id } ?: 0L) + 1

    val currentGoals: List<WeeklyGoal> get() = goals.value
    val currentRecords: List<WeeklyGoalRecord> get() = records.value
    val currentCompletions: List<DailyCompletion> get() = completions.value

    var closeCallCount = 0
        private set

    /** When true, [observeGoals], [observeRecords] and [observeCompletions] fail, to exercise the error messages. */
    var failObserve = false

    /** When true, every write fails, to exercise the error messages. */
    var failWrites = false

    override fun observeGoals(): Flow<List<WeeklyGoal>> {
        if (failObserve) return flow { throw IllegalStateException("boom") }
        return goals.asStateFlow()
    }

    override suspend fun getGoals(): List<WeeklyGoal> = goals.value

    override suspend fun insert(goal: WeeklyGoal): Long {
        write()
        val id = nextGoalId++
        goals.value = goals.value + goal.copy(id = id)
        return id
    }

    override suspend fun update(goal: WeeklyGoal) {
        write()
        goals.value = goals.value.map { if (it.id == goal.id) goal else it }
    }

    override suspend fun delete(goal: WeeklyGoal) {
        write()
        goals.value = goals.value.filterNot { it.id == goal.id }
    }

    override suspend fun closeFinishedWeeks(today: LocalDate) {
        closeCallCount++
        write()
        val rollover = rollOverWeek(goals.value, today)
        records.value = records.value + rollover.records.map { it.copy(id = nextRecordId++) }
        val restarted = rollover.restartedGoals.associateBy { it.id }
        goals.value = goals.value.map { restarted[it.id] ?: it }
    }

    override fun observeRecords(): Flow<List<WeeklyGoalRecord>> {
        if (failObserve) return flow { throw IllegalStateException("boom") }
        // The same order as the Room query: the newest week first, then in the order saved.
        return records.map { list -> list.sortedWith(compareByDescending<WeeklyGoalRecord> { it.weekStart }.thenBy { it.id }) }
    }

    override suspend fun deleteRecord(record: WeeklyGoalRecord) {
        write()
        records.value = records.value.filterNot { it.id == record.id }
    }

    override suspend fun addCompletion(goalId: Long, goalHeader: String, date: LocalDate) {
        write()
        completions.value = completions.value + dailyCompletion(goalId, goalHeader, date)
    }

    override suspend fun removeCompletion(goalId: Long, date: LocalDate) {
        write()
        completions.value = completions.value.filterNot {
            it.goalId == goalId && it.completionDate == date.toString()
        }
    }

    override fun observeCompletions(from: LocalDate, to: LocalDate): Flow<List<DailyCompletion>> {
        if (failObserve) return flow { throw IllegalStateException("boom") }
        return completions.map { list -> list.filter { it.completionDate in from.toString()..to.toString() } }
    }

    /**
     * Takes (virtual) time like a real database write, so code that doesn't wait
     * for a write, or lets two run at once, fails tests.
     */
    private suspend fun write() {
        delay(1)
        if (failWrites) throw IllegalStateException("disk full")
    }
}

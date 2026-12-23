package com.example.multi.data

import com.example.multi.WeeklyGoal
import com.example.multi.WeeklyGoalRecord
import com.example.multi.weekNumber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * The new week, with real dates. In 2026, week 50 runs from Sunday, December 6
 * to Saturday, December 12. January 1, 2027 is a Friday, so week 1 of 2027
 * starts on Sunday, December 27, 2026.
 */
class WeekRolloverTest {

    private fun goal(id: Long, week: Int, days: String, frequency: Int = 3) = WeeklyGoal(
        id = id,
        header = "Goal $id",
        frequency = frequency,
        remaining = 0,
        lastCheckedDate = "2026-12-01",
        weekNumber = week,
        dayStates = days,
    )

    private fun restarted(goal: WeeklyGoal, week: Int) =
        goal.copy(remaining = goal.frequency, weekNumber = week, lastCheckedDate = null, dayStates = "-------")

    @Test
    fun midWeek_leavesThisWeeksGoalsAsTheyAre() {
        val wednesday = LocalDate.of(2026, 12, 9)

        val rollover = rollOverWeek(listOf(goal(1, week = 50, days = "CM-C---")), wednesday)

        assertEquals(WeekRollover(records = emptyList(), restartedGoals = emptyList()), rollover)
    }

    @Test
    fun onSaturday_theWeekIsNotOverYet() {
        val saturday = LocalDate.of(2026, 12, 12)

        val rollover = rollOverWeek(listOf(goal(1, week = 50, days = "CCCCCC-")), saturday)

        assertTrue(rollover.records.isEmpty())
        assertTrue(rollover.restartedGoals.isEmpty())
    }

    @Test
    fun onSunday_lastWeekIsSaved_andTheGoalStartsOver() {
        val sunday = LocalDate.of(2026, 12, 13)
        val lastWeek = goal(1, week = 50, days = "CMC-C-C")

        val rollover = rollOverWeek(listOf(lastWeek), sunday)

        val expectedRecord = WeeklyGoalRecord(
            header = "Goal 1",
            completed = 4,
            frequency = 3,
            weekStart = "2026-12-06",
            weekEnd = "2026-12-12",
            dayStates = "CMC-C-C",
            overageCount = 1,
        )
        assertEquals(listOf(expectedRecord), rollover.records)
        assertEquals(listOf(restarted(lastWeek, week = 51)), rollover.restartedGoals)
    }

    @Test
    fun afterSkippedWeeks_theDaysAreSavedOnce_datedLastWeek() {
        // Last opened in week 48 (November 22 to 28), opened again on the Wednesday of week 51.
        val oldGoal = goal(1, week = 48, days = "CC-----")

        val rollover = rollOverWeek(listOf(oldGoal), LocalDate.of(2026, 12, 16))

        // The screen has always dated the past week as the one just before today's, so week 48's
        // days are saved as week 50's, and weeks 48 and 49 get no record of their own.
        val record = rollover.records.single()
        assertEquals("2026-12-06" to "2026-12-12", record.weekStart to record.weekEnd)
        assertEquals("CC-----", record.dayStates)
        assertEquals(listOf(restarted(oldGoal, week = 51)), rollover.restartedGoals)
    }

    @Test
    fun theWeekWithNewYearsDay_isWeekOne() {
        assertEquals(52, weekNumber(LocalDate.of(2026, 12, 26)))
        assertEquals(1, weekNumber(LocalDate.of(2026, 12, 27)))
        assertEquals(1, weekNumber(LocalDate.of(2027, 1, 1)))
        assertEquals(1, weekNumber(LocalDate.of(2027, 1, 2)))
        assertEquals(2, weekNumber(LocalDate.of(2027, 1, 3)))
    }

    @Test
    fun theLastSundayOfDecember_closesWeek52_andStartsWeekOne() {
        val week52 = goal(1, week = 52, days = "C-C-C--")

        val rollover = rollOverWeek(listOf(week52), LocalDate.of(2026, 12, 27))

        val record = rollover.records.single()
        assertEquals("2026-12-20" to "2026-12-26", record.weekStart to record.weekEnd)
        assertEquals(listOf(restarted(week52, week = 1)), rollover.restartedGoals)
    }

    @Test
    fun newYearsDay_isInTheSameWeek_asTheLastSundayOfDecember() {
        val rollover = rollOverWeek(listOf(goal(1, week = 1, days = "C------")), LocalDate.of(2027, 1, 1))

        assertTrue(rollover.records.isEmpty())
        assertTrue(rollover.restartedGoals.isEmpty())
    }

    @Test
    fun theFirstSundayOfTheYear_closesTheWeekThatSpansNewYear() {
        val week1 = goal(1, week = 1, days = "CCC----")

        val rollover = rollOverWeek(listOf(week1), LocalDate.of(2027, 1, 3))

        val record = rollover.records.single()
        assertEquals("2026-12-27" to "2027-01-02", record.weekStart to record.weekEnd)
        assertEquals(listOf(restarted(week1, week = 2)), rollover.restartedGoals)
    }

    @Test
    fun onlyGoalsFromAnotherWeek_startOver_inTheOrderGiven() {
        val monday = LocalDate.of(2026, 12, 7)
        val goals = listOf(
            goal(1, week = 49, days = "C------"),
            goal(2, week = 50, days = "-C-----"),
            goal(3, week = 49, days = "CCCC---"),
        )

        val rollover = rollOverWeek(goals, monday)

        assertEquals(listOf("Goal 1", "Goal 3"), rollover.records.map { it.header })
        assertEquals(listOf(1 to 0, 4 to 1), rollover.records.map { it.completed to it.overageCount })
        assertTrue(rollover.records.all { it.weekStart == "2026-11-29" && it.weekEnd == "2026-12-05" })
        assertEquals(listOf(1L, 3L), rollover.restartedGoals.map { it.id })
    }
}

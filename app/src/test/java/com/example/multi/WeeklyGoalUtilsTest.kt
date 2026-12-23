package com.example.multi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WeeklyGoalUtilsTest {
    @Test
    fun overageCalculation() {
        assertEquals(0, overageCount(3, 3))
        assertEquals(1, overageCount(4, 3))
        assertEquals(20, overageCount(24, 3))
        assertEquals(0, overageCount(2, 3))
    }

    @Test
    fun startOfWeek_isTheSundayOnOrBeforeTheDate() {
        assertEquals(LocalDate.of(2026, 12, 6), startOfWeek(LocalDate.of(2026, 12, 6))) // Sunday
        assertEquals(LocalDate.of(2026, 12, 6), startOfWeek(LocalDate.of(2026, 12, 9))) // Wednesday
        assertEquals(LocalDate.of(2026, 12, 6), startOfWeek(LocalDate.of(2026, 12, 12))) // Saturday
        assertEquals(LocalDate.of(2026, 12, 27), startOfWeek(LocalDate.of(2027, 1, 1))) // across New Year
    }

    @Test
    fun daysRemainingInWeek_countsTheDaysAfterToday() {
        assertEquals(6, daysRemainingInWeek(LocalDate.of(2026, 12, 6))) // Sunday
        assertEquals(3, daysRemainingInWeek(LocalDate.of(2026, 12, 9))) // Wednesday
        assertEquals(0, daysRemainingInWeek(LocalDate.of(2026, 12, 12))) // Saturday
    }

    @Test
    fun dailyCompletion_keepsTheDay_andItsSundayToSaturdayWeek() {
        assertEquals(
            DailyCompletion(7, "Run", "2026-12-09", "2026-12-06", "2026-12-12"),
            dailyCompletion(7, "Run", LocalDate.of(2026, 12, 9)),
        )
        assertEquals(
            DailyCompletion(7, "Run", "2027-01-01", "2026-12-27", "2027-01-02"),
            dailyCompletion(7, "Run", LocalDate.of(2027, 1, 1)),
        )
        assertEquals(
            DailyCompletion(7, "Run", "2027-01-03", "2027-01-03", "2027-01-09"),
            dailyCompletion(7, "Run", LocalDate.of(2027, 1, 3)),
        )
    }

    @Test
    fun hasIncompleteGoals_whileAnyGoalIsUnderItsTarget() {
        val done = WeeklyGoal(header = "Read", frequency = 2, dayStates = "CC-----")
        val overTarget = WeeklyGoal(header = "Walk", frequency = 1, dayStates = "CCM----")
        val underTarget = WeeklyGoal(header = "Run", frequency = 3, dayStates = "C-M----")

        assertFalse(hasIncompleteGoals(emptyList()))
        assertFalse(hasIncompleteGoals(listOf(done, overTarget)))
        assertTrue(hasIncompleteGoals(listOf(done, underTarget)))
    }

    @Test
    fun withRemainingFromDays_countsTheDaysDone_andNeverGoesBelowZero() {
        val goal = WeeklyGoal(header = "Run", frequency = 3, remaining = 0, dayStates = "C.M-C--")

        assertEquals(1, goal.withRemainingFromDays().remaining)
        assertEquals(0, goal.copy(dayStates = "CCCCC--").withRemainingFromDays().remaining)
    }
}

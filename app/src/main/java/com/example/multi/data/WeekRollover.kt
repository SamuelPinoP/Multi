package com.example.multi.data

import com.example.multi.DEFAULT_DAY_STATES
import com.example.multi.WeeklyGoal
import com.example.multi.WeeklyGoalRecord
import com.example.multi.completedDays
import com.example.multi.overageCount
import com.example.multi.startOfWeek
import com.example.multi.weekNumber
import java.time.LocalDate

/** What starting a new week changes: the past weeks to save, and the goals that start over. */
data class WeekRollover(
    /** One past week per goal that started over, in the order of the goals. */
    val records: List<WeeklyGoalRecord>,
    /** The goals whose week was over, with this week's number and no days marked. */
    val restartedGoals: List<WeeklyGoal>,
)

/**
 * Closes the week of every goal whose [WeeklyGoal.weekNumber] isn't [today]'s
 * week: its day states become a [WeeklyGoalRecord] dated last week (Sunday to
 * Saturday), and the goal starts over with no days marked. Goals already in
 * [today]'s week are left out of both lists.
 *
 * The past week is always dated the week just before [today]'s, even when the
 * app wasn't opened for longer, and only the week number is compared, not the
 * year. That is how the Weekly Goals screen has always worked.
 */
fun rollOverWeek(goals: List<WeeklyGoal>, today: LocalDate): WeekRollover {
    val thisWeek = weekNumber(today)
    val lastWeekStart = startOfWeek(today).minusDays(7)
    val lastWeekEnd = lastWeekStart.plusDays(6)
    val finished = goals.filter { it.weekNumber != thisWeek }
    return WeekRollover(
        records = finished.map { goal ->
            val completed = goal.completedDays
            WeeklyGoalRecord(
                header = goal.header,
                completed = completed,
                frequency = goal.frequency,
                weekStart = lastWeekStart.toString(),
                weekEnd = lastWeekEnd.toString(),
                dayStates = goal.dayStates,
                overageCount = overageCount(completed, goal.frequency),
            )
        },
        restartedGoals = finished.map { goal ->
            goal.copy(
                remaining = goal.frequency,
                weekNumber = thisWeek,
                lastCheckedDate = null,
                dayStates = DEFAULT_DAY_STATES,
            )
        },
    )
}

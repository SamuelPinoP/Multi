package com.example.multi

import java.time.LocalDate

/**
 * The row that says goal [goalId] was done on [date], with the Sunday-to-Saturday
 * week that day falls in. The goals calendar shows these rows.
 */
fun dailyCompletion(goalId: Long, goalHeader: String, date: LocalDate): DailyCompletion {
    val weekStart = startOfWeek(date)
    return DailyCompletion(
        goalId = goalId,
        goalHeader = goalHeader,
        completionDate = date.toString(),
        weekStart = weekStart.toString(),
        weekEnd = weekStart.plusDays(6).toString(),
    )
}

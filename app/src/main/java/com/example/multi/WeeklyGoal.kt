package com.example.multi

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields

/** Goals' weeks run from Sunday to Saturday. Returns the Sunday that starts [date]'s week. */
fun startOfWeek(date: LocalDate): LocalDate = date.minusDays((date.dayOfWeek.value % 7).toLong())

/**
 * The number goals keep in [WeeklyGoal.weekNumber]: weeks start on Sunday, and
 * week 1 is the one with January 1 in it, so the last days of December can
 * already be week 1 of the next year.
 */
fun weekNumber(date: LocalDate): Int = date.get(WeekFields.SUNDAY_START.weekOfWeekBasedYear())

fun currentWeek(): Int = weekNumber(LocalDate.now())

/** Days left in [today]'s week after today: 6 on a Sunday, 0 on a Saturday. */
fun daysRemainingInWeek(today: LocalDate): Int {
    val nextSunday = today.with(TemporalAdjusters.next(DayOfWeek.SUNDAY))
    return ChronoUnit.DAYS.between(today, nextSunday).toInt() - 1
}

const val DEFAULT_DAY_STATES = "-------"

/** Model representing a weekly recurring goal. */
data class WeeklyGoal(
    var id: Long = 0L,
    var header: String,
    var frequency: Int,
    var remaining: Int = frequency,
    var lastCheckedDate: String? = null,
    var weekNumber: Int = currentWeek(),
    var dayStates: String = DEFAULT_DAY_STATES
)

/** The days marked done this week ('C' in [WeeklyGoal.dayStates]). */
val WeeklyGoal.completedDays: Int get() = dayStates.count { it == 'C' }

/** This goal with [WeeklyGoal.remaining] worked out from its days, never below zero. */
fun WeeklyGoal.withRemainingFromDays(): WeeklyGoal =
    copy(remaining = (frequency - completedDays).coerceAtLeast(0))

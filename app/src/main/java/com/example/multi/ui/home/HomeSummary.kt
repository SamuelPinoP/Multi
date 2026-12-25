package com.example.multi.ui.home

import com.example.multi.Task
import com.example.multi.ui.tasks.STAT_DAYS
import com.example.multi.ui.tasks.TaskStat
import com.example.multi.ui.tasks.completedOn
import com.example.multi.ui.tasks.createdOn
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

/*
 * The rules of Home's Focus list and numbers, as plain code the tests can run.
 * They are AI Multi's, from its `home-summary.ts` and `home-data.ts`, so the
 * same tasks give the same answers in both (#903).
 */

/** How many tasks Home's Focus list shows, as on AI Multi. */
const val FOCUS_LIMIT = 6

/**
 * By due date, which puts the overdue tasks first, then today's, the later ones
 * and those with none; then by priority, Urgent first; then the newest first.
 */
private val FOCUS_ORDER: Comparator<Task> =
    compareBy<Task, LocalDate?>(nullsLast()) { it.dueDate }
        .thenByDescending { it.priority }
        .thenByDescending { it.createdAt }
        .thenByDescending { it.id }

/** The open ones of [tasks] that Focus shows: the most pressing first, [FOCUS_LIMIT] at most. */
fun focusTasks(tasks: List<Task>): List<Task> = tasks.filterNot { it.isDone }.sortedWith(FOCUS_ORDER).take(FOCUS_LIMIT)

/** How many of [dates] fall on each of the last [STAT_DAYS] days, oldest first, ending with [today]. */
fun dailyCounts(dates: List<LocalDate>, today: LocalDate): List<Int> {
    val counts = dates.groupingBy { ChronoUnit.DAYS.between(it, today) }.eachCount()
    return lastDays { daysAgo -> counts[daysAgo] ?: 0 }
}

/**
 * How many of [tasks] were open and overdue at the end of each of the last
 * [STAT_DAYS] days, oldest first, ending with [today]. A task counts on a day
 * when it was made by then, due before it and not done by its end, with the
 * times in the phone's time zone [zone]. One that is done, but not when, never counts.
 */
fun overdueCounts(tasks: List<Task>, today: LocalDate, zone: ZoneId): List<Int> {
    class Late(val made: LocalDate, val due: LocalDate, val done: LocalDate?)

    val late = tasks.mapNotNull { task ->
        val due = task.dueDate
        when {
            due == null || due >= today -> null
            task.isDone && task.completedAt == null -> null
            else -> Late(task.createdOn(zone), due, task.completedOn(zone).takeIf { task.isDone })
        }
    }
    return lastDays { daysAgo ->
        val day = today.minusDays(daysAgo)
        late.count { it.made <= day && it.due < day && (it.done == null || it.done > day) }
    }
}

/** What [make] gives for each of the last [STAT_DAYS] days, from the oldest to today, which is 0 days ago. */
private fun <T> lastDays(make: (daysAgo: Long) -> T): List<T> = (STAT_DAYS - 1L downTo 0L).map(make)

/** How tall the bar of each of [counts] is, from 0 to 1, next to the tallest one, in whole percents as on AI Multi. */
fun barHeights(counts: List<Int>): List<Float> {
    val most = counts.maxOrNull() ?: 0
    return counts.map { if (most == 0) 0f else (it * 100f / most).roundToInt() / 100f }
}

/** Short names for the last [STAT_DAYS] days, oldest first: "Tue", "Wed" and so on, then "Today". */
fun lastDayNames(today: LocalDate, locale: Locale = Locale.getDefault()): List<String> = lastDays { daysAgo ->
    if (daysAgo == 0L) "Today" else today.minusDays(daysAgo).dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
}

/** What the bars under one of Home's numbers count, in AI Multi's words. */
private val TaskStat.barsTitle: String
    get() = when (this) {
        TaskStat.DUE_TODAY -> "Tasks due on each of the last $STAT_DAYS days"
        TaskStat.OVERDUE -> "Overdue tasks at the end of each of the last $STAT_DAYS days"
        TaskStat.DONE_THIS_WEEK -> "Tasks completed on each of the last $STAT_DAYS days"
    }

/**
 * What TalkBack reads for one of Home's numbers, its [value], and the bars
 * under it, [byDay]: "Done this week: 3. Tasks completed on each of the last 7
 * days: Tue 0, Wed 1, Thu 0, Fri 0, Sat 1, Sun 0, Today 1".
 */
fun statDescription(stat: TaskStat, value: Int, byDay: List<Int>, today: LocalDate, locale: Locale = Locale.getDefault()): String {
    val days = lastDayNames(today, locale).zip(byDay) { name, count -> "$name $count" }.joinToString(", ")
    return "${stat.title}: $value. ${stat.barsTitle}: $days"
}

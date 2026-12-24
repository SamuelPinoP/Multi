package com.example.multi.ui.calendar

import com.example.multi.Event
import com.example.multi.Task
import com.example.multi.ui.tasks.taskSections
import com.example.multi.util.EventDate
import com.example.multi.util.EventDays
import com.example.multi.util.formatDate
import com.example.multi.util.formatTime
import com.example.multi.util.nextDay
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/*
 * What the Calendar tab shows on each day and how it says it, as plain code
 * the tests can run.
 */

/** The Calendar tab's three views (#761). The tab remembers the last one. */
enum class CalendarView(val label: String) {
    /** The week, and what's coming day by day. */
    AGENDA("Agenda"),

    /** The month, and what is on the day selected. */
    MONTH("Month"),

    /** The month, with the weekly goals done each day. */
    GOALS("Goals"),
}

/** What is on one day: its events, then the tasks due on it, the open ones first. */
data class DayItems(val events: List<Event> = emptyList(), val tasks: List<Task> = emptyList()) {
    val isEmpty: Boolean get() = events.isEmpty() && tasks.isEmpty()
}

/** How many years the calendar goes back, and how many it goes on. */
private const val CALENDAR_YEARS = 50L

/** The days that the calendar goes to: whole months, years either side of [today]. */
fun calendarRange(today: LocalDate): ClosedRange<LocalDate> {
    val month = YearMonth.from(today)
    return month.minusYears(CALENDAR_YEARS).atDay(1)..month.plusYears(CALENDAR_YEARS).atEndOfMonth()
}

/** What is on each day: [events], and [tasks] on the day they are due. */
class CalendarDays(events: List<Event> = emptyList(), tasks: List<Task> = emptyList()) {

    private val events = EventDays(events)

    // Each day's tasks are in the task list's order: the most pressing first, and the done ones last.
    private val tasks: Map<LocalDate, List<Task>> =
        tasks.filter { it.dueDate != null }
            .groupBy { it.dueDate!! }
            .mapValues { (day, due) -> taskSections(due, today = day).flatMap { it.tasks } }

    /** The events that are on no day, as those saved without a date. */
    val undated: List<Event> get() = events.undated

    val hasEvents: Boolean get() = !events.isEmpty

    /** The days with something that doesn't repeat, in order. */
    private val dates: List<LocalDate> = (this.events.dates + this.tasks.keys).sorted()

    fun on(day: LocalDate): DayItems = DayItems(events.on(day), tasks[day].orEmpty())

    /** How many events are on [days], counting one that repeats each time. */
    fun eventCount(days: ClosedRange<LocalDate>): Int = daysFrom(days.start, days.endInclusive).sumOf { events.on(it).size }

    /**
     * The agenda from [from] on: that day, also when nothing is on it, then
     * the next ones that have something, [count] at most and up to [until].
     */
    fun agenda(from: LocalDate, count: Int, until: LocalDate): Agenda {
        // What repeats can be on any day. Nothing else is on a day that isn't in dates, so those are the only ones to look at.
        val days = if (events.repeats) daysFrom(from.plusDays(1), until) else dates.asSequence().filter { it > from && it <= until }
        val next = days.map { AgendaDay(it, on(it)) }.filterNot { it.items.isEmpty }.take(count + 1).toList()
        return Agenda(listOf(AgendaDay(from, on(from))) + next.take(count), hasLater = next.size > count)
    }
}

private fun daysFrom(first: LocalDate, last: LocalDate): Sequence<LocalDate> =
    generateSequence(first) { it.plusDays(1) }.takeWhile { it <= last }

data class AgendaDay(val date: LocalDate, val items: DayItems)

/** The agenda's [days], and whether something is on later ones too. */
data class Agenda(val days: List<AgendaDay> = emptyList(), val hasLater: Boolean = false)

/** A day's dots: [events] filled ones, then [tasks] rings. */
data class DayDots(val events: Int, val tasks: Int)

/** The dots for a day with this many events and tasks: three at most, and one of them a task's whenever there is any. */
fun dayDots(events: Int, tasks: Int): DayDots {
    val shownEvents = events.coerceAtMost(if (tasks > 0) MOST_DOTS - 1 else MOST_DOTS)
    return DayDots(shownEvents, tasks.coerceAtMost(MOST_DOTS - shownEvents))
}

internal const val MOST_DOTS = 3

/** The days of [day]'s week, in a place where weeks start on [firstDayOfWeek]. */
fun weekOf(day: LocalDate, firstDayOfWeek: DayOfWeek): ClosedRange<LocalDate> =
    day.with(TemporalAdjusters.previousOrSame(firstDayOfWeek)).let { it..it.plusDays(6) }

/** The days of [day]'s month. */
fun monthOf(day: LocalDate): ClosedRange<LocalDate> = YearMonth.from(day).let { it.atDay(1)..it.atEndOfMonth() }

/** The day that is selected when the calendar turns to the days of [page], a week or a month: today, or else its first. */
fun dayToSelect(page: ClosedRange<LocalDate>, today: LocalDate): LocalDate = if (today in page) today else page.start

/** The line under the page's title, such as "2 events today · 5 this week". */
fun eventsSummary(today: Int, thisWeek: Int): String = when {
    thisWeek == 0 -> "No events this week"
    today == 0 -> "No events today · $thisWeek this week"
    else -> "${counted(today, "event")} today · $thisWeek this week"
}

/** A day's title in a list: "Today · Monday, Dec 7", or "Tuesday, Dec 8". */
fun dayTitle(day: LocalDate, today: LocalDate, locale: Locale = Locale.getDefault()): String =
    (if (day == today) "Today · " else "") + formatDate(day, today, "EEEE, MMM d", locale)

/**
 * What TalkBack says for a day of the calendar, besides whether it's selected:
 * "Monday, December 7, today, 2 events, 1 task", or the goals done on it.
 */
fun dayDescription(
    day: LocalDate,
    today: LocalDate,
    events: Int = 0,
    tasks: Int = 0,
    goalsDone: Int = 0,
    locale: Locale = Locale.getDefault(),
): String = listOfNotNull(
    formatDate(day, today, "EEEE, MMMM d", locale),
    "today".takeIf { day == today },
    counted(events, "event").takeIf { events > 0 },
    counted(tasks, "task").takeIf { tasks > 0 },
    (counted(goalsDone, "goal") + " done").takeIf { goalsDone > 0 },
).joinToString(", ")

private fun counted(count: Int, noun: String): String = if (count == 1) "1 $noun" else "$count ${noun}s"

/** The days [event] repeats on, as it was saved, such as "Every Monday"; null when it doesn't repeat. */
fun repeatText(event: Event): String? = event.date?.takeIf { EventDate.of(it) is EventDate.Weekly }

/**
 * What TalkBack says for an event: "Team standup, 10:30 AM, reminder at 10:15
 * AM, every Monday, at 2 Elm St, with a note", or "all day" for one without a
 * start time.
 */
fun eventDescription(event: Event, hasNote: Boolean, is24Hour: Boolean, locale: Locale = Locale.getDefault()): String {
    val hasDay = EventDate.of(event.date) != null
    return listOfNotNull(
        event.title,
        "no date".takeUnless { hasDay },
        event.startTime?.let { formatTime(it, is24Hour, locale) } ?: "all day".takeIf { hasDay },
        event.reminderTime?.let { "reminder at " + formatTime(it, is24Hour, locale) },
        repeatText(event)?.replaceFirstChar { it.lowercase(locale) },
        event.address?.takeIf { it.isNotBlank() }?.let { "at $it" },
        "with a note".takeIf { hasNote },
    ).joinToString(", ")
}

/** What TalkBack says for a task on its due day. Its check says whether it's done. */
fun taskOnDayDescription(task: Task): String = "${task.title}, task, due this day"

/** The day to show [event] on: the only one it's on, or the first from [from] on when it repeats; null when it's on none. */
fun dayToShow(event: Event, from: LocalDate): LocalDate? = when (val date = EventDate.of(event.date)) {
    is EventDate.OneDay -> date.day
    is EventDate.Weekly -> date.nextDay(from)
    null -> null
}

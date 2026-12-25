package com.example.multi.ui.home

import com.example.multi.Event
import com.example.multi.Task
import com.example.multi.ui.planner.PlannerSuggestion
import com.example.multi.ui.tasks.DueLabel
import com.example.multi.ui.tasks.DueTone
import com.example.multi.ui.tasks.dueLabel
import com.example.multi.ui.tasks.spokenDue
import com.example.multi.util.EventDays
import com.example.multi.util.formatTime
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/*
 * The rules and the words of Home's "Now and next" band (#904), as plain code
 * the tests can run. They are AI Multi's, from its `home-summary.ts` and
 * `now-and-next.tsx`, so the same account says the same in both.
 */

/**
 * One of today's events, for the band.
 *
 * @property start when it starts, or null when it lasts all day.
 * @property end when it ends, or null when the phone doesn't know. It knows for none until #929.
 */
internal data class TodaysEvent(val event: Event, val start: ZonedDateTime?, val end: ZonedDateTime? = null)

/** The event that is on: how long until it ends, at [end], and how much of it is over, from 0 to 1 in whole percents. */
data class EventUnderWay(val event: Event, val end: ZonedDateTime, val minutesLeft: Int, val progress: Float)

/** The next event today: how long until it starts, and the one after it, or null when it's the last one. */
data class NextEvent(val event: Event, val minutes: Int, val later: Event? = null)

/**
 * What Home's band says.
 *
 * @property current the event that is on, or null when none is that the phone knows of.
 * @property task the first task of Focus, while no event is on, or null when none is open.
 * @property next the next event today that has a start time, or null when none is left.
 * @property hasEvents whether today has any event, also one that is over or lasts all day.
 * @property suggestion what the planner says to do next, or null when it has nothing else.
 */
data class NowAndNext(
    val current: EventUnderWay? = null,
    val task: Task? = null,
    val next: NextEvent? = null,
    val hasEvents: Boolean = false,
    val suggestion: PlannerSuggestion? = null,
) {
    /** No event today and no open task: the band is one line. */
    val isEmpty: Boolean get() = !hasEvents && task == null
}

/** The events on the day of [now], for the band. */
internal fun EventDays.today(now: ZonedDateTime): List<TodaysEvent> {
    val today = now.toLocalDate()
    return on(today).map { event -> TodaysEvent(event, start = event.startTime?.let { today.atTime(it).atZone(now.zone) }) }
}

/**
 * The band at [now], with today's [events], the tasks in [focus] and the
 * planner's [suggestions], both the most pressing first. Suggested next is the
 * first one that isn't the task that Now shows.
 */
internal fun nowAndNext(
    events: List<TodaysEvent>,
    focus: List<Task>,
    suggestions: List<PlannerSuggestion>,
    now: ZonedDateTime,
): NowAndNext {
    val current = events.firstNotNullOfOrNull { it.underWay(now) }
    val task = if (current == null) focus.firstOrNull() else null
    val coming = events.mapNotNull { (event, start) -> start?.takeIf { it.isAfter(now) }?.let { event to it } }
    return NowAndNext(
        current = current,
        task = task,
        next = coming.firstOrNull()?.let { (event, start) -> NextEvent(event, minutes(now, start), coming.getOrNull(1)?.first) },
        hasEvents = events.isNotEmpty(),
        suggestion = suggestions.firstOrNull { it !is PlannerSuggestion.OfTask || it.task.id != task?.id },
    )
}

/** This event as Now shows it, or null when it isn't on at [now], or the phone doesn't know when it ends. */
private fun TodaysEvent.underWay(now: ZonedDateTime): EventUnderWay? {
    if (start == null || end == null || start.isAfter(now) || !end.isAfter(now)) return null
    val percent = (100.0 * Duration.between(start, now).toMillis() / Duration.between(start, end).toMillis()).roundToInt()
    return EventUnderWay(event, end, minutes(now, end), progress = percent / 100f)
}

/** The minutes from [from] to [to], to the nearest one, as AI Multi counts them. */
private fun minutes(from: ZonedDateTime, to: ZonedDateTime): Int = (Duration.between(from, to).toMillis() / 60_000.0).roundToInt()

/** "45 min", "1 h" or "1 h 50 min", as AI Multi writes it. */
internal fun shortDuration(minutes: Int): String {
    val hours = minutes / MINUTES_IN_HOUR
    val rest = minutes % MINUTES_IN_HOUR
    return listOfNotNull("$hours h".takeIf { hours > 0 }, "$rest min".takeIf { rest > 0 || hours == 0 }).joinToString(" ")
}

/** [shortDuration] as TalkBack says it: "45 minutes", "1 hour" or "1 hour 50 minutes". */
internal fun spokenDuration(minutes: Int): String {
    val hours = minutes / MINUTES_IN_HOUR
    val rest = minutes % MINUTES_IN_HOUR
    return listOfNotNull(
        (if (hours == 1) "1 hour" else "$hours hours").takeIf { hours > 0 },
        (if (rest == 1) "1 minute" else "$rest minutes").takeIf { rest > 0 || hours == 0 },
    ).joinToString(" ")
}

/** When the top task is [due], as AI Multi's band says it: like [dueLabel], but "Tue" within a week, and then "Oct 30". */
internal fun topTaskDue(due: LocalDate, today: LocalDate, locale: Locale = Locale.getDefault()): DueLabel =
    when {
        due <= today.plusDays(1) -> dueLabel(due, today, locale)
        due < today.plusDays(7) -> DueLabel(DateTimeFormatter.ofPattern("EEE", locale).format(due), DueTone.SOON)
        else -> DueLabel(DateTimeFormatter.ofPattern("MMM d", locale).format(due), DueTone.LATER)
    }

/** What Now says under the event that is on: "24 min left · until 10:30 AM". */
internal fun underWayDetails(current: EventUnderWay, is24Hour: Boolean, locale: Locale = Locale.getDefault()): String =
    inPieces("${shortDuration(current.minutesLeft)} left", "until ${formatTime(current.end.toLocalTime(), is24Hour, locale)}")

/** What Next says under the next event: "10:30 AM · in 49 min". */
internal fun nextDetails(next: NextEvent, is24Hour: Boolean, locale: Locale = Locale.getDefault()): String =
    inPieces(next.event.startsAt(is24Hour, locale), "in ${shortDuration(next.minutes)}")

/** What TalkBack says for the event that is on: "Now, Standup, 24 minutes left, until 10:30 AM". */
internal fun underWayDescription(current: EventUnderWay, is24Hour: Boolean, locale: Locale = Locale.getDefault()): String {
    val until = formatTime(current.end.toLocalTime(), is24Hour, locale)
    return "Now, ${current.event.title}, ${spokenDuration(current.minutesLeft)} left, until $until"
}

/** What TalkBack says for the first task of Focus: "Now, Send the invoice, top of your list, due today". */
internal fun topTaskDescription(task: Task, today: LocalDate, locale: Locale = Locale.getDefault()): String =
    listOfNotNull("Now", task.title, "top of your list", task.dueDate?.let { spokenDue(it, today, locale) }).joinToString(", ")

/** What TalkBack says for the next event: "Next, in 49 minutes, Design review, 10:30 AM". */
internal fun nextDescription(next: NextEvent, is24Hour: Boolean, locale: Locale = Locale.getDefault()): String =
    "Next, in ${spokenDuration(next.minutes)}, ${next.event.title}, ${next.event.startsAt(is24Hour, locale)}"

/** When this event starts, as the phone shows times. Only for events with a start time. */
internal fun Event.startsAt(is24Hour: Boolean, locale: Locale = Locale.getDefault()): String =
    formatTime(checkNotNull(startTime) { "Event $id has no start time" }, is24Hour, locale)

/** [first] and [second] with a dot between them, where the only line break can be. */
private fun inPieces(first: String, second: String): String = "$first ·".inOnePiece() + " " + second.inOnePiece()

/** This text with spaces that no line breaks at. */
private fun String.inOnePiece(): String = replace(' ', '\u00A0')

private const val MINUTES_IN_HOUR = 60

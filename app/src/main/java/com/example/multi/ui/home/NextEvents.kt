package com.example.multi.ui.home

import com.example.multi.Event
import com.example.multi.ui.calendar.repeatText
import com.example.multi.util.EventDays
import com.example.multi.util.formatTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * What is next today (#826), among the events that have a start time.
 *
 * @property event the next one that hasn't started yet.
 * @property minutes how long it is until then, counted from the minute that the clock shows.
 * @property later the one after it, or null when it's the last one today.
 */
data class NextEvents(val event: Event, val minutes: Int, val later: Event? = null)

/** What is next of [events] at [now], or null when none with a start time is left today. */
internal fun nextEvents(events: EventDays, now: ZonedDateTime): NextEvents? {
    val today = now.toLocalDate()
    val left = events.on(today).mapNotNull { event ->
        event.startTime?.let { event to today.atTime(it).atZone(now.zone) }?.takeIf { (_, start) -> start.isAfter(now) }
    }
    val (event, start) = left.firstOrNull() ?: return null
    val minutes = ChronoUnit.MINUTES.between(now.truncatedTo(ChronoUnit.MINUTES), start)
    return NextEvents(event, minutes.toInt(), later = left.getOrNull(1)?.first)
}

/** What the card says over the next event, [minutes] before it starts: "Next · in 15 min". A line breaks only after the "·". */
internal fun nextEventLabel(minutes: Int): String = "Next ·".inOnePiece() + " " + "in ${shortDuration(minutes)}".inOnePiece()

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

/** What the card says under an event's title: "10:30 AM · Every Monday", or "4:30 PM · 2 Elm St" for one that doesn't repeat. */
internal fun nextEventDetails(event: Event, is24Hour: Boolean, locale: Locale = Locale.getDefault()): String {
    val time = event.startsAt(is24Hour, locale).orEmpty()
    val more = repeatText(event) ?: event.place() ?: return time.inOnePiece()
    return "$time ·".inOnePiece() + " " + more
}

/**
 * What TalkBack says for an event on the card, after [label]: "Next, in 15
 * minutes, Team standup, 10:30 AM, every Monday", or "Later today, Dentist,
 * 4:30 PM, at 2 Elm St".
 */
internal fun nextEventDescription(label: String, event: Event, is24Hour: Boolean, locale: Locale = Locale.getDefault()): String =
    listOfNotNull(
        label,
        event.title,
        event.startsAt(is24Hour, locale),
        repeatText(event)?.replaceFirstChar { it.lowercase(locale) } ?: event.place()?.let { "at $it" },
    ).joinToString(", ")

private fun Event.startsAt(is24Hour: Boolean, locale: Locale): String? = startTime?.let { formatTime(it, is24Hour, locale) }

private fun Event.place(): String? = address?.takeIf { it.isNotBlank() }

/** This text with spaces that no line breaks at. */
private fun String.inOnePiece(): String = replace(' ', '\u00A0')

private const val MINUTES_IN_HOUR = 60

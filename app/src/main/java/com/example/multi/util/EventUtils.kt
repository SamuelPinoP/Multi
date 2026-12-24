package com.example.multi.util

import com.example.multi.Event
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeParseException
import java.time.temporal.WeekFields
import java.util.Locale

/** Return the set of [DayOfWeek] mentioned in this string, or null if it's not
 *  a recurring pattern. Recognizes day names like "Monday" or "Tue" anywhere
 *  in the text. */
fun String?.recurringDays(): Set<DayOfWeek>? {
    if (this == null) return null
    // If it parses as a date, it's not a recurring description
    if (trim().toDayOrNull() != null) return null
    val lower = lowercase(Locale.ROOT)
    val result = mutableSetOf<DayOfWeek>()
    DayOfWeek.entries.forEach { dow ->
        if (lower.contains(dow.name.lowercase(Locale.ROOT).take(3))) {
            result.add(dow)
        }
    }
    return if (result.isEmpty()) null else result
}

/** The day this text is, as yyyy-MM-dd, or null if it isn't one. */
internal fun String.toDayOrNull(): LocalDate? =
    try {
        LocalDate.parse(this)
    } catch (_: DateTimeParseException) {
        null
    }

/** The time of day this text is, as HH:mm, or null if it isn't one. */
internal fun String.toTimeOrNull(): LocalTime? =
    try {
        LocalTime.parse(this)
    } catch (_: DateTimeParseException) {
        null
    }

/** The days an event is on, as its saved date says. */
sealed interface EventDate {

    fun isOn(day: LocalDate): Boolean

    /** "2026-12-07": that day only. */
    data class OneDay(val day: LocalDate) : EventDate {
        override fun isOn(day: LocalDate): Boolean = day == this.day
    }

    /**
     * "Every Monday", or "Every other Monday and Friday": those weekdays, every
     * week or in the weeks whose number is even. Weeks start on Sunday.
     */
    data class Weekly(val weekdays: Set<DayOfWeek>, val everyOther: Boolean) : EventDate {
        override fun isOn(day: LocalDate): Boolean =
            day.dayOfWeek in weekdays && (!everyOther || day.get(WeekFields.SUNDAY_START.weekOfWeekBasedYear()) % 2 == 0)
    }

    companion object {
        /** What [date], an event's saved date, says, or null when that is no day, as for an event without a date. */
        fun of(date: String?): EventDate? {
            val weekdays = date.recurringDays() ?: return date?.toDayOrNull()?.let(::OneDay)
            return Weekly(weekdays, everyOther = date.orEmpty().lowercase(Locale.ROOT).contains("every other"))
        }
    }
}

/** The first day from [from] on that this date is on, or null when that has passed. */
fun EventDate.nextDay(from: LocalDate): LocalDate? = when (this) {
    is EventDate.OneDay -> day.takeIf { it >= from }
    // Every other week is three weeks apart where a year ends with a week 53.
    is EventDate.Weekly -> generateSequence(from) { it.plusDays(1) }.take(DAYS_TO_THE_NEXT).firstOrNull(::isOn)
}

private const val DAYS_TO_THE_NEXT = 3 * 7

/** The order of a day's events: those that last all day, then the others by when they start (#769). */
val BY_START_TIME: Comparator<Event> = compareBy(nullsFirst()) { it.startTime }

/**
 * Which of [events] are on which day. It reads each one's saved date once, and
 * not again for every day on screen.
 */
class EventDays(events: List<Event> = emptyList()) {

    private class Dated<T : EventDate>(val order: Int, val event: Event, val date: T)

    private val oneDay: Map<LocalDate, List<Dated<EventDate.OneDay>>>
    private val weekly: List<Dated<EventDate.Weekly>>

    /** The events whose saved date is no day, in the order given, as those saved without one. */
    val undated: List<Event>

    val isEmpty: Boolean = events.isEmpty()

    /** Whether any of them repeats. */
    val repeats: Boolean get() = weekly.isNotEmpty()

    /** The days that have an event that doesn't repeat. */
    val dates: Set<LocalDate> get() = oneDay.keys

    init {
        val days = mutableListOf<Dated<EventDate.OneDay>>()
        val weeks = mutableListOf<Dated<EventDate.Weekly>>()
        val others = mutableListOf<Event>()
        events.forEachIndexed { order, event ->
            when (val date = EventDate.of(event.date)) {
                is EventDate.OneDay -> days += Dated(order, event, date)
                is EventDate.Weekly -> weeks += Dated(order, event, date)
                null -> others += event
            }
        }
        oneDay = days.groupBy { it.date.day }
        weekly = weeks
        undated = others
    }

    /**
     * The events on [day], those dated that day and the ones that repeat on
     * it: [BY_START_TIME], and in the order given where that is the same.
     */
    fun on(day: LocalDate): List<Event> =
        (oneDay[day].orEmpty() + weekly.filter { it.date.isOn(day) }).sortedBy { it.order }.map { it.event }.sortedWith(BY_START_TIME)
}

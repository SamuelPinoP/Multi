package com.example.multi.ui.goals

import com.example.multi.overageCount
import com.example.multi.startOfWeek
import com.example.multi.util.formatDate
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

// The words of Weekly Goals and Past weeks, on screen and for TalkBack (#763).

/** The week from [start] to [end], as in "Dec 6 – 12" or "Nov 29 – Dec 5", with the year where it isn't [today]'s. */
internal fun weekDates(start: LocalDate, end: LocalDate, today: LocalDate, locale: Locale = Locale.getDefault()): String {
    // The year is said once, at the end, unless the week is in two of them.
    val first = formatDate(start, today = if (start.year == end.year) start else today, "MMM d", locale)
    val last = formatDate(end, today, if (start.month == end.month) "d" else "MMM d", locale)
    return "$first – $last"
}

/** The line under the page's title: [today]'s week, and how much of it is left after today, "Dec 6 – 12 · 3 days left". */
internal fun weekSummary(today: LocalDate, daysRemaining: Int, locale: Locale = Locale.getDefault()): String {
    val start = startOfWeek(today)
    val left = when (daysRemaining) {
        0 -> "last day"
        1 -> "1 day left"
        else -> "$daysRemaining days left"
    }
    return weekDates(start, start.plusDays(6), today, locale) + " · $left"
}

/**
 * What TalkBack says for a day chip, as in "Sunday, done" or "Monday, today,
 * not done yet".
 *
 * @param state the day's letter in a goal's week: 'C' when it's done, 'M' when it was missed, or neither.
 */
internal fun dayDescription(day: LocalDate, state: Char, today: LocalDate, locale: Locale = Locale.getDefault()): String {
    val status = when {
        state == 'C' -> "done"
        state == 'M' -> "missed"
        day == today -> "not done yet"
        day < today -> "not marked"
        else -> "to come"
    }
    return listOfNotNull(
        day.dayOfWeek.getDisplayName(TextStyle.FULL, locale),
        "today".takeIf { day == today },
        status,
    ).joinToString(", ")
}

/** What TalkBack says for a goal's count: "1 of 3 days done", and how many are over the [target], if any. */
internal fun daysDoneDescription(done: Int, target: Int): String {
    val over = overageCount(done, target)
    return "$done of $target days done" + if (over > 0) ", $over over the target" else ""
}

/** How often a goal for [days] days a week is done. */
internal fun frequencyText(days: Int): String = when (days) {
    1 -> "Once a week"
    2 -> "Twice a week"
    7 -> "Every day"
    else -> "$days times a week"
}

package com.example.multi.util

import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** [date] by [pattern], with the year after it when that isn't [today]'s. */
fun formatDate(date: LocalDate, today: LocalDate, pattern: String, locale: Locale = Locale.getDefault()): String =
    DateTimeFormatter.ofPattern(if (date.year == today.year) pattern else "$pattern, yyyy", locale).format(date)

/** [time] as the phone shows times: "16:05" in the 24-hour format, or "4:05 PM". */
fun formatTime(time: LocalTime, is24Hour: Boolean, locale: Locale = Locale.getDefault()): String =
    DateTimeFormatter.ofPattern(if (is24Hour) "H:mm" else "h:mm a", locale).format(time)

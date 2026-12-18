package com.example.multi

import com.example.multi.util.formatDate
import com.example.multi.util.formatTime
import com.example.multi.util.toDateString
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

class DateUtilsTest {

    private fun epochMillisFor(date: LocalDate): Long =
        date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() + 1

    @Test
    fun formatsAsMonthDayYear() {
        val millis = epochMillisFor(LocalDate.of(2024, 3, 7))
        assertEquals("3/7/2024", millis.toDateString())
    }

    @Test
    fun doesNotZeroPadMonthOrDay() {
        val millis = epochMillisFor(LocalDate.of(2025, 12, 25))
        assertEquals("12/25/2025", millis.toDateString())
    }

    @Test
    fun aDate_hasItsYear_onlyWhenItsAnother() {
        val today = LocalDate.of(2026, 12, 7)
        assertEquals("Thursday, Dec 31", formatDate(LocalDate.of(2026, 12, 31), today, "EEEE, MMM d", Locale.US))
        assertEquals("Friday, Jan 1, 2027", formatDate(LocalDate.of(2027, 1, 1), today, "EEEE, MMM d", Locale.US))
    }

    @Test
    fun aTime_isInThePhonesFormat() {
        assertEquals("4:05 PM", formatTime(LocalTime.of(16, 5), is24Hour = false, Locale.US))
        assertEquals("16:05", formatTime(LocalTime.of(16, 5), is24Hour = true, Locale.US))
        assertEquals("12:00 AM", formatTime(LocalTime.MIDNIGHT, is24Hour = false, Locale.US))
        assertEquals("0:00", formatTime(LocalTime.MIDNIGHT, is24Hour = true, Locale.US))
    }
}

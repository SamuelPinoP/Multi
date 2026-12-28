package com.example.multi.ui.notes

import com.example.multi.Event
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

class NoteEventChipTest {

    /** A Tuesday. */
    private val today = LocalDate.of(2026, 12, 29)

    private fun day(date: String?) = eventDay(Event(title = "Tram tour", description = "", date = date), today, Locale.US)

    @Test
    fun aDayNearby_hasItsWord_andTheRestOfTheSevenTheirWeekday_alsoInTheNextYear() {
        assertEquals("yesterday", day("2026-12-28"))
        assertEquals("today", day("2026-12-29"))
        assertEquals("tomorrow", day("2026-12-30"))
        assertEquals("Thu", day("2026-12-31"))
        assertEquals("Fri", day("2027-01-01"))
        assertEquals("Mon", day("2027-01-04"))
    }

    @Test
    fun anyOtherDay_hasItsDate_andTheYearWhenItsAnotherOne() {
        assertEquals("Dec 27", day("2026-12-27"))
        assertEquals("Jan 5, 2027", day("2027-01-05"))
        assertEquals("Dec 11, 2025", day("2025-12-11"))
    }

    @Test
    fun anEventThatRepeats_hasItsNextDay_andOneWithoutADate_none() {
        assertEquals("today", day("Every Tuesday"))
        assertEquals("Fri", day("Every Friday"))
        assertNull(day(null))
    }
}

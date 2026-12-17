package com.example.multi.ui.events

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Locale

/** What the event sheet says about the day (#761), and the time its reminder starts out with. December 7, 2026 is a Monday. */
class EventPickersTest {

    private val monday = LocalDate.of(2026, 12, 7)

    private fun weekly(vararg weekdays: Int, everyOther: Boolean = false) =
        EventForm().repeating(List(7) { it in weekdays }, everyOther)

    private fun lines(form: EventForm) = form.dateText(monday, Locale.US) to form.dateDetail(monday, Locale.US)

    @Test
    fun oneDay_saysItsDate_andThatItDoesntRepeat() {
        assertEquals("Monday, December 7" to "Doesn't repeat", lines(EventForm().on(monday)))
        assertEquals("Friday, January 1, 2027" to "Doesn't repeat", lines(EventForm().on(LocalDate.of(2027, 1, 1))))
    }

    @Test
    fun aRepeat_saysItsDays_andWhenItIsNext() {
        assertEquals("Every Monday and Thursday" to "Next on Monday, December 7", lines(weekly(1, 4)))
        assertEquals("Every other Tuesday" to "Next on Tuesday, December 8", lines(weekly(2, everyOther = true)))
    }

    @Test
    fun noDate_asksForOne_andWordsThatAreNone_showAsTheyAre() {
        assertEquals("Add a date" to null, lines(EventForm()))
        assertEquals("Soon", EventForm(date = "Soon").dateText(monday, Locale.US))
        assertNull(EventForm(date = "Soon").dateDetail(monday, Locale.US))
    }

    @Test
    fun aNewReminder_isInTheMorning_orSoonForToday() {
        val afternoon = LocalDateTime.of(2026, 12, 7, 14, 20)

        assertEquals(LocalTime.of(9, 0), suggestedReminder(EventForm().on(monday.plusDays(1)), afternoon))
        assertEquals(LocalTime.of(9, 0), suggestedReminder(weekly(1), afternoon))
        assertEquals(LocalTime.of(9, 0), suggestedReminder(EventForm(), afternoon))
        assertEquals(LocalTime.of(15, 0), suggestedReminder(EventForm().on(monday), afternoon))
        assertEquals(LocalTime.of(23, 59), suggestedReminder(EventForm().on(monday), monday.atTime(23, 10)))
    }
}

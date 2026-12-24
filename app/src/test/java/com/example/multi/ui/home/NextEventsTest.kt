package com.example.multi.ui.home

import com.example.multi.Event
import com.example.multi.util.EventDays
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

/** What Home says about the next event today and the one after it (#826). December 7, 2026 is a Monday. */
class NextEventsTest {

    private val standup = Event(1, "Team standup", "", "Every Monday", startTime = LocalTime.of(10, 30))
    private val dentist = Event(2, "Dentist", "", "2026-12-07", "2 Elm St", startTime = LocalTime.of(16, 30))

    @Test
    fun theTimeLeft_isInHoursAndMinutes_asAiMultiSaysIt() {
        val said = listOf(1, 45, 60, 61, 110, 120, 1439).associateWith { shortDuration(it) to spokenDuration(it) }

        assertEquals(
            mapOf(
                1 to ("1 min" to "1 minute"),
                45 to ("45 min" to "45 minutes"),
                60 to ("1 h" to "1 hour"),
                61 to ("1 h 1 min" to "1 hour 1 minute"),
                110 to ("1 h 50 min" to "1 hour 50 minutes"),
                120 to ("2 h" to "2 hours"),
                1439 to ("23 h 59 min" to "23 hours 59 minutes"),
            ),
            said,
        )
    }

    @Test
    fun theTimeLeft_isRight_onADayWhenTheClocksChange() {
        val newYork = ZoneId.of("America/New_York")
        val early = EventDays(listOf(Event(1, "Flight", "", "Every Sunday", startTime = LocalTime.of(3, 30))))
        fun minutesAtOne(day: LocalDate) = nextEvents(early, day.atTime(1, 0).atZone(newYork))?.minutes

        assertEquals("From 2:00 to 3:00 the clocks skip an hour", 90, minutesAtOne(LocalDate.of(2027, 3, 14)))
        assertEquals("From 2:00 back to 1:00 they repeat one", 210, minutesAtOne(LocalDate.of(2027, 11, 7)))
        assertEquals(150, minutesAtOne(LocalDate.of(2027, 11, 14)))
    }

    @Test
    fun theCard_saysWhenAnEventStarts_andHowItRepeats_orWhereItIs() {
        fun details(event: Event, is24Hour: Boolean = false) = nextEventDetails(event, is24Hour, Locale.US)
        // The spaces that no line breaks at are written _ here.
        fun String.shown() = replace('\u00A0', '_')

        assertEquals("Next_· in_1_h_50_min", nextEventLabel(110).shown())
        assertEquals("10:30_AM_· Every Monday", details(standup).shown())
        assertEquals("10:30_AM_· Every Monday", details(standup.copy(address = "2 Elm St")).shown())
        assertEquals("16:30_· 2 Elm St", details(dentist, is24Hour = true).shown())
        assertEquals("4:30_PM", details(dentist.copy(address = " ")).shown())
    }

    @Test
    fun talkBack_readsAnEventWithItsTime() {
        fun said(label: String, event: Event) = nextEventDescription(label, event, is24Hour = false, Locale.US)

        assertEquals("Next, in 15 minutes, Team standup, 10:30 AM, every Monday", said("Next, in ${spokenDuration(15)}", standup))
        assertEquals("Later today, Dentist, 4:30 PM, at 2 Elm St", said("Later today", dentist))
        assertEquals("Later today, Dentist, 4:30 PM", said("Later today", dentist.copy(address = null)))
    }

    @Test
    fun withNoStartTimeLeftToday_nothingIsNext() {
        val events = EventDays(listOf(standup, dentist, Event(3, "Holiday", "", "2026-12-07")))

        assertNull(nextEvents(events, LocalDate.of(2026, 12, 7).atTime(20, 0).atZone(ZoneId.of("UTC"))))
        assertNull(nextEvents(EventDays(), LocalDate.of(2026, 12, 7).atStartOfDay(ZoneId.of("UTC"))))
    }
}

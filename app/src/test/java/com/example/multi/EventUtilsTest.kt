package com.example.multi

import com.example.multi.util.EventDate
import com.example.multi.util.EventDays
import com.example.multi.util.nextDay
import com.example.multi.util.recurringDays
import com.example.multi.util.toTimeOrNull
import org.junit.Assert.*
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

class EventUtilsTest {

    private fun event(title: String, date: String?, startTime: LocalTime? = null) =
        Event(title = title, description = "", date = date, startTime = startTime)

    private fun eventsOn(events: List<Event>, day: LocalDate): List<Event> = EventDays(events).on(day)

    private fun Event.occursOn(day: LocalDate): Boolean = EventDate.of(date)?.isOn(day) == true

    private fun nextDay(date: String, from: LocalDate): LocalDate? = EventDate.of(date)?.nextDay(from)

    @Test
    fun eventsOn_keepsThatDaysEvents_inTheOrderGiven() {
        val dentist = event("Dentist", "2026-12-09")
        val someday = event("Someday", null)
        val standup = event("Standup", "Every Wednesday")
        val lunch = event("Lunch", "2026-12-10")
        val party = event("Party", "2026-12-09")
        val events = listOf(dentist, someday, standup, lunch, party)

        assertEquals(listOf(dentist, standup, party), eventsOn(events, LocalDate.of(2026, 12, 9)))
        assertEquals(listOf(lunch), eventsOn(events, LocalDate.of(2026, 12, 10)))
        assertEquals(emptyList<Event>(), eventsOn(events, LocalDate.of(2026, 12, 11)))
    }

    @Test
    fun eventsOn_startsWithTheOnesThatLastAllDay_andOrdersTheRestByWhenTheyStart() {
        val dinner = event("Dinner", "2026-12-09", LocalTime.of(19, 0))
        val holiday = event("Holiday", "2026-12-09")
        val standup = event("Standup", "Every Wednesday", LocalTime.of(10, 30))
        val dentist = event("Dentist", "2026-12-09", LocalTime.of(9, 5))
        val review = event("Review", "2026-12-09", LocalTime.of(10, 30))
        val bookClub = event("Book club", "Every Wednesday")
        val midnight = event("Midnight", "2026-12-09", LocalTime.MIDNIGHT)
        val events = listOf(dinner, holiday, standup, dentist, review, bookClub, midnight)

        assertEquals(
            "Those at the same time keep the order given",
            listOf(holiday, bookClub, midnight, dentist, standup, review, dinner),
            eventsOn(events, LocalDate.of(2026, 12, 9)),
        )
    }

    @Test
    fun aSavedTime_isReadBack_andWhatIsNone_isNull() {
        assertEquals(LocalTime.of(9, 5), "09:05".toTimeOrNull())
        assertEquals(LocalTime.MIDNIGHT, LocalTime.MIDNIGHT.toString().toTimeOrNull())
        listOf("", "null", "9:05", "noon", "24:00", "2026-12-09").forEach { assertNull(it, it.toTimeOrNull()) }
    }

    @Test
    fun eventsOn_acrossMonthBoundaries_andTheLeapDay() {
        val endOfJanuary = event("End of January", "2027-01-31")
        val startOfFebruary = event("Start of February", "2027-02-01")
        val endOfFebruary = event("End of February", "2027-02-28")
        val startOfMarch = event("Start of March", "2027-03-01")
        val leapDay = event("Leap day", "2028-02-29")
        val events = listOf(endOfJanuary, startOfFebruary, endOfFebruary, startOfMarch, leapDay)

        assertEquals(listOf(endOfJanuary), eventsOn(events, LocalDate.of(2027, 1, 31)))
        assertEquals(listOf(startOfFebruary), eventsOn(events, LocalDate.of(2027, 2, 1)))
        assertEquals(listOf(endOfFebruary), eventsOn(events, LocalDate.of(2027, 2, 28)))
        assertEquals(listOf(startOfMarch), eventsOn(events, LocalDate.of(2027, 3, 1)))
        assertEquals(emptyList<Event>(), eventsOn(events, LocalDate.of(2028, 2, 28)))
        assertEquals(listOf(leapDay), eventsOn(events, LocalDate.of(2028, 2, 29)))
        assertEquals(emptyList<Event>(), eventsOn(events, LocalDate.of(2028, 3, 1)))

        // A weekly event carries on from the last Monday of a month to the first of the next.
        val mondays = listOf(event("Mondays", "Every Monday"))
        assertEquals(mondays, eventsOn(mondays, LocalDate.of(2026, 11, 30)))
        assertEquals(emptyList<Event>(), eventsOn(mondays, LocalDate.of(2026, 12, 1)))
        assertEquals(mondays, eventsOn(mondays, LocalDate.of(2026, 12, 7)))
    }

    @Test
    fun eventsOn_acrossTheNewYear() {
        val newYearsEve = event("New Year's Eve", "2026-12-31")
        val newYearsDay = event("New Year's Day", "2027-01-01")
        val fridays = event("Fridays", "Every Friday")
        val events = listOf(newYearsEve, newYearsDay, fridays)

        assertEquals(listOf(fridays), eventsOn(events, LocalDate.of(2026, 12, 25)))
        assertEquals(listOf(newYearsEve), eventsOn(events, LocalDate.of(2026, 12, 31)))
        assertEquals(listOf(newYearsDay, fridays), eventsOn(events, LocalDate.of(2027, 1, 1)))
    }

    @Test
    fun eventsOn_everyOtherWeek_keepsAlternatingAcrossTheNewYear() {
        val everyOtherMonday = event("Review", "Every other Monday")
        val events = listOf(everyOtherMonday)

        assertEquals(listOf(everyOtherMonday), eventsOn(events, LocalDate.of(2026, 12, 21)))
        assertEquals(emptyList<Event>(), eventsOn(events, LocalDate.of(2026, 12, 28)))
        assertEquals(listOf(everyOtherMonday), eventsOn(events, LocalDate.of(2027, 1, 4)))
        assertEquals(emptyList<Event>(), eventsOn(events, LocalDate.of(2027, 1, 11)))
    }

    @Test
    fun occursOn_everyOtherWednesday_selectsAlternateWeeks() {
        val event = Event(title = "Test", description = "", date = "Every other Wednesday")
        val week1 = LocalDate.parse("2024-05-01") // week 18, Wednesday
        val week2 = week1.plusWeeks(1)
        val week3 = week1.plusWeeks(2)
        assertTrue(event.occursOn(week1))
        assertFalse(event.occursOn(week2))
        assertTrue(event.occursOn(week3))
    }

    @Test
    fun occursOn_exactIsoDate_matchesOnlyThatDay() {
        val event = Event(title = "Dentist", description = "", date = "2024-06-15")
        assertTrue(event.occursOn(LocalDate.parse("2024-06-15")))
        assertFalse(event.occursOn(LocalDate.parse("2024-06-16")))
    }

    @Test
    fun occursOn_nullDate_neverOccurs() {
        val event = Event(title = "Someday", description = "", date = null)
        assertFalse(event.occursOn(LocalDate.parse("2024-06-15")))
    }

    @Test
    fun occursOn_weeklyByDayName_matchesEveryMatchingWeekday() {
        val event = Event(title = "Standup", description = "", date = "Every Monday and Thursday")
        assertTrue(event.occursOn(LocalDate.parse("2024-06-03")))  // Monday
        assertTrue(event.occursOn(LocalDate.parse("2024-06-06")))  // Thursday
        assertFalse(event.occursOn(LocalDate.parse("2024-06-04"))) // Tuesday
    }

    @Test
    fun eventDays_knowsTheDaysTaken_whatRepeats_andWhatHasNoDay() {
        val dentist = event("Dentist", "2026-12-09")
        val standup = event("Standup", "Every Wednesday")
        val someday = event("Someday", null)
        val blank = event("Blank", "")
        val inWords = event("In words", "Soon")
        val days = EventDays(listOf(someday, dentist, standup, blank, inWords))

        assertEquals(setOf(LocalDate.of(2026, 12, 9)), days.dates)
        assertEquals(listOf(someday, blank, inWords), days.undated)
        assertTrue(days.repeats)
        assertFalse(days.isEmpty)

        assertFalse(EventDays(listOf(dentist, someday)).repeats)
        assertTrue(EventDays().isEmpty)
    }

    @Test
    fun nextDay_ofOneDay_isThatDay_untilItHasPassed() {
        val dentist = LocalDate.of(2026, 12, 9)

        assertEquals(dentist, nextDay("2026-12-09", from = LocalDate.of(2026, 12, 1)))
        assertEquals(dentist, nextDay("2026-12-09", from = dentist))
        assertNull(nextDay("2026-12-09", from = LocalDate.of(2026, 12, 10)))
    }

    @Test
    fun nextDay_ofARepeat_isTheNextOfItsWeekdays() {
        val monday = LocalDate.of(2026, 12, 7)

        assertEquals(monday, nextDay("Every Monday and Thursday", from = monday))
        assertEquals(LocalDate.of(2026, 12, 10), nextDay("Every Monday and Thursday", from = monday.plusDays(1)))
        assertEquals(LocalDate.of(2027, 1, 1), nextDay("Every Friday", from = LocalDate.of(2026, 12, 26)))
    }

    @Test
    fun nextDay_ofEveryOtherWeek_skipsTheWeekBetween_andTwoWhereAYearHas53() {
        // December 7, 2026 is in week 50, and the 14th in week 51.
        assertEquals(LocalDate.of(2026, 12, 7), nextDay("Every other Monday", from = LocalDate.of(2026, 12, 7)))
        assertEquals(LocalDate.of(2026, 12, 21), nextDay("Every other Monday", from = LocalDate.of(2026, 12, 8)))

        // 2022 ends with week 53, so weeks 52 and 2 are three weeks apart.
        assertEquals(LocalDate.of(2023, 1, 9), nextDay("Every other Monday", from = LocalDate.of(2022, 12, 20)))
    }

    @Test
    fun recurringDays_detectsAbbreviatedAndFullNames() {
        assertEquals(setOf(DayOfWeek.TUESDAY), "every tue".recurringDays())
        assertEquals(
            setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY),
            "Weekends: Saturday & Sunday".recurringDays(),
        )
    }

    @Test
    fun recurringDays_returnsNullForPlainDateOrNoDayName() {
        assertNull("2024-06-15".recurringDays())
        assertNull("Lunch with mom".recurringDays())
        assertNull((null as String?).recurringDays())
    }
}

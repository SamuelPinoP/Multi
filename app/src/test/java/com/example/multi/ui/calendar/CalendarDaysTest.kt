package com.example.multi.ui.calendar

import com.example.multi.Event
import com.example.multi.Task
import com.example.multi.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

/** What the Calendar tab shows on each day (#761), and how it says it. December 7, 2026 is a Monday. */
class CalendarDaysTest {

    private val monday = LocalDate.of(2026, 12, 7)
    private val yearAhead = monday.plusYears(1)

    private val standup = Event(id = 1, title = "Standup", description = "", date = "Every Monday")
    private val dentist = Event(id = 2, title = "Dentist", description = "", date = "2026-12-07")
    private val party = Event(id = 3, title = "Party", description = "", date = "2026-12-12")
    private val someday = Event(id = 4, title = "Someday", description = "", date = null)

    private fun task(id: Long, due: LocalDate?, status: TaskStatus = TaskStatus.TODO) =
        Task(id = id, title = "Task $id", dueDate = due, status = status)

    // What is on a day

    @Test
    fun aDay_hasItsEvents_andTheTasksDueOnIt_theOpenOnesFirst() {
        val done = task(1, monday, TaskStatus.DONE)
        val open = task(2, monday)
        val days = CalendarDays(listOf(standup, dentist, party, someday), listOf(done, open, task(3, null), task(4, monday.plusDays(1))))

        assertEquals(DayItems(listOf(standup, dentist), listOf(open, done)), days.on(monday))
        assertEquals(DayItems(tasks = listOf(task(4, monday.plusDays(1)))), days.on(monday.plusDays(1)))
        assertTrue(days.on(monday.plusDays(2)).isEmpty)
        assertEquals(listOf(someday), days.undated)
    }

    @Test
    fun theEventsOfAWeek_countARepeatEachDayItsOn() {
        val days = CalendarDays(listOf(party, Event(title = "Swim", description = "", date = "Every Monday and Friday")), listOf(task(1, monday)))

        assertEquals(1, days.eventCount(monday..monday))
        assertEquals(3, days.eventCount(weekOf(monday, DayOfWeek.SUNDAY)))
        assertEquals(0, days.eventCount(monday.plusDays(1)..monday.plusDays(3)))
    }

    // The agenda

    @Test
    fun theAgenda_startsWithItsDay_alsoWhenNothingIsOnIt_thenHasTheNextOnesWithSomething() {
        val days = CalendarDays(listOf(party, dentist), listOf(task(1, monday.plusDays(1))))

        val agenda = days.agenda(monday.plusDays(2), count = 10, until = yearAhead)

        assertEquals(listOf(monday.plusDays(2), LocalDate.of(2026, 12, 12)), agenda.days.map { it.date })
        assertTrue(agenda.days.first().items.isEmpty)
        assertEquals(listOf(party), agenda.days.last().items.events)
        assertFalse(agenda.hasLater)
    }

    @Test
    fun theAgenda_listsAsManyDaysAsAskedFor_andSaysWhenThereAreMore() {
        val days = CalendarDays(listOf(standup, party))

        val agenda = days.agenda(monday, count = 2, until = yearAhead)

        assertEquals(listOf(monday, LocalDate.of(2026, 12, 12), LocalDate.of(2026, 12, 14)), agenda.days.map { it.date })
        assertTrue(agenda.hasLater)
    }

    @Test
    fun theAgenda_findsWhatIsYearsAhead_upToWhereTheCalendarEnds() {
        val farAhead = Event(id = 5, title = "Reunion", description = "", date = "2056-06-01")
        val days = CalendarDays(listOf(farAhead))

        assertEquals(
            listOf(monday, LocalDate.of(2056, 6, 1)),
            days.agenda(monday, count = 5, until = calendarRange(monday).endInclusive).days.map { it.date },
        )
        assertEquals(listOf(monday), days.agenda(monday, count = 5, until = yearAhead).days.map { it.date })
    }

    @Test
    fun theAgenda_withARepeat_endsWhereTheCalendarDoes() {
        val agenda = CalendarDays(listOf(standup)).agenda(monday, count = 10, until = monday.plusDays(14))

        assertEquals(listOf(monday, monday.plusDays(7), monday.plusDays(14)), agenda.days.map { it.date })
        assertFalse(agenda.hasLater)
    }

    // A day's dots

    @Test
    fun aDay_hasThreeDotsAtMost_andOneOfThemIsATasksWhenThereIsAny() {
        assertEquals(DayDots(0, 0), dayDots(events = 0, tasks = 0))
        assertEquals(DayDots(1, 0), dayDots(events = 1, tasks = 0))
        assertEquals(DayDots(3, 0), dayDots(events = 5, tasks = 0))
        assertEquals(DayDots(2, 1), dayDots(events = 2, tasks = 1))
        assertEquals(DayDots(2, 1), dayDots(events = 5, tasks = 4))
        assertEquals(DayDots(1, 2), dayDots(events = 1, tasks = 5))
        assertEquals(DayDots(0, 3), dayDots(events = 0, tasks = 5))
    }

    // Weeks and months

    @Test
    fun aWeek_startsWhereThePersonsDoes() {
        assertEquals(LocalDate.of(2026, 12, 6)..LocalDate.of(2026, 12, 12), weekOf(monday, DayOfWeek.SUNDAY))
        assertEquals(LocalDate.of(2026, 12, 7)..LocalDate.of(2026, 12, 13), weekOf(monday, DayOfWeek.MONDAY))
        assertEquals(LocalDate.of(2026, 12, 27)..LocalDate.of(2027, 1, 2), weekOf(LocalDate.of(2027, 1, 1), DayOfWeek.SUNDAY))
    }

    @Test
    fun aMonth_hasAllItsDays() {
        assertEquals(LocalDate.of(2026, 12, 1)..LocalDate.of(2026, 12, 31), monthOf(monday))
        assertEquals(LocalDate.of(2028, 2, 1)..LocalDate.of(2028, 2, 29), monthOf(LocalDate.of(2028, 2, 10)))
    }

    @Test
    fun turningThePage_selectsToday_orItsFirstDay() {
        assertEquals(monday, dayToSelect(monthOf(monday), today = monday))
        assertEquals(LocalDate.of(2027, 1, 1), dayToSelect(monthOf(LocalDate.of(2027, 1, 20)), today = monday))
        assertEquals(LocalDate.of(2026, 12, 13), dayToSelect(weekOf(monday.plusDays(7), DayOfWeek.SUNDAY), today = monday))
    }

    @Test
    fun theCalendar_goesFiftyYearsEachWay_inWholeMonths() {
        assertEquals(LocalDate.of(1976, 12, 1)..LocalDate.of(2076, 12, 31), calendarRange(monday))
    }

    // Its words

    @Test
    fun theSummary_saysTodaysEvents_andTheWeeks() {
        assertEquals("2 events today · 5 this week", eventsSummary(today = 2, thisWeek = 5))
        assertEquals("1 event today · 1 this week", eventsSummary(today = 1, thisWeek = 1))
        assertEquals("No events today · 3 this week", eventsSummary(today = 0, thisWeek = 3))
        assertEquals("No events this week", eventsSummary(today = 0, thisWeek = 0))
    }

    @Test
    fun aDaysTitle_saysWhenItsToday_andTheYearWhenItsAnother() {
        assertEquals("Today · Monday, Dec 7", dayTitle(monday, today = monday, Locale.US))
        assertEquals("Tuesday, Dec 8", dayTitle(monday.plusDays(1), today = monday, Locale.US))
        assertEquals("Friday, Jan 1, 2027", dayTitle(LocalDate.of(2027, 1, 1), today = monday, Locale.US))
    }

    @Test
    fun talkBack_hearsADaysDate_andWhatIsOnIt() {
        assertEquals("Monday, December 7, today, 2 events, 1 task", dayDescription(monday, monday, events = 2, tasks = 1, locale = Locale.US))
        assertEquals("Tuesday, December 8", dayDescription(monday.plusDays(1), monday, locale = Locale.US))
        assertEquals("Tuesday, December 8, 1 goal done", dayDescription(monday.plusDays(1), monday, goalsDone = 1, locale = Locale.US))
        assertEquals("Friday, January 1, 2027, 3 tasks", dayDescription(LocalDate.of(2027, 1, 1), monday, tasks = 3, locale = Locale.US))
    }

    @Test
    fun talkBack_hearsAnEvent_withAllItShows() {
        val withEverything = standup.copy(address = "2 Elm St", notificationHour = 16, notificationMinute = 5, notificationEnabled = true)

        assertEquals(
            "Standup, all day, reminder at 4:05 PM, every Monday, at 2 Elm St, with a note",
            eventDescription(withEverything, hasNote = true, is24Hour = false, Locale.US),
        )
        assertEquals("Standup, all day, reminder at 16:05, every Monday, at 2 Elm St", eventDescription(withEverything, false, true, Locale.US))
        assertEquals("Dentist, all day", eventDescription(dentist, hasNote = false, is24Hour = false, Locale.US))
        assertEquals("Someday, no date", eventDescription(someday.copy(address = " "), hasNote = false, is24Hour = false, Locale.US))
        assertEquals("Someday, no date, 9:00 AM", eventDescription(someday.copy(startTime = LocalTime.of(9, 0)), false, false, Locale.US))
        assertEquals("Task 1, task, due this day", taskOnDayDescription(task(1, monday)))
    }

    @Test
    fun talkBack_hearsWhenAnEventStarts_inThePhonesFormat() {
        val timed = standup.copy(
            address = "2 Elm St", notificationHour = 16, notificationMinute = 5, notificationEnabled = true, startTime = LocalTime.of(16, 30),
        )

        assertEquals(
            "Standup, 4:30 PM, reminder at 4:05 PM, every Monday, at 2 Elm St",
            eventDescription(timed, hasNote = false, is24Hour = false, Locale.US),
        )
        assertEquals("Dentist, 9:05", eventDescription(dentist.copy(startTime = LocalTime.of(9, 5)), hasNote = false, is24Hour = true, Locale.US))
    }

    @Test
    fun anEventThatRepeats_saysItsDaysAsTheyWereSaved() {
        assertEquals("Every Monday", repeatText(standup))
        assertNull(repeatText(dentist))
        assertNull(repeatText(someday))
        assertNull(repeatText(dentist.copy(date = "Soon")))
    }

    // The day to show an event on

    @Test
    fun anEvent_showsOnItsDay_orOnTheNextOneItRepeatsOn() {
        assertEquals(monday, dayToShow(dentist, from = monday.plusDays(3)))
        assertEquals(monday.plusDays(7), dayToShow(standup, from = monday.plusDays(1)))
        assertNull(dayToShow(someday, from = monday))
    }
}

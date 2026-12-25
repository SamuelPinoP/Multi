package com.example.multi.ui.home

import com.example.multi.Event
import com.example.multi.Task
import com.example.multi.ui.planner.PlannerSuggestion
import com.example.multi.ui.tasks.DueTone
import com.example.multi.util.EventDays
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale

/**
 * What Home's "Now and next" band says (#904). The examples with the Standup,
 * the Review and the Sync are AI Multi's own, from its `home-summary.test.ts`:
 * the two read the same file once #911 brings it.
 */
class NowAndNextTest {

    /** Tuesday, October 20, 2026, as in AI Multi's examples. */
    private val today = LocalDate.of(2026, 10, 20)

    private fun at(hour: Int, minute: Int = 0): ZonedDateTime = today.atTime(hour, minute).atZone(ZoneOffset.UTC)

    private fun event(title: String, start: ZonedDateTime?, end: ZonedDateTime? = null) =
        TodaysEvent(Event(title.hashCode().toLong(), title, "", "$today", startTime = start?.toLocalTime()), start, end)

    private val standup = event("Standup", at(9), at(9, 30))
    private val review = event("Review", at(13), at(14))
    private val sync = event("Sync", at(16), at(17))
    private val allDay = event("Holiday", start = null)
    private val slides = Task(1, "Draft slides")
    private val budget = Task(2, "Check the budget")

    private fun band(
        now: ZonedDateTime,
        vararg events: TodaysEvent,
        focus: List<Task> = emptyList(),
        suggestions: List<PlannerSuggestion> = emptyList(),
    ) = nowAndNext(events.sortedWith(compareBy(nullsFirst()) { it.start }), focus, suggestions, now)

    @Test
    fun theEventThatIsOn_winsOverTheTopTask_andTheOneThatStartsNextFollows() {
        val band = band(at(13, 20), sync, allDay, standup, review, focus = listOf(slides))

        assertEquals(EventUnderWay(review.event, at(14), minutesLeft = 40, progress = 0.33f), band.current)
        assertNull(band.task)
        assertEquals(NextEvent(sync.event, minutes = 160), band.next)
        assertFalse(band.isEmpty)
    }

    @Test
    fun betweenEvents_afterTheLastOne_andAtItsEnd_noneIsOn() {
        val callBack = event("Call back", at(12))

        val between = band(at(12, 30), standup, sync, callBack)
        assertNull("The phone doesn't know when Call back ends", between.current)
        assertEquals("Sync", between.next?.event?.title)
        assertEquals(NowAndNext(hasEvents = true), band(at(18), standup, sync))
        assertNull("An event ends at its end time", band(at(9, 30), standup).current)
        assertEquals("And is on from its start", "Standup", band(at(9), standup).current?.event?.title)
        assertNull(band(at(9)).next)
    }

    @Test
    fun withNoEventOn_nowIsTheTopTaskOfFocus() {
        assertSame(slides, band(at(12), standup, sync, focus = listOf(slides, budget)).task)
        assertSame(slides, band(at(12), focus = listOf(slides, budget)).task)
        assertNull(band(at(12), standup).task)
    }

    @Test
    fun theBandIsEmpty_onlyWithNoEventAndNoTask() {
        assertTrue(band(at(12)).isEmpty)
        assertFalse(band(at(12), allDay).isEmpty)
        assertFalse(band(at(12), focus = listOf(slides)).isEmpty)
    }

    @Test
    fun suggestedNext_isTheFirstThatNowDoesNotShow() {
        val ofSlides = PlannerSuggestion.OfTask(slides, "Due today.")
        val ofBudget = PlannerSuggestion.OfTask(budget, "Due today.")
        val ofProject = PlannerSuggestion.OfProject("slides", "Review slides", "")
        fun suggested(vararg events: TodaysEvent, from: List<PlannerSuggestion>) =
            band(at(13, 20), *events, focus = listOf(slides), suggestions = from).suggestion

        assertEquals(ofBudget, suggested(from = listOf(ofSlides, ofSlides, ofBudget)))
        assertEquals("Now shows the event", ofSlides, suggested(review, from = listOf(ofSlides, ofBudget)))
        assertEquals(ofProject, suggested(from = listOf(ofSlides, ofProject)))
        assertNull(suggested(from = listOf(ofSlides)))
        assertNull(suggested(from = emptyList()))
    }

    @Test
    fun theEventAfterTheNext_comesWithIt() {
        val dinner = event("Dinner", at(19))

        assertEquals(NextEvent(review.event, 30, later = sync.event), band(at(12, 30), standup, review, sync, dinner).next)
        assertEquals(NextEvent(dinner.event, 30), band(at(18, 30), standup, review, sync, dinner).next)
    }

    @Test
    fun theTimeLeft_isInHoursAndMinutes_asAiMultiSaysIt() {
        val said = listOf(0, 1, 45, 60, 61, 110, 120, 1439).associateWith { shortDuration(it) to spokenDuration(it) }

        assertEquals(
            mapOf(
                0 to ("0 min" to "0 minutes"),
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
    fun theTimeLeft_isToTheNearestMinute() {
        fun minutesAt(second: Int) = band(at(15, 11).plusSeconds(second.toLong()), sync).next?.minutes

        assertEquals(listOf(49, 49, 48, 48), listOf(0, 30, 31, 59).map(::minutesAt))
    }

    @Test
    fun theTimeLeft_isRight_onADayWhenTheClocksChange() {
        val newYork = ZoneId.of("America/New_York")
        val early = EventDays(listOf(Event(1, "Flight", "", "Every Sunday", startTime = LocalTime.of(3, 30))))
        fun minutesAtOne(day: LocalDate): Int? {
            val now = day.atTime(1, 0).atZone(newYork)
            return nowAndNext(early.today(now), emptyList(), emptyList(), now).next?.minutes
        }

        assertEquals("From 2:00 to 3:00 the clocks skip an hour", 90, minutesAtOne(LocalDate.of(2027, 3, 14)))
        assertEquals("From 2:00 back to 1:00 they repeat one", 210, minutesAtOne(LocalDate.of(2027, 11, 7)))
        assertEquals(150, minutesAtOne(LocalDate.of(2027, 11, 14)))
    }

    @Test
    fun theTopTasksDate_isInAiMultisWords() {
        fun due(days: Long) = topTaskDue(today.plusDays(days), today, Locale.US).let { it.text to (it.tone == DueTone.OVERDUE) }

        assertEquals(
            listOf("3 days late" to true, "Yesterday" to true, "Today" to false, "Tomorrow" to false, "Thu" to false, "Mon" to false),
            listOf(-3L, -1L, 0L, 1L, 2L, 6L).map(::due),
        )
        assertEquals("Oct 27" to false, due(7))
        assertEquals("Oct 30" to false, due(10))
        assertEquals("Without the year", "Jan 2" to false, due(74))
    }

    @Test
    fun theBand_saysWhenAnEventEndsOrStarts() {
        // The spaces that no line breaks at are written _ here.
        fun String.shown() = replace('\u00A0', '_')
        val current = checkNotNull(band(at(13, 20), review).current)
        val next = checkNotNull(band(at(14, 10), sync).next)

        assertEquals("40_min_left_· until_2:00_PM", underWayDetails(current, is24Hour = false, Locale.US).shown())
        assertEquals("40_min_left_· until_14:00", underWayDetails(current, is24Hour = true, Locale.US).shown())
        assertEquals("4:00_PM_· in_1_h_50_min", nextDetails(next, is24Hour = false, Locale.US).shown())
        assertEquals("16:00_· in_1_h_50_min", nextDetails(next, is24Hour = true, Locale.US).shown())
    }

    @Test
    fun talkBack_readsEachPartWhole() {
        val current = checkNotNull(band(at(13, 20), review).current)
        val next = checkNotNull(band(at(14, 10), sync).next)
        fun top(due: LocalDate?) = topTaskDescription(slides.copy(dueDate = due), today, Locale.US)

        assertEquals("Now, Review, 40 minutes left, until 2:00 PM", underWayDescription(current, is24Hour = false, Locale.US))
        assertEquals("Next, in 1 hour 50 minutes, Sync, 4:00 PM", nextDescription(next, is24Hour = false, Locale.US))
        assertEquals("Now, Draft slides, top of your list", top(due = null))
        assertEquals("Now, Draft slides, top of your list, due today", top(due = today))
        assertEquals("Now, Draft slides, top of your list, due 3 days ago", top(due = today.minusDays(3)))
        assertEquals("Now, Draft slides, top of your list, due Friday, October 30", top(due = today.plusDays(10)))
    }
}

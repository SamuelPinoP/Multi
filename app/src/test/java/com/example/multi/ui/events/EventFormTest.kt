package com.example.multi.ui.events

import com.example.multi.Event
import com.example.multi.ui.voice.EventPrefill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** The new-event form and the event dialog, as their boxes keep them (#757), and the date they give an event. */
class EventFormTest {

    private val filled = EventForm(
        title = "Dentist",
        description = "Check-up",
        address = "Main St 4",
        date = "2026-12-20",
        dateNote = "Saturday is the 19th: check the date",
        repeat = "Every other",
        days = listOf(false, true, false, false, true, false, false),
        reminder = 9 to 5,
    )

    @Test
    fun everyField_comesBackFromWhatTheBoxKeeps() {
        assertEquals(filled, EventForm.of(filled.fields()))
        assertEquals(EventForm(), EventForm.of(EventForm().fields()))
        assertEquals(EventForm(reminder = 0 to 0), EventForm.of(EventForm(reminder = 0 to 0).fields()))
    }

    @Test
    fun whatCantBeRead_isLeftEmpty() {
        val form = EventForm.of(
            mapOf(
                "title" to "Dentist",
                "repeat" to "Sometimes",
                "days" to "0101",
                "reminder" to "25:00",
                "colour" to "red",
            ),
        )

        assertEquals(EventForm(title = "Dentist"), form)
        assertEquals(EventForm(), EventForm.of(emptyMap()))
        assertNull(EventForm.of(mapOf("reminder" to "9")).reminder)
        assertNull(EventForm.of(mapOf("reminder" to "nine:five")).reminder)
    }

    @Test
    fun theDate_isTheWeekdaysChecked_orElseTheDayPicked() {
        assertEquals("Every other Monday and Thursday", filled.shownDate)
        assertEquals("Monday and Thursday", filled.copy(repeat = null).shownDate)
        assertEquals("Every Sunday", EventForm(repeat = "Every").withDay(0, true).shownDate)
        assertEquals(
            "Monday, Wednesday and Friday",
            EventForm().withDay(1, true).withDay(3, true).withDay(5, true).shownDate,
        )
        assertEquals("2026-12-20", filled.copy(days = List(7) { false }).shownDate)
        assertEquals("2026-12-20", filled.withDay(1, false).withDay(4, false).shownDate)
        assertNull(EventForm().shownDate)
    }

    @Test
    fun anEvent_opensItsDialogAsItIsSaved() {
        val event = Event(id = 7, title = "Dentist", description = "Check-up", date = "Every Monday", address = null)

        assertEquals(EventForm(title = "Dentist", description = "Check-up", date = "Every Monday"), EventForm.of(event))
        assertEquals("Every Monday", EventForm.of(event).shownDate)
    }

    @Test
    fun aSpokenRequest_fillsInTheNewEventForm() {
        val prefill = EventPrefill(
            title = "Camping trip",
            description = "With Ana",
            date = LocalDate.of(2026, 12, 12),
            reminder = LocalTime.of(17, 30),
            dateNote = "Saturday is the 12th",
        )

        assertEquals(
            EventForm(
                title = "Camping trip",
                description = "With Ana",
                date = "2026-12-12",
                dateNote = "Saturday is the 12th",
                reminder = 17 to 30,
            ),
            EventForm.of(prefill),
        )
    }

    @Test
    fun theNewEventForm_opensWithItsDraft_andASpokenRequestStartsItOver() {
        val kept = filled.fields()

        // The Events part of the home screen's wheel opens the form with nothing said.
        assertEquals(filled, EventForm.opening(EventPrefill(), kept, date = null))
        assertEquals(filled, EventForm.opening(null, kept, date = null))
        assertEquals(EventForm(title = "Camping trip"), EventForm.opening(EventPrefill(title = "Camping trip"), kept, date = null))
        // A day picked on a calendar before the form opened.
        assertEquals(
            filled.copy(date = "2026-12-24", dateNote = null),
            EventForm.opening(null, kept, date = "2026-12-24"),
        )
    }

    @Test
    fun theEventBoxes_sayWhichEventTheyEdit() {
        assertEquals("event:7", eventBox(7))
        assertEquals(7L, eventIdOf(eventBox(7)))
        assertNull(eventIdOf(NEW_EVENT_BOX))
        assertNull(eventIdOf("goal:7"))
    }
}

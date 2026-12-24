package com.example.multi.ui.events

import com.example.multi.Event
import com.example.multi.ui.voice.EventPrefill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** What the event sheet shows, as its box keeps it (#757), and the event it makes (#761). */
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
        startTime = LocalTime.of(9, 30),
    )

    /** These weekdays checked, where Sunday is 0. */
    private fun weekdays(vararg checked: Int): List<Boolean> = List(7) { it in checked }

    @Test
    fun everyField_comesBackFromWhatTheBoxKeeps() {
        assertEquals(filled, EventForm.of(filled.fields()))
        assertEquals(EventForm(), EventForm.of(EventForm().fields()))
        assertEquals(EventForm(reminder = 0 to 0), EventForm.of(EventForm(reminder = 0 to 0).fields()))
        assertEquals(EventForm(startTime = LocalTime.MIDNIGHT), EventForm.of(EventForm(startTime = LocalTime.MIDNIGHT).fields()))
    }

    @Test
    fun whatCantBeRead_isLeftEmpty() {
        val form = EventForm.of(
            mapOf(
                "title" to "Dentist",
                "repeat" to "Sometimes",
                "days" to "0101",
                "reminder" to "25:00",
                "startTime" to "24:00",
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
        assertEquals("Every Sunday", filled.repeating(weekdays(0), everyOther = false).shownDate)
        assertEquals("Monday, Wednesday and Friday", EventForm(days = weekdays(1, 3, 5)).shownDate)
        assertEquals("2026-12-20", filled.copy(days = List(7) { false }).shownDate)
        assertEquals("2026-12-21", filled.on(LocalDate.of(2026, 12, 21)).shownDate)
        assertNull(EventForm().shownDate)
    }

    @Test
    fun aDayOrWeekdaysPicked_takeThePlaceOfTheOther_andOfTheNoteToCheckTheDate() {
        val once = filled.on(LocalDate.of(2026, 12, 21))
        assertEquals(EventForm("Dentist", "Check-up", "Main St 4", date = "2026-12-21", reminder = 9 to 5, startTime = LocalTime.of(9, 30)), once)
        assertFalse(once.repeats)

        val weekly = once.copy(dateNote = "Check").repeating(weekdays(1, 4), everyOther = true)
        assertEquals("Every other Monday and Thursday", weekly.shownDate)
        assertNull(weekly.dateNote)
        assertTrue(weekly.repeats && weekly.isEveryOther)
    }

    @Test
    fun anEvent_opensItsSheetAsItIsSaved() {
        val event = Event(
            id = 7, title = "Dentist", description = "Check-up", date = "2026-12-20", address = "Main St 4",
            notificationHour = 9, notificationMinute = 5, notificationEnabled = true, startTime = LocalTime.of(9, 30),
        )
        assertEquals(
            EventForm("Dentist", "Check-up", "Main St 4", date = "2026-12-20", reminder = 9 to 5, startTime = LocalTime.of(9, 30)),
            EventForm.of(event),
        )
        assertEquals(EventForm(title = "Party"), EventForm.of(Event(title = "Party", description = "")))

        // Turned off, with its time left over from before.
        assertNull(EventForm.of(event.copy(notificationEnabled = false)).reminder)
    }

    @Test
    fun anEventThatRepeats_opensWithItsWeekdaysChecked() {
        fun opened(date: String) = EventForm.of(Event(title = "Yoga", description = "", date = date))

        assertEquals(EventForm("Yoga", repeat = "Every", days = weekdays(1)), opened("Every Monday"))
        assertEquals(EventForm("Yoga", repeat = "Every other", days = weekdays(1, 4)), opened("Every other Monday and Thursday"))
        assertEquals(EventForm("Yoga", repeat = "Every", days = weekdays(0, 1, 6)), opened("Every Sunday, Monday and Saturday"))
        // As a form without "Every" saved them.
        assertEquals(EventForm("Yoga", days = weekdays(1)), opened("Monday"))
    }

    @Test
    fun aDateInOtherWords_staysAsItIs() {
        listOf("every mon", "Every Monday, Tuesday", "Every Thursday and Monday", "Soon", "").forEach { words ->
            val event = Event(title = "Yoga", description = "", date = words)
            assertEquals(words, EventForm.of(event).date)
            assertEquals(event.copy(title = "Pilates"), EventForm.of(event).copy(title = "Pilates").applyTo(event))
        }
    }

    @Test
    fun theSheet_givesItsEvent_whatItSays_andLeavesTheRest() {
        val event = Event(id = 7, title = " Dentist ", description = "Check-up\n", date = "2026-12-20", address = "  ")

        // What the person didn't touch is saved as it was, spaces and all.
        assertEquals(event, EventForm.of(event).applyTo(event))
        assertEquals(event.copy(title = "Doctor"), EventForm.of(event).copy(title = " Doctor ").applyTo(event))
        assertEquals(
            event.copy(description = "", address = "Oak Ave 1", date = "Every Monday"),
            EventForm.of(event).copy(description = " ", address = " Oak Ave 1 ").repeating(weekdays(1), everyOther = false).applyTo(event),
        )
        assertNull(EventForm.of(event).copy(address = "").applyTo(event).address)
    }

    @Test
    fun theSheetsReminder_isSetOnTheEvent_orTakenOff() {
        val event = Event(id = 7, title = "Dentist", description = "", notificationHour = 9, notificationMinute = 5, notificationEnabled = true)

        assertEquals(LocalTime.of(18, 0), EventForm.of(event).copy(reminder = 18 to 0).applyTo(event).reminderTime)
        assertEquals(
            event.copy(notificationHour = null, notificationMinute = null, notificationEnabled = false),
            EventForm.of(event).copy(reminder = null).applyTo(event),
        )
        // One that's off, with a time left over, isn't changed by another change.
        val off = event.copy(notificationEnabled = false)
        assertEquals(off.copy(title = "Doctor"), EventForm.of(off).copy(title = "Doctor").applyTo(off))
    }

    @Test
    fun theSheetsStartTime_isSetOnTheEvent_orCleared_withoutMovingItsReminder() {
        val event = Event(id = 7, title = "Dentist", description = "", notificationHour = 9, notificationMinute = 5, notificationEnabled = true)

        val timed = EventForm.of(event).copy(startTime = LocalTime.of(9, 30)).applyTo(event)
        assertEquals(event.copy(startTime = LocalTime.of(9, 30)), timed)
        assertEquals(event, EventForm.of(timed).copy(startTime = null).applyTo(timed))
    }

    @Test
    fun anEvent_needsATitle() {
        assertFalse(EventForm(description = "With Ana").canSave)
        assertFalse(EventForm(title = "  ").canSave)
        assertTrue(EventForm(title = "Camping").canSave)
    }

    @Test
    fun aSpokenRequest_fillsInTheSheet() {
        val prefill = EventPrefill(
            title = "Camping trip",
            description = "With Ana",
            date = LocalDate.of(2026, 12, 12),
            reminder = LocalTime.of(17, 30),
            dateNote = "Saturday is the 12th",
            startTime = LocalTime.of(18, 0),
        )

        assertEquals(
            EventForm(
                title = "Camping trip",
                description = "With Ana",
                date = "2026-12-12",
                dateNote = "Saturday is the 12th",
                reminder = 17 to 30,
                startTime = LocalTime.of(18, 0),
            ),
            EventForm.of(prefill),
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

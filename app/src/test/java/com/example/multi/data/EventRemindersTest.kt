package com.example.multi.data

import com.example.multi.Event
import com.example.multi.testutil.FakeEventReminders
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class EventRemindersTest {

    @Test
    fun rescheduleAll_afterAReboot_schedulesEveryEventThatHasAReminder() {
        val reminders = FakeEventReminders()
        val dentist = Event(id = 1, title = "Dentist", description = "").apply { setNotificationTime(9, 30) }
        val gym = Event(id = 2, title = "Gym", description = "")
        val switchedOff = Event(
            id = 3,
            title = "Call",
            description = "",
            notificationHour = 8,
            notificationMinute = 0,
            notificationEnabled = false,
        )

        reminders.rescheduleAll(listOf(dentist, gym, switchedOff))

        assertEquals(mapOf(1L to dentist), reminders.scheduled)
    }

    /** Android would ring for each of them at once, every time the phone restarts. */
    @Test
    fun rescheduleAll_passesOverTheDaysThatAreOver() {
        val reminders = FakeEventReminders()
        fun event(id: Long, date: String?) = Event(id = id, title = "$id", description = "", date = date).apply { setNotificationTime(9, 30) }
        val events = listOf(event(1, "2026-01-02"), event(2, "2027-01-01"), event(3, "2027-01-02"), event(4, "2027-01-03"), event(5, "Every Monday"), event(6, null))

        reminders.rescheduleAll(events, LocalDate.of(2027, 1, 2))

        assertEquals("Today's still rings: the phone may have been off at its time", setOf(3L, 4L, 5L, 6L), reminders.scheduled.keys)
    }
}

package com.example.multi.data

import com.example.multi.Event
import com.example.multi.testutil.FakeEventReminders
import org.junit.Assert.assertEquals
import org.junit.Test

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
}

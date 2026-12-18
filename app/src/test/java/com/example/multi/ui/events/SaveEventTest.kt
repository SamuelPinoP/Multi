package com.example.multi.ui.events

import com.example.multi.Event
import com.example.multi.data.EventReminders
import com.example.multi.testutil.FakeEventReminders
import com.example.multi.testutil.FakeEventsRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** Saving an event with its reminder: a new one, and the changes to one (#771). It's noon on Monday, December 7, 2026. */
class SaveEventTest {

    private val now = LocalDateTime.of(2026, 12, 7, 12, 0)
    private val dentist = Event(
        id = 1,
        title = "Dentist",
        description = "Check-up",
        date = "2026-12-20",
        address = "Main St 4",
        notificationHour = 9,
        notificationMinute = 30,
        notificationEnabled = true,
    )
    private val events = FakeEventsRepository(listOf(dentist))
    private val reminders = FakeEventReminders().apply { schedule(dentist) }

    private val saved: Event get() = events.currentEvents.single()

    private fun Event.at(hour: Int, minute: Int) = copy().apply { setNotificationTime(hour, minute) }

    private fun Event.withoutReminder() = copy(notificationHour = null, notificationMinute = null, notificationEnabled = false)

    private suspend fun update(event: Event, from: Event = dentist) = updateEvent(event, from, events, reminders, now)

    /** Saves [event] in the place of the dentist, with its reminder set. */
    private suspend fun given(event: Event): Event {
        events.update(event, from = dentist)
        reminders.scheduled.clear()
        reminders.schedule(event)
        return event
    }

    // A new event

    @Test
    fun create_withoutAReminder_savesTheEvent_andSetsNothing() = runTest {
        val none = FakeEventsRepository()
        reminders.exactAlarmsAllowed = false // Which it doesn't need.

        val result = createEvent(dentist.withoutReminder(), none, reminders)

        assertEquals(SaveEventResult.Saved(none.currentEvents.single()), result)
        assertEquals(setOf(dentist.id), reminders.scheduled.keys)
    }

    @Test
    fun create_withAReminder_savesTheEvent_andSetsIt() = runTest {
        val none = FakeEventsRepository()
        reminders.scheduled.clear()

        val result = createEvent(dentist, none, reminders)

        val created = none.currentEvents.single()
        assertEquals(SaveEventResult.Saved(created), result)
        assertEquals(mapOf(created.id to created), reminders.scheduled)
    }

    @Test
    fun create_whenTheReminderCantBeSet_doesntKeepTheEvent() = runTest {
        val none = FakeEventsRepository()
        reminders.scheduleSucceeds = false

        assertEquals(SaveEventResult.ReminderFailed, createEvent(dentist, none, reminders))

        assertTrue(none.currentEvents.isEmpty())
        assertEquals(listOf(1L), reminders.cancelled)
    }

    @Test
    fun create_withAReminder_withoutTheAlarmPermission_savesNothing() = runTest {
        val none = FakeEventsRepository()
        reminders.exactAlarmsAllowed = false

        assertEquals(SaveEventResult.ExactAlarmPermissionNeeded, createEvent(dentist, none, reminders))

        assertTrue(none.currentEvents.isEmpty())
    }

    // Its changes (#771)

    @Test
    fun aNewDay_movesTheReminder() = runTest {
        val moved = dentist.copy(date = "2026-12-21")

        assertEquals(SaveEventResult.Saved(moved), update(moved))

        assertEquals(moved, saved)
        assertEquals("The old alarm is cancelled", listOf(1L), reminders.cancelled)
        assertEquals("The new one is for the new day", mapOf(1L to moved), reminders.scheduled)
    }

    @Test
    fun newWords_areInTheReminder() = runTest {
        val renamed = dentist.copy(title = "Dr. Ruiz", description = "Bring the card")

        update(renamed)

        assertEquals(mapOf(1L to renamed), reminders.scheduled)
    }

    @Test
    fun otherWeekdays_cancelTheOldOnesAlarms_andSetTheirs() = runTest {
        val weekly = given(dentist.copy(date = "Every Monday and Thursday"))
        val cancelled = mutableListOf<Event>()
        val recording = object : EventReminders by reminders {
            override fun cancel(event: Event) {
                cancelled += event
                reminders.cancel(event)
            }
        }

        val fridays = weekly.copy(date = "Every Friday")
        updateEvent(fridays, weekly, events, recording, now)

        assertEquals("By the days they were set for", listOf(weekly), cancelled)
        assertEquals(mapOf(1L to fridays), reminders.scheduled)
    }

    @Test
    fun anotherTime_movesTheReminder() = runTest {
        val earlier = dentist.at(8, 0)

        update(earlier)

        assertEquals(earlier, saved)
        assertEquals(mapOf(1L to earlier), reminders.scheduled)
    }

    @Test
    fun aReminderTurnedOff_isCancelled() = runTest {
        update(dentist.withoutReminder())

        assertEquals(dentist.withoutReminder(), saved)
        assertTrue(reminders.scheduled.isEmpty())
    }

    @Test
    fun aReminderTurnedOn_isSet() = runTest {
        val without = given(dentist.withoutReminder())

        update(without.at(9, 30), from = without)

        assertEquals(mapOf(1L to dentist), reminders.scheduled)
    }

    @Test
    fun aChangeTheReminderDoesntSay_leavesItAlone() = runTest {
        reminders.exactAlarmsAllowed = false

        val moved = dentist.copy(address = "Oak Ave 1")
        assertEquals(SaveEventResult.Saved(moved), update(moved))

        assertTrue(reminders.cancelled.isEmpty())
        assertEquals(mapOf(1L to dentist), reminders.scheduled)
    }

    @Test
    fun anEventWithoutAReminder_setsNone() = runTest {
        val without = given(dentist.withoutReminder())
        reminders.exactAlarmsAllowed = false

        val moved = without.copy(title = "Dr. Ruiz", date = "2026-12-21")
        assertEquals(SaveEventResult.Saved(moved), update(moved, from = without))

        assertTrue(reminders.scheduled.isEmpty())
        assertTrue(reminders.cancelled.isEmpty())
    }

    @Test
    fun aReminderThatWouldHavePassed_isNotSet() = runTest {
        // Android rings an alarm set in the past at once.
        val thisMorning = dentist.copy(date = "2026-12-07")
        reminders.exactAlarmsAllowed = false

        assertEquals(SaveEventResult.Saved(thisMorning), update(thisMorning))

        assertEquals(listOf(1L), reminders.cancelled)
        assertTrue(reminders.scheduled.isEmpty())
    }

    @Test
    fun aReminderLaterToday_isSet() = runTest {
        val thisAfternoon = dentist.copy(date = "2026-12-07").at(12, 1)

        update(thisAfternoon)

        assertEquals(mapOf(1L to thisAfternoon), reminders.scheduled)
    }

    @Test
    fun aReminderThatCantBeSet_leavesTheEventAndItsOldReminder() = runTest {
        val refusing = object : EventReminders by reminders {
            override fun schedule(event: Event) = event.date == dentist.date && reminders.schedule(event)
        }

        val result = updateEvent(dentist.copy(title = "Dr. Ruiz", date = "2026-12-21"), dentist, events, refusing, now)

        assertEquals(SaveEventResult.ReminderFailed, result)
        assertEquals(dentist, saved)
        assertEquals(mapOf(1L to dentist), reminders.scheduled)
    }

    @Test
    fun withoutTheAlarmPermission_aChangeToTheReminder_savesNothing() = runTest {
        reminders.exactAlarmsAllowed = false

        assertEquals(SaveEventResult.ExactAlarmPermissionNeeded, update(dentist.copy(date = "2026-12-21")))

        assertEquals(dentist, saved)
        assertEquals(mapOf(1L to dentist), reminders.scheduled)
    }

    @Test
    fun theReminder_isForTheEventAsItIsSaved_withWhatSyncChanged() = runTest {
        events.update(dentist.copy(date = "2026-12-24"), from = dentist) // As sync writes it.

        val result = update(dentist.copy(title = "Dr. Ruiz"))

        val merged = dentist.copy(title = "Dr. Ruiz", date = "2026-12-24")
        assertEquals(SaveEventResult.Saved(merged), result)
        assertEquals(mapOf(1L to merged), reminders.scheduled)
    }
}

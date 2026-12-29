package com.example.multi.data

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.example.multi.Event
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlarmManager
import java.util.Calendar

/** The reminders the app really sets, checked against Robolectric's AlarmManager. */
@RunWith(RobolectricTestRunner::class)
class AlarmEventRemindersTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
    private val reminders = AlarmEventReminders(context)
    private val week = 7L * 24 * 60 * 60 * 1000

    private fun dentist(date: String) =
        Event(id = 7, title = "Dentist", description = "Check-up", date = date).apply { setNotificationTime(9, 30) }

    @Before
    fun setUp() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    @Test
    fun schedule_setsAnAlarmOnTheEventsDayAndTime_andCancelRemovesIt() {
        val event = dentist("2099-01-15")

        assertTrue(reminders.schedule(event))

        val expected = Calendar.getInstance().apply {
            set(2099, Calendar.JANUARY, 15, 9, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        assertEquals(listOf(expected), alarms.scheduledAlarms.map { it.triggerAtMs })

        reminders.cancel(event)

        assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    @Test
    fun schedule_aWeeklyEvent_setsAWeeklyAlarmForEachDay_andCancelRemovesThem() {
        val event = dentist("Every Monday and Wednesday")

        assertTrue(reminders.schedule(event))

        assertEquals(listOf(week, week), alarms.scheduledAlarms.map { it.intervalMs })

        reminders.cancel(event)

        assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    @Test
    fun schedule_anEventWithoutAReminderTime_setsNothing() {
        assertFalse(reminders.schedule(Event(id = 7, title = "Gym", description = "", date = "2099-01-15")))

        assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    /** Someone logs out (#909). */
    @Test
    fun clearShown_takesAwayTheRemindersThatShow_andNoOtherNotification() {
        val notifications = context.getSystemService(NotificationManager::class.java)
        fun show(id: Int, category: String) = notifications.notify(
            id, NotificationCompat.Builder(context, "test").setSmallIcon(android.R.drawable.ic_dialog_info).setCategory(category).build(),
        )
        show(1, NotificationCompat.CATEGORY_EVENT)
        show(2, NotificationCompat.CATEGORY_EVENT)
        show(3, NotificationCompat.CATEGORY_REMINDER)

        reminders.clearShown()

        assertEquals(listOf(3), notifications.activeNotifications.map { it.id })
    }

    @Test
    fun withoutTheAlarmPermission_nothingCanBeScheduled() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)

        assertFalse(reminders.canScheduleExactAlarms())
        assertFalse(reminders.schedule(dentist("2099-01-15")))
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }
}

package com.example.multi.data

import android.app.AlarmManager
import android.content.Context
import android.os.Build
import com.example.multi.Event
import com.example.multi.cancelEventNotification
import com.example.multi.scheduleEventNotification

/**
 * Schedules and cancels events' reminder notifications.
 *
 * An interface so the ViewModels can be tested on the JVM with a fake instead
 * of Android's AlarmManager.
 */
interface EventReminders {

    /**
     * False when Android 12 or newer needs the "Alarms & reminders" permission
     * before a reminder can be scheduled.
     */
    fun canScheduleExactAlarms(): Boolean

    /**
     * Schedules [event]'s reminder, replacing any earlier one. Returns false if
     * nothing was scheduled, for example because [event] has no reminder time.
     */
    fun schedule(event: Event): Boolean

    /** Cancels [event]'s reminder, if it has one. */
    fun cancel(event: Event)
}

/** Schedules the reminders again after a reboot, which clears every alarm. */
fun EventReminders.rescheduleAll(events: List<Event>) {
    events.filter { it.hasValidNotificationTime() }.forEach { schedule(it) }
}

/** [EventReminders] backed by AlarmManager, through `NotificationScheduler.kt`. */
class AlarmEventReminders(private val context: Context) : EventReminders {

    override fun canScheduleExactAlarms(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return alarmManager.canScheduleExactAlarms()
    }

    override fun schedule(event: Event): Boolean = scheduleEventNotification(context, event)

    override fun cancel(event: Event) = cancelEventNotification(context, event)
}

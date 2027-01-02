package com.example.multi.data

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import com.example.multi.Event
import com.example.multi.cancelEventNotification
import com.example.multi.scheduleEventNotification
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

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

    /** Takes away the reminders that show now, as notifications. */
    fun clearShown()
}

/** Whether [Event]'s reminder can't ring any more at [now], in epoch milliseconds. One that repeats or has no day always can. */
internal fun Event.isReminderPast(now: Long): Boolean {
    val day = day ?: return false
    val time = LocalTime.of(checkNotNull(notificationHour), checkNotNull(notificationMinute))
    return day.atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() <= now
}

/** The day of an event that is on only one. */
private val Event.day: LocalDate? get() = date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

/**
 * Schedules the reminders again after a reboot, which clears every alarm. One whose time has passed rings at once, since the
 * phone may have been off then, but only [today]: those of the days before would all ring at each reboot.
 */
fun EventReminders.rescheduleAll(events: List<Event>, today: LocalDate = LocalDate.now()) {
    events.filter { it.hasValidNotificationTime() && it.day?.isBefore(today) != true }.forEach { schedule(it) }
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

    override fun clearShown() {
        val notifications = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notifications.activeNotifications.filter { it.notification.category == Notification.CATEGORY_EVENT }
            .forEach { notifications.cancel(it.tag, it.id) }
    }
}

package com.example.multi

import java.time.LocalTime

/**
 * Model representing a single event entry with an optional date, start time and notification time.
 *
 * @property startTime when it starts on each of its days (#769), or null for all day. Its reminder has a time of its own.
 */
data class Event(
    var id: Long = 0L,
    var title: String,
    var description: String,
    var date: String? = null,
    var address: String? = null,
    var notificationHour: Int? = null,  // Hour for notification (0-23)
    var notificationMinute: Int? = null, // Minute for notification (0-59)
    var notificationEnabled: Boolean = false, // Whether notification is enabled for this event
    val startTime: LocalTime? = null,
) {
    /** When the event reminds the person of it, or null when it doesn't. */
    val reminderTime: LocalTime?
        get() = if (hasValidNotificationTime()) LocalTime.of(notificationHour!!, notificationMinute!!) else null

    /**
     * Sets the notification time for this event.
     * @param hour Hour in 24-hour format (0-23)
     * @param minute Minute (0-59)
     */
    fun setNotificationTime(hour: Int, minute: Int) {
        notificationHour = hour
        notificationMinute = minute
        notificationEnabled = true
    }

    /**
     * Checks if this event has a valid notification time set.
     * @return true if notification is enabled and time is valid
     */
    fun hasValidNotificationTime(): Boolean {
        return notificationEnabled &&
                notificationHour != null &&
                notificationMinute != null &&
                notificationHour in 0..23 &&
                notificationMinute in 0..59
    }
}


package com.example.multi.ui.events

import com.example.multi.Event
import com.example.multi.TrashedEvent
import com.example.multi.data.EventReminders
import com.example.multi.data.EventsRepository
import com.example.multi.util.EventDate
import java.time.LocalDateTime

/** How saving an event went. */
sealed interface SaveEventResult {
    /** Saved, as [event], and its reminder is set if it has one. */
    data class Saved(val event: Event) : SaveEventResult

    /** The reminder couldn't be set, so nothing was saved. */
    data object ReminderFailed : SaveEventResult

    /** Android 12 or newer needs the "Alarms & reminders" permission before an event with a reminder is saved. */
    data object ExactAlarmPermissionNeeded : SaveEventResult
}

/** What the person is told when an event's reminder can't be set. */
internal const val REMINDER_FAILED = "Couldn't set the event's reminder, so it wasn't saved"

/**
 * Saves the new [event] in [repository]. When it has a reminder time, its
 * reminder is scheduled with [reminders] too, and the event is kept only if
 * that works. The event sheet and the AI bar (#759) save events this way.
 */
suspend fun createEvent(event: Event, repository: EventsRepository, reminders: EventReminders): SaveEventResult {
    val withReminder = event.notificationEnabled
    if (withReminder && !reminders.canScheduleExactAlarms()) {
        return SaveEventResult.ExactAlarmPermissionNeeded
    }
    val saved = event.copy(id = repository.insert(event))
    if (!withReminder || reminders.schedule(saved)) {
        return SaveEventResult.Saved(saved)
    }
    reminders.cancel(saved)
    repository.delete(saved)
    return SaveEventResult.ReminderFailed
}

/**
 * Saves what the person changed in [event], which they opened as [from], and
 * returns it as it is saved, with what sync changed meanwhile. Its reminder
 * follows (#771): when its time, the event's date or its words changed, the
 * old one is cancelled and a new one is set, unless it would have gone off
 * before [now]. When it can't be set, the change isn't kept.
 */
suspend fun updateEvent(
    event: Event,
    from: Event,
    repository: EventsRepository,
    reminders: EventReminders,
    now: LocalDateTime,
): SaveEventResult {
    if (!event.remindsLike(from) && event.remindsAfter(now) && !reminders.canScheduleExactAlarms()) {
        return SaveEventResult.ExactAlarmPermissionNeeded
    }
    repository.update(event, from = from)
    val saved = repository.getEvents().firstOrNull { it.id == event.id } ?: return SaveEventResult.Saved(event)
    if (saved.remindsLike(from)) return SaveEventResult.Saved(saved)
    // The old one by its own date: a reminder that repeats is found by the weekdays it was set for.
    reminders.cancel(from)
    if (!saved.remindsAfter(now) || reminders.schedule(saved)) return SaveEventResult.Saved(saved)
    repository.update(from, from = event)
    if (from.remindsAfter(now)) reminders.schedule(from)
    return SaveEventResult.ReminderFailed
}

/** Whether this event's reminder goes off when [other]'s does and says the same, or neither has one. */
private fun Event.remindsLike(other: Event): Boolean =
    reminderTime == other.reminderTime &&
        (reminderTime == null || (date == other.date && title == other.title && description == other.description))

/** Whether this event has a reminder that still goes off after [now]: one for a single day doesn't once it has passed. */
private fun Event.remindsAfter(now: LocalDateTime): Boolean {
    val time = reminderTime ?: return false
    val day = EventDate.of(date) as? EventDate.OneDay ?: return true
    return day.day.atTime(time).isAfter(now)
}

/**
 * Puts [event] back from the trash and sets its reminder again, and returns it
 * as it is back, or null if it wasn't in the trash any more. If the reminder
 * can't be set, the event comes back without one, since a saved reminder time
 * always means a reminder is set.
 */
suspend fun restoreEvent(event: TrashedEvent, repository: EventsRepository, reminders: EventReminders): Event? {
    val restored = repository.restore(event) ?: return null
    if (!restored.hasValidNotificationTime() || reminders.schedule(restored)) return restored
    val withoutReminder = restored.copy(notificationHour = null, notificationMinute = null, notificationEnabled = false)
    repository.update(withoutReminder, from = restored)
    return withoutReminder
}

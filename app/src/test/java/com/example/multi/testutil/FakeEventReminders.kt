package com.example.multi.testutil

import com.example.multi.Event
import com.example.multi.data.EventReminders

/** Records reminders instead of setting alarms, for tests on the JVM. */
class FakeEventReminders : EventReminders {

    /** What [canScheduleExactAlarms] answers. */
    var exactAlarmsAllowed = true

    /** When false, [schedule] fails as if AlarmManager refused. */
    var scheduleSucceeds = true

    /** The reminders that are set, by event ID, like the alarms AlarmManager would hold. */
    val scheduled = mutableMapOf<Long, Event>()

    /** The IDs of the events whose reminder was cancelled, in order. */
    val cancelled = mutableListOf<Long>()

    /** How often the ones that show were taken away. */
    var clears = 0

    override fun canScheduleExactAlarms(): Boolean = exactAlarmsAllowed

    override fun schedule(event: Event): Boolean {
        // Like the real scheduler: nothing to set without a saved event and a valid time.
        if (!scheduleSucceeds || event.id == 0L || !event.hasValidNotificationTime()) return false
        scheduled[event.id] = event
        return true
    }

    override fun cancel(event: Event) {
        cancelled += event.id
        scheduled.remove(event.id)
    }

    override fun clearShown() {
        clears++
    }
}

package com.example.multi.util

import android.content.Context
import androidx.core.content.edit
import com.example.multi.ui.calendar.CalendarView

/**
 * Stores and retrieves the Calendar's last view, so that the tab opens on the
 * one the person prefers (#758).
 */
object LastCalendarPreferences {
    private const val PREFS_NAME = "last_calendar_activity"
    private const val KEY_LAST_CALENDAR = "last_calendar_class"

    /**
     * The calendars there were before one tab had them all (#761), by the name
     * of the activity each was before #739: a phone that updates opens the
     * Calendar on the view that took its last calendar's place.
     */
    private val replaced = mapOf(
        "com.example.multi.CalendarMenuActivity" to CalendarView.AGENDA,
        "com.example.multi.CalendarActivity" to CalendarView.MONTH,
        "com.example.multi.KizCalendarActivity" to CalendarView.MONTH,
        "com.example.multi.WeeklyGoalsCalendarActivity" to CalendarView.GOALS,
    )

    /** Saves [view] as the last one. */
    fun setLastView(context: Context, view: CalendarView) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit { putString(KEY_LAST_CALENDAR, view.name) }
    }

    /** The last view, or null when there is none or it no longer exists. */
    fun getLastView(context: Context): CalendarView? {
        val saved = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_LAST_CALENDAR, null)
        return CalendarView.entries.firstOrNull { it.name == saved } ?: replaced[saved]
    }
}

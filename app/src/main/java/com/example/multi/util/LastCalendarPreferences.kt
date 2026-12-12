package com.example.multi.util

import android.content.Context
import androidx.core.content.edit
import com.example.multi.ui.navigation.Screen

/**
 * Stores and retrieves the last calendar screen, so the calendar medallion
 * entry point can jump straight to the user's preferred view.
 */
object LastCalendarPreferences {
    private const val PREFS_NAME = "last_calendar_activity"
    private const val KEY_LAST_CALENDAR = "last_calendar_class"

    /**
     * What each calendar is saved as: the name of the activity it was before
     * #739, so a phone that updates keeps its last calendar.
     */
    private val calendars = mapOf(
        "com.example.multi.CalendarMenuActivity" to Screen.CalendarMenu,
        "com.example.multi.CalendarActivity" to Screen.Calendar,
        "com.example.multi.KizCalendarActivity" to Screen.EventsCalendar,
        "com.example.multi.WeeklyGoalsCalendarActivity" to Screen.GoalsCalendar,
    )

    /** Saves [calendar] as the last one. */
    fun setLastCalendar(context: Context, calendar: Screen) {
        val name = calendars.entries.first { it.value == calendar }.key
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit { putString(KEY_LAST_CALENDAR, name) }
    }

    /** The last calendar, or null when there is none or it no longer exists. */
    fun getLastCalendar(context: Context): Screen? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return calendars[prefs.getString(KEY_LAST_CALENDAR, null)]
    }
}

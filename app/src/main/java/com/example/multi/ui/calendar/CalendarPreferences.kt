package com.example.multi.ui.calendar

import android.content.Context
import androidx.core.content.edit

/** Keeps what the calendar shows, on the phone, in the file that keeps the theme. Tasks show until the person turns them off. */
object CalendarPreferences {
    private const val PREFS_NAME = "settings"
    private const val KEY_TASKS = "calendar_tasks"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Whether the calendar shows tasks on their due day. */
    fun showsTasks(context: Context): Boolean = prefs(context).getBoolean(KEY_TASKS, true)

    fun setShowsTasks(context: Context, show: Boolean) {
        prefs(context).edit { putBoolean(KEY_TASKS, show) }
    }
}

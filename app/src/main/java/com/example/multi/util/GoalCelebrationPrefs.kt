package com.example.multi.util

import android.content.Context
import androidx.core.content.edit
import com.example.multi.startOfWeek
import java.time.LocalDate

/**
 * Stores whether the “weekly celebration” was activated for the *current* week.
 * Weeks start on Sunday to match your WeeklyGoals logic.
 */
object GoalCelebrationPrefs {
    private const val PREFS_NAME = "weekly_goals_prefs"
    private const val KEY_LAST_CELEBRATED_WEEK_START = "last_celebrated_week_start"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** ISO yyyy-MM-dd of the Sunday that starts [today]'s week. */
    private fun weekToken(today: LocalDate): String = startOfWeek(today).toString()

    /** True if the stored Sunday equals [today]'s week's Sunday (i.e., already activated). */
    fun isActive(context: Context, today: LocalDate): Boolean =
        prefs(context).getString(KEY_LAST_CELEBRATED_WEEK_START, null) == weekToken(today)

    /** Mark [today]'s week as “celebration active”. */
    fun activateForCurrentWeek(context: Context, today: LocalDate) {
        prefs(context).edit { putString(KEY_LAST_CELEBRATED_WEEK_START, weekToken(today)) }
    }

    /** Optional: clear the flag (handy for testing). */
    fun clear(context: Context) {
        prefs(context).edit { remove(KEY_LAST_CELEBRATED_WEEK_START) }
    }
}

package com.example.multi.util

import android.content.Context
import androidx.core.content.edit
import com.example.multi.ui.navigation.Screen

/**
 * Keeps the route of the last screen the person was on. The app still always
 * opens on the home screen: reopening on this one is #756.
 */
object LastVisitedPreferences {
    private const val PREFS_NAME = "last_visited_screen"
    private const val KEY_LAST_ROUTE = "last_route"

    /** Saves [screen]'s route, without what a new item there started with. */
    fun setLastVisited(context: Context, screen: Screen) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit { putString(KEY_LAST_ROUTE, screen.route.substringBefore('?')) }
    }

    /** The last screen's route, or null before any was saved. */
    fun getLastRoute(context: Context): String? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_LAST_ROUTE, null)
}

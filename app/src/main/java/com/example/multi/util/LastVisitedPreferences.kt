package com.example.multi.util

import android.content.Context
import androidx.core.content.edit
import com.example.multi.ui.navigation.Screen

/** Keeps the route of the last screen the person was on, for the app to reopen on (#756). */
object LastVisitedPreferences {
    private const val PREFS_NAME = "last_visited_screen"
    private const val KEY_LAST_ROUTE = "last_route"

    private fun preferences(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Saves [screen]'s route, without what a new item there started with. */
    fun setLastVisited(context: Context, screen: Screen) {
        preferences(context).edit { putString(KEY_LAST_ROUTE, screen.route.substringBefore('?')) }
    }

    /** The last screen's route, or null before any was saved. */
    fun getLastRoute(context: Context): String? = preferences(context).getString(KEY_LAST_ROUTE, null)

    /** Forgets the last screen, so the app opens on the home screen next time. */
    fun forget(context: Context) {
        preferences(context).edit(commit = true) { remove(KEY_LAST_ROUTE) }
    }

    /**
     * From now on, the app [forget]s the last screen when it crashes. If a
     * screen can't open, reopening on it would crash the app at every start,
     * and the person couldn't get to the others.
     */
    fun forgetOnCrash(context: Context) {
        val next = Thread.getDefaultUncaughtExceptionHandler()
        if (next !is ForgetOnCrash) Thread.setDefaultUncaughtExceptionHandler(ForgetOnCrash(context.applicationContext, next))
    }

    /** Forgets the last screen, then lets [next] end the app as it would have. */
    private class ForgetOnCrash(
        private val context: Context,
        private val next: Thread.UncaughtExceptionHandler?,
    ) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(thread: Thread, exception: Throwable) {
            try {
                forget(context)
            } finally {
                next?.uncaughtException(thread, exception)
            }
        }
    }
}

package com.example.multi.data

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Sets the events' reminders again after the phone restarted, which clears every alarm. When the events can't be read then,
 * the phone keeps that the reminders are due, and they're set the next time the app opens (#1018).
 */
class DueReminders(context: Context, private val events: EventsRepository, private val reminders: EventReminders) {

    private val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** The phone has restarted. */
    suspend fun onRestart() {
        // Kept first: Android may also end the app before they're set.
        preferences.edit { putBoolean(KEY_ARE_DUE, true) }
        setAgain()
    }

    /** Sets the reminders again if they're still due. */
    suspend fun setAgain() {
        if (!preferences.getBoolean(KEY_ARE_DUE, false)) return
        try {
            withContext(Dispatchers.Default) { reminders.rescheduleAll(events.getEvents()) }
            preferences.edit { remove(KEY_ARE_DUE) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Can't set the reminders again: ${e.javaClass.name}")
        }
    }

    private companion object {
        const val TAG = "DueReminders"
        const val PREFS_NAME = "due_reminders"
        const val KEY_ARE_DUE = "are_due"
    }
}

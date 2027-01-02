package com.example.multi

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.multi.data.DueReminders
import com.example.multi.di.ServiceLocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Reschedules event notifications after device reboot, or has the app do it the next time it opens ([DueReminders]).
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Intent.ACTION_BOOT_COMPLETED == intent.action) {
            scheduleDailyActivityReminder(context)
            val reminders = ServiceLocator.provideDueReminders(context)
            CoroutineScope(Dispatchers.Default).launch { reminders.onRestart() }
        }
    }
}

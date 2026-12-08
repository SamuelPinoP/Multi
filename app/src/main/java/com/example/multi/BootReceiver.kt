package com.example.multi

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.multi.data.rescheduleAll
import com.example.multi.di.ServiceLocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Reschedules event notifications after device reboot.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Intent.ACTION_BOOT_COMPLETED == intent.action) {
            scheduleDailyActivityReminder(context)
            val repository = ServiceLocator.provideEventsRepository(context)
            val reminders = ServiceLocator.provideEventReminders(context)
            CoroutineScope(Dispatchers.Default).launch {
                reminders.rescheduleAll(repository.getEvents())
            }
        }
    }
}

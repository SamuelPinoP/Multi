package com.example.multi

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.multi.data.WeeklyGoalsRepository
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.linkIntent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicLong

const val EVENT_CHANNEL_ID = "event_channel"
const val EVENT_CHANNEL_NAME = "Event Reminders"
const val EVENT_CHANNEL_DESCRIPTION = "Notifications for calendar events"

/**
 * BroadcastReceiver that displays a notification when triggered by AlarmManager.
 * Enhanced to handle event-specific notifications with better formatting and channel management.
 */
class NotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Create notification channel if it doesn't exist (required for Android 8.0+)
        createNotificationChannel(context)
        val eventType = intent.getStringExtra("event_type") ?: "general"
        if (eventType == "daily_activity") {
            val repository = ServiceLocator.provideWeeklyGoalsRepository(context)
            CoroutineScope(Dispatchers.Default).launch {
                showDailyActivityReminder(context, repository)
            }
            return
        }

        val title = intent.getStringExtra("title") ?: "Event Reminder"
        val description = intent.getStringExtra("description") ?: "You have an upcoming event."

        // Create the notification
        val notification = when (eventType) {
            "event_reminder" -> {
                // Its day, also when it's opened on a later one.
                val openIntent = linkIntent(context, Screen.Calendar(day = LocalDate.now()), startOver = true)
                val pendingIntent = PendingIntent.getActivity(
                    context,
                    0,
                    openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                createEventReminderNotification(context, title, description, pendingIntent)
            }
            else -> createGeneralNotification(context, title, description)
        }

        try {
            NotificationManagerCompat.from(context).notify(newNotificationId(), notification.build())
        } catch (e: SecurityException) {
            // Handle the case where notification permission is not granted
            e.printStackTrace()
        }
    }

    /** Shows the "Daily Activities" reminder if any goal still has days to do (see [hasIncompleteGoals]). */
    internal suspend fun showDailyActivityReminder(context: Context, repository: WeeklyGoalsRepository) {
        // Without the phone's database (#1018), nobody knows, and there's another one tomorrow.
        val goals = runCatching { repository.getGoals() }.getOrDefault(emptyList())
        if (!hasIncompleteGoals(goals)) return
        val openIntent = linkIntent(context, Screen.WeeklyGoals(), startOver = true)
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = createGeneralNotification(
            context,
            "Daily Activities",
            "You have daily activities to do.",
            pendingIntent
        )
        try {
            NotificationManagerCompat.from(context).notify(newNotificationId(), notification.build())
        } catch (e: SecurityException) {
            e.printStackTrace()
        }
    }

    /**
     * Creates a notification channel for event reminders (required for Android 8.0+).
     */
    private fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                EVENT_CHANNEL_ID,
                EVENT_CHANNEL_NAME,
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = EVENT_CHANNEL_DESCRIPTION
                enableVibration(true)
                setShowBadge(true)
            }

            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    /**
     * Creates a notification specifically for event reminders.
     */
    private fun createEventReminderNotification(
        context: Context,
        title: String,
        description: String,
        contentIntent: PendingIntent? = null
    ): NotificationCompat.Builder {
        return NotificationCompat.Builder(context, EVENT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_logo)
            .setColor(ContextCompat.getColor(context, R.color.logo))
            .setContentTitle("📅 $title")
            .setContentText(if (description.isNotBlank()) description else "Your event is coming up!")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(if (description.isNotBlank()) description else "Your event '$title' is scheduled for now.")
            )
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(contentIntent)
    }

    /**
     * Creates a general notification (fallback for other notification types).
     */
    private fun createGeneralNotification(
        context: Context,
        title: String,
        description: String,
        contentIntent: PendingIntent? = null
    ): NotificationCompat.Builder {
        return NotificationCompat.Builder(context, EVENT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_logo)
            .setColor(ContextCompat.getColor(context, R.color.logo))
            .setContentTitle(title)
            .setContentText(description)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
    }

    private companion object {
        private val lastId = AtomicLong()

        /** An ID that no other reminder has, also when two come in the same millisecond: one would take the other's place. */
        fun newNotificationId(): Int = lastId.updateAndGet { maxOf(it + 1, System.currentTimeMillis()) }.toInt()
    }
}

package com.example.multi

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.multi.data.chats.ChatNotifications
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.linkIntent

/**
 * The notifications of new chat messages (#858), one per project: "New message
 * in Website redesign". They never say who wrote or what, and a tap opens the
 * chat. They have a channel of their own, so the person can turn them off in
 * Android's settings and keep the reminders.
 */
class ChatNotifier(private val context: Context) : ChatNotifications {

    private val notifications = context.getSystemService(NotificationManager::class.java)

    override fun addSwitch() {
        val channel = NotificationChannel(CHANNEL_ID, "Project chats", NotificationManager.IMPORTANCE_HIGH)
        channel.description = "New messages in the chats of your projects on AI Multi"
        notifications.createNotificationChannel(channel)
    }

    override fun show(projectId: String, name: String?, unread: Int) {
        addSwitch()
        val open = PendingIntent.getActivity(
            context,
            0,
            linkIntent(context, Screen.Chat(projectId)),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_logo)
            .setColor(ContextCompat.getColor(context, R.color.logo_ground))
            .setContentTitle(newMessagesText(unread, name))
            .setNumber(unread)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        // Android shows nothing when the person hasn't allowed the app's notifications, or has turned these off.
        notifications.notify(projectId, NOTIFICATION_ID, notification)
    }

    override fun cancel(projectId: String) = notifications.cancel(projectId, NOTIFICATION_ID)

    override fun cancelAll() = notifications.activeNotifications.filter { it.id == NOTIFICATION_ID && it.tag != null }
        .forEach { notifications.cancel(it.tag, it.id) }

    internal companion object {
        const val CHANNEL_ID = "project_chats"

        /** The same for every chat, whose project tells them apart as the notification's tag. */
        const val NOTIFICATION_ID = 858

        fun newMessagesText(count: Int, name: String?): String {
            val messages = if (count == 1) "New message" else "$count new messages"
            return "$messages in ${name ?: "a project chat"}"
        }
    }
}

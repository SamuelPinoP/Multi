package com.example.multi

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.linkedScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** The notifications of new messages in project chats (#858). */
@RunWith(RobolectricTestRunner::class)
class ChatNotifierTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val notifier = ChatNotifier(context)

    private fun shown(projectId: String): Notification? =
        manager.activeNotifications.singleOrNull { it.tag == projectId }?.notification

    private val Notification.title get() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()

    @Test
    fun eachChat_hasOne_thatOpensIt() {
        notifier.show("site", "Website redesign", unread = 1)
        notifier.show("trip", "Trip", unread = 1)
        notifier.show("site", "Website redesign", unread = 3)
        notifier.show("other", null, unread = 1)

        assertEquals(3, manager.activeNotifications.size)
        val site = shown("site")!!
        assertEquals("3 new messages in Website redesign", site.title)
        assertNull("It doesn't say what's in them", site.extras.getCharSequence(Notification.EXTRA_TEXT))
        assertEquals("New message in Trip", shown("trip")?.title)
        assertEquals("New message in a project chat", shown("other")?.title)
        // Each still opens its own chat after the others were made.
        listOf("site", "trip", "other").forEach {
            assertEquals(Screen.Chat(it), linkedScreen(shadowOf(shown(it)?.contentIntent).savedIntent.data))
        }
        assertNotEquals("A tap closes it", 0, site.flags and Notification.FLAG_AUTO_CANCEL)
    }

    @Test
    fun theyHaveASwitchOfTheirOwn_inAndroidsSettings() {
        assertNull(manager.getNotificationChannel(ChatNotifier.CHANNEL_ID))
        notifier.addSwitch()

        val channel = manager.getNotificationChannel(ChatNotifier.CHANNEL_ID)
        assertEquals("Project chats", channel.name.toString())
        notifier.show("site", "Website redesign", unread = 1)
        assertEquals(ChatNotifier.CHANNEL_ID, shown("site")?.channelId)
    }

    @Test
    fun theyGo_withTheirChat_andWithoutTouchingOthers() {
        notifier.show("site", "Website redesign", unread = 1)
        notifier.show("trip", "Trip", unread = 1)
        val reminder = Notification.Builder(context, ChatNotifier.CHANNEL_ID).setSmallIcon(R.drawable.ic_logo).build()
        manager.notify(7, reminder)

        notifier.cancel("site")
        assertNull(shown("site"))
        assertEquals("New message in Trip", shown("trip")?.title)

        notifier.cancelAll()
        assertEquals(listOf(7), manager.activeNotifications.map { it.id })
    }
}

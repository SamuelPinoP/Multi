package com.example.multi

import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import com.example.multi.data.sync.FirebasePushMessages
import com.example.multi.data.sync.SyncedPhones
import com.example.multi.di.ServiceLocator
import com.example.multi.testutil.FakeAiMultiSync
import com.example.multi.testutil.FakeProjectChats
import com.example.multi.testutil.FakeSyncServer
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** What Firebase's messages do to the app (#742). */
@RunWith(RobolectricTestRunner::class)
class PushMessageServiceTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val service = Robolectric.buildService(PushMessageService::class.java).get()

    @After
    fun tearDown() = ServiceLocator.reset()

    private fun message(sentAt: Long, vararg data: Pair<String, String>) = RemoteMessage(
        Bundle().apply {
            putLong("google.sent_time", sentAt)
            data.forEach { (key, value) -> putString(key, value) }
        }
    )

    @Test
    fun aChangedMessage_startsExactlyOneSync_andShowsNothing() = runBlocking {
        val server = FakeSyncServer()
        SyncedPhones(server).use { phones ->
            val phone = phones.add()
            ServiceLocator.setAiMultiSync(phone.sync)
            server.put("note", "n1", "title" to "Groceries", "content" to "Milk")

            service.onMessageReceived(message(phone.now(), "type" to "changed"))

            assertEquals(1, server.requests.size)
            assertEquals("Milk", phone.note("Groceries").content)
            val notifications = context.getSystemService(NotificationManager::class.java)
            assertTrue(shadowOf(notifications).allNotifications.isEmpty())
        }
    }

    @Test
    fun onlyChangedMessages_startASync() {
        val sync = FakeAiMultiSync()
        ServiceLocator.setAiMultiSync(sync)

        service.onMessageReceived(message(5_000L, "type" to "something new"))
        service.onMessageReceived(message(6_000L))
        assertEquals(emptyList<String>(), sync.asked)

        service.onMessageReceived(message(7_000L, "type" to "changed"))
        service.onDeletedMessages()
        assertEquals(listOf("changed at 7000", "changed at 0"), sync.asked)
    }

    /** The chats know whether it's on the screen, or needs a notification (#858). */
    @Test
    fun aChatMessage_goesToTheChats_andStartsNoSync() {
        val sync = FakeAiMultiSync()
        val chats = FakeProjectChats()
        ServiceLocator.setAiMultiSync(sync)
        ServiceLocator.setProjectChats(chats)

        service.onMessageReceived(message(5_000L, "type" to "chat", "projectId" to "site"))
        service.onMessageReceived(message(6_000L, "type" to "chat"))
        service.onMessageReceived(message(7_000L, "type" to "chat", "projectId" to "../account"))

        assertEquals(listOf("message in site at 5000"), chats.asked)
        assertEquals(emptyList<String>(), sync.asked)
    }

    @Test
    fun thePhonesAddress_goesToSync() {
        val sync = FakeAiMultiSync()
        ServiceLocator.setAiMultiSync(sync)

        service.onRegistered("phone-1")

        assertEquals(listOf("address phone-1"), sync.asked)
    }

    @Test
    fun theAddress_isKeptBetweenRunsOfTheApp() {
        val messages = FirebasePushMessages(context)
        assertNull(messages.address)
        messages.address = "phone-1"
        assertEquals("phone-1", FirebasePushMessages(context).address)
        messages.address = null
        assertNull(FirebasePushMessages(context).address)
    }

    @Test
    fun aBuildWithoutFirebasesSettings_justHasNoMessages() {
        FirebaseApp.clearInstancesForTest() // This PC may have the settings.
        val messages = FirebasePushMessages(context)

        messages.register()
        messages.unregister()
    }

    @Test
    fun firebaseGetsToKnowThePhone_onlyWhenSyncAsksIt() {
        val settings = context.packageManager.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA).metaData

        assertFalse("Or every phone registers when the app starts", settings.getBoolean("firebase_messaging_auto_init_enabled", true))
        assertTrue("Or registering fails", settings.getBoolean("firebase_messaging_installation_id_enabled"))
    }
}

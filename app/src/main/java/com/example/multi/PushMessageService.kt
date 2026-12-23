package com.example.multi

import android.annotation.SuppressLint
import com.example.multi.data.chats.isChatId
import com.example.multi.di.ServiceLocator
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Gets AI Multi's push messages (#742) from Firebase. One that says that
 * something changed goes to [com.example.multi.data.sync.AiMultiSync], and the
 * phone syncs, with no notification. One that says that someone wrote in a
 * project's chat (#858) goes to [com.example.multi.data.chats.ProjectChats],
 * which shows a notification unless that chat is on the screen. Neither says
 * what changed or what they wrote.
 */
@SuppressLint("MissingFirebaseInstanceTokenRefresh") // Lint looks for onNewToken(), which onRegistered() replaced.
class PushMessageService : FirebaseMessagingService() {

    /** Where AI Multi can send this phone's messages: Firebase's answer to sync, and again when it changes. */
    override fun onRegistered(installationId: String) {
        ServiceLocator.provideAiMultiSync(this)?.onPushAddress(installationId)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        when (message.data["type"]) {
            "changed" -> changed(message.sentTime)
            "chat" -> message.data["projectId"]?.takeIf(::isChatId)?.let { newMessageIn(it, message.sentTime) }
            // Another type is for a later version of the app.
        }
    }

    /**
     * Firebase threw away messages that waited too long for this phone, or too
     * many of them. Which chats have news, the list says when it opens.
     */
    override fun onDeletedMessages() = changed(sentAt = 0)

    private fun changed(sentAt: Long) {
        val sync = ServiceLocator.provideAiMultiSync(this) ?: return
        finish { sync.onChanged(sentAt) }
    }

    private fun newMessageIn(projectId: String, sentAt: Long) {
        val chats = ServiceLocator.provideProjectChats(this) ?: return
        finish { chats.onMessage(projectId, sentAt) }
    }

    /** Waits for [work], since Android may end the app once this returns. It goes on if it takes longer. */
    private fun finish(work: suspend () -> Unit) {
        runBlocking { withTimeoutOrNull(TIME_LIMIT_MS) { work() } }
    }

    private companion object {
        /** Firebase gives a message 20 seconds. */
        const val TIME_LIMIT_MS = 15_000L
    }
}

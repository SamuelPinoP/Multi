package com.example.multi

import android.annotation.SuppressLint
import com.example.multi.di.ServiceLocator
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Gets AI Multi's push messages (#742) from Firebase and hands them to
 * [com.example.multi.data.sync.AiMultiSync]. A message only says that
 * something changed, never what, and the phone then syncs. It shows no
 * notification.
 */
@SuppressLint("MissingFirebaseInstanceTokenRefresh") // Lint looks for onNewToken(), which onRegistered() replaced.
class PushMessageService : FirebaseMessagingService() {

    /** Where AI Multi can send this phone's messages: Firebase's answer to sync, and again when it changes. */
    override fun onRegistered(installationId: String) {
        ServiceLocator.provideAiMultiSync(this)?.onPushAddress(installationId)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        // Another type is for a later version of the app.
        if (message.data["type"] == "changed") changed(message.sentTime)
    }

    /** Firebase threw away messages that waited too long for this phone. */
    override fun onDeletedMessages() = changed(sentAt = 0)

    /** Waits for the sync, since Android may end the app once this returns. The sync goes on if it takes longer. */
    private fun changed(sentAt: Long) {
        val sync = ServiceLocator.provideAiMultiSync(this) ?: return
        runBlocking { withTimeoutOrNull(TIME_LIMIT_MS) { sync.onChanged(sentAt) } }
    }

    private companion object {
        /** Firebase gives a message 20 seconds. */
        const val TIME_LIMIT_MS = 15_000L
    }
}

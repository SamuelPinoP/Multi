package com.example.multi.data.sync

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging

/**
 * AI Multi's word that something changed there (#742), which reaches the phone
 * through Firebase Cloud Messaging. [com.example.multi.PushMessageService]
 * gets the messages.
 */
interface PushMessages {

    /** Where AI Multi can send this phone's messages. Null until Firebase has said, and then kept between runs of the app. */
    var address: String?

    /** Asks Firebase to bring messages to this phone, without waiting. The answer goes to [AiMultiSync.onPushAddress]. */
    fun register()

    /** Ends the messages, without waiting. Asks nothing of Firebase if the phone gets none. */
    fun unregister()
}

/** [PushMessages] with Firebase, or none in a build without `google-services.json` (CONTRIBUTING.md, "Push messages"). */
internal class FirebasePushMessages(private val context: Context) : PushMessages {

    private val preferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override var address: String?
        get() = preferences.getString(KEY_ADDRESS, null)
        set(value) = preferences.edit { putString(KEY_ADDRESS, value) }

    override fun register() = ask { register() }

    override fun unregister() = ask { unregister() }

    private fun ask(request: FirebaseMessaging.() -> Task<Void>) {
        if (FirebaseApp.getApps(context).isEmpty()) return
        FirebaseMessaging.getInstance().request().addOnFailureListener {
            // Not its message, which could have the address in it.
            Log.w(TAG, "Firebase couldn't do it: ${it.javaClass.name}")
        }
    }

    private companion object {
        const val TAG = "PushMessages"
        const val FILE = "ai_multi_push"
        const val KEY_ADDRESS = "address"
    }
}

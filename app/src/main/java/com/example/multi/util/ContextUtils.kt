package com.example.multi.util

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.ConnectivityManager

/** The activity that shows what has [this] context, or null outside of one. */
internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Whether the phone has a network, whatever is at the other end of it. */
internal fun Context.isOnline(): Boolean = getSystemService(ConnectivityManager::class.java).activeNetwork != null

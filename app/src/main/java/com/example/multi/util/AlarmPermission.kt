package com.example.multi.util

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast

/**
 * Opens the page where the person allows "Alarms & reminders", which a reminder needs from Android 12 on, and says why. That's
 * in a message of Android's own, since the page is Android's too, and one of the app's would stay behind it.
 */
fun Context.requestExactAlarmPermission() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
    }
    Toast.makeText(this, "Please grant 'Alarms & reminders' permission to schedule exact notifications.", Toast.LENGTH_LONG).show()
}

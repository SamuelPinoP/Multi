package com.example.multi.util

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

/** Opens the page where the person allows "Alarms & reminders", which a reminder needs from Android 12 on, and says why. */
fun Context.requestExactAlarmPermission() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
    }
    showModernToast("Please grant 'Alarms & reminders' permission to schedule exact notifications.")
}

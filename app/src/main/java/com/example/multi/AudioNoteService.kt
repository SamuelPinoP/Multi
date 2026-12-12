package com.example.multi

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.multi.data.AudioNoteRecorder
import com.example.multi.data.AudioNoteState
import com.example.multi.data.RecordingForeground
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.linkIntent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps Multi in the foreground while an audio note records (#737), so the
 * recording goes on when the screen turns off or Multi goes to the
 * background. It shows the "Recording audio note" notification, whose Stop
 * saves the note and whose tap opens the recording page, and it leaves as
 * soon as nothing records. The recording itself is [AudioNoteRecorder]'s.
 */
class AudioNoteService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching: Job? = null
    private var lastStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        val recorder = ServiceLocator.provideAudioNoteRecorder(this)
        if (intent?.action == ACTION_STOP) {
            recorder.stop()
            if (watching == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        // In the foreground at once, as Android asks of a service started with startForegroundService.
        if (!enterForeground(notification(recorder, saving = recorder.state.value is AudioNoteState.Saving))) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (watching == null) {
            watching = scope.launch {
                recorder.state
                    .map { state ->
                        when (state) {
                            is AudioNoteState.Recording -> Shown(saving = false, startedAt = state.startedAt)
                            is AudioNoteState.Saving -> Shown(saving = true, startedAt = null)
                            else -> null
                        }
                    }
                    .distinctUntilChanged()
                    .collect { shown ->
                        if (shown == null) {
                            ServiceCompat.stopForeground(this@AudioNoteService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                            stopSelf(lastStartId)
                        } else {
                            show(notification(recorder, shown.saving))
                        }
                    }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /** What the notification shows, which changes far less often than the words. */
    private data class Shown(val saving: Boolean, val startedAt: Long?)

    private fun enterForeground(notification: Notification): Boolean = try {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
        true
    } catch (e: RuntimeException) {
        // Without the microphone, or started from the background: the recording goes on while Multi is on screen.
        false
    }

    private fun show(notification: Notification) {
        if (NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            runCatching { NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification) }
        }
    }

    private fun notification(recorder: AudioNoteRecorder, saving: Boolean): Notification {
        createChannel()
        val open = PendingIntent.getActivity(
            this,
            0,
            linkIntent(this, Screen.AudioNote),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_mic)
            .setContentTitle(if (saving) "Saving audio note…" else "Recording audio note")
            .setContentText(if (saving) "Adding it to Notes." else "Stop saves it in Notes.")
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        val elapsed = recorder.elapsedMillis()
        val started = (recorder.state.value as? AudioNoteState.Recording)?.startedAt != null
        if (!saving && started) {
            // The notification counts the time itself, from when recording started.
            builder.setUsesChronometer(true).setShowWhen(true).setWhen(System.currentTimeMillis() - elapsed)
        } else {
            builder.setShowWhen(false)
        }
        if (!saving) {
            val stop = PendingIntent.getService(
                this,
                1,
                Intent(this, AudioNoteService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, "Stop", stop)
        }
        return builder.build()
    }

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Audio notes", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Shows while an audio note records, with a button to stop it."
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "audio_notes"
        private const val NOTIFICATION_ID = 737
        private const val ACTION_STOP = "com.example.multi.action.STOP_AUDIO_NOTE"
    }
}

/** Starts [AudioNoteService] when an audio note starts recording. */
class ServiceRecordingForeground(private val context: Context) : RecordingForeground {
    override fun start() {
        // Never stops recording: without the service, the note still records while Multi is on screen.
        runCatching { ContextCompat.startForegroundService(context, Intent(context, AudioNoteService::class.java)) }
    }
}

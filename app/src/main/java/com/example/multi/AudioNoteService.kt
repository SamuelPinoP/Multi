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
import com.example.multi.data.RecordingPause
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.linkIntent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Keeps Multi in the foreground while a voice note records (#737), so the
 * recording goes on when the screen turns off or Multi goes to the
 * background. It shows the "Recording voice note" notification, whose Stop
 * saves the note and whose tap opens the recording page, and it leaves as
 * soon as nothing records and the last words are in (#905). The recording
 * itself is [AudioNoteRecorder]'s.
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
        if (!enterForeground(notification(recorder, shown(recorder.state.value) ?: Shown.Saving))) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (watching == null) {
            watching = scope.launch {
                // The note is saved before its last words are in, which needs the app a moment longer.
                combine(recorder.state, recorder.writing) { state, writing -> shown(state) ?: Shown.Saving.takeIf { writing.isNotEmpty() } }
                    .distinctUntilChanged()
                    .collect { shown ->
                        if (shown == null) {
                            ServiceCompat.stopForeground(this@AudioNoteService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                            stopSelf(lastStartId)
                        } else {
                            show(notification(recorder, shown))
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
    private sealed interface Shown {
        /** It counts the time itself while the recording is [runningSince] then. */
        data class Recording(val runningSince: Long?, val pause: RecordingPause?) : Shown
        data object Saving : Shown
    }

    private fun shown(state: AudioNoteState): Shown? = when (state) {
        is AudioNoteState.Recording -> Shown.Recording(state.runningSince, state.pause)
        is AudioNoteState.Saving -> Shown.Saving
        else -> null
    }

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

    private fun notification(recorder: AudioNoteRecorder, shown: Shown): Notification {
        createChannel()
        val open = PendingIntent.getActivity(
            this,
            0,
            linkIntent(this, Screen.AudioNote()),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val recording = shown as? Shown.Recording
        val title = when (recording?.pause) {
            null -> if (recording == null) "Saving voice note…" else "Recording voice note"
            RecordingPause.PERSON -> "Voice note paused"
            RecordingPause.MICROPHONE_TAKEN -> "Voice note waiting for the microphone"
        }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_mic)
            .setContentTitle(title)
            .setContentText(if (recording == null) "Adding it to Notes." else "Stop saves it in Notes.")
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (recording?.runningSince != null) {
            // The notification counts the time itself, on from what is recorded.
            builder.setUsesChronometer(true).setShowWhen(true).setWhen(System.currentTimeMillis() - recorder.elapsedMillis())
        } else {
            builder.setShowWhen(false)
        }
        if (recording != null) {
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
        val channel = NotificationChannel(CHANNEL_ID, "Voice notes", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Shows while a voice note records, with a button to stop it."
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

/** Starts [AudioNoteService] when a voice note starts recording. */
class ServiceRecordingForeground(private val context: Context) : RecordingForeground {
    override fun start() {
        // Never stops recording: without the service, the note still records while Multi is on screen.
        runCatching { ContextCompat.startForegroundService(context, Intent(context, AudioNoteService::class.java)) }
    }
}

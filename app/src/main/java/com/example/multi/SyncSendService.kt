package com.example.multi

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import com.example.multi.data.sync.SyncOutbox
import com.example.multi.di.ServiceLocator
import com.example.multi.util.isOnline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Android starts this once there's a connection for what the person changed
 * without one (#998), also when they have closed the app or restarted the
 * phone since, and for what they changed right before the app ended (#1002).
 * If AI Multi doesn't have all of it then, Android starts this again later,
 * after a longer pause each time. [Outbox] asks for it.
 */
class SyncSendService : JobService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var sending: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val sync = ServiceLocator.provideAiMultiSync(this) ?: return false
        sending = scope.launch {
            val isDone = sync.sendWaiting()
            jobFinished(params, !isDone)
        }
        return true
    }

    /** The connection is gone again, or this took too long. True has Android start it again. */
    override fun onStopJob(params: JobParameters): Boolean {
        sending?.cancel()
        return true
    }

    /** [SyncOutbox] with Android's own JobScheduler, which keeps the job while the phone is off. */
    class Outbox(private val context: Context) : SyncOutbox {

        private val scheduler = context.getSystemService(JobScheduler::class.java)

        override val isWaiting get() = scheduler.getPendingJob(JOB_ID) != null

        override fun sendWhenConnected() {
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, SyncSendService::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
            if (context.isOnline()) {
                // The app sends it itself in a few seconds, or just tried to. One that waits for its next try goes on waiting.
                if (isWaiting) return
                job.setMinimumLatency(FIRST_PAUSE_MS).setBackoffCriteria(2 * FIRST_PAUSE_MS, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // Without it, one from a closed app can wait for others to go with. An app gets only so many of these in a day.
                if (scheduler.schedule(job.setExpedited(true).build()) == JobScheduler.RESULT_SUCCESS) return
                job.setExpedited(false)
            }
            scheduler.schedule(job.build())
        }

        override fun cancel() = scheduler.cancel(JOB_ID)
    }

    internal companion object {
        /** By the issue it's for, as the numbers of [ChatSendService] and AttachmentJobService are. */
        const val JOB_ID = 998

        /** How long the app gets to send something itself, or AI Multi to be there again. Each pause after that is twice as long. */
        const val FIRST_PAUSE_MS = 30_000L
    }
}

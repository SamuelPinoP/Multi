package com.example.multi

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import com.example.multi.data.chats.ChatOutbox
import com.example.multi.data.chats.ProjectChats
import com.example.multi.di.ServiceLocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Sends the chat messages that couldn't go yet (#858). Android starts it once
 * the phone has a connection, also when the app is closed or the phone was
 * restarted meanwhile. When AI Multi doesn't answer, Android tries again later,
 * after a longer pause each time.
 */
class ChatSendService : JobService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var sending: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val chats: ProjectChats = ServiceLocator.provideProjectChats(this) ?: return false
        sending = scope.launch {
            val isDone = chats.sendWaiting()
            jobFinished(params, !isDone)
        }
        return true
    }

    /** The connection is gone, or it took too long. What isn't sent yet waits for the next time. */
    override fun onStopJob(params: JobParameters): Boolean {
        sending?.cancel()
        return true
    }

    /** [ChatOutbox] with Android's JobScheduler. */
    class Outbox(private val context: Context) : ChatOutbox {

        private val scheduler = context.getSystemService(JobScheduler::class.java)

        override fun sendWhenConnected() {
            // It's waiting already, or at work. Another one in its place would stop it.
            if (scheduler.getPendingJob(JOB_ID) != null) return
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, ChatSendService::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
            // Someone waits for the message. Otherwise Android may let half an hour pass, to do several jobs at once.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) job.setExpedited(true)
            scheduler.schedule(job.build())
        }

        override fun cancel() = scheduler.cancel(JOB_ID)
    }

    internal companion object {
        const val JOB_ID = 858
    }
}

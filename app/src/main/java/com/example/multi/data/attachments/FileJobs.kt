package com.example.multi.data.attachments

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import com.example.multi.AttachmentJobService

/**
 * What the phone waits for before it goes on with the files.
 *
 * @property delayMs how long it waits at least.
 * @property onWifi whether only a connection without a data limit will do, as for videos. Otherwise any connection does.
 */
data class FilesWait(val delayMs: Long, val onWifi: Boolean = false)

/** Has Android start the app to go on with the files, also while it's closed (#864). */
interface FileJobs {

    /** Android starts the app once [wait] is over, instead of whatever it waited for before. Null waits for nothing any more. */
    fun set(wait: FilesWait?)
}

/** [FileJobs] with Android's own JobScheduler, which starts [AttachmentJobService], also after the phone was off. */
class ScheduledFileJobs(private val context: Context) : FileJobs {

    override fun set(wait: FilesWait?) {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (wait == null) {
            scheduler.cancel(JOB_ID)
            return
        }
        scheduler.schedule(
            JobInfo.Builder(JOB_ID, ComponentName(context, AttachmentJobService::class.java))
                .setRequiredNetworkType(if (wait.onWifi) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY)
                .setMinimumLatency(wait.delayMs)
                .setPersisted(true)
                .build()
        )
    }

    private companion object {
        /** The app's only job, by the issue it's for. Libraries have jobs of their own, with other numbers. */
        const val JOB_ID = 864
    }
}

/** Whether the phone is on a connection without a data limit, as most Wi-Fi is. False without any connection. */
internal fun Context.isOnUnmeteredConnection(): Boolean =
    !getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

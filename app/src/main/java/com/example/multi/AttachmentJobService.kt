package com.example.multi

import android.app.job.JobParameters
import android.app.job.JobService
import com.example.multi.di.ServiceLocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Android starts this to go on with attached files while the app is closed
 * (#864), when there's a connection again or it's time to try again:
 * [com.example.multi.data.attachments.FileJobs] asks for it. It shows nothing,
 * and Android gives it a few minutes.
 */
class AttachmentJobService : JobService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val files = ServiceLocator.provideAiMultiFiles(this) ?: return false
        work = scope.launch {
            files.goOn()
            jobFinished(params, false)
        }
        return true
    }

    /** Android takes the time back, or the connection is gone. True has it start this again later, unless something newer was asked. */
    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

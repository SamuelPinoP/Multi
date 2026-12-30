package com.example.multi

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.content.Context
import android.net.ConnectivityManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.multi.data.sync.SyncProblem
import com.example.multi.di.ServiceLocator
import com.example.multi.testutil.FakeAiMultiSync
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadow.api.Shadow

/** How Android is asked to send what waits for AI Multi once there's a connection, also with the app closed (#998). */
@RunWith(RobolectricTestRunner::class)
class SyncSendServiceTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scheduler = context.getSystemService(JobScheduler::class.java)
    private val outbox = SyncSendService.Outbox(context)
    private val sync = FakeAiMultiSync()

    /** What Android starts a job with. An app can't make one. */
    private val parameters = Shadow.newInstanceOf(JobParameters::class.java)

    @After
    fun tearDown() = ServiceLocator.reset()

    /** Android starts the job, as it does once there's a connection. */
    private fun start(): SyncSendService {
        ServiceLocator.setAiMultiSync(sync)
        val service = Robolectric.buildService(SyncSendService::class.java).create().get()
        assertTrue("It goes on after onStartJob", service.onStartJob(parameters))
        shadowOf(Looper.getMainLooper()).idle()
        return service
    }

    private fun goOffline() = shadowOf(context.getSystemService(ConnectivityManager::class.java)).setDefaultNetworkActive(false)

    @Test
    fun whatWaits_goesOnceThereIsAConnection_alsoAfterARestart() {
        goOffline()
        outbox.sendWhenConnected()

        val job = scheduler.allPendingJobs.single()
        assertEquals(SyncSendService::class.java.name, job.service.className)
        assertTrue(job.isPersisted)
        assertTrue("At once", job.isExpedited)
        assertEquals(0L, job.minLatencyMillis)
        assertFalse("There's no timer", job.isPeriodic)
        @Suppress("DEPRECATION")
        assertEquals(JobInfo.NETWORK_TYPE_ANY, job.networkType)
        assertTrue(outbox.isWaiting)

        outbox.cancel()
        assertFalse(outbox.isWaiting)
        assertEquals(emptyList<JobInfo>(), scheduler.allPendingJobs)
    }

    /** Android says no to a job that would go at once when the app has had its share for the day. */
    @Test
    fun onADayWithTooManyOfThem_itGoesAllTheSame_onlyNotAtOnce() {
        shadowOf(scheduler).failExpeditedJob(true)
        goOffline()

        outbox.sendWhenConnected()

        val job = scheduler.allPendingJobs.single()
        assertFalse(job.isExpedited)
        assertTrue(job.isPersisted)
    }

    @Test
    fun whenAiMultiDoesntAnswer_itGoesAfterAPause_whichIsLongerEachTime() {
        outbox.sendWhenConnected()

        val job = scheduler.allPendingJobs.single()
        assertEquals(30_000L, job.minLatencyMillis)
        assertEquals(60_000L to JobInfo.BACKOFF_POLICY_EXPONENTIAL, job.initialBackoffMillis to job.backoffPolicy)
        assertFalse("One that goes at once can't have a pause", job.isExpedited)
        assertTrue(job.isPersisted)

        outbox.sendWhenConnected()
        assertSame("Another one would start over with the shortest pause", job, scheduler.allPendingJobs.single())

        goOffline()
        outbox.sendWhenConnected()
        assertEquals("Now it goes as soon as the phone is online", 0L, scheduler.allPendingJobs.single().minLatencyMillis)
    }

    @Test
    fun itTriesAgainLater_onlyWhileSomethingWaits() {
        val sent = start()
        assertEquals(listOf("send waiting"), sync.asked)
        assertTrue(shadowOf(sent).isJobFinished)
        assertFalse(shadowOf(sent).isRescheduleNeeded)

        sync.problem = SyncProblem.Unreachable
        assertTrue(shadowOf(start()).isRescheduleNeeded)
    }

    @Test
    fun whenAndroidStopsIt_itTriesAgainLater() {
        sync.gate = CompletableDeferred()
        val service = start()
        assertFalse(shadowOf(service).isJobFinished)

        assertTrue(service.onStopJob(parameters))
        sync.gate?.complete(Unit)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse("It has nothing to say any more", shadowOf(service).isJobFinished)
    }
}

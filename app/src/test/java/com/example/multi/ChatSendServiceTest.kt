package com.example.multi

import android.Manifest
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.multi.data.chats.ChatProblem
import com.example.multi.di.ServiceLocator
import com.example.multi.testutil.FakeProjectChats
import com.example.multi.util.isOnline
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadow.api.Shadow

/** How chat messages go once there's a connection, also with the app closed (#858). */
@RunWith(RobolectricTestRunner::class)
class ChatSendServiceTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scheduler = context.getSystemService(JobScheduler::class.java)
    private val outbox = ChatSendService.Outbox(context)
    private val chats = FakeProjectChats()

    /** What Android starts a job with. An app can't make one. */
    private val parameters = Shadow.newInstanceOf(JobParameters::class.java)

    @After
    fun tearDown() = ServiceLocator.reset()

    /** Android starts the job, as it does once there's a connection. */
    private fun start(): ChatSendService {
        ServiceLocator.setProjectChats(chats)
        val service = Robolectric.buildService(ChatSendService::class.java).create().get()
        assertTrue("It goes on after onStartJob", service.onStartJob(parameters))
        shadowOf(Looper.getMainLooper()).idle()
        return service
    }

    @Test
    fun whatWaits_goesOnceThereIsAConnection_alsoAfterARestart() {
        outbox.sendWhenConnected()

        val job = scheduler.allPendingJobs.single()
        assertEquals(ChatSendService::class.java.name, job.service.className)
        assertTrue(job.isPersisted)
        assertTrue("At once", job.isExpedited)
        @Suppress("DEPRECATION")
        assertEquals(JobInfo.NETWORK_TYPE_ANY, job.networkType)
        outbox.sendWhenConnected()
        assertEquals("One is enough", 1, scheduler.allPendingJobs.size)

        outbox.cancel()
        assertEquals(emptyList<JobInfo>(), scheduler.allPendingJobs)
    }

    @Test
    fun itTriesAgainLater_onlyWhileSomethingWaits() {
        val sent = start()
        assertEquals(listOf("send waiting"), chats.asked)
        assertTrue(shadowOf(sent).isJobFinished)
        assertFalse(shadowOf(sent).isRescheduleNeeded)

        chats.problem = ChatProblem.Unreachable
        assertTrue(shadowOf(start()).isRescheduleNeeded)
    }

    @Test
    fun whenAndroidStopsIt_itTriesAgainLater() {
        chats.gate = CompletableDeferred()
        val service = start()
        assertFalse(shadowOf(service).isJobFinished)

        assertTrue(service.onStopJob(parameters))
    }

    @Test
    fun thePhoneIsOnline_whileItHasANetwork() {
        assertTrue(context.isOnline())
        shadowOf(context.getSystemService(ConnectivityManager::class.java)).setDefaultNetworkActive(false)
        assertFalse(context.isOnline())
    }

    /** Android starts a job that waits for a connection only in an app that may see whether there is one. */
    @Test
    fun theAppHasThePermissionsThatItNeeds() {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        val permissions = info.requestedPermissions.orEmpty().toList()

        listOf(Manifest.permission.ACCESS_NETWORK_STATE, Manifest.permission.RECEIVE_BOOT_COMPLETED).forEach {
            assertNotNull(it, permissions.find { permission -> permission == it })
        }
    }
}

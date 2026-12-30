package com.example.multi

import android.Manifest
import android.app.job.JobScheduler
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.multi.data.EventDatabase
import com.example.multi.data.RoomEventsRepository
import com.example.multi.data.RoomNotesRepository
import com.example.multi.data.RoomTasksRepository
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.sync.AiMultiSync
import com.example.multi.data.sync.ChangeBundles
import com.example.multi.data.sync.RoomAiMultiSync
import com.example.multi.data.sync.SyncServer
import com.example.multi.di.ServiceLocator
import com.example.multi.testutil.FakeAiMultiAccount
import com.example.multi.testutil.FakeAiMultiFiles
import com.example.multi.testutil.FakePushMessages
import com.example.multi.testutil.FakeSyncServer
import com.example.multi.util.LastVisitedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.net.ProxySelector

/**
 * What the person changed while AI Multi couldn't be reached goes there by itself (#998): Android's own JobScheduler has
 * the app send it. The sync is the app's own, with a stand-in for AI Multi on the phone itself. When it goes is up to
 * Android, so here the test says when. What goes, and what doesn't, is in the unit tests, in OfflineChangesTest.
 */
@RunWith(AndroidJUnit4::class)
class SendingOfflineChangesTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val scheduler = context.getSystemService(JobScheduler::class.java)
    private val outbox = SyncSendService.Outbox(context)
    private val server = FakeSyncServer()
    private val proxies = ProxySelector.getDefault()
    private val account = FakeAiMultiAccount()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var database: EventDatabase
    private lateinit var sync: AiMultiSync

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context)
        ProxySelector.setDefault(InsteadOfThePc(server))
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        val attachedFiles = ServiceLocator.provideAttachedFiles(context)
        val files = FakeAiMultiFiles()
        val ana = AccountStatus.Connected(canWrite = true, email = "ana@example.com", name = "Ana Ruiz")
        account.onServer = ana
        account.status.value = ana
        sync = RoomAiMultiSync(
            database, account, SyncServer(BuildConfig.AI_MULTI_URL), FakePushMessages(), ServiceLocator.provideEventReminders(context), files,
            ChangeBundles(scope), outbox, Mutex(), scope,
        )
        ServiceLocator.setAiMultiAccount(account)
        ServiceLocator.setAiMultiFiles(files)
        ServiceLocator.setAiMultiSync(sync)
        ServiceLocator.setNotesRepository(RoomNotesRepository(database, ServiceLocator.provideAudioFiles(context), attachedFiles))
        ServiceLocator.setEventsRepository(RoomEventsRepository(database))
        ServiceLocator.setTasksRepository(RoomTasksRepository(database, attachedFiles))
    }

    @After
    fun tearDown() {
        ProxySelector.setDefault(proxies)
        ServiceLocator.reset()
        LastVisitedPreferences.forget(context) // So the next test's app opens on the home screen.
        scope.cancel()
        outbox.cancel()
        server.close()
        database.close()
    }

    /** Opens the app, has the person add a task that can't go to AI Multi, and closes the app after [block]. */
    private fun withAChangeThatCantGo(block: () -> Unit) = ActivityScenario.launch(MainActivity::class.java).use {
        composeRule.waitUntil(TIMEOUT_MS) { isThere(home) }
        runBlocking { withTimeout(TIMEOUT_MS) { sync.status.first { it.syncedAt != null && !it.running } } }
        server.isReachable = false
        runBlocking { ServiceLocator.provideTasksRepository(context).insert(Task(title = "Buy soil")) }
        block()
    }

    private fun isThere(node: SemanticsMatcher) = composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty()

    private fun isWaiting() = scheduler.getPendingJob(SyncSendService.JOB_ID) != null

    private fun onAiMulti() = server.inUse("task").map { it["title"] }

    /**
     * Android has the app send what waits now, and not after its pause. One that is still at work since AI Multi couldn't be
     * reached doesn't start again before it's done, so this may take more than one go.
     */
    private fun startTheJobUntil(isDone: () -> Boolean) = composeRule.waitUntil(TIMEOUT_MS) {
        val start = "cmd jobscheduler run -f ${context.packageName} ${SyncSendService.JOB_ID}"
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(start)).use { it.readBytes() }
        isDone()
    }

    @Test
    fun whileTheAppIsOpen_theAccountSheetGoesFromOfflineToUpToDate() = withAChangeThatCantGo {
        val picture = hasContentDescription("Account, Ana Ruiz") and hasClickAction()
        composeRule.waitUntil(TIMEOUT_MS) { isThere(picture) }
        composeRule.onNode(picture).tap()
        composeRule.waitUntil(TIMEOUT_MS) { isThere(hasText("Offline: 1 change waiting")) && isWaiting() }

        server.isReachable = true
        startTheJobUntil { isThere(hasText("Up to date")) }

        assertEquals(listOf("Buy soil"), onAiMulti())
        composeRule.waitUntil(TIMEOUT_MS) { !isWaiting() }
    }

    @Test
    fun onceTheAppIsClosed_itGoesToo() {
        withAChangeThatCantGo { }
        composeRule.waitUntil(TIMEOUT_MS) { isWaiting() }
        assertEquals(emptyList<Any?>(), onAiMulti())

        server.isReachable = true
        startTheJobUntil { onAiMulti() == listOf("Buy soil") && !isWaiting() }
    }

    private companion object {
        const val TIMEOUT_MS = 15_000L
    }
}

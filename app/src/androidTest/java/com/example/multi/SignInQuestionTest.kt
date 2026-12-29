package com.example.multi

import android.Manifest
import android.os.Build
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.multi.data.EventDatabase
import com.example.multi.data.PrivateAudioFiles
import com.example.multi.data.RoomEventsRepository
import com.example.multi.data.RoomNotesRepository
import com.example.multi.data.RoomTasksRepository
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.sync.AiMultiSync
import com.example.multi.data.sync.ChangeBundles
import com.example.multi.data.sync.RoomAiMultiSync
import com.example.multi.data.sync.RoomApartWork
import com.example.multi.data.sync.SyncServer
import com.example.multi.di.ServiceLocator
import com.example.multi.testutil.FakeAiMultiAccount
import com.example.multi.testutil.FakeAiMultiFiles
import com.example.multi.testutil.FakePushMessages
import com.example.multi.testutil.FakeSyncServer
import com.example.multi.testutil.LocalServer
import com.example.multi.util.LastVisitedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * What happens on whatever page the person is once they are signed in (#908): their work comes, and one question asks
 * about what is only on this phone. The sync is the app's own, with a stand-in for AI Multi on the phone itself.
 */
@RunWith(AndroidJUnit4::class)
class SignInQuestionTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val server = FakeSyncServer()
    private val proxies = ProxySelector.getDefault()
    private val account = FakeAiMultiAccount().apply { status.value = AccountStatus.SignedOut }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var database: EventDatabase
    private lateinit var sync: AiMultiSync

    private val isButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button) and hasClickAction()
    private val coming = hasText("Getting your work…")
    private val question = hasText("This phone has work that isn’t in your account yet:")
    private val tasksTab = hasText("Tasks") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    /** A task in the list, which says more than its title. */
    private fun task(title: String) = hasContentDescription("$title, ", substring = true) and hasClickAction()

    /** What signing in does, wherever the person started it. */
    private fun signIn() = onMain {
        val ana = AccountStatus.Connected(canWrite = true, email = "ana@example.com", name = "Ana Ruiz")
        account.onServer = ana
        account.status.value = ana
        sync.onConnect()
    }

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context)
        ProxySelector.setDefault(InsteadOfThePc(server))
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        val attachedFiles = ServiceLocator.provideAttachedFiles(context)
        val recordings = PrivateAudioFiles(File(context.cacheDir, "sign-in-question-test"))
        val reminders = ServiceLocator.provideEventReminders(context)
        val files = FakeAiMultiFiles()
        ServiceLocator.setAiMultiAccount(account)
        ServiceLocator.setAiMultiFiles(files)
        sync = RoomAiMultiSync(
            database, account, SyncServer(BuildConfig.AI_MULTI_URL), FakePushMessages(), reminders, files, ChangeBundles(scope), Mutex(), scope,
        )
        ServiceLocator.setAiMultiSync(sync)
        ServiceLocator.setApartWork(RoomApartWork(database, recordings, attachedFiles, reminders))
        ServiceLocator.setNotesRepository(RoomNotesRepository(database, recordings, attachedFiles))
        ServiceLocator.setEventsRepository(RoomEventsRepository(database))
        ServiceLocator.setTasksRepository(RoomTasksRepository(database, attachedFiles))

        server.put("project", "theirs", "name" to "Garden")
        server.put("task", "roses", "title" to "Water the roses", "projectId" to "theirs")
        runBlocking {
            ServiceLocator.provideNotesRepository(context).insert(Note(header = "Groceries", content = "Oat milk"))
            ServiceLocator.provideTasksRepository(context).insert(Task(title = "Call the plumber"))
        }
    }

    @After
    fun tearDown() {
        ProxySelector.setDefault(proxies)
        ServiceLocator.reset() // Drops the assistant too, made with this test's account: the next test's app would get that one.
        LastVisitedPreferences.forget(context) // So the next test's app opens on the home screen.
        scope.cancel()
        server.close()
        database.close()
    }

    /** Opens the app from its icon, goes to Tasks, and closes the app after [block]. */
    private fun onTasks(block: (ActivityScenario<MainActivity>) -> Unit) = ActivityScenario.launch(MainActivity::class.java).use {
        waitFor(home)
        tap(tasksTab)
        waitFor(task("Call the plumber"))
        block(it)
    }

    private fun isThere(node: SemanticsMatcher) = try {
        composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty()
    } catch (e: IllegalStateException) {
        false // One activity has closed and the next hasn't drawn yet.
    }

    private fun waitFor(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) { isThere(node) }
    private fun waitUntilGone(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) { !isThere(node) }

    private fun tap(node: SemanticsMatcher) {
        waitFor(node)
        composeRule.onNode(node).tap()
    }

    private fun tapDown(node: SemanticsMatcher) {
        waitFor(node)
        composeRule.onNode(node).performScrollTo()
        tap(node)
    }

    private fun onAiMulti() = (server.inUse("task") + server.inUse("note")).map { it["title"] }.toSet()

    @Test
    fun signingIn_bringsTheWorkToThePageInFront_asksOnce_andAddPutsItInTheAccount() {
        val answers = CountDownLatch(1)
        server.whileAnswering = { answers.await(TIMEOUT_MS, TimeUnit.MILLISECONDS) }
        onTasks {
            signIn()
            waitFor(coming)
            composeRule.onNode(tasksTab).assertIsSelected()
            composeRule.onNode(task("Call the plumber")).assertExists("The phone's work stays while the account's comes")
            composeRule.onAllNodes(question).assertCountEquals(0)

            answers.countDown()
            waitFor(question)
            composeRule.onNode(hasText("Welcome, Ana") and isHeading()).assertExists()
            listOf("Tasks", "Notes").forEach { composeRule.onNode(hasText(it) and hasText("1")).assertExists() }
            composeRule.onAllNodes(coming).assertCountEquals(0)
            assertEquals("Nothing before the answer", setOf("Water the roses"), onAiMulti())

            tapDown(hasText("Add it to my account") and isButton)
            waitFor(hasText("Added 2 items. This phone and the web now match."))
            waitUntilGone(question)
            assertEquals(setOf("Water the roses", "Call the plumber", "Groceries"), onAiMulti())
            composeRule.onNode(tasksTab).assertIsSelected()
            listOf("Water the roses", "Call the plumber").forEach { waitFor(task(it)) }
        }
    }

    @Test
    fun whatIsLeftOut_isInSettings_whereItCanBeReadAddedAndDeleted() {
        onTasks { app ->
            signIn()
            waitFor(question)
            // Closing it isn't an answer: it comes back with the next visit.
            composeRule.pressBackIn(question)
            waitUntilGone(question)
            app.moveToState(Lifecycle.State.CREATED)
            app.moveToState(Lifecycle.State.RESUMED)
            waitFor(question)

            tapDown(hasText("Leave it out") and isButton)
            waitUntilGone(question)
            waitFor(task("Water the roses"))
            waitUntilGone(task("Call the plumber"))

            composeRule.openSettings()
            tapDown(hasText("Only on this phone (2)") and hasClickAction())
            tap(hasText("Groceries") and isButton)
            waitFor(hasText("Oat milk"))
            tap(hasText("Add to my account") and isButton)
            waitFor(hasText("Added 1 item."))
            waitUntilGone(hasText("Groceries"))
            assertEquals(setOf("Water the roses", "Groceries"), onAiMulti())

            tapDown(hasText("Delete all") and isButton)
            waitFor(hasText("Delete 1 item from this phone?"))
            tap(hasText("Delete") and isButton)
            waitFor(hasText("Deleted from this phone."))
            waitFor(hasText("Nothing is only on this phone"))
            assertEquals("AI Multi never heard of it", setOf("Water the roses", "Groceries"), onAiMulti())
        }
    }

    @Test
    fun withoutAConnection_theLineSaysSo_andTryingAgainBringsTheWork() {
        server.isReachable = false
        onTasks {
            signIn()
            waitFor(hasText("Couldn’t get your work.", substring = true))
            composeRule.onAllNodes(question).assertCountEquals(0)
            server.isReachable = true
            tap(hasText("Try again", substring = true) and hasClickAction())
            waitFor(question)
        }
    }

    private companion object {
        const val TIMEOUT_MS = 20_000L
    }
}

/**
 * Takes what the app sends to the AI Multi on the PC to a [server] on the phone itself. The PC's is the only address
 * the app may use http with (AiMultiAddressTest), and it stays that way.
 */
private class InsteadOfThePc(server: LocalServer) : ProxySelector() {
    private val pc = URI(BuildConfig.AI_MULTI_URL).host
    private val proxy = URI(server.origin).let { Proxy(Proxy.Type.HTTP, InetSocketAddress(it.host, it.port)) }

    override fun select(uri: URI?): List<Proxy> = listOf(if (uri?.host == pc) proxy else Proxy.NO_PROXY)
    override fun connectFailed(uri: URI?, address: SocketAddress?, error: IOException?) = Unit
}

private fun onMain(change: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(change)

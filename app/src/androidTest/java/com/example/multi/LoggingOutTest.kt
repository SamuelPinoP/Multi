package com.example.multi

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.view.View
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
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
import com.example.multi.data.SharedDraftStore
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.AiMultiLogOut
import com.example.multi.data.account.GoogleAccounts
import com.example.multi.data.account.GoogleAnswer
import com.example.multi.data.account.GoogleSignInRequest
import com.example.multi.data.assistant.AiMultiAssistant
import com.example.multi.data.assistant.AssistantServer
import com.example.multi.data.attachments.AttachmentServer
import com.example.multi.data.attachments.ContentPickedFiles
import com.example.multi.data.chats.ChatFiles
import com.example.multi.data.chats.ChatServer
import com.example.multi.data.chats.RoomProjectChats
import com.example.multi.data.sync.AiMultiSync
import com.example.multi.data.sync.ChangeBundles
import com.example.multi.data.sync.RoomAiMultiSync
import com.example.multi.data.sync.RoomApartWork
import com.example.multi.data.sync.SyncServer
import com.example.multi.data.sync.SyncedWork
import com.example.multi.di.ServiceLocator
import com.example.multi.testutil.FakeAiMultiAccount
import com.example.multi.testutil.FakeAiMultiFiles
import com.example.multi.testutil.FakePushMessages
import com.example.multi.testutil.FakeSyncServer
import com.example.multi.testutil.rows
import com.example.multi.util.LastVisitedPreferences
import com.example.multi.util.forgetUse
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
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.ProxySelector
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Logging out from the account sheet (#909): the app then opens as a new one does, or asks first when something would be
 * lost. The sync and the log out are the app's own, with a stand-in for AI Multi on the phone itself. All that leaves the
 * phone and all that stays is in the unit tests, in LogOutTest.
 */
@RunWith(AndroidJUnit4::class)
class LoggingOutTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val server = FakeSyncServer()
    private val proxies = ProxySelector.getDefault()
    private val account = FakeAiMultiAccount()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val folder = File(context.cacheDir, "logging-out-test")
    private val drafts = SharedDraftStore(context, name = "logging-out-test")
    private lateinit var database: EventDatabase
    private lateinit var sync: AiMultiSync

    private val isButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button) and hasClickAction()
    private val picture = hasContentDescription("Account, Ana Ruiz") and isButton
    private val logOut = hasText("Log out") and isButton
    private val loggingOut = hasText("Logging out…")
    private val stay = hasText("Stay logged in") and isButton

    /** What a new app opens on. */
    private val offer = hasText("One workspace, on your phone and on the web") and isHeading()
    private val withoutAccount = hasText("Use it without an account") and isButton

    private fun tab(name: String) = hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    /** A task in the list, which says more than its title. */
    private fun task(title: String) = hasContentDescription("$title, ", substring = true) and hasClickAction()

    private object NoGoogle : GoogleAccounts {
        override suspend fun pick(activity: Activity, request: GoogleSignInRequest) = GoogleAnswer.Closed
        override suspend fun forget() = Unit
    }

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        System.setProperty("unfixed", InstrumentationRegistry.getArguments().getString("unfixed") ?: "false")
        LastVisitedPreferences.forget(context)
        ProxySelector.setDefault(InsteadOfThePc(server))
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        val attachedFiles = ServiceLocator.provideAttachedFiles(context)
        val recordings = PrivateAudioFiles(File(folder, "recordings"))
        val reminders = ServiceLocator.provideEventReminders(context)
        val files = FakeAiMultiFiles()
        val lock = Mutex()
        ServiceLocator.setAiMultiAccount(account)
        ServiceLocator.setAiMultiFiles(files)
        sync = RoomAiMultiSync(
            database, account, SyncServer(BuildConfig.AI_MULTI_URL), FakePushMessages(), reminders, files, ChangeBundles(scope), lock, scope,
        )
        val chats = RoomProjectChats(
            database, account, ChatServer(BuildConfig.AI_MULTI_URL, isOnline = { true }), drafts, ChatNotifier(context),
            ChatSendService.Outbox(context), ChatFiles(File(folder, "unsent"), File(folder, "copies")), ContentPickedFiles(context),
            AttachmentServer(BuildConfig.AI_MULTI_URL), scope,
        )
        val assistant = AiMultiAssistant(
            account, AssistantServer(BuildConfig.AI_MULTI_URL), sync, SharedDraftStore(context, name = "logging-out-test-assistant"), scope,
        )
        ServiceLocator.setAiMultiSync(sync)
        ServiceLocator.setProjectChats(chats)
        ServiceLocator.setAssistant(assistant)
        ServiceLocator.setDraftStore(drafts)
        ServiceLocator.setApartWork(RoomApartWork(database, recordings, attachedFiles, reminders))
        ServiceLocator.setNotesRepository(RoomNotesRepository(database, recordings, attachedFiles))
        ServiceLocator.setEventsRepository(RoomEventsRepository(database))
        ServiceLocator.setTasksRepository(RoomTasksRepository(database, attachedFiles))
        ServiceLocator.setLogOut(
            AiMultiLogOut(
                account, NoGoogle, sync, files, chats, assistant, SyncedWork(database, recordings, attachedFiles, reminders), lock,
                forgetUse = { forgetUse(context, drafts) }, scope, sendingLimit = 2 * LOG_OUT_MS,
            ),
        )

        server.put("project", "garden", "name" to "Garden")
        server.put("task", "roses", "title" to "Water the roses", "projectId" to "garden")
        server.put("note", "groceries", "title" to "Groceries", "content" to "Oat milk")
    }

    @After
    fun tearDown() {
        ProxySelector.setDefault(proxies)
        ServiceLocator.reset()
        LastVisitedPreferences.forget(context) // So the next test's app opens on the home screen.
        scope.cancel()
        server.close()
        database.close()
        folder.deleteRecursively()
    }

    private fun setSignedIn() {
        val ana = AccountStatus.Connected(canWrite = true, email = "ana@example.com", name = "Ana Ruiz")
        account.onServer = ana
        account.status.value = ana
    }

    /** Opens the app of someone who is signed in, on Tasks with the account's work, and closes it after [block]. */
    private fun onTasks(block: (ActivityScenario<MainActivity>) -> Unit) {
        setSignedIn()
        openApp {
            waitFor(home)
            tap(tab("Tasks"))
            waitFor(task("Water the roses"))
            // What is made here before the first sync is done isn't the account's yet, and stays.
            runBlocking { withTimeout(TIMEOUT_MS) { sync.status.first { it.syncedAt != null && !it.running } } }
            block(it)
        }
    }

    private fun openApp(block: (ActivityScenario<MainActivity>) -> Unit) = ActivityScenario.launch(MainActivity::class.java).use(block)

    private fun isThere(node: SemanticsMatcher) = try {
        composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty()
    } catch (e: IllegalStateException) {
        false // One activity has closed and the next hasn't drawn yet.
    }

    private fun waitFor(node: SemanticsMatcher, forMs: Long = TIMEOUT_MS) = composeRule.waitUntil(forMs) { isThere(node) }
    private fun waitUntilGone(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) { !isThere(node) }

    private fun tap(node: SemanticsMatcher) {
        waitFor(node)
        composeRule.onNode(node).tap()
    }

    /** Taps Log out on the account sheet, which it opens. */
    private fun logOut() {
        tap(picture)
        waitFor(logOut)
        composeRule.onNode(logOut).performScrollTo()
        tap(logOut)
    }

    /** Where the app's screens begin in its window, and the first page's words. */
    private fun ActivityScenario<MainActivity>.places(): Pair<Int, Rect> {
        val screens = IntArray(2)
        onActivity { it.findViewById<View>(android.R.id.content).getLocationInWindow(screens) }
        return screens[1] to composeRule.onNode(offer).fetchSemanticsNode().boundsInWindow
    }

    private fun onAiMulti() = server.inUse("task").map { it["title"] }.toSet()
    private fun addTask(title: String) = runBlocking { ServiceLocator.provideTasksRepository(context).insert(Task(title = title)) }

    @Test
    fun withEverythingSent_theAppOpensAsANewOneDoes_andNothingIsLeftOnThePhone() {
        val answers = CountDownLatch(1)
        onTasks {
            drafts.keep("note", mapOf("text" to "Not saved yet"))
            server.whileAnswering = { answers.await(TIMEOUT_MS, TimeUnit.MILLISECONDS) }
            addTask("Buy soil")
            waitFor(task("Buy soil"))
            logOut()
            waitFor(loggingOut)
            assertEquals("Nothing leaves before AI Multi has it all", 2, database.rows()["tasks"])

            answers.countDown()
            waitFor(offer, LOG_OUT_MS)
            composeRule.onNode(hasText("Sign in with email") and isButton).assertIsEnabled()
            assertEquals(setOf("Water the roses", "Buy soil"), onAiMulti())
            assertEquals("Every table", emptyMap<String, Int>(), database.rows())
            assertNull(drafts.draft("note"))

            // Home, and not Tasks, where the person was.
            tap(withoutAccount)
            waitFor(hasText("Welcome to AI Multi"))
            composeRule.onNode(tab("Home")).assertIsSelected()
            waitFor(hasText("Sign in") and isButton)
            composeRule.onAllNodes(picture).assertCountEquals(0)
            // The widget opens the note opened last, or the list when there is none.
            onMain { LastNoteWidget().onReceive(context, Intent(LastNoteWidget.ACTION_OPEN)) }
            waitFor(hasText("No notes yet"))
        }
    }

    /** Android 15 keeps the window then, and would make room for its bars and the keyboard itself. */
    @Test
    fun theFirstPage_isWhereANewAppHasIt_andReachesUnderTheBars() {
        lateinit var after: Pair<Int, Rect>
        onTasks {
            logOut()
            waitFor(offer, LOG_OUT_MS)
            after = it.places()
            android.util.Log.i("PROBE", "after logging out: $after")
        }
        openApp {
            waitFor(offer)
            android.util.Log.i("PROBE", "a new app: ${it.places()}")
            assertEquals(it.places(), after)
        }
        assertEquals(0, after.first)
    }

    @Test
    fun whatCantBeSent_isCountedFirst_andOnlyLostOnceThePersonSaysSo() {
        onTasks {
            server.isReachable = false
            listOf("Buy soil", "Dig a hole", "Call Ana").forEach { addTask(it) }
            val question = hasText("3 changes aren't on AI Multi yet")
            logOut()
            waitFor(question, LOG_OUT_MS)
            tap(stay)
            waitUntilGone(question)
            assertEquals("All of it is still here", 4, database.rows()["tasks"])

            tap(logOut)
            waitFor(question, LOG_OUT_MS)
            tap(hasText("Log out and lose them") and isButton)
            waitFor(offer, LOG_OUT_MS)
            assertEquals("Every table", emptyMap<String, Int>(), database.rows())
            assertEquals(setOf("Water the roses"), onAiMulti())
        }
    }

    @Test
    fun whatThePersonLeftOutOfTheAccount_staysOnThePhone() {
        account.status.value = AccountStatus.SignedOut
        addTask("Call the plumber")
        openApp {
            waitFor(home)
            tap(tab("Tasks"))
            waitFor(task("Call the plumber"))
            onMain {
                setSignedIn()
                sync.onConnect()
            }
            val leaveOut = hasText("Leave it out") and isButton
            waitFor(leaveOut)
            composeRule.onNode(leaveOut).performScrollTo()
            tap(leaveOut)
            waitUntilGone(task("Call the plumber"))

            logOut()
            waitFor(offer, LOG_OUT_MS)
            assertEquals("Only the task, with nothing about an account", mapOf("tasks" to 1), database.rows())
            tap(withoutAccount)
            tap(tab("Tasks"))
            waitFor(task("Call the plumber"))
            composeRule.onAllNodes(task("Water the roses")).assertCountEquals(0)
        }
        assertEquals("AI Multi never heard of it", setOf("Water the roses"), onAiMulti())
    }

    @Test
    fun itGoesOnWhileTheAppIsInTheBackground_whichThenOpensAsANewOne() {
        val answers = CountDownLatch(1)
        onTasks { app ->
            server.whileAnswering = { answers.await(TIMEOUT_MS, TimeUnit.MILLISECONDS) }
            addTask("Buy soil")
            logOut()
            waitFor(loggingOut)
            app.moveToState(Lifecycle.State.CREATED)
            answers.countDown()
            composeRule.waitUntil(LOG_OUT_MS) { account.status.value == AccountStatus.SignedOut }
            assertEquals("Every table", emptyMap<String, Int>(), database.rows())
            app.moveToState(Lifecycle.State.RESUMED)
            waitFor(offer)
            composeRule.onAllNodes(loggingOut).assertCountEquals(0)
        }
    }

    private companion object {
        /** Logging out reads and writes the database dozens of times, each half a second late with [SlowBackgroundWork]. */
        const val LOG_OUT_MS = 60_000L
    }
}

private fun onMain(change: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(change)

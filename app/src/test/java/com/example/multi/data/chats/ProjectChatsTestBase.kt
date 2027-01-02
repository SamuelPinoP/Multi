package com.example.multi.data.chats

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.multi.Project
import com.example.multi.data.EventDatabase
import com.example.multi.data.RoomTasksRepository
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.AuthProblem
import com.example.multi.data.attachments.AttachmentServer
import com.example.multi.data.attachments.PrivateAttachedFiles
import com.example.multi.testutil.FakeAiMultiAccount
import com.example.multi.testutil.FakeChatServer
import com.example.multi.testutil.FakeDraftStore
import com.example.multi.testutil.FakePickedFiles
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/** What the tests of the project chats need: the phone's side of them, and a server that answers as AI Multi does, over real HTTP. */
@RunWith(RobolectricTestRunner::class)
internal abstract class ProjectChatsTestBase {

    /** The notifications that show, by chat, and every one that was shown. */
    protected class Notifications : ChatNotifications {
        val shown = linkedMapOf<String, String>()
        val all = CopyOnWriteArrayList<String>()
        var hasSwitch = false

        override fun addSwitch() {
            hasSwitch = true
        }

        override fun show(projectId: String, name: String?, unread: Int) {
            shown[projectId] = "$unread in $name"
            all += "$unread in $name"
        }

        override fun cancel(projectId: String) {
            shown.remove(projectId)
        }

        override fun cancelAll() = shown.clear()
    }

    /** Whether Android is to send what waits. */
    protected class Outbox : ChatOutbox {
        var isWaiting = false

        override fun sendWhenConnected() {
            isWaiting = true
        }

        override fun cancel() {
            isWaiting = false
        }
    }

    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** Where the database runs its queries, and tells who observes it what changed, one after the other. */
    private val queries = Executors.newSingleThreadExecutor()
    protected val database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java)
        .setQueryExecutor(queries)
        .setTransactionExecutor(Dispatchers.IO.asExecutor())
        .build()
    protected val server = FakeChatServer()
    protected val account = FakeAiMultiAccount().apply { status.value = AccountStatus.Connected(canWrite = true) }
    protected val drafts = FakeDraftStore()
    protected val notifications = Notifications()
    protected val outbox = Outbox()
    protected val picked = FakePickedFiles()

    /** Where the phone keeps the files, and how much room it has. */
    @get:Rule
    val folder = TemporaryFolder()
    protected val unsent by lazy { File(folder.root, "unsent") }
    protected val copies by lazy { File(folder.root, "copies") }
    protected var freeSpace = Long.MAX_VALUE

    /** Whether Android says that the phone has a network. */
    @Volatile
    protected var hasNetwork = true

    /** One thread for all of it, as the app's main thread is. */
    protected val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val everything = SupervisorJob()

    /** What would have ended the app. */
    private val uncaught = CopyOnWriteArrayList<Throwable>()
    protected var scope = newScope()

    private fun newScope() = CoroutineScope(SupervisorJob(everything) + main + CoroutineExceptionHandler { _, e -> uncaught += e })

    @After
    fun tearDown() {
        // What still runs would open the database again after it closes, and fail in the middle of another test.
        runBlocking { within { everything.cancelAndJoin() } }
        main.close()
        server.close()
        database.close()
        queries.shutdown()
        assertEquals("Nothing ends the app", emptyList<Throwable>(), uncaught)
    }

    /** The chats as the app makes them, with what the phone kept: also when the app starts again. */
    protected fun newChats() =
        RoomProjectChats(
            database, account, ChatServer(server.origin, isOnline = { hasNetwork }), drafts, notifications, outbox,
            newFiles(), picked, AttachmentServer(server.origin), scope,
            now = { server.now },
        )

    /** What the phone has of the messages' files, as the app reads it when it starts. */
    private fun newFiles() = ChatFiles(unsent, copies, freeSpace = { freeSpace }, now = { server.now })

    protected suspend fun chats(): RoomProjectChats {
        val chats = newChats()
        within { chats.state.first { it.availability != ChatAvailability.UNKNOWN } }
        return chats
    }

    /**
     * The app ends, with all that was under way in it, and Android starts it
     * again, such as for a push message: with no screen, nobody has read the
     * phone's connection yet.
     */
    protected fun restarted(): RoomProjectChats {
        scope.cancel()
        scope = newScope()
        account.saved = account.status.value
        account.status.value = null
        return newChats()
    }

    protected fun test(block: suspend CoroutineScope.(RoomProjectChats) -> Unit) = runBlocking(main) { block(chats()) }

    protected suspend fun <T> within(wait: suspend CoroutineScope.() -> T): T = withTimeout(WAIT_MS, wait)

    /** Waits until the app knows what was just written to the database, which first finds out that something changed, then asks what. */
    protected suspend fun letTheAppKnow() = repeat(2) { withContext(queries.asCoroutineDispatcher()) {} }

    protected suspend fun ProjectChats.messages(projectId: String = SITE) = observeMessages(projectId).first()
    protected suspend fun ProjectChats.texts(projectId: String = SITE) = messages(projectId).map { it.text }
    protected suspend fun ProjectChats.chat(projectId: String = SITE) = observeChat(projectId).first()

    /** Waits until the chat has these messages. */
    protected suspend fun ProjectChats.waitFor(vararg texts: String, projectId: String = SITE) =
        within { observeMessages(projectId).first { messages -> messages.map { it.text } == texts.toList() } }

    protected suspend fun ProjectChats.waitForState(state: MessageState, text: String) =
        within { observeMessages(SITE).first { messages -> messages.any { it.text == text && it.state == state } } }

    /** Opens a chat, as its page does, and waits for the answer. */
    protected suspend fun ProjectChats.open(projectId: String = SITE): ShownChat {
        show(projectId)
        return within { shown.first { it?.projectId == projectId && !it.isLoading } }!!
    }

    protected suspend fun problemOf(work: suspend () -> Unit): ChatProblem = try {
        work()
        throw AssertionError("It worked")
    } catch (e: ChatException) {
        e.problem
    }

    protected fun website() = server.add(SITE, "Website redesign")

    /** Makes a project on the phone, and returns its ID. */
    protected suspend fun project(name: String): String {
        val tasks = RoomTasksRepository(database, PrivateAttachedFiles(context))
        tasks.insertProject(Project(uuid = "", name = name, color = null))
        return tasks.observeProjects().first().single { it.name == name }.uuid
    }

    /** Every request fails while this runs, as without a connection. */
    protected suspend fun offline(block: suspend () -> Unit) {
        account.problem = AuthProblem.Unreachable
        block()
        account.problem = null
    }

    /** Nothing of the chats can be read or kept while this runs, as when the database's file can't be opened (#1018). */
    protected suspend fun unreadable(block: suspend () -> Unit) {
        val tables = listOf("chats", "chat_messages")
        tables.forEach { database.openHelper.writableDatabase.execSQL("ALTER TABLE `$it` RENAME TO `away_$it`") }
        block()
        letTheAppKnow()
        tables.forEach { database.openHelper.writableDatabase.execSQL("ALTER TABLE `away_$it` RENAME TO `$it`") }
    }

    protected companion object {
        const val SITE = "site"
        const val WAIT_MS = 10_000L
    }
}

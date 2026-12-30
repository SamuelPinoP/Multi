package com.example.multi.data.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.multi.Event
import com.example.multi.Label
import com.example.multi.Note
import com.example.multi.Project
import com.example.multi.Task
import com.example.multi.data.EventDatabase
import com.example.multi.data.RoomEventsRepository
import com.example.multi.data.RoomNotesRepository
import com.example.multi.data.RoomTasksRepository
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.AiMultiLogOut
import com.example.multi.data.account.LogOut
import com.example.multi.data.attachments.AiMultiFiles
import com.example.multi.data.attachments.AttachmentServer
import com.example.multi.data.attachments.PrivateAttachedFiles
import com.example.multi.data.attachments.RoomAiMultiFiles
import com.example.multi.data.chats.ProjectChats
import com.example.multi.testutil.FakeAiMultiAccount
import com.example.multi.testutil.FakeAiMultiFiles
import com.example.multi.testutil.FakeAssistant
import com.example.multi.testutil.FakeAudioFiles
import com.example.multi.testutil.FakeDraftStore
import com.example.multi.testutil.FakeEventReminders
import com.example.multi.testutil.FakeFileJobs
import com.example.multi.testutil.FakeGoogleAccounts
import com.example.multi.testutil.FakeProjectChats
import com.example.multi.testutil.FakePushMessages
import com.example.multi.testutil.FakeSyncOutbox
import com.example.multi.testutil.FakeSyncServer
import com.example.multi.testutil.count
import com.example.multi.testutil.rows
import com.example.multi.ui.goals.isGoalsBox
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import java.nio.file.Files
import java.util.concurrent.Executors

/**
 * Phones with Multi that are connected to the AI Multi at [server], each with
 * a database and a storage of its own. They all share one clock with it, which
 * never shows the same time twice, so what happens later is later everywhere.
 *
 * @param withFiles whether they keep the files on tasks and notes in step too (#864). Without, they only note what sync tells them.
 */
internal class SyncedPhones(private val server: FakeSyncServer, private val withFiles: Boolean = false) : AutoCloseable {

    private val all = mutableListOf<SyncedPhone>()
    private var time = 1_800_000_000_000L

    init {
        server.now = ::tick
    }

    private fun tick(): Long = ++time

    /** Lets [millis] go by. */
    fun later(millis: Long) {
        time += millis
    }

    /** @param clockError how far the phone's clock is ahead of everyone else's. */
    fun add(clockError: Long = 0L): SyncedPhone {
        // Each is another device to AI Multi, which knows them by their tokens.
        val token = if (all.isEmpty()) server.token else "${server.token}-${all.size + 1}"
        return SyncedPhone(server.origin, now = { tick() + clockError }, token, withFiles).also { all += it }
    }

    override fun close() {
        all.forEach { it.close() }
        server.close()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
internal class SyncedPhone(
    private val origin: String,
    val now: () -> Long,
    token: String,
    private val withFiles: Boolean,
) : AutoCloseable {

    /** Where the database runs its queries, and tells who observes it what changed, one after the other. */
    private val queries = Executors.newSingleThreadExecutor()
    val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), EventDatabase::class.java)
        .allowMainThreadQueries()
        .setQueryExecutor(queries)
        .setTransactionExecutor(Dispatchers.IO.asExecutor())
        .build()

    /** The phone's storage, how much of it is left, and the files attached to tasks and notes in it. */
    private val folder = Files.createTempDirectory("attachments").toFile()
    val audio = FakeAudioFiles()
    var freeSpace = Long.MAX_VALUE
    var attachedFiles = PrivateAttachedFiles(folder) { freeSpace }
        private set
    var notes = newNotes()
        private set
    var tasks = newTasks()
        private set
    val events = RoomEventsRepository(db, Dispatchers.Unconfined, now)
    val account = FakeAiMultiAccount().apply {
        accessToken = token
        status.value = AccountStatus.Connected(canWrite = true)
    }
    val reminders = FakeEventReminders()
    val firebase = FakePushMessages()
    val jobs = FakeFileJobs()

    /** What Android was asked to do, which it keeps when the app ends: see [startJob]. */
    val outbox = FakeSyncOutbox()
    var isOnline = true
    val assistant = FakeAssistant()
    val googleAccounts = FakeGoogleAccounts()
    val drafts = FakeDraftStore()
    var isOnWifi = false
    private val background = SupervisorJob()

    /** The clock by which changes wait to go out while the app is open. Only [wait] moves it on. */
    private val clock = TestCoroutineScheduler()
    private val waiting = Job()
    private val changes = Mutex()
    var files = newFiles()
        private set
    var sync = newSync()
        private set

    /** The app ends, whatever it's doing. */
    fun end() {
        background.cancelChildren()
        waiting.cancelChildren()
    }

    /** The app starts again, with only what the database and the storage kept. */
    fun restart() {
        attachedFiles = PrivateAttachedFiles(folder) { freeSpace }
        notes = newNotes()
        tasks = newTasks()
        files = newFiles()
        sync = newSync()
    }

    /** The app has ended, and Android starts it. It knows what the phone keeps, and nobody has asked who is signed in yet. */
    fun startAgain() {
        end()
        restart()
        account.saved = account.status.value
        account.status.value = null
    }

    /** What is in the folder of the attached files, by name. */
    fun stored(): Map<String, ByteArray> = folder.listFiles().orEmpty().associate { it.name to it.readBytes() }

    private fun newNotes() = RoomNotesRepository(db, audio, attachedFiles, Dispatchers.Unconfined, now)

    private fun newTasks() = RoomTasksRepository(db, attachedFiles, Dispatchers.Unconfined, now)

    private fun newFiles(): AiMultiFiles = if (withFiles) {
        RoomAiMultiFiles(
            database = db,
            files = attachedFiles,
            account = account,
            server = AttachmentServer(origin),
            jobs = jobs,
            changes = changes,
            isUnmetered = { isOnWifi },
            scope = CoroutineScope(Dispatchers.Unconfined + background),
            now = now,
        )
    } else {
        FakeAiMultiFiles()
    }

    /** Sync as a new run of the app has it: with only what the database kept. */
    fun newSync(): AiMultiSync = RoomAiMultiSync(
        database = db,
        account = account,
        server = SyncServer(origin, isOnline = { isOnline }),
        messages = firebase,
        reminders = reminders,
        files = files,
        bundles = ChangeBundles(CoroutineScope(StandardTestDispatcher(clock) + waiting)),
        outbox = outbox,
        lock = changes,
        scope = CoroutineScope(Dispatchers.Unconfined + background),
        now = now,
        messagePause = 100L,
    )

    /** There's a connection, which is what Android was waiting for. */
    suspend fun connect() {
        isOnline = true
        startJob()
    }

    /** Android sends what waits, if it was asked to, and does it again later if that didn't work. */
    suspend fun startJob() {
        if (outbox.isWaiting) outbox.isWaiting = !sync.sendWaiting()
        settle()
    }

    /** Waits until what [AiMultiSync.onOpen], [AiMultiSync.onLeave] and the like started is over, with what that led to. */
    suspend fun settle() {
        do {
            val started = background.children.toList()
            started.joinAll()
        } while (started.isNotEmpty())
    }

    /** The app hears of what was written just now: the database first finds out that something changed, then asks what. */
    fun noticeChanges() = repeat(2) {
        queries.submit { }.get()
        clock.runCurrent()
    }

    /** Lets [millis] go by with the app open, and waits until what that started is over. */
    suspend fun wait(millis: Long) {
        noticeChanges() // So they count from now.
        clock.advanceTimeBy(millis)
        do {
            clock.runCurrent()
            val started = background.children.toList()
            started.joinAll()
        } while (started.isNotEmpty())
    }

    /** Syncs, and waits until the files that this brings news of have come and gone. */
    suspend fun syncAll() {
        sync.sync()
        settle()
    }

    /** The person adds what is only on the phone to their account: the item [uuid], or all of it. Or they try again. */
    suspend fun upload(uuid: String? = null) {
        sync.onUpload(uuid)
        settle()
    }

    /** The person leaves what was on the phone out of their account. */
    suspend fun leaveOut() {
        sync.onLeaveOut()
        settle()
    }

    /** What the account's work is, and what of it would be lost. */
    val syncedWork: SyncedWork get() = SyncedWork(db, audio, attachedFiles, reminders, Dispatchers.Unconfined, now)

    /** Logging out as a new run of the app has it. */
    fun newLogOut(chats: ProjectChats = FakeProjectChats(), sendingLimit: Long = 10_000L): LogOut = AiMultiLogOut(
        account, googleAccounts, sync, files, chats, assistant, syncedWork, changes,
        forgetUse = { drafts.dropAllBut(::isGoalsBox) },
        scope = CoroutineScope(Dispatchers.Unconfined + background),
        sendingLimit = sendingLimit,
    )

    /**
     * Nobody is signed in any more, and nobody logged out: the phone can't read its tokens, or the person signed out before
     * #909. All their work is still here.
     */
    suspend fun loseSignIn() {
        account.status.value = AccountStatus.SignedOut
        sync.onSignOut()
        settle()
    }

    /** AI Multi ends the sign-in, and the app opens again. */
    suspend fun endSignIn() {
        account.status.value = AccountStatus.Disconnected
        sync.onOpen()
        settle()
    }

    /** The person signs in, to the account that the server has now. */
    suspend fun signIn(canWrite: Boolean = true) {
        account.signedInAt = now()
        account.status.value = AccountStatus.Connected(canWrite = canWrite)
        sync.onConnect()
        settle()
    }

    override fun close() {
        waiting.cancel()
        db.close()
        queries.shutdown()
        folder.deleteRecursively()
    }

    /** Reads and deletes what is only on the phone. */
    val apartWork: ApartWork = RoomApartWork(db, audio, attachedFiles, reminders, Dispatchers.Unconfined)

    /** What is on the phone but not in the account, by title: whether the person is asked about it, left it out, or neither. */
    suspend fun apart(): Map<String, Int> = sync.apart.first().associate { it.title to it.why }

    /** What the app's lists have, by title or name. */
    suspend fun listed(): Set<String> = notes.getNotes().map { it.header.ifBlank { it.content } }.toSet() + events.getEvents().map { it.title } +
        tasks.observeTasks().first().map { it.title } + tasks.observeProjects().first().map { it.name } + tasks.observeLabels().first().map { it.name }

    suspend fun status(): SyncStatus = sync.status.first()
    suspend fun problem(): SyncProblem? = status().problem

    suspend fun note(title: String): Note = notes.getNotes().single { it.header == title }
    suspend fun task(title: String): Task = tasks.observeTasks().first().single { it.title == title }
    suspend fun event(title: String): Event = events.getEvents().single { it.title == title }
    suspend fun label(name: String): Label = tasks.observeLabels().first().single { it.name == name }
    suspend fun project(name: String): Project = tasks.observeProjects().first().single { it.name == name }

    // What a person does on a screen: changes the item as it was when they opened it.
    suspend fun edit(note: Note, change: Note.() -> Note) = notes.update(note.change(), from = note)
    suspend fun edit(task: Task, change: Task.() -> Task) = tasks.update(task.change(), from = task)
    suspend fun edit(event: Event, change: Event.() -> Event) = events.update(event.change(), from = event)

    /** The ID on both sides of the row [id] in [table]. */
    fun uuid(table: String, id: Long): String = db.query("SELECT uuid FROM $table WHERE id = ?", arrayOf(id)).use {
        check(it.moveToFirst()) { "No row $id in $table" }
        it.getString(0)
    }

    fun count(table: String): Int = db.count(table)

    /** All that the phone knows: see [EventDatabase.rows]. */
    fun rows(): Map<String, Int> = db.rows()
}

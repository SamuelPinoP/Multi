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
import com.example.multi.testutil.FakeAiMultiAccount
import com.example.multi.testutil.FakeAudioFiles
import com.example.multi.testutil.FakeEventReminders
import com.example.multi.testutil.FakePushMessages
import com.example.multi.testutil.FakeSyncServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import java.util.concurrent.Executors

/**
 * Phones with Multi that are connected to the AI Multi at [server], each with
 * a database of its own. They all share one clock with it, which never shows
 * the same time twice, so what happens later is later everywhere.
 */
internal class SyncedPhones(private val server: FakeSyncServer) : AutoCloseable {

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
    fun add(clockError: Long = 0L) = SyncedPhone(server.origin, now = { tick() + clockError }).also { all += it }

    override fun close() {
        all.forEach { it.close() }
        server.close()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
internal class SyncedPhone(private val origin: String, val now: () -> Long) : AutoCloseable {

    /** Where the database runs its queries, and tells who observes it what changed, one after the other. */
    private val queries = Executors.newSingleThreadExecutor()
    val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), EventDatabase::class.java)
        .allowMainThreadQueries()
        .setQueryExecutor(queries)
        .setTransactionExecutor(Dispatchers.IO.asExecutor())
        .build()
    val notes = RoomNotesRepository(db, FakeAudioFiles(), Dispatchers.Unconfined, now)
    val tasks = RoomTasksRepository(db, Dispatchers.Unconfined, now)
    val events = RoomEventsRepository(db, Dispatchers.Unconfined, now)
    val account = FakeAiMultiAccount().apply { status.value = AccountStatus.Connected(canWrite = true) }
    val reminders = FakeEventReminders()
    val firebase = FakePushMessages()
    private val background = Job()

    /** The clock by which changes wait to go out while the app is open. Only [wait] moves it on. */
    private val clock = TestCoroutineScheduler()
    private val waiting = Job()
    val sync = newSync()

    /** Sync as a new run of the app has it: with only what the database kept. */
    fun newSync(): AiMultiSync = RoomAiMultiSync(
        database = db,
        account = account,
        server = SyncServer(origin),
        messages = firebase,
        reminders = reminders,
        bundles = ChangeBundles(CoroutineScope(StandardTestDispatcher(clock) + waiting)),
        scope = CoroutineScope(Dispatchers.Unconfined + background),
        now = now,
        messagePause = 100L,
    )

    /** Waits until what [AiMultiSync.onOpen], [AiMultiSync.onLeave] and the like started is over. */
    suspend fun settle() = background.children.forEach { it.join() }

    /** Lets [millis] go by with the app open, and waits until what that started is over. */
    suspend fun wait(millis: Long) {
        // What was written just now counts from now: the database first finds out that something changed, then asks what.
        repeat(2) {
            queries.submit { }.get()
            clock.runCurrent()
        }
        clock.advanceTimeBy(millis)
        do {
            clock.runCurrent()
            val started = background.children.toList()
            started.joinAll()
        } while (started.isNotEmpty())
    }

    /** The person lets what was on the phone before it was connected go up, or tries again. */
    suspend fun upload() {
        sync.onUpload()
        settle()
    }

    override fun close() {
        waiting.cancel()
        db.close()
        queries.shutdown()
    }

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

    fun count(table: String): Int = db.query("SELECT COUNT(*) FROM $table", null).use {
        it.moveToFirst()
        it.getInt(0)
    }
}

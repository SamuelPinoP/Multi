package com.example.multi.data

import androidx.room.withTransaction
import com.example.multi.Event
import com.example.multi.TrashedEvent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Single source of truth for events and the events trash.
 *
 * Like [NotesRepository], it hides Room from the rest of the app: callers work
 * with [Event] and [TrashedEvent] and never see an entity or a DAO, so the
 * ViewModels can be tested against a fake, and sync (#741) works without the
 * screens knowing about it. Reminders are not its job: see [EventReminders].
 */
interface EventsRepository {

    /** Emits every event, in the order they were added, and re-emits on every change. */
    fun observeEvents(): Flow<List<Event>>

    /**
     * Emits the events with every one of [words] in their title, their
     * description or their address (#765), in no particular order, and re-emits
     * on every change. There has to be a word to look for.
     */
    fun search(words: SearchWords): Flow<List<Event>>

    /** One-shot read, for background work such as rescheduling reminders after a reboot. */
    suspend fun getEvents(): List<Event>

    /** Inserts [event] and returns its new ID. */
    suspend fun insert(event: Event): Long

    /**
     * Saves what the person changed: [event] is the event as they have it now,
     * and [from] as they opened it. What they left alone stays as it is saved,
     * which may be newer if sync changed it meanwhile.
     */
    suspend fun update(event: Event, from: Event)

    /** Deletes [event] for good, without going through the trash. */
    suspend fun delete(event: Event)

    /**
     * Moves [event] to the trash, as it is given, with the time it was
     * deleted. It keeps its ID, its `uuid` and its reminder time.
     */
    suspend fun moveToTrash(event: Event)

    /** Emits the trash, most recently deleted first, and re-emits on every change. */
    fun observeTrash(): Flow<List<TrashedEvent>>

    /**
     * Puts [event] back among the events, with its ID, its `uuid` and its
     * reminder time, and returns it as it is back, so its reminder can be set
     * again. Returns null, and changes nothing, if it is no longer in the trash.
     */
    suspend fun restore(event: TrashedEvent): Event?

    /** Deletes [event], which is in the trash, for good. */
    suspend fun deleteForever(event: TrashedEvent)

    /** Deletes everything in the trash for good. */
    suspend fun emptyTrash()

    /** Deletes for good the events that have been in the trash longer than [retentionMillis]. */
    suspend fun purgeExpiredTrash(retentionMillis: Long = DEFAULT_TRASH_RETENTION_MILLIS)

    companion object {
        /** Deleted events are kept in the trash for 30 days, like notes. */
        const val DEFAULT_TRASH_RETENTION_MILLIS: Long = 30L * 24 * 60 * 60 * 1000
    }
}

/**
 * Room-backed [EventsRepository].
 *
 * It is the only code that writes an event's `uuid`, `updatedAt`, `deletedAt`
 * and `purged` (see the top of `EventDatabase.kt`): a new event gets a new
 * uuid, every write sets `updatedAt` from [now], and a deleted event stays in
 * `events`, in the trash and then as a tombstone, so it keeps its ID and uuid.
 *
 * @param ioDispatcher injected so tests can run the work on a deterministic
 *   dispatcher; [Dispatchers.IO] in the app.
 * @param now injected clock, so trash timestamps, the 30-day purge and
 *   `updatedAt` are testable.
 */
class RoomEventsRepository(
    private val database: EventDatabase,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
) : EventsRepository {

    private val eventDao = database.eventDao()

    override fun observeEvents(): Flow<List<Event>> =
        eventDao.observeEvents().map { entities -> entities.map(EventEntity::toModel) }

    override fun search(words: SearchWords): Flow<List<Event>> =
        eventDao.search(words.query("*", "events", listOf("title", "description", "address")))
            .map { entities -> entities.map(EventEntity::toModel) }

    override suspend fun getEvents(): List<Event> = withContext(ioDispatcher) {
        eventDao.getEvents().map(EventEntity::toModel)
    }

    override suspend fun insert(event: Event): Long = withContext(ioDispatcher) {
        eventDao.insert(event.toEntity(uuid = newUuid(), updatedAt = now()))
    }

    override suspend fun update(event: Event, from: Event): Unit = withContext(ioDispatcher) {
        // Read and written in one transaction, so an event that is deleted meanwhile stays deleted.
        database.withTransaction {
            val saved = eventDao.getEvent(event.id) ?: return@withTransaction
            val edited = event.rebased(from = from, onto = saved.toModel())
            val updatedAt = if (edited.syncsAs(saved.toModel())) saved.updatedAt else now()
            eventDao.update(edited.toEntity(uuid = saved.uuid, updatedAt = updatedAt))
        }
    }

    override suspend fun delete(event: Event): Unit = withContext(ioDispatcher) {
        eventDao.delete(event.id, time = now())
    }

    override suspend fun moveToTrash(event: Event): Unit = withContext(ioDispatcher) {
        database.withTransaction {
            // An event that is gone, or already deleted, stays as it is.
            val saved = eventDao.getEvent(event.id) ?: return@withTransaction
            val deletedAt = now()
            eventDao.update(event.toEntity(uuid = saved.uuid, updatedAt = deletedAt, deletedAt = deletedAt))
        }
    }

    override fun observeTrash(): Flow<List<TrashedEvent>> =
        eventDao.observeTrash().map { entities -> entities.map(EventEntity::toTrashedEvent) }

    override suspend fun restore(event: TrashedEvent): Event? = withContext(ioDispatcher) {
        database.withTransaction {
            if (eventDao.restore(event.id, time = now()) == 0) null else eventDao.getEvent(event.id)?.toModel()
        }
    }

    override suspend fun deleteForever(event: TrashedEvent): Unit = withContext(ioDispatcher) {
        eventDao.purge(event.id, time = now())
    }

    override suspend fun emptyTrash(): Unit = withContext(ioDispatcher) {
        eventDao.purgeTrash(deletedBefore = Long.MAX_VALUE, time = now())
    }

    override suspend fun purgeExpiredTrash(retentionMillis: Long): Unit = withContext(ioDispatcher) {
        val time = now()
        eventDao.purgeTrash(deletedBefore = time - retentionMillis, time = time)
    }
}

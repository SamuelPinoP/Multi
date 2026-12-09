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
 * ViewModels can be tested against a fake and sync can later be added here
 * without touching the screens. Reminders are not its job: see [EventReminders].
 */
interface EventsRepository {

    /** Emits every event, in the order they were added, and re-emits on every change. */
    fun observeEvents(): Flow<List<Event>>

    /** One-shot read, for background work such as rescheduling reminders after a reboot. */
    suspend fun getEvents(): List<Event>

    /** Inserts [event] and returns its new ID. */
    suspend fun insert(event: Event): Long

    /** Saves changes to an existing [event]. */
    suspend fun update(event: Event)

    /** Removes [event] for good, without going through the trash. */
    suspend fun delete(event: Event)

    /**
     * Copies [event] into the trash with the time it was deleted and its `uuid`,
     * then removes it from the events, all or nothing.
     */
    suspend fun moveToTrash(event: Event)

    /** Emits the trash, most recently deleted first, and re-emits on every change. */
    fun observeTrash(): Flow<List<TrashedEvent>>

    /**
     * Puts [event] back among the events, with the `uuid` it had, and takes it
     * out of the trash, all or nothing. The trash doesn't keep reminder times,
     * so the restored event has no reminder. Returns the restored event's new ID.
     */
    suspend fun restore(event: TrashedEvent): Long

    /** Removes [event] from the trash for good. */
    suspend fun deleteForever(event: TrashedEvent)

    /** Removes everything in the trash for good. */
    suspend fun emptyTrash()

    /** Removes for good the events that have been in the trash longer than [retentionMillis]. */
    suspend fun purgeExpiredTrash(retentionMillis: Long = DEFAULT_TRASH_RETENTION_MILLIS)

    companion object {
        /** Deleted events are kept in the trash for 30 days, like notes. */
        const val DEFAULT_TRASH_RETENTION_MILLIS: Long = 30L * 24 * 60 * 60 * 1000
    }
}

/**
 * Room-backed [EventsRepository].
 *
 * It is the only code that writes an event's `uuid` and `updatedAt` (see
 * [newUuid]): a new event gets a new uuid, every write sets `updatedAt` from
 * [now], and an event keeps its uuid in the trash and when it comes back.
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
    private val trashedEventDao = database.trashedEventDao()

    override fun observeEvents(): Flow<List<Event>> =
        eventDao.observeEvents().map { entities -> entities.map(EventEntity::toModel) }

    override suspend fun getEvents(): List<Event> = withContext(ioDispatcher) {
        eventDao.getEvents().map(EventEntity::toModel)
    }

    override suspend fun insert(event: Event): Long = withContext(ioDispatcher) {
        eventDao.insert(event.toEntity(uuid = newUuid(), updatedAt = now()))
    }

    override suspend fun update(event: Event): Unit = withContext(ioDispatcher) {
        // An event that is gone stays gone; one that is saved keeps its uuid.
        val saved = eventDao.getEvent(event.id) ?: return@withContext
        eventDao.update(event.toEntity(uuid = saved.uuid, updatedAt = now()))
    }

    override suspend fun delete(event: Event): Unit = withContext(ioDispatcher) {
        eventDao.delete(event.id)
    }

    override suspend fun moveToTrash(event: Event): Unit = withContext(ioDispatcher) {
        // All or nothing, so an event is never left among the events and in the trash with the same uuid.
        database.withTransaction {
            val deletedAt = now()
            val uuid = eventDao.getEvent(event.id)?.uuid ?: newUuid()
            trashedEventDao.insert(
                TrashedEvent(
                    title = event.title,
                    description = event.description,
                    date = event.date,
                    address = event.address,
                    deleted = deletedAt,
                ).toEntity(uuid = uuid, updatedAt = deletedAt)
            )
            eventDao.delete(event.id)
        }
    }

    override fun observeTrash(): Flow<List<TrashedEvent>> =
        trashedEventDao.observeEvents().map { entities -> entities.map(TrashedEventEntity::toModel) }

    override suspend fun restore(event: TrashedEvent): Long = withContext(ioDispatcher) {
        database.withTransaction {
            val uuid = trashedEventDao.getEvent(event.id)?.uuid ?: newUuid()
            val id = eventDao.insert(
                Event(
                    title = event.title,
                    description = event.description,
                    date = event.date,
                    address = event.address,
                ).toEntity(uuid = uuid, updatedAt = now())
            )
            trashedEventDao.delete(event.id)
            id
        }
    }

    override suspend fun deleteForever(event: TrashedEvent): Unit = withContext(ioDispatcher) {
        trashedEventDao.delete(event.id)
    }

    override suspend fun emptyTrash(): Unit = withContext(ioDispatcher) {
        trashedEventDao.deleteAll()
    }

    override suspend fun purgeExpiredTrash(retentionMillis: Long): Unit = withContext(ioDispatcher) {
        trashedEventDao.deleteExpired(now() - retentionMillis)
    }
}

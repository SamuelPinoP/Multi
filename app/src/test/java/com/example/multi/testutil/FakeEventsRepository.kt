package com.example.multi.testutil

import com.example.multi.Event
import com.example.multi.TrashedEvent
import com.example.multi.data.EventsRepository
import com.example.multi.data.SearchWords
import com.example.multi.data.rebased
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * In-memory [EventsRepository] for fast, deterministic unit tests: two
 * [MutableStateFlow]s that behave like Room's change notifications. Like Room,
 * an event keeps its ID and its reminder time in the trash and when it comes
 * back, so give the events and the trash different IDs.
 */
class FakeEventsRepository(
    initialEvents: List<Event> = emptyList(),
    initialTrash: List<TrashedEvent> = emptyList(),
    private val now: () -> Long = { 0L },
) : EventsRepository {

    /** An event in the trash: all of it, as Room keeps it, and when it was deleted. */
    private data class Trashed(val event: Event, val deleted: Long) {
        fun toTrashedEvent() =
            TrashedEvent(event.id, event.title, event.description, event.date, event.address, deleted, event.startTime)
    }

    private val events = MutableStateFlow(initialEvents)
    private val trash = MutableStateFlow(
        initialTrash.map {
            val event = Event(it.id, it.title, it.description, it.date, it.address, startTime = it.startTime)
            Trashed(event, it.deleted)
        }
    )
    private var nextEventId = ((initialEvents.map { it.id } + initialTrash.map { it.id }).maxOrNull() ?: 0L) + 1

    val currentEvents: List<Event> get() = events.value
    val currentTrash: List<TrashedEvent> get() = trash.value.map(Trashed::toTrashedEvent)

    var purgeCallCount = 0
        private set

    /** When true, [observeEvents], [search] and [observeTrash] fail, to exercise the error messages. */
    var failObserve = false

    /** When true, every write fails, to exercise the error messages. */
    var failWrites = false

    override fun observeEvents(): Flow<List<Event>> {
        if (failObserve) return flow { throw IllegalStateException("boom") }
        return events.asStateFlow()
    }

    override fun search(words: SearchWords): Flow<List<Event>> = observeEvents().map { events ->
        // Takes (virtual) time like a real database read, so code that doesn't wait for it fails tests.
        delay(1)
        events.filter { words.areIn(it.title, it.description, it.address) }
    }

    override suspend fun getEvents(): List<Event> = events.value

    override suspend fun insert(event: Event): Long {
        checkWrite()
        val id = nextEventId++
        events.value = events.value + event.copy(id = id)
        return id
    }

    override suspend fun update(event: Event, from: Event) {
        checkWrite()
        events.value = events.value.map { if (it.id == event.id) event.rebased(from = from, onto = it) else it }
    }

    override suspend fun delete(event: Event) {
        checkWrite()
        events.value = events.value.filterNot { it.id == event.id }
    }

    override suspend fun moveToTrash(event: Event) {
        checkWrite()
        // Like Room: an event that is gone, or already in the trash, stays as it is.
        if (events.value.none { it.id == event.id }) return
        events.value = events.value.filterNot { it.id == event.id }
        trash.value = listOf(Trashed(event, deleted = now())) + trash.value
    }

    override fun observeTrash(): Flow<List<TrashedEvent>> {
        if (failObserve) return flow { throw IllegalStateException("boom") }
        return trash.map { it.map(Trashed::toTrashedEvent) }
    }

    override suspend fun restore(event: TrashedEvent): Event? {
        checkWrite()
        val trashed = trash.value.firstOrNull { it.event.id == event.id } ?: return null
        trash.value = trash.value - trashed
        events.value = events.value + trashed.event
        return trashed.event
    }

    override suspend fun deleteForever(event: TrashedEvent) {
        checkWrite()
        trash.value = trash.value.filterNot { it.event.id == event.id }
    }

    override suspend fun emptyTrash() {
        checkWrite()
        trash.value = emptyList()
    }

    override suspend fun purgeExpiredTrash(retentionMillis: Long) {
        purgeCallCount++
        // Takes (virtual) time like a real database write, so code that doesn't wait for the purge fails tests.
        delay(1)
        trash.value = trash.value.filter { it.deleted >= now() - retentionMillis }
    }

    private fun checkWrite() {
        if (failWrites) throw IllegalStateException("disk full")
    }
}

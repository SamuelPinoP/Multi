package com.example.multi.testutil

import com.example.multi.Event
import com.example.multi.TrashedEvent
import com.example.multi.data.EventsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow

/**
 * In-memory [EventsRepository] for fast, deterministic unit tests: two
 * [MutableStateFlow]s that behave like Room's change notifications.
 */
class FakeEventsRepository(
    initialEvents: List<Event> = emptyList(),
    initialTrash: List<TrashedEvent> = emptyList(),
    private val now: () -> Long = { 0L },
) : EventsRepository {

    private val events = MutableStateFlow(initialEvents)
    private val trash = MutableStateFlow(initialTrash)
    private var nextEventId = (initialEvents.maxOfOrNull { it.id } ?: 0L) + 1
    private var nextTrashId = (initialTrash.maxOfOrNull { it.id } ?: 0L) + 1

    val currentEvents: List<Event> get() = events.value
    val currentTrash: List<TrashedEvent> get() = trash.value

    var purgeCallCount = 0
        private set

    /** When true, [observeEvents] fails, to exercise the error message. */
    var failObserve = false

    /** When true, every write fails, to exercise the error messages. */
    var failWrites = false

    override fun observeEvents(): Flow<List<Event>> {
        if (failObserve) return flow { throw IllegalStateException("boom") }
        return events.asStateFlow()
    }

    override suspend fun getEvents(): List<Event> = events.value

    override suspend fun insert(event: Event): Long {
        checkWrite()
        val id = nextEventId++
        events.value = events.value + event.copy(id = id)
        return id
    }

    override suspend fun update(event: Event) {
        checkWrite()
        events.value = events.value.map { if (it.id == event.id) event else it }
    }

    override suspend fun delete(event: Event) {
        checkWrite()
        events.value = events.value.filterNot { it.id == event.id }
    }

    override suspend fun moveToTrash(event: Event) {
        checkWrite()
        val trashed = TrashedEvent(
            id = nextTrashId++,
            title = event.title,
            description = event.description,
            date = event.date,
            address = event.address,
            deleted = now(),
        )
        trash.value = listOf(trashed) + trash.value
        events.value = events.value.filterNot { it.id == event.id }
    }

    override fun observeTrash(): Flow<List<TrashedEvent>> = trash.asStateFlow()

    override suspend fun restore(event: TrashedEvent): Long {
        checkWrite()
        val id = insert(
            Event(title = event.title, description = event.description, date = event.date, address = event.address)
        )
        trash.value = trash.value.filterNot { it.id == event.id }
        return id
    }

    override suspend fun deleteForever(event: TrashedEvent) {
        checkWrite()
        trash.value = trash.value.filterNot { it.id == event.id }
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

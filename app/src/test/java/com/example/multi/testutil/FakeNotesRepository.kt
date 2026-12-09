package com.example.multi.testutil

import com.example.multi.Note
import com.example.multi.TrashedNote
import com.example.multi.data.NotesRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * In-memory [NotesRepository] for fast, deterministic unit tests. No Room, no
 * Android, no Robolectric — just two [MutableStateFlow]s that behave like
 * Room's change notifications. Notes keep the order they are given and added
 * in; give them most recently opened first to match Room.
 */
class FakeNotesRepository(
    initial: List<Note> = emptyList(),
    initialTrash: List<TrashedNote> = emptyList(),
    private val now: () -> Long = { 0L },
) : NotesRepository {

    private val notes = MutableStateFlow(initial)
    private val trash = MutableStateFlow(initialTrash)
    private var nextId = (initial.maxOfOrNull { it.id } ?: 0L) + 1
    private var nextTrashId = (initialTrash.maxOfOrNull { it.id } ?: 0L) + 1

    val currentNotes: List<Note> get() = notes.value
    val currentTrash: List<TrashedNote> get() = trash.value

    /** Notes that were moved to trash, most recent last. */
    val trashed = mutableListOf<Note>()

    /** Every [markOpened] call, as (note ID, time), in order. */
    val opened = mutableListOf<Pair<Long, Long>>()

    var purgeCallCount = 0
        private set

    /** When true, [observeNotes], [observeCount] and [observeTrash] fail, to exercise the error messages. */
    var failObserve = false

    /** When true, every write fails, to exercise the error messages. */
    var failWrites = false

    /** When true, [getNote] fails, to exercise the error messages. */
    var failReads = false

    override fun observeNotes(): Flow<List<Note>> {
        if (failObserve) return flow { throw IllegalStateException("boom") }
        return notes.asStateFlow()
    }

    override fun observeCount(): Flow<Int> {
        if (failObserve) return flow { throw IllegalStateException("boom") }
        return notes.map { it.size }
    }

    override suspend fun getNotes(): List<Note> = notes.value

    override suspend fun getNote(id: Long): Note? {
        if (failReads) throw IllegalStateException("disk unreadable")
        // Takes (virtual) time like a real database read, so code that doesn't wait for it fails tests.
        delay(1)
        return notes.value.firstOrNull { it.id == id }
    }

    override suspend fun insert(note: Note): Long {
        write()
        val id = nextId++
        notes.value = notes.value + note.copy(id = id)
        return id
    }

    override suspend fun update(note: Note) {
        write()
        notes.value = notes.value.map { if (it.id == note.id) note else it }
    }

    override suspend fun markOpened(id: Long, time: Long) {
        write()
        opened += id to time
        notes.value = notes.value.map { if (it.id == id) it.copy(lastOpened = time) else it }
    }

    override suspend fun delete(note: Note) {
        write()
        notes.value = notes.value.filterNot { it.id == note.id }
    }

    override suspend fun moveToTrash(notes: List<Note>) {
        write()
        trashed.addAll(notes)
        val copies = notes.map { note ->
            TrashedNote(
                id = nextTrashId++,
                header = note.header,
                content = note.content,
                created = note.created,
                deleted = now(),
                attachmentUri = note.attachmentUri,
            )
        }
        trash.value = copies + trash.value
        val ids = notes.map { it.id }.toSet()
        this.notes.value = this.notes.value.filterNot { it.id in ids }
    }

    override fun observeTrash(): Flow<List<TrashedNote>> {
        if (failObserve) return flow { throw IllegalStateException("boom") }
        return trash.asStateFlow()
    }

    override suspend fun restore(note: TrashedNote): Long {
        write()
        val id = nextId++
        notes.value = notes.value + Note(
            id = id,
            header = note.header,
            content = note.content,
            created = note.created,
            lastOpened = now(),
            attachmentUri = note.attachmentUri,
        )
        trash.value = trash.value.filterNot { it.id == note.id }
        return id
    }

    override suspend fun deleteForever(note: TrashedNote) {
        write()
        trash.value = trash.value.filterNot { it.id == note.id }
    }

    override suspend fun emptyTrash() {
        write()
        trash.value = emptyList()
    }

    override suspend fun purgeExpiredTrash(retentionMillis: Long) {
        purgeCallCount++
        // Takes (virtual) time like a real database write, so code that doesn't wait for the purge fails tests.
        delay(1)
        trash.value = trash.value.filter { it.deleted >= now() - retentionMillis }
    }

    /**
     * Fails when [failWrites] is set, then takes (virtual) time like a real
     * database write, so code that doesn't wait for a write, or that runs two
     * writes at once, fails tests.
     */
    private suspend fun write() {
        if (failWrites) throw IllegalStateException("disk full")
        delay(1)
    }
}

package com.example.multi.testutil

import com.example.multi.Note
import com.example.multi.TrashedNote
import com.example.multi.data.FoundNotes
import com.example.multi.data.NotesRepository
import com.example.multi.data.SearchWords
import com.example.multi.data.attachments.FilesOf
import com.example.multi.data.attachments.NewRecording
import com.example.multi.data.attachments.WordsEnd
import com.example.multi.data.attachments.recordingHeading
import com.example.multi.data.conflictCopy
import com.example.multi.data.rebased
import com.example.multi.data.withLastWords
import com.example.multi.data.withParagraph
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
 * in; give them most recently opened first to match Room. Like Room, a note
 * keeps its ID in the trash and when it comes back, so give the notes and the
 * trash different IDs.
 */
class FakeNotesRepository(
    initial: List<Note> = emptyList(),
    initialTrash: List<TrashedNote> = emptyList(),
    private val now: () -> Long = { 0L },
) : NotesRepository {

    /** A note in the trash: all of it, as Room keeps it, and when it was deleted. */
    private data class Trashed(val note: Note, val deleted: Long) {
        fun toTrashedNote() =
            TrashedNote(note.id, note.header, note.content, note.created, deleted, note.attachmentUri, note.recordingSeconds)
    }

    private val notes = MutableStateFlow(initial)
    private val trash = MutableStateFlow(
        initialTrash.map {
            val note = Note(
                id = it.id, header = it.header, content = it.content, created = it.created,
                attachmentUri = it.attachmentUri, recordingSeconds = it.recordingSeconds,
            )
            Trashed(note, it.deleted)
        }
    )
    private var nextId = ((initial.map { it.id } + initialTrash.map { it.id }).maxOrNull() ?: 0L) + 1

    val currentNotes: List<Note> get() = notes.value
    val currentTrash: List<TrashedNote> get() = trash.value.map(Trashed::toTrashedNote)

    /** Notes that were moved to trash, most recent last. */
    val trashed = mutableListOf<Note>()

    /** Every [markOpened] call, as (note ID, time), in order. */
    val opened = mutableListOf<Pair<Long, Long>>()

    /** How many files each note has that has any (#865), by its ID. */
    val fileCounts = MutableStateFlow<Map<Long, Int>>(emptyMap())

    /** The recordings that notes got here (#907), by their uuids. */
    val recordings = linkedMapOf<String, NewRecording>()

    /** The IDs of the notes they're on, and how the words ended of the ones that no more come of. */
    val recordedOn = mutableMapOf<String, Long>()
    val wordsEnds = mutableMapOf<String, WordsEnd>()

    /** What each [finishRecordings] was given, in order, and what it answers. */
    val finishes = mutableListOf<Pair<Set<String>, Boolean>>()
    var hadUnfinished = false

    var purgeCallCount = 0
        private set

    /**
     * When true, [observeNotes], [observeLastEdited], [observeCount], [search] and [observeTrash] fail, to exercise the
     * error messages.
     */
    var failObserve = false

    /** When true, every write fails, to exercise the error messages. */
    var failWrites = false

    /** When true, [getNote] fails, to exercise the error messages. */
    var failReads = false

    override fun observeNotes(): Flow<List<Note>> {
        if (failObserve) return flow { throw IllegalStateException("boom") }
        return notes.asStateFlow()
    }

    override fun observeLastEdited(limit: Int): Flow<List<Note>> =
        observeNotes().map { notes -> notes.sortedByDescending { it.updatedAt }.take(limit) }

    override fun observeCount(): Flow<Int> {
        if (failObserve) return flow { throw IllegalStateException("boom") }
        return notes.map { it.size }
    }

    override fun search(words: SearchWords, limit: Int): Flow<FoundNotes> = observeNotes().map { notes ->
        // Takes (virtual) time like a real database read, so code that doesn't wait for it fails tests.
        delay(1)
        val found = notes.filter { words.areIn(it.header, it.content) }
            .sortedWith(compareByDescending<Note> { words.areIn(it.header) }.thenByDescending { it.updatedAt }.thenByDescending { it.id })
        FoundNotes(found.take(limit), found.size)
    }

    override suspend fun getNotes(): List<Note> = notes.value

    override suspend fun getNote(id: Long): Note? {
        if (failReads) throw IllegalStateException("disk unreadable")
        // Takes (virtual) time like a real database read, so code that doesn't wait for it fails tests.
        delay(1)
        return notes.value.firstOrNull { it.id == id }
    }

    override fun observeNote(id: Long): Flow<Note?> = notes.map { notes -> notes.firstOrNull { it.id == id } }

    override fun observeFileCounts(): Flow<Map<Long, Int>> =
        if (failObserve) flow { throw IllegalStateException("boom") } else fileCounts

    override suspend fun filesOf(id: Long): FilesOf? {
        // Takes (virtual) time like a real database read, so code that doesn't wait for it fails tests.
        delay(1)
        return FilesOf.note("note-$id").takeIf { (notes.value + trash.value.map { it.note }).any { it.id == id } }
    }

    override suspend fun hasFiles(id: Long): Boolean {
        delay(1)
        return id in fileCounts.value || notes.value.any { it.id == id && it.hasRecording }
    }

    override suspend fun insert(note: Note): Long {
        write()
        val id = nextId++
        notes.value = notes.value + note.copy(id = id)
        return id
    }

    override suspend fun update(note: Note, from: Note): Note? {
        write()
        val saved = notes.value.firstOrNull { it.id == note.id } ?: return null
        // Like Room: a voice note keeps its recordings whatever the copy says, and a text that lost becomes a note.
        val edit = note.rebased(from = from, onto = saved)
        val updated = edit.note.copy(recordingSeconds = saved.recordingSeconds, isWriting = saved.isWriting)
        val copy = edit.lostText?.let { updated.conflictCopy(it, now()).copy(id = nextId++) }
        notes.value = notes.value.map { if (it.id == note.id) updated else it } + listOfNotNull(copy)
        return updated
    }

    override suspend fun addVoiceNote(id: Long?, words: String, recording: NewRecording?): Note {
        write()
        val saved = notes.value.firstOrNull { it.id == id }
            ?: Note(id = nextId++, content = "", created = now(), lastOpened = now(), updatedAt = now()).also { notes.value += it }
        if (recording != null) {
            recordings[recording.uuid] = recording
            recordedOn[recording.uuid] = saved.id
        }
        sync(saved.id) {
            copy(
                content = content.withParagraph(words, recording?.let { headingOf(it.uuid) }),
                recordingSeconds = if (recording == null) recordingSeconds else (recordingSeconds ?: 0) + recording.seconds,
                isWriting = isWriting || recording != null,
            )
        }
        return notes.value.first { it.id == saved.id }
    }

    override suspend fun finishWords(id: Long, recording: String, from: String, to: String, end: WordsEnd) {
        write()
        wordsEnds[recording] = end
        sync(id) { copy(content = content.withLastWords(from, to, headingOf(recording)), isWriting = false) }
    }

    override suspend fun writeWords(recording: String, words: String): Boolean {
        write()
        val id = recordedOn[recording] ?: return false
        if (wordsEnds[recording] == WordsEnd.ALL_IN || notes.value.none { it.id == id }) return false
        wordsEnds[recording] = WordsEnd.ALL_IN
        sync(id) { copy(content = content.withParagraph(words, headingOf(recording))) }
        return true
    }

    /** The line over the words of a note's second recording, and of the ones after it. All of them were made at 3:15 PM. */
    private fun headingOf(recording: String): String? =
        recordingHeading(recordedOn.filterValues { it == recordedOn[recording] }.keys.indexOf(recording) + 1, "3:15 PM")

    override suspend fun finishRecordings(withoutWords: Set<String>, writesWords: Boolean): Boolean {
        write()
        finishes += withoutWords to writesWords
        return hadUnfinished
    }

    /** What sync does (#741): changes the note with this [id], without waiting for anyone. */
    fun sync(id: Long, change: Note.() -> Note) {
        notes.value = notes.value.map { if (it.id == id) it.change() else it }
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
        // Like Room: a note that is gone, or already in the trash, stays as it is.
        val moving = notes.filter { note -> this.notes.value.any { it.id == note.id } }
        trashed.addAll(moving)
        val deleted = now()
        trash.value = moving.map { Trashed(it, deleted) } + trash.value
        val ids = moving.map { it.id }.toSet()
        this.notes.value = this.notes.value.filterNot { it.id in ids }
    }

    override fun observeTrash(): Flow<List<TrashedNote>> {
        if (failObserve) return flow { throw IllegalStateException("boom") }
        return trash.map { it.map(Trashed::toTrashedNote) }
    }

    override suspend fun restore(note: TrashedNote) {
        write()
        val trashed = trash.value.firstOrNull { it.note.id == note.id } ?: return
        trash.value = trash.value - trashed
        // The most recently opened note, so first, as Room lists it.
        notes.value = listOf(trashed.note.copy(lastOpened = now())) + notes.value
    }

    override suspend fun deleteForever(note: TrashedNote) {
        write()
        trash.value = trash.value.filterNot { it.note.id == note.id }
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

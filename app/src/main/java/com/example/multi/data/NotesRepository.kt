package com.example.multi.data

import androidx.room.withTransaction
import com.example.multi.Note
import com.example.multi.TrashedNote
import com.example.multi.data.attachments.AttachedFiles
import com.example.multi.data.attachments.FilesOf
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Single source of truth for notes and the notes trash.
 *
 * The repository hides Room from the rest of the app: callers work with the
 * plain [Note] and [TrashedNote] models and never see an entity or a DAO. This
 * is the seam that lets the UI layer be unit-tested against a fake
 * implementation ([FakeNotesRepository] in the test source set) without an
 * Android device.
 */
interface NotesRepository {

    /** Emits the full note list (newest first) and re-emits on every change. */
    fun observeNotes(): Flow<List<Note>>

    /** Emits the [limit] notes edited last (see [Note.updatedAt]), the latest first, and re-emits on every change. */
    fun observeLastEdited(limit: Int): Flow<List<Note>>

    /** Emits how many notes there are and re-emits on every change. */
    fun observeCount(): Flow<Int>

    /**
     * Emits the notes with every one of [words] in their title or their text
     * (#765), and re-emits on every change: the first [limit] of them, and how
     * many there are. Those with all the words in their title come first, and
     * then the most recently edited. There has to be a word to look for.
     */
    fun search(words: SearchWords, limit: Int): Flow<FoundNotes>

    /** One-shot read, primarily for widgets and background work. */
    suspend fun getNotes(): List<Note>

    /** The note with this [id] as it is saved, or null if there is none. */
    suspend fun getNote(id: Long): Note?

    /** Emits the note with this [id] as it is saved, or null while there is none, and re-emits on every change. */
    fun observeNote(id: Long): Flow<Note?>

    /** Emits how many files each note has that has any (#865), by its ID, and re-emits on every change. */
    fun observeFileCounts(): Flow<Map<Long, Int>>

    /** What the files on note [id], in use or in the trash, are on (#865), or null if there is no such note. */
    suspend fun filesOf(id: Long): FilesOf?

    /** Whether there are files on note [id], or some are being added. */
    suspend fun hasFiles(id: Long): Boolean

    /** Inserts [note] and returns the generated row id. */
    suspend fun insert(note: Note): Long

    /**
     * Saves what an editor changed: [note] is the note as the person has it
     * now, and [from] is how the editor last read or saved it. If sync changed
     * the note meanwhile, what the person left alone stays as sync saved it,
     * and a text that both changed isn't lost: it becomes a note of its own.
     * A voice note keeps its recording whatever [note] says.
     *
     * @return the note as it is saved now, or null if it is gone.
     */
    suspend fun update(note: Note, from: Note): Note?

    /**
     * Adds a voice note to note [id] (#905): its [words] go at the end of the
     * text, as a paragraph of their own, and [audioFile], when it has one,
     * becomes the note's recording.
     *
     * @return the note as it is saved now, or null if it is gone or in the trash, or has a recording already. Nothing changes then.
     */
    suspend fun addVoiceNote(id: Long, words: String, audioFile: String?): Note?

    /**
     * The last words of note [id]'s recording are in (#905): in its text, [to]
     * takes the place of [from], the words it was saved with. What the person
     * wrote stays. Nothing changes if the note is gone or in the trash.
     */
    suspend fun finishWords(id: Long, from: String, to: String)

    /** Deletes the recording of note [id] for good (#905). Its words stay, as the note's text. */
    suspend fun deleteRecording(id: Long)

    /** Saves that note [id] was opened at [time], which puts it first in the list. */
    suspend fun markOpened(id: Long, time: Long)

    /** Deletes [note] for good, without going through the trash, and its recording with it. */
    suspend fun delete(note: Note)

    /**
     * Moves [notes] to the trash bin, as they are given, with the time they
     * were deleted, all or nothing. Each keeps its ID, `uuid` and recording.
     */
    suspend fun moveToTrash(notes: List<Note>)

    /** Emits the trash, most recently deleted first, and re-emits on every change. */
    fun observeTrash(): Flow<List<TrashedNote>>

    /**
     * Puts [note] back among the notes, as the most recently opened one, with
     * its ID and `uuid`. A note no longer in the trash stays as it is.
     */
    suspend fun restore(note: TrashedNote)

    /** Deletes [note], which is in the trash, for good, and its recording with it. */
    suspend fun deleteForever(note: TrashedNote)

    /** Deletes everything in the trash for good, recordings included. */
    suspend fun emptyTrash()

    /**
     * Deletes for good the notes that have been in the trash longer than
     * [retentionMillis], and their recordings.
     */
    suspend fun purgeExpiredTrash(retentionMillis: Long = DEFAULT_TRASH_RETENTION_MILLIS)

    /** The recordings that notes keep, in use or in the trash (#737). */
    suspend fun recordings(): List<String>

    companion object {
        /** Trashed notes are kept for 30 days before being purged. */
        const val DEFAULT_TRASH_RETENTION_MILLIS: Long = 30L * 24 * 60 * 60 * 1000
    }
}

/** The first [notes] of the [count] that a search found. */
data class FoundNotes(val notes: List<Note>, val count: Int)

/** How many notes to ask for at once: SQLite takes 999 values in a query on Android 11 and earlier. */
private const val NOTES_PER_READ = 500

/**
 * Room-backed [NotesRepository].
 *
 * It is the only code that writes a note's `uuid`, `updatedAt`, `deletedAt`
 * and `purged` (see the top of `EventDatabase.kt`): a new note gets a new
 * uuid, every write sets `updatedAt` from [now], and a deleted note stays in
 * `notes`, in the trash and then as a tombstone, so it keeps its ID and uuid.
 *
 * A note gets its recording when it is made, or from [addVoiceNote], and keeps
 * it, whatever a later write says, through edits and the trash, so a copy of
 * the note that lacks it can't lose it: only [deleteRecording] takes it away.
 * Then, or when the note becomes a tombstone, the repository deletes the file
 * from [audioFiles], and a tombstone's attached files (#864) from
 * [attachedFiles], once the database has committed, so a write that fails
 * never leaves a note without them.
 *
 * @param audioFiles where the recordings are, to delete them with their notes.
 * @param attachedFiles where the attached files are. AI Multi says when the ones that it has can go.
 * @param ioDispatcher injected so tests can pump work on a deterministic
 *   scheduler; defaults to [Dispatchers.IO] in production.
 * @param now injected clock, keeps trash timestamps and `updatedAt` testable.
 */
class RoomNotesRepository(
    private val database: EventDatabase,
    private val audioFiles: AudioFiles,
    private val attachedFiles: AttachedFiles,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
) : NotesRepository {

    private val noteDao = database.noteDao()

    override fun observeNotes(): Flow<List<Note>> =
        noteDao.observeNotes().map { entities -> entities.map(NoteEntity::toModel) }

    override fun observeLastEdited(limit: Int): Flow<List<Note>> =
        noteDao.observeLastEdited(limit).map { entities -> entities.map(NoteEntity::toModel) }

    override fun observeCount(): Flow<Int> = noteDao.observeCount()

    override fun search(words: SearchWords, limit: Int): Flow<FoundNotes> =
        noteDao.search(words.query("id", "notes", listOf("header", "content"), order = "updatedAt DESC, id DESC")).map { ids ->
            // A common word can be in thousands of notes, so only those asked for are read.
            val first = ids.take(limit)
            val notes = first.chunked(NOTES_PER_READ).flatMap { noteDao.getNotes(it) }.associateBy { it.id }
            FoundNotes(first.mapNotNull { notes[it]?.toModel() }, count = ids.size)
        }

    override suspend fun getNotes(): List<Note> = withContext(ioDispatcher) {
        noteDao.getNotes().map(NoteEntity::toModel)
    }

    override suspend fun getNote(id: Long): Note? = withContext(ioDispatcher) {
        noteDao.getNote(id)?.toModel()
    }

    override fun observeNote(id: Long): Flow<Note?> = noteDao.observeNote(id).map { it?.toModel() }

    override fun observeFileCounts(): Flow<Map<Long, Int>> =
        database.attachmentDao().observeCountsOnNotes().map { notes -> notes.associate { it.noteId to it.files } }

    override suspend fun filesOf(id: Long): FilesOf? = withContext(ioDispatcher) { noteDao.getUuid(id)?.let(FilesOf::note) }

    override suspend fun hasFiles(id: Long): Boolean = withContext(ioDispatcher) {
        val note = noteDao.getUuid(id)?.let(FilesOf::note) ?: return@withContext false
        database.attachmentDao().getFilesOf(note.kind, note.uuid).any { file ->
            // The app may have ended while one was being added: then nothing of it is here.
            !file.deleted && (file.attached || attachedFiles.isStarted(file.uuid) || file.storedAs(attachedFiles.list()) != null)
        }
    }

    override suspend fun insert(note: Note): Long = withContext(ioDispatcher) {
        noteDao.insert(note.toEntity(uuid = newUuid(), updatedAt = now()))
    }

    override suspend fun update(note: Note, from: Note): Note? = withContext(ioDispatcher) {
        // Read and written in one transaction, so a note that is deleted meanwhile stays deleted.
        database.withTransaction {
            val saved = noteDao.getNote(note.id) ?: return@withTransaction null
            val time = now()
            val edit = note.rebased(from = from, onto = saved.toModel())
            val updatedAt = if (edit.note.syncsAs(saved.toModel())) saved.updatedAt else time
            val entity = edit.note.toEntity(uuid = saved.uuid, updatedAt = updatedAt, audioFile = saved.audioFile)
            noteDao.update(entity)
            edit.lostText?.let { noteDao.insert(edit.note.conflictCopy(it, time).toEntity(uuid = newUuid(), updatedAt = time)) }
            entity.toModel()
        }
    }

    override suspend fun addVoiceNote(id: Long, words: String, audioFile: String?): Note? = withContext(ioDispatcher) {
        database.withTransaction {
            val saved = noteDao.getNote(id) ?: return@withTransaction null
            if (audioFile != null && saved.audioFile != null) return@withTransaction null
            saveText(saved, saved.content.withParagraph(words), audioFile = audioFile ?: saved.audioFile)
        }
    }

    override suspend fun finishWords(id: Long, from: String, to: String): Unit = withContext(ioDispatcher) {
        database.withTransaction {
            noteDao.getNote(id)?.let { saveText(it, it.content.withLastWords(from, to), it.audioFile) }
        }
    }

    override suspend fun deleteRecording(id: Long): Unit = withContext(ioDispatcher) {
        val recording = database.withTransaction {
            val saved = noteDao.getNote(id) ?: return@withTransaction null
            // It never left the phone, so nothing changes for sync.
            noteDao.update(saved.copy(audioFile = null))
            saved.audioFile
        }
        recording?.let(audioFiles::delete)
    }

    /** Saves [saved] with [text] and the recording [audioFile]. Only a new text is a change for sync. */
    private suspend fun saveText(saved: NoteEntity, text: String, audioFile: String?): Note {
        val note = saved.copy(
            content = text,
            audioFile = audioFile,
            updatedAt = if (text == saved.content) saved.updatedAt else now(),
        )
        if (note != saved) noteDao.update(note)
        return note.toModel()
    }

    override suspend fun markOpened(id: Long, time: Long): Unit = withContext(ioDispatcher) {
        noteDao.markOpened(id, time)
    }

    override suspend fun delete(note: Note): Unit = withContext(ioDispatcher) {
        deleteForGood(recordings = { listOfNotNull(noteDao.recordingInUse(note.id)) }) { noteDao.delete(note.id, time = now()) }
    }

    override suspend fun moveToTrash(notes: List<Note>): Unit = withContext(ioDispatcher) {
        database.withTransaction {
            val deletedAt = now()
            notes.forEach { note ->
                // A note that is gone, or already deleted, stays as it is.
                val saved = noteDao.getNote(note.id) ?: return@forEach
                noteDao.update(
                    note.toEntity(uuid = saved.uuid, updatedAt = deletedAt, deletedAt = deletedAt, audioFile = saved.audioFile)
                )
            }
        }
    }

    override fun observeTrash(): Flow<List<TrashedNote>> =
        noteDao.observeTrash().map { entities -> entities.map(NoteEntity::toTrashedNote) }

    override suspend fun restore(note: TrashedNote): Unit = withContext(ioDispatcher) {
        noteDao.restore(note.id, time = now())
    }

    override suspend fun deleteForever(note: TrashedNote): Unit = withContext(ioDispatcher) {
        deleteForGood(recordings = { listOfNotNull(noteDao.recordingInTrash(note.id)) }) { noteDao.purge(note.id, time = now()) }
    }

    override suspend fun emptyTrash(): Unit = withContext(ioDispatcher) {
        purgeTrash(deletedBefore = Long.MAX_VALUE, time = now())
    }

    override suspend fun purgeExpiredTrash(retentionMillis: Long): Unit = withContext(ioDispatcher) {
        val time = now()
        purgeTrash(deletedBefore = time - retentionMillis, time = time)
    }

    override suspend fun recordings(): List<String> = withContext(ioDispatcher) { noteDao.recordings() }

    /** Deletes for good the notes in the trash deleted before [deletedBefore]. */
    private suspend fun purgeTrash(deletedBefore: Long, time: Long) =
        deleteForGood(recordings = { noteDao.recordingsInTrash(deletedBefore) }) { noteDao.purgeTrash(deletedBefore, time) }

    /** Runs [purge], which deletes notes for good, and then deletes their [recordings] and the files that were on them. */
    private suspend fun deleteForGood(recordings: suspend () -> List<String>, purge: suspend () -> Unit) {
        val (audio, attached) = database.withTransaction {
            val audio = recordings()
            purge()
            audio to database.attachmentDao().takeFilesOfPurged()
        }
        audio.forEach(audioFiles::delete)
        attached.forEach(attachedFiles::delete)
    }
}

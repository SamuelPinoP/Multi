package com.example.multi.data

import androidx.room.withTransaction
import com.example.multi.Note
import com.example.multi.TrashedNote
import com.example.multi.data.attachments.AttachedFiles
import com.example.multi.data.attachments.AttachmentEntity
import com.example.multi.data.attachments.FilesOf
import com.example.multi.data.attachments.MAX_FILES
import com.example.multi.data.attachments.NewRecording
import com.example.multi.data.attachments.RECORDING_EXTENSION
import com.example.multi.data.attachments.RECORDING_TYPE
import com.example.multi.data.attachments.RecordingWords
import com.example.multi.data.attachments.VOICE_NOTE
import com.example.multi.data.attachments.WordsEnd
import com.example.multi.data.attachments.WordsHere
import com.example.multi.data.attachments.checksum
import com.example.multi.data.attachments.nextRecordingNumber
import com.example.multi.data.attachments.recordingFileName
import com.example.multi.data.attachments.recordingHeading
import com.example.multi.data.attachments.recordingLength
import com.example.multi.data.attachments.recordingNumbers
import com.example.multi.data.sync.SyncKind
import com.example.multi.util.capitalizeSentences
import com.example.multi.util.timeOfDay
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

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

    /** Emits how many files each note has that has any (#865), by its ID, without its recordings, and re-emits on every change. */
    fun observeFileCounts(): Flow<Map<Long, Int>>

    /** What the files on note [id], in use or in the trash, are on (#865), or null if there is no such note. */
    suspend fun filesOf(id: Long): FilesOf?

    /** Whether there are files on note [id], such as a recording, or some are being added. */
    suspend fun hasFiles(id: Long): Boolean

    /** Inserts [note] and returns the generated row id. */
    suspend fun insert(note: Note): Long

    /**
     * Saves what an editor changed: [note] is the note as the person has it
     * now, and [from] is how the editor last read or saved it. If sync changed
     * the note meanwhile, what the person left alone stays as sync saved it,
     * and a text that both changed isn't lost: it becomes a note of its own.
     *
     * @return the note as it is saved now, or null if it is gone.
     */
    suspend fun update(note: Note, from: Note): Note?

    /**
     * Adds a voice note to note [id] (#905): its [words] go at the end of the
     * text, as a paragraph of their own, and its [recording], when it has one,
     * becomes one of the note's files (#907). From the second one on, the words
     * have its name and its time over them. Without an [id] they become a note
     * of their own, and so they do when that one is gone or in the trash, or
     * has no room for another file.
     *
     * The recording is unfinished until [finishWords], and stays on the phone.
     *
     * @return the note as it is saved now.
     */
    suspend fun addVoiceNote(id: Long?, words: String, recording: NewRecording? = null): Note

    /**
     * No more words come of the [recording] that [addVoiceNote] put on note
     * [id], which is all here now (#905): in the note's text, [to] takes the
     * place of [from], the words it was saved with. What the person wrote
     * stays. A note that is gone or in the trash keeps its text. From here on
     * the recording can go to AI Multi (#907), which keeps no note without a
     * title or a text, so a note with neither is called "Voice note".
     */
    suspend fun finishWords(id: Long, recording: String, from: String, to: String, end: WordsEnd)

    /**
     * This phone listened to all of the [recording], which had no words yet, and heard these [words] (#907): they go at the
     * end of its note's text, from the second recording on under its name and its time. If another device wrote them
     * meanwhile, that one's stay, and so does a note that is gone or in the trash.
     *
     * @return whether they're in the note, or none were heard, which AI Multi doesn't know yet.
     */
    suspend fun writeWords(recording: String, words: String): Boolean

    /**
     * Finishes what the last run of the app left unfinished: a recording whose
     * words were still coming in, which can't come any more, and the
     * recordings from before the notes' files had them (#907). Only at the
     * start of the app, before anything records.
     *
     * A note without a title or a text could never go to AI Multi. If it was
     * on the phone before #907, the person is asked about it first (#908).
     *
     * @param withoutWords those of the recordings from before whose words couldn't all be written, by the names they had then.
     * @param writesWords whether this phone writes the words while it records, so the others have all of theirs.
     * @return whether there were any.
     */
    suspend fun finishRecordings(withoutWords: Set<String>, writesWords: Boolean): Boolean

    /** Saves that note [id] was opened at [time], which puts it first in the list. */
    suspend fun markOpened(id: Long, time: Long)

    /** Deletes [note] for good, without going through the trash, and the files on it. */
    suspend fun delete(note: Note)

    /**
     * Moves [notes] to the trash bin, as they are given, with the time they
     * were deleted, all or nothing. Each keeps its ID, `uuid` and files.
     */
    suspend fun moveToTrash(notes: List<Note>)

    /** Emits the trash, most recently deleted first, and re-emits on every change. */
    fun observeTrash(): Flow<List<TrashedNote>>

    /**
     * Puts [note] back among the notes, as the most recently opened one, with
     * its ID and `uuid`. A note no longer in the trash stays as it is.
     */
    suspend fun restore(note: TrashedNote)

    /** Deletes [note], which is in the trash, for good, and the files on it. */
    suspend fun deleteForever(note: TrashedNote)

    /** Deletes everything in the trash for good, files included. */
    suspend fun emptyTrash()

    /**
     * Deletes for good the notes that have been in the trash longer than
     * [retentionMillis], and their files.
     */
    suspend fun purgeExpiredTrash(retentionMillis: Long = DEFAULT_TRASH_RETENTION_MILLIS)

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
 * A note's files (#864), a voice note's recordings among them (#907), have a
 * table of their own, so nothing that saves a note can lose them. When the note
 * becomes a tombstone, the repository deletes them from [attachedFiles], once
 * the database has committed, so a write that fails never leaves a note
 * without them.
 *
 * @param attachedFiles where the files on notes are. AI Multi says when the ones that it has can go.
 * @param ioDispatcher injected so tests can pump work on a deterministic
 *   scheduler; defaults to [Dispatchers.IO] in production.
 * @param now injected clock, keeps trash timestamps and `updatedAt` testable.
 * @param timeOf the time of day at a moment, as the phone shows it, for the lines over the words of a note's recordings.
 * @param readLength how long the recording in a file is, in milliseconds, or null when it can't be read.
 */
class RoomNotesRepository(
    private val database: EventDatabase,
    private val attachedFiles: AttachedFiles,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
    private val timeOf: (Long) -> String = { timeOfDay(it, is24Hour = false) },
    private val readLength: (File) -> Long? = ::recordingLength,
) : NotesRepository {

    private val noteDao = database.noteDao()
    private val fileDao = database.attachmentDao()

    override fun observeNotes(): Flow<List<Note>> =
        noteDao.observeNotes().map { rows -> rows.map(NoteRow::toModel) }

    override fun observeLastEdited(limit: Int): Flow<List<Note>> =
        noteDao.observeLastEdited(limit).map { rows -> rows.map(NoteRow::toModel) }

    override fun observeCount(): Flow<Int> = noteDao.observeCount()

    override fun search(words: SearchWords, limit: Int): Flow<FoundNotes> =
        noteDao.search(words.query("id", "notes", listOf("header", "content"), order = "updatedAt DESC, id DESC")).map { ids ->
            // A common word can be in thousands of notes, so only those asked for are read.
            val first = ids.take(limit)
            val notes = first.chunked(NOTES_PER_READ).flatMap { noteDao.getNotes(it) }.associateBy { it.note.id }
            FoundNotes(first.mapNotNull { notes[it]?.toModel() }, count = ids.size)
        }

    override suspend fun getNotes(): List<Note> = withContext(ioDispatcher) {
        noteDao.getNotes().map(NoteRow::toModel)
    }

    override suspend fun getNote(id: Long): Note? = withContext(ioDispatcher) {
        noteDao.getNote(id)?.toModel()
    }

    override fun observeNote(id: Long): Flow<Note?> = noteDao.observeNote(id).map { it?.toModel() }

    override fun observeFileCounts(): Flow<Map<Long, Int>> =
        fileDao.observeCountsOnNotes().map { notes -> notes.associate { it.noteId to it.files } }

    override suspend fun filesOf(id: Long): FilesOf? = withContext(ioDispatcher) { noteDao.getUuid(id)?.let(FilesOf::note) }

    override suspend fun hasFiles(id: Long): Boolean = withContext(ioDispatcher) {
        val note = noteDao.getUuid(id)?.let(FilesOf::note) ?: return@withContext false
        fileDao.getFilesOf(note.kind, note.uuid).any { file ->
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
            val updatedAt = if (edit.note.syncsAs(saved.toModel())) saved.note.updatedAt else time
            val entity = edit.note.toEntity(uuid = saved.note.uuid, updatedAt = updatedAt)
            noteDao.update(entity)
            edit.lostText?.let { noteDao.insert(edit.note.conflictCopy(it, time).toEntity(uuid = newUuid(), updatedAt = time)) }
            saved.copy(note = entity).toModel()
        }
    }

    override suspend fun addVoiceNote(id: Long?, words: String, recording: NewRecording?): Note = withContext(ioDispatcher) {
        database.withTransaction {
            val given = id?.let { noteDao.getNote(it) }?.note?.takeIf { recording == null || hasRoomFor(1, it.uuid) }
            val note = given ?: newNote()
            val number = nextRecordingNumber(fileDao.getRecordingsOf(note.uuid).map { it.name }, note.content)
            if (recording != null) {
                fileDao.add(
                    AttachmentEntity(
                        uuid = recording.uuid, kind = SyncKind.NOTE.key, itemUuid = note.uuid, position = 0,
                        name = recordingFileName(number), type = RECORDING_TYPE, size = 0, checksum = "",
                        recordedAt = recording.madeAt, recordingSeconds = recording.seconds, recordingWords = RecordingWords.PENDING,
                        // In case the app ends before the rest of them are in.
                        wordsHere = missing(words),
                    )
                )
            }
            val heading = recording?.let { recordingHeading(number, timeOf(it.madeAt)) }
            save(note, text = note.content.withParagraph(words, heading))
            checkNotNull(noteDao.getNote(note.id)).toModel()
        }
    }

    /** A note without anything in it yet. */
    private suspend fun newNote(): NoteEntity {
        val time = now()
        val note = NoteEntity(header = "", content = "", created = time, lastOpened = time, uuid = newUuid(), updatedAt = time)
        return note.copy(id = noteDao.insert(note))
    }

    private suspend fun hasRoomFor(files: Int, note: String): Boolean =
        fileDao.getFilesOf(SyncKind.NOTE.key, note).count { !it.deleted } + files <= MAX_FILES

    override suspend fun finishWords(id: Long, recording: String, from: String, to: String, end: WordsEnd): Unit =
        withContext(ioDispatcher) {
            // The person may have deleted the sound or the note meanwhile. The words stay in a note without the sound.
            val sound = try {
                attachedFiles.file(recording).run { checksum() to length() }
            } catch (_: IOException) {
                null
            }
            database.withTransaction {
                val row = fileDao.getFile(recording)?.takeIf { !it.deleted }
                val note = noteDao.getNote(id)?.note
                if (row != null && sound != null) {
                    val (checksum, size) = sound
                    val isWritten = end == WordsEnd.ALL_IN && (note != null || to.isBlank())
                    fileDao.finishRecording(
                        recording, size, checksum,
                        words = when {
                            !isWritten -> RecordingWords.PENDING
                            to.isBlank() -> RecordingWords.NONE_HEARD
                            else -> RecordingWords.WRITTEN
                        },
                        here = if (isWritten || end == WordsEnd.NOT_ASKED) null else missing(if (note != null) to else from),
                    )
                }
                if (note != null) {
                    val text = note.content.withLastWords(from, to, heading = row?.let { headingOf(it) })
                    save(note, text, isVoiceNote = row != null)
                }
            }
        }

    override suspend fun writeWords(recording: String, words: String): Boolean = withContext(ioDispatcher) {
        database.withTransaction {
            val row = fileDao.getFile(recording) ?: return@withTransaction false
            val note = noteDao.getByUuid(row.itemUuid)?.note?.takeIf { it.deletedAt == null } ?: return@withTransaction false
            val state = if (words.isBlank()) RecordingWords.NONE_HEARD else RecordingWords.WRITTEN
            if (fileDao.writeWords(recording, state) == 0) return@withTransaction false
            save(note, note.content.withParagraph(words.trim().capitalizeSentences(), headingOf(row)))
            true
        }
    }

    /** What this phone says of a recording's words when they stopped after these [words]. */
    private fun missing(words: String): WordsHere = if (words.isBlank()) WordsHere.MISSING else WordsHere.SOME_MISSING

    /** The line over the words of the [recording], or null for the first one of its note. */
    private suspend fun headingOf(recording: AttachmentEntity): String? {
        val all = fileDao.getRecordingsOf(recording.itemUuid)
        val number = recordingNumbers(all.map { it.name }).getOrNull(all.indexOfFirst { it.uuid == recording.uuid }) ?: return null
        return recordingHeading(number, timeOf(recording.recordedAt ?: 0))
    }

    override suspend fun finishRecordings(withoutWords: Set<String>, writesWords: Boolean): Boolean = withContext(ioDispatcher) {
        val unfinished = fileDao.getUnfinishedRecordings().ifEmpty { return@withContext false }
        val here = attachedFiles.list()
        for (recording in unfinished) {
            if (recording.uuid !in here) {
                fileDao.forget(recording.uuid)
                continue
            }
            val file = attachedFiles.file(recording.uuid)
            val (size, checksum) = file.length() to file.checksum()
            // One from before the files had them doesn't say how long it is, nor what became of its words.
            val isOld = recording.recordingWords == null
            val length = if (isOld) readLength(file) ?: 0 else 0
            database.withTransaction {
                val row = fileDao.getFile(recording.uuid)?.takeIf { !it.deleted } ?: return@withTransaction
                val note = noteDao.getByUuid(row.itemUuid)?.note ?: return@withTransaction
                if (isOld) {
                    val isMissing = recording.uuid + RECORDING_EXTENSION in withoutWords
                    val words = when {
                        isMissing || !writesWords -> RecordingWords.PENDING
                        note.content.isBlank() -> RecordingWords.NONE_HEARD
                        else -> RecordingWords.WRITTEN
                    }
                    fileDao.describeRecording(row.uuid, seconds = length / 1_000, recordedAt = file.startOfRecording(length, note.created))
                    fileDao.finishRecording(row.uuid, size, checksum, words, here = if (isMissing) missing(note.content) else null)
                } else {
                    fileDao.finishRecording(row.uuid, size, checksum, RecordingWords.PENDING, row.wordsHere)
                }
                // The person didn't write the title, so the note stays where it was among the ones they edited last.
                val sync = database.syncDao()
                val isOnAiMulti = sync.getItem(SyncKind.NOTE.key, note.uuid)?.version != null
                val time = if (isOld && !isOnAiMulti) note.updatedAt else now()
                if (save(note, note.content, isVoiceNote = true, time) && isOld) sync.waitForAnAnswer(SyncKind.NOTE.key, note.uuid)
            }
        }
        true
    }

    /** When the recording in this file, which is [length] long, was started. Its note was [created] later than that, unless it was there before. */
    private fun File.startOfRecording(length: Long, created: Long): Long {
        val ended = lastModified()
        // A phone that was set up from another one can have files that are all as old as itself.
        return if (ended in created - A_MOMENT_MS..now()) ended - length else created
    }

    /**
     * Saves [note] with this [text]. One with a recording that has neither a
     * title nor a text gets a title, unless the text is still coming in.
     *
     * @return whether it got one.
     */
    private suspend fun save(note: NoteEntity, text: String, isVoiceNote: Boolean = false, time: Long = now()): Boolean {
        val getsTitle = isVoiceNote && note.header.isBlank() && text.isBlank()
        if (text == note.content && !getsTitle) return false
        noteDao.update(note.copy(header = if (getsTitle) VOICE_NOTE else note.header, content = text, updatedAt = time))
        return getsTitle
    }

    override suspend fun markOpened(id: Long, time: Long): Unit = withContext(ioDispatcher) {
        noteDao.markOpened(id, time)
    }

    override suspend fun delete(note: Note): Unit = withContext(ioDispatcher) {
        deleteForGood { noteDao.delete(note.id, time = now()) }
    }

    override suspend fun moveToTrash(notes: List<Note>): Unit = withContext(ioDispatcher) {
        database.withTransaction {
            val deletedAt = now()
            notes.forEach { note ->
                // A note that is gone, or already deleted, stays as it is.
                val saved = noteDao.getNote(note.id) ?: return@forEach
                noteDao.update(note.toEntity(uuid = saved.note.uuid, updatedAt = deletedAt, deletedAt = deletedAt))
            }
        }
    }

    override fun observeTrash(): Flow<List<TrashedNote>> =
        noteDao.observeTrash().map { rows -> rows.map(NoteRow::toTrashedNote) }

    override suspend fun restore(note: TrashedNote): Unit = withContext(ioDispatcher) {
        noteDao.restore(note.id, time = now())
    }

    override suspend fun deleteForever(note: TrashedNote): Unit = withContext(ioDispatcher) {
        deleteForGood { noteDao.purge(note.id, time = now()) }
    }

    override suspend fun emptyTrash(): Unit = withContext(ioDispatcher) {
        purgeTrash(deletedBefore = Long.MAX_VALUE, time = now())
    }

    override suspend fun purgeExpiredTrash(retentionMillis: Long): Unit = withContext(ioDispatcher) {
        val time = now()
        purgeTrash(deletedBefore = time - retentionMillis, time = time)
    }

    /** Deletes for good the notes in the trash deleted before [deletedBefore]. */
    private suspend fun purgeTrash(deletedBefore: Long, time: Long) = deleteForGood { noteDao.purgeTrash(deletedBefore, time) }

    /** Runs [purge], which deletes notes for good, and then deletes the files that were on them. */
    private suspend fun deleteForGood(purge: suspend () -> Unit) {
        val files = database.withTransaction {
            purge()
            fileDao.takeFilesOfPurged()
        }
        files.forEach(attachedFiles::delete)
    }

    private companion object {
        /** How long after the end of its recording a note may have been made of it. */
        const val A_MOMENT_MS = 60_000L
    }
}

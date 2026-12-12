package com.example.multi.ui.notes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.multi.Note
import com.example.multi.data.NotesRepository
import com.example.multi.util.capitalizeSentences
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What the editor opens with: a saved note, which it reads from the repository, or what a new one starts with. */
data class NoteEditorArgs(
    /** The saved note to open, or 0 for a new note. */
    val noteId: Long = 0L,
    /** Whether the note is in the trash: it's shown, never saved. */
    val trashed: Boolean = false,
    /** A new note's title, text and cursor. */
    val header: String = "",
    val content: String = "",
    val cursor: Int = 0,
)

/**
 * Owns the note editor's note and how it is saved.
 *
 * The editor saves as you type: every change to the title or the text, and
 * every move of the cursor, saves the note, trimmed and with its sentences
 * capitalized, with the cursor and scroll positions it reopens at. Scrolling
 * alone saves nothing until the next change. Opening a note marks it opened
 * and saves it once, and leaving the screen saves what is left. A note whose
 * title and text are both emptied is deleted, without going to the trash,
 * unless it is an audio note: its recording is still there.
 *
 * Saves run one at a time, so a new note is inserted once however fast you
 * type, and each one finishes even if the screen closes meanwhile.
 *
 * It reads the note it opens from the repository, and shows, changes and saves
 * it only once it has it.
 */
class NoteEditorViewModel(
    private val repository: NotesRepository,
    args: NoteEditorArgs,
    now: () -> Long = System::currentTimeMillis,
) : ViewModel() {

    val readOnly: Boolean = args.trashed

    /** When the note was created. */
    var created: Long = now()
        private set

    /** When a trashed note was deleted, to show the days it has left; 0 for other notes. */
    var deleted: Long = 0L
        private set
    private var attachmentUri: String? = null
    private val lastOpened: Long = now()

    /** An audio note's recording, or null for other notes. */
    var audioFile: String? = null
        private set

    /** The note's ID once it is saved: 0 while it is new, and again after it was emptied and deleted. */
    var noteId: Long = args.noteId
        private set

    /** The title as typed. */
    var header: String = args.header
        private set

    /** The text as typed. */
    var content: String = args.content
        private set

    /** Where the cursor is in the text. */
    var cursor: Int = args.cursor.coerceIn(0, args.content.length)
        private set

    /** How far the text is scrolled. */
    var scroll: Int = 0
        private set

    /** Whether there is something to save. Opening a note saves it once, as the editor always has. */
    private var dirty = !readOnly
    private var movedToTrash = false
    private val writes = Mutex()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _closed = MutableStateFlow(false)

    /** True once the note was moved to the trash, or a trashed one is gone from it, so the screen closes. */
    val closed: StateFlow<Boolean> = _closed.asStateFlow()

    private val _ready = MutableStateFlow(args.noteId == 0L)

    /**
     * Whether the note can be shown and changed. A saved note waits while the
     * editor reads it, and keeps waiting if it can't: then nothing is saved
     * over the note.
     */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    init {
        if (readOnly) {
            write { openTrashed(args.noteId) }
        } else {
            if (args.noteId != 0L) write { open(args.noteId) }
            write {
                // Read here, after the note was opened, or wasn't found.
                val openedId = noteId
                if (openedId != 0L && _ready.value) repository.markOpened(openedId, lastOpened)
            }
            write { save() }
        }
    }

    fun onHeaderChange(header: String) {
        if (readOnly || !_ready.value) return
        this.header = header
        changed()
    }

    fun onContentChange(content: String, cursor: Int) {
        if (readOnly || !_ready.value) return
        this.content = content
        this.cursor = cursor
        changed()
    }

    /** Remembers the scroll position, which the next save keeps. */
    fun onScroll(scroll: Int) {
        this.scroll = scroll
    }

    /** The screen is no longer visible: saves what hasn't been saved yet. */
    fun saveOnLeave() {
        if (!readOnly) write { save() }
    }

    /**
     * Moves the note to the trash with its title and text as typed, then sets
     * [closed]. Does nothing for a note that was never saved, or before the
     * note is [ready].
     */
    fun moveToTrash() {
        if (readOnly || !_ready.value || movedToTrash || noteId == 0L) return
        movedToTrash = true
        write {
            try {
                // Checked here, after the saves before it: one may have deleted the emptied note.
                if (noteId != 0L) repository.moveToTrash(listOf(currentNote()))
            } catch (e: Exception) {
                movedToTrash = false // The note stays, and keeps saving.
                throw e
            }
            _closed.value = true
        }
    }

    /** The note as it is on screen, for sharing. */
    fun currentNote(): Note = Note(
        id = noteId,
        header = header,
        content = content,
        created = created,
        lastOpened = lastOpened,
        scroll = scroll,
        cursor = cursor,
        attachmentUri = attachmentUri,
        audioFile = audioFile,
    )

    fun consumeError() {
        _errorMessage.value = null
    }

    private fun changed() {
        dirty = true
        write { save() }
    }

    /**
     * Takes the note with this [id] as the repository has it. If it's gone,
     * the editor starts empty, as a new note.
     */
    private suspend fun open(id: Long) {
        val saved = repository.getNote(id)
        noteId = saved?.id ?: 0L
        if (saved != null) {
            header = saved.header
            content = saved.content
            cursor = saved.cursor.coerceIn(0, content.length)
            scroll = saved.scroll
            created = saved.created
            attachmentUri = saved.attachmentUri
            audioFile = saved.audioFile
        }
        _ready.value = true
    }

    /** Takes the note with this [id] from the trash, or closes if it isn't there any more. */
    private suspend fun openTrashed(id: Long) {
        val trashed = repository.observeTrash().first().firstOrNull { it.id == id }
        if (trashed == null) {
            _closed.value = true
            return
        }
        header = trashed.header
        content = trashed.content
        created = trashed.created
        deleted = trashed.deleted
        audioFile = trashed.audioFile
        _ready.value = true
    }

    private suspend fun save() {
        if (!dirty || movedToTrash || !_ready.value) return
        dirty = false
        val note = currentNote()
        try {
            if (note.header.isBlank() && note.content.isBlank() && note.audioFile == null) {
                if (noteId != 0L) {
                    repository.delete(note)
                    noteId = 0L
                }
            } else {
                val formatted = note.copy(
                    header = note.header.trim().capitalizeSentences(),
                    content = note.content.trim().capitalizeSentences(),
                )
                if (noteId == 0L) noteId = repository.insert(formatted) else repository.update(formatted)
            }
        } catch (e: Exception) {
            dirty = true // Tried again with the next change, or when leaving.
            throw e
        }
    }

    /**
     * Runs [block] once the writes before it are done, and to its end even if
     * the screen closes meanwhile. A failure shows as [errorMessage].
     */
    private fun write(block: suspend () -> Unit) {
        viewModelScope.launch {
            withContext(NonCancellable) {
                writes.withLock {
                    runCatching { block() }
                        .onFailure { _errorMessage.value = it.message ?: "Could not save the note" }
                }
            }
        }
    }
}

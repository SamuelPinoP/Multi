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

/** The turns that all the app's note editors share: see [NoteEditorViewModel]. */
private val editorTurns = Mutex()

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
 *
 * A note can be open in two editors at once: the widget opens it over the
 * screen in front, also when that screen, or one below it, is an editor that
 * has it already (#799). So an editor that the person comes back to reads its
 * note again, and goes on from what was saved in the other one. Until then it
 * never saves over a newer note, whatever the keyboard still tells it.
 *
 * @param turns lets one editor at a time read or write, in the order they
 *   asked, so an editor reads its note again after the other one's last save.
 *   All the app's editors share one.
 */
class NoteEditorViewModel(
    private val repository: NotesRepository,
    args: NoteEditorArgs,
    now: () -> Long = System::currentTimeMillis,
    private val turns: Mutex = editorTurns,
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

    /** The note as this editor last read or saved it, or null before that: nothing is saved over a note it hasn't read. */
    private var lastSaved: Note? = null

    /** Whether the person left the screen and hasn't come back: the note is read again then, so it isn't [ready] before. */
    private var away = false

    /** Whether the person left since the note was last read, so another editor may have changed it. */
    private var mayBeOld = false

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _closed = MutableStateFlow(false)

    /**
     * True once the note was moved to the trash or is gone for another reason,
     * or a trashed one is gone from the trash, so the screen closes.
     */
    val closed: StateFlow<Boolean> = _closed.asStateFlow()

    private val _ready = MutableStateFlow(args.noteId == 0L)

    /**
     * Whether the note can be shown and changed. A saved note waits while the
     * editor reads it, and keeps waiting if it can't: then nothing is saved
     * over the note.
     */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val _revision = MutableStateFlow(0)

    /** Goes up when the note turns out to have changed in another editor: its title, text, cursor and scroll are new. */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    init {
        if (readOnly) {
            write { openTrashed(args.noteId) }
        } else {
            if (args.noteId != 0L) write { open(args.noteId) }
            write {
                // Read here, after the note was opened, or wasn't found.
                if (lastSaved != null) repository.markOpened(noteId, lastOpened)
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
        if (readOnly) return
        away = true
        mayBeOld = true
        write { save() }
    }

    /**
     * The screen isn't drawn any more: another one covers it, or it closed.
     * The note isn't [ready] until [onReturn] has read it again, so nothing is
     * typed or dictated into an old copy of it.
     */
    fun onCovered() {
        if (!readOnly) _ready.value = false
    }

    /** The screen is visible again: reads the note again, which may have changed in another editor. */
    fun onReturn() {
        if (!away) return
        away = false
        write { readAgain() }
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
        if (saved != null) take(saved) else noteId = 0L
        onRead()
    }

    /**
     * Reads the note again. If another editor changed it, what this one has is
     * older and isn't saved. Once the person is back, it takes the note as the
     * other one saved it, with the cursor and the scroll position where that
     * one left them, or closes if the note is gone. If none changed it, this
     * editor goes on as it was.
     */
    private suspend fun readAgain() {
        if (noteId != 0L) {
            val saved = repository.getNote(noteId)
            if (saved == null || saved.header != lastSaved?.header || saved.content != lastSaved?.content) {
                dirty = false
                if (away) return
                if (saved == null) {
                    _closed.value = true
                    return
                }
                take(saved)
                _revision.value++
            }
        }
        onRead()
    }

    /** The note was read, so it can be shown and changed. If the person left meanwhile, it is read again first. */
    private fun onRead() {
        if (away) return
        mayBeOld = false
        _ready.value = true
    }

    /** Goes on from the note as it is [saved]. */
    private fun take(saved: Note) {
        header = saved.header
        content = saved.content
        cursor = saved.cursor.coerceIn(0, content.length)
        scroll = saved.scroll
        created = saved.created
        attachmentUri = saved.attachmentUri
        audioFile = saved.audioFile
        lastSaved = saved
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
        if (dirty && mayBeOld) readAgain() // Leaves nothing to save if another editor changed the note.
        if (!dirty || movedToTrash || (noteId != 0L && lastSaved == null)) return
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
                lastSaved = formatted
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
                turns.withLock {
                    runCatching { block() }
                        .onFailure { _errorMessage.value = it.message ?: "Could not save the note" }
                }
            }
        }
    }
}

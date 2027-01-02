package com.example.multi.ui.notes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.multi.Event
import com.example.multi.Note
import com.example.multi.TrashedNote
import com.example.multi.data.EventsRepository
import com.example.multi.data.NotesRepository
import com.example.multi.data.attachments.FilesOf
import com.example.multi.data.syncsAs
import com.example.multi.ui.events.eventIdOf
import com.example.multi.ui.trash.TrashKind
import com.example.multi.ui.trash.TrashMessage
import com.example.multi.util.capitalizeSentences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What the editor opens with: a saved note, which it reads from the repository, or what a new one starts with. */
data class NoteEditorArgs(
    /** The saved note to open, or 0 for a new note. */
    val noteId: Long = 0L,
    /** Whether the note is in the trash: it's shown, never saved, until it's restored or deleted forever. */
    val trashed: Boolean = false,
    /** Whether Android ended the app and brought this editor back. The note can be [NoteEditorViewModel.gone] by then. */
    val broughtBack: Boolean = false,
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
 * unless there are files on it (#865), such as a voice note's recordings
 * (#907).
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
 * Sync with AI Multi can change the note while it is open too (#741). What it
 * changed shows at once, and an edit saves only what the person changed since,
 * so neither undoes the other. A text that both changed stays as it is on
 * screen, and the other one is kept as a note of its own, unless it only came
 * after the end of the text: then it goes there. The words of a recording come
 * in the same way (#905).
 *
 * The editor also says when the note was [edited], and whether a save
 * [failed][saveFailed] (#762), and which [event] it's for (#906).
 *
 * A note in the trash can only be read here, [restore]d, or [deleted
 * forever][deleteForever] (#764).
 *
 * @param events where the note's event comes from.
 * @param turns lets one editor at a time read or write, in the order they
 *   asked, so an editor reads its note again after the other one's last save.
 *   All the app's editors share one.
 */
class NoteEditorViewModel(
    private val repository: NotesRepository,
    args: NoteEditorArgs,
    events: EventsRepository,
    private val now: () -> Long = System::currentTimeMillis,
    private val turns: Mutex = editorTurns,
) : ViewModel() {

    val readOnly: Boolean = args.trashed
    private val broughtBack = args.broughtBack

    /** When the note was created. */
    var created: Long = now()
        private set

    /** The note as it is in the trash, once this has read it; null for other notes. */
    private var trashed: TrashedNote? = null

    /** When a trashed note was deleted, to show the days it has left; 0 for other notes. */
    val deleted: Long get() = trashed?.deleted ?: 0L

    /** What the person did with a trashed note, to tell them once the screen [closed]; null if it closed by itself. */
    var trashMessage: TrashMessage? = null
        private set

    /** The note that [moveToTrash] put there, to tell the person with Undo once the screen [closed]; null before. */
    var inTrash: Note? = null
        private set

    /** What the note is attached to: an event ([eventIdOf]), or the file that it was made from. */
    private val attachmentUri = MutableStateFlow<String?>(null)
    private val lastOpened: Long = now()

    /** The event that the note is for, or null when there's none, or it's gone. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val event: StateFlow<Event?> = attachmentUri
        .map { it?.let(::eventIdOf) }
        .distinctUntilChanged()
        .flatMapLatest { id -> if (id == null) flowOf(null) else events.observeEvents().map { all -> all.find { it.id == id } } }
        .catch { emit(null) } // The note opens without it.
        .stateIn(viewModelScope, SharingStarted.Eagerly, initialValue = null)

    private val _savedId = MutableStateFlow(args.noteId)

    /** The note's ID once it is saved: 0 while it is new, and again after it was emptied and deleted. */
    val savedId: StateFlow<Long> = _savedId.asStateFlow()

    /** What the files on the note are on (#865), or null while the note isn't saved. */
    val filesOf: StateFlow<FilesOf?> = savedId
        .map { id -> if (id == 0L) null else runCatching { repository.filesOf(id) }.getOrNull() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, initialValue = null)

    /** How many times the person picked files that aren't all on the note yet: it stays meanwhile, also with nothing typed in it. */
    private var filesOnTheirWay = 0

    /** Whether the person is on the recording page to put a recording on this note (#905): it stays meanwhile as well. */
    private var recordingOnItsWay = false

    /** [savedId] now. */
    var noteId: Long
        get() = _savedId.value
        private set(id) {
            _savedId.value = id
        }

    /** The title as typed. */
    var header: String = args.header
        private set

    /** The text as typed. */
    var content: String = args.content
        private set

    /** Where the cursor is in the text. */
    var cursor: Int = args.cursor.coerceIn(0, args.content.length)
        private set

    /** How far the page is scrolled. */
    var scroll: Int = 0
        private set

    /** Whether there is something to save. Opening a note saves it once, as the editor always has. */
    private var dirty = !readOnly
    private var movedToTrash = false

    /** The note as this editor last read or saved it, or null before that: nothing is saved over a note it hasn't read. */
    private var lastSaved: Note? = null

    /** Whether the note has a recording (#737). Its files say which ones. */
    val hasRecording: Boolean get() = lastSaved?.hasRecording == true

    /** Whether the person left the screen and hasn't come back: the note is read again then, so it isn't [ready] before. */
    private var away = false

    /** Whether the person left since the note was last read, so another editor may have changed it. */
    private var mayBeOld = false

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _closed = MutableStateFlow(false)

    /**
     * True once the note was moved to the trash or is gone for another reason,
     * or a trashed one was restored, deleted forever or is gone, so the screen closes.
     */
    val closed: StateFlow<Boolean> = _closed.asStateFlow()

    private val _gone = MutableStateFlow(false)

    /** True if the note was deleted before Android brought this editor back to it, so the notes list opens instead. */
    val gone: StateFlow<Boolean> = _gone.asStateFlow()

    private val _ready = MutableStateFlow(args.noteId == 0L)

    /**
     * Whether the note can be shown and changed. A saved note waits while the
     * editor reads it, and keeps waiting if it can't: then nothing is saved
     * over the note.
     */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val _edited = MutableStateFlow<Long?>(null)

    /**
     * When the note's title or text last changed, here or by sync: null while
     * a new note isn't saved yet, after it was emptied and deleted, and for a
     * note in the trash. Moving the cursor, and the capitals the editor adds,
     * aren't changes.
     */
    val edited: StateFlow<Long?> = _edited.asStateFlow()

    private val _saveFailed = MutableStateFlow(false)

    /** Whether the last save failed, so what is on screen isn't all saved. The next change, or leaving, tries again. */
    val saveFailed: StateFlow<Boolean> = _saveFailed.asStateFlow()

    private val _revision = MutableStateFlow(0)

    /** Goes up when the note turns out to have changed elsewhere: its title, text, cursor and scroll are new. */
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
            viewModelScope.launch { watch() }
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

    /**
     * The screen is no longer visible: saves what hasn't been saved yet.
     *
     * @param title what to call the note when it has files and nothing is typed in it: AI Multi only takes notes with a title
     *   or a text, and the list needs something to show.
     */
    fun saveOnLeave(title: String? = null) {
        if (readOnly) return
        away = true
        mayBeOld = true
        write {
            if (title != null && !recordingOnItsWay && noteId != 0L && currentNote().isBlank()) {
                header = title
                dirty = true
                _revision.value++
            }
            save()
        }
    }

    /**
     * What the files that the person just picked go on: this note, which is
     * saved for them if it isn't yet. It then stays, also with nothing typed
     * in it, until [onFilesAdded] says that they're there.
     *
     * @return null when the note can't be saved. [errorMessage] says so.
     */
    suspend fun saveForFiles(): FilesOf? {
        filesOnTheirWay++
        dirty = true
        write { save() }.join()
        return runCatching { repository.filesOf(noteId) }.getOrNull().also { if (it == null) filesOnTheirWay-- }
    }

    /** The files that [saveForFiles] was for are on the note, or aren't going to be: a note with nothing else on it goes away. */
    fun onFilesAdded() {
        filesOnTheirWay--
        if (currentNote().isBlank()) changed()
    }

    /**
     * The note that the recording that the person is about to make goes on
     * (#905): this one, which is saved for it if it isn't yet. It then stays,
     * also with nothing typed in it, until the person is back.
     *
     * @return null when the note can't be saved. [errorMessage] says so.
     */
    suspend fun saveForRecording(): Long? {
        recordingOnItsWay = true
        dirty = true
        write { save() }.join()
        return noteId.takeIf { it != 0L && !_saveFailed.value }.also { if (it == null) recordingOnItsWay = false }
    }

    /** The person deleted a file from the note, such as its recording: a note with nothing else on it goes away. */
    fun onFileDeleted() {
        if (_ready.value && currentNote().isBlank()) changed()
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
        write {
            readAgain()
            if (recordingOnItsWay) {
                recordingOnItsWay = false
                // Nothing was recorded: a note with nothing else on it goes away.
                if (!_closed.value && currentNote().isBlank()) dirty = true
                save()
            }
        }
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
                if (noteId != 0L) currentNote().let {
                    repository.moveToTrash(listOf(it))
                    inTrash = it
                }
            } catch (e: Exception) {
                movedToTrash = false // The note stays, and keeps saving.
                throw e
            }
            _closed.value = true
        }
    }

    /** Takes the note that [moveToTrash] put in the trash out again, also once the screen has closed. Whether it could. */
    suspend fun undoMoveToTrash(): Boolean = withContext(NonCancellable) {
        try {
            repository.observeTrash().first().firstOrNull { it.id == inTrash?.id }?.let { repository.restore(it) }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    /** Puts a trashed note back among the notes, then sets [closed]. */
    fun restore() = leaveTrash(TrashMessage.Restored(TrashKind.NOTE)) { repository.restore(it) }

    /** Deletes a trashed note forever, then sets [closed]. */
    fun deleteForever() = leaveTrash(TrashMessage.DeletedForever) { repository.deleteForever(it) }

    private fun leaveTrash(message: TrashMessage, change: suspend (TrashedNote) -> Unit) {
        write(failed = "Could not change the trash") {
            val note = trashed
            // Checked here, after what was asked before it: only one of the two happens.
            if (note != null && !_closed.value) {
                change(note)
                trashMessage = message
                _closed.value = true
            }
        }
    }

    /** The note as it is on screen, for sharing: its sentences start with a capital, but in the trash it stays as it is. */
    fun currentNote(): Note = Note(
        id = noteId,
        header = if (readOnly) header else header.capitalizeSentences(),
        content = if (readOnly) content else content.capitalizeSentences(),
        created = created,
        lastOpened = lastOpened,
        scroll = scroll,
        cursor = cursor,
        attachmentUri = attachmentUri.value,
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
     * the editor starts empty, as a new note, or is [gone] if it was brought back.
     */
    private suspend fun open(id: Long) {
        val saved = repository.getNote(id)
        when {
            saved != null -> take(saved)
            broughtBack -> {
                _gone.value = true
                return
            }
            else -> noteId = 0L
        }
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
            if (saved == null || !isAsLastSaved(saved)) {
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

    /** Shows what sync changes in the note while it is open. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun watch() {
        savedId.flatMapLatest { id -> if (id == 0L) emptyFlow() else repository.observeNote(id) }
            .catch { } // The next save says what is wrong.
            .collect { saved ->
                // This editor's own saves come by here as well.
                if (_ready.value && !isAsLastSaved(saved)) write { showNews() }
            }
    }

    /**
     * Shows the note as it is saved now, or closes if it is gone. Something
     * typed that isn't saved yet goes first: its save brings both together. An
     * editor that the person left reads its note once they are back.
     */
    private suspend fun showNews() {
        val before = lastSaved
        if (away || dirty || noteId == 0L || before == null) return
        val saved = repository.getNote(noteId)
        when {
            saved == null -> _closed.value = true
            goOnFrom(saved, mine = before) -> _edited.value = saved.updatedAt
        }
    }

    private fun isAsLastSaved(saved: Note?) = saved?.header == lastSaved?.header && saved?.content == lastSaved?.content

    /**
     * Goes on from the note as it is [saved] now, when this editor last saved
     * [mine]. What isn't as in [mine] is sync's, or the words of a recording:
     * it shows, unless something was typed since, before anyone could see it.
     * Then the next save brings both together.
     *
     * @return whether what is new shows now.
     */
    private fun goOnFrom(saved: Note, mine: Note): Boolean {
        val newHeader = saved.header != mine.header
        val newContent = saved.content != mine.content
        if (dirty) {
            lastSaved = saved.copy(
                header = if (newHeader) mine.header else saved.header,
                content = if (newContent) mine.content else saved.content,
            )
            return false
        }
        lastSaved = saved
        if (!newHeader && !newContent) return false
        if (newHeader) header = saved.header
        if (newContent) content = saved.content
        cursor = cursor.coerceIn(0, content.length)
        _revision.value++
        return true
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
        // A voice note opens to be heard, so from its player, which can be far above the words corrected last.
        scroll = if (saved.hasRecording) 0 else saved.scroll
        created = saved.created
        attachmentUri.value = saved.attachmentUri
        lastSaved = saved
        _edited.value = saved.updatedAt
    }

    /** Takes the note with this [id] from the trash, or closes if it isn't there any more. */
    private suspend fun openTrashed(id: Long) {
        val note = repository.observeTrash().first().firstOrNull { it.id == id }
        if (note == null) {
            _closed.value = true
            return
        }
        trashed = note
        header = note.header
        content = note.content
        created = note.created
        _ready.value = true
    }

    private suspend fun save() {
        if (dirty && mayBeOld) readAgain() // Leaves nothing to save if another editor changed the note.
        val from = lastSaved
        if (!dirty || movedToTrash || (noteId != 0L && from == null)) return
        dirty = false
        val note = currentNote()
        try {
            if (note.isBlank() && !hasFiles()) {
                if (noteId != 0L) {
                    repository.delete(note)
                    noteId = 0L
                    _edited.value = null
                }
            } else {
                val formatted = note.copy(header = note.header.trim(), content = note.content.trim())
                if (noteId == 0L || from == null) {
                    noteId = repository.insert(formatted)
                    lastSaved = formatted
                    _edited.value = now()
                } else {
                    val saved = repository.update(formatted, from) ?: formatted
                    if (!formatted.syncsAs(from)) _edited.value = now()
                    goOnFrom(saved, mine = formatted)
                }
            }
            _saveFailed.value = false
        } catch (e: Exception) {
            dirty = true // Tried again with the next change, or when leaving.
            _saveFailed.value = true
            throw e
        }
    }

    /** Whether nothing is typed or said in this note. */
    private fun Note.isBlank() = header.isBlank() && content.isBlank()

    /** Whether there's something on the note besides its title and text, such as a recording, or there will be. */
    private suspend fun hasFiles() = filesOnTheirWay > 0 || recordingOnItsWay || repository.hasFiles(noteId)

    /**
     * Runs [block] once the writes before it are done, and to its end even if
     * the screen closes meanwhile. A failure shows as [errorMessage], which
     * says what [failed] when the failure doesn't say it itself.
     */
    private fun write(failed: String = "Could not save the note", block: suspend () -> Unit): Job =
        viewModelScope.launch {
            withContext(NonCancellable) {
                turns.withLock {
                    runCatching { block() }
                        .onFailure { _errorMessage.value = it.message ?: failed }
                }
            }
        }
}

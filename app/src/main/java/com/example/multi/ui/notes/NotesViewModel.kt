package com.example.multi.ui.notes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.Note
import com.example.multi.data.AudioFiles
import com.example.multi.data.EventsRepository
import com.example.multi.data.NotesRepository
import com.example.multi.data.attachments.AttachmentsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Immutable snapshot the Notes screen renders from. */
data class NotesUiState(
    /** The notes, most recently opened first, as the list shows them. */
    val items: List<NoteItem> = emptyList(),
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
) {
    val notes: List<Note> get() = items.map { it.note }
    val isEmpty: Boolean get() = !isLoading && items.isEmpty()
}

/**
 * Owns all Notes-list state and business logic. The screen is a thin
 * renderer: it collects [uiState] and forwards user intents to the functions
 * below. Because the list is driven by a Room [kotlinx.coroutines.flow.Flow],
 * edits made anywhere in the app (the editor, the widget, the trash bin) show
 * up here automatically — the old `onResume` reload hack is gone.
 *
 * Each note comes as a [NoteItem], with the title of the event it is attached
 * to as that event is now (#762), how many files it has (#865), and how long
 * its recording is (#905).
 *
 * @param events the events, for their titles.
 * @param attachments puts an imported file on its note (#865).
 * @param recordings where the notes' recordings are, for their lengths.
 * @param writing the recordings whose last words are still coming in.
 * @param itemsDispatcher where the notes become [NoteItem]s, which counts
 *   every note's words: off the main thread.
 * @param ioDispatcher where the recordings' lengths are read.
 */
class NotesViewModel(
    private val repository: NotesRepository,
    events: EventsRepository,
    private val attachments: AttachmentsRepository,
    private val recordings: AudioFiles,
    writing: Flow<Set<String>>,
    itemsDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val transientError = MutableStateFlow<String?>(null)

    private val notesStream = repository.observeNotes()
        .onEach { notes ->
            transientError.value = null
            readLengths(notes)
        }
        .catch { throwable ->
            transientError.value = throwable.message ?: "Could not load notes"
            emit(emptyList())
        }

    /** Each event's title, by ID. Without them a note's event shows without its title. */
    private val eventTitles = events.observeEvents()
        .map { list -> list.associate { it.id to it.title } }
        .catch { emit(emptyMap()) }
        .distinctUntilChanged()

    /** How many files each note has, by its ID. If they can't be read, the notes show without them. */
    private val fileCounts = repository.observeFileCounts().catch { emit(emptyMap()) }.distinctUntilChanged()

    private val items = combine(notesStream, eventTitles, fileCounts, recordings.lengths, writing) { notes, titles, files, lengths, writing ->
        notes.map { noteItem(it, titles, files = files[it.id] ?: 0, lengths = lengths, writing = writing) }
    }.flowOn(itemsDispatcher)

    val uiState: StateFlow<NotesUiState> =
        combine(items, transientError) { items, error ->
            NotesUiState(items = items, isLoading = false, errorMessage = error)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = NotesUiState(),
        )

    init {
        // Housekeeping: permanently drop notes that outlived the 30-day trash window.
        viewModelScope.launch {
            runCatching { repository.purgeExpiredTrash() }
        }
    }

    /** Reads how long the [notes]' recordings are. The list doesn't wait for it: it shows without the ones that it didn't know yet. */
    private fun readLengths(notes: List<Note>) {
        val names = notes.mapNotNull { it.audioFile }
        if (names.isNotEmpty()) viewModelScope.launch(ioDispatcher) { recordings.readLengths(names) }
    }

    /** User picked one or more notes and tapped "Delete". */
    fun moveToTrash(noteIds: Set<Long>) {
        if (noteIds.isEmpty()) return
        val targets = uiState.value.notes.filter { it.id in noteIds }
        viewModelScope.launch {
            runCatching { repository.moveToTrash(targets) }
                .onFailure { transientError.value = it.message ?: "Delete failed" }
        }
    }

    /**
     * A file was imported from the system picker and should become a note, with the file on it (#865). One that can't be on a
     * note, such as one of a type that AI Multi doesn't take, stays where it is: its note opens it there.
     */
    fun importNote(header: String, attachmentUri: String) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            runCatching {
                val note = Note(header = header, content = "", created = now, lastOpened = now, attachmentUri = attachmentUri)
                val saved = note.copy(id = repository.insert(note))
                val item = repository.filesOf(saved.id)
                val isOnNote = item != null && attachments.add(item, listOf(attachmentUri)).isEmpty()
                // Only now, so that the note never is without its file.
                if (isOnNote) repository.update(saved.copy(attachmentUri = null), from = saved)
            }.onFailure { transientError.value = it.message ?: "Import failed" }
        }
    }

    fun consumeError() {
        transientError.value = null
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        /** Factory so the screen can hand in the repositories from the [ServiceLocator]. */
        fun factory(
            repository: NotesRepository,
            events: EventsRepository,
            attachments: AttachmentsRepository,
            recordings: AudioFiles,
            writing: Flow<Set<String>>,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(NotesViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return NotesViewModel(repository, events, attachments, recordings, writing) as T
                }
            }
    }
}

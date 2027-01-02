package com.example.multi.ui.trash

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.data.EventReminders
import com.example.multi.data.EventsRepository
import com.example.multi.data.NotesRepository
import com.example.multi.data.TasksRepository
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.Reading
import com.example.multi.ui.components.Message
import com.example.multi.ui.components.MessageKind
import com.example.multi.ui.events.restoreEvent
import com.example.multi.ui.orElse
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the person is told after something in the trash was restored or deleted. */
sealed interface TrashMessage {
    data class Restored(val kind: TrashKind) : TrashMessage
    data object DeletedForever : TrashMessage
    data object Emptied : TrashMessage
    data class Error(val reason: String) : TrashMessage
}

/** The message in words. */
val TrashMessage.text: String
    get() = when (this) {
        is TrashMessage.Restored -> "${kind.noun} restored."
        TrashMessage.DeletedForever -> "Deleted forever."
        TrashMessage.Emptied -> "Trash emptied."
        is TrashMessage.Error -> reason
    }

fun TrashMessage.toMessage() = Message(text, kind = if (this is TrashMessage.Error) MessageKind.ERROR else MessageKind.DONE)

/** Immutable snapshot the Trash renders from. */
data class TrashUiState(
    /** Everything in the trash, the last one deleted first. */
    val items: List<TrashItem> = emptyList(),
    val isLoading: Boolean = true,
    /** What is in the trash couldn't be read, or only some of it, which shows. */
    val loadFailed: Boolean = false,
    val message: TrashMessage? = null,
)

/**
 * Owns the Trash (#764): the deleted notes, events and tasks in one list,
 * restoring one, an event with its reminder, deleting one forever, emptying
 * the trash and the 30-day purge.
 */
class TrashViewModel(
    private val notes: NotesRepository,
    private val events: EventsRepository,
    private val tasks: TasksRepository,
    private val reminders: EventReminders,
    private val reading: Reading = Reading(),
) : ViewModel() {

    private val message = MutableStateFlow<TrashMessage?>(null)

    private val read: Flow<TrashUiState> = combine(
        trash({ notes.purgeExpiredTrash() }) { notes.observeTrash() },
        trash({ events.purgeExpiredTrash() }) { events.observeTrash() },
        trash({ tasks.purgeExpiredTrash() }) { tasks.observeTrash() },
        reading.of { tasks.observeProjects() }.orElse(emptyList()),
        reading.of { tasks.observeLabels() }.orElse(emptyList()),
    ) { notes, events, tasks, projects, labels ->
        fun <T> Result<List<T>>.orNone() = getOrDefault(emptyList())
        TrashUiState(
            items = trashItems(notes.orNone(), events.orNone(), tasks.orNone(), projects, labels),
            isLoading = false,
            loadFailed = notes.isFailure || events.isFailure || tasks.isFailure,
        )
    }

    val uiState: StateFlow<TrashUiState> =
        combine(read, message) { read, message -> read.copy(message = message) }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = TrashUiState(),
        )

    /** The deleted items of one kind. If they can't be read, the page says so, and the other kinds still show. */
    private fun <T> trash(purgeExpired: suspend () -> Unit, observe: () -> Flow<List<T>>): Flow<Result<List<T>>> = reading.of {
        flow {
            // Drop what has been in the trash for over 30 days first, so the list never shows it.
            runCatching { purgeExpired() }
            emitAll(observe())
        }
    }

    /** Reads the trash again, after it couldn't be. */
    fun retry() = reading.again()

    /** Puts [item] back where it was, an event with its reminder set again (see [restoreEvent]). */
    fun restore(item: TrashItem) = launchCatching {
        when (item) {
            is DeletedNote -> notes.restore(item.note)
            is DeletedEvent -> restoreEvent(item.event, events, reminders)
            is DeletedTask -> tasks.restore(item.id)
        }
        message.value = TrashMessage.Restored(item.kind)
    }

    fun deleteForever(item: TrashItem) = launchCatching {
        when (item) {
            is DeletedNote -> notes.deleteForever(item.note)
            is DeletedEvent -> events.deleteForever(item.event)
            is DeletedTask -> tasks.deleteForever(item.id)
        }
        message.value = TrashMessage.DeletedForever
    }

    /** Deletes forever everything in the trash, or only what is of this [kind]. */
    fun empty(kind: TrashKind? = null) = launchCatching {
        if (kind == null || kind == TrashKind.NOTE) notes.emptyTrash()
        if (kind == null || kind == TrashKind.EVENT) events.emptyTrash()
        if (kind == null || kind == TrashKind.TASK) tasks.emptyTrash()
        message.value = if (kind == null) TrashMessage.Emptied else TrashMessage.DeletedForever
    }

    fun consumeMessage() {
        message.value = null
    }

    private fun launchCatching(block: suspend () -> Unit) {
        viewModelScope.launch {
            runCatching { block() }
                .onFailure { message.value = TrashMessage.Error(it.message ?: "Could not change the trash") }
        }
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        /** Factory so the screen can hand in the dependencies from the [com.example.multi.di.ServiceLocator]. */
        fun factory(
            notes: NotesRepository,
            events: EventsRepository,
            tasks: TasksRepository,
            reminders: EventReminders,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(TrashViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return TrashViewModel(notes, events, tasks, reminders, ServiceLocator.reading) as T
                }
            }
    }
}

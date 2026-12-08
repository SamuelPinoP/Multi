package com.example.multi.ui.events

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.TrashedEvent
import com.example.multi.data.EventsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the events trash tells the person after an action. */
sealed interface EventTrashMessage {
    data object Restored : EventTrashMessage
    data object DeletedForever : EventTrashMessage
    data object Emptied : EventTrashMessage
    data class Error(val text: String) : EventTrashMessage
}

/** Immutable snapshot the events trash renders from. */
data class EventTrashUiState(
    val events: List<TrashedEvent> = emptyList(),
    val isLoading: Boolean = true,
    val message: EventTrashMessage? = null,
)

/** Owns the events trash: the list, restoring, deleting forever, emptying and the 30-day purge. */
class EventTrashViewModel(
    private val repository: EventsRepository,
) : ViewModel() {

    private val message = MutableStateFlow<EventTrashMessage?>(null)

    private val trash: Flow<List<TrashedEvent>> = flow {
        // Drop what has been in the trash for over 30 days first, so the list never shows it.
        runCatching { repository.purgeExpiredTrash() }
        emitAll(repository.observeTrash())
    }.catch { throwable ->
        message.value = EventTrashMessage.Error(throwable.message ?: "Could not load the trash")
        emit(emptyList())
    }

    val uiState: StateFlow<EventTrashUiState> =
        combine(trash, message) { events, message ->
            EventTrashUiState(events = events, isLoading = false, message = message)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = EventTrashUiState(),
        )

    fun restore(event: TrashedEvent) = launchCatching {
        repository.restore(event)
        message.value = EventTrashMessage.Restored
    }

    fun deleteForever(event: TrashedEvent) = launchCatching {
        repository.deleteForever(event)
        message.value = EventTrashMessage.DeletedForever
    }

    fun emptyTrash() = launchCatching {
        repository.emptyTrash()
        message.value = EventTrashMessage.Emptied
    }

    fun consumeMessage() {
        message.value = null
    }

    private fun launchCatching(block: suspend () -> Unit) {
        viewModelScope.launch {
            runCatching { block() }
                .onFailure { message.value = EventTrashMessage.Error(it.message ?: "Could not change the trash") }
        }
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        /** Factory so the Activity can hand in the repository from the [com.example.multi.di.ServiceLocator]. */
        fun factory(repository: EventsRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(EventTrashViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return EventTrashViewModel(repository) as T
                }
            }
    }
}

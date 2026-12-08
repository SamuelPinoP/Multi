package com.example.multi.ui.notes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.TrashedNote
import com.example.multi.data.NotesRepository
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

/** What the notes trash tells the person after an action. */
sealed interface NoteTrashMessage {
    data object Restored : NoteTrashMessage
    data object DeletedForever : NoteTrashMessage
    data object Emptied : NoteTrashMessage
    data class Error(val text: String) : NoteTrashMessage
}

/** Immutable snapshot the notes trash renders from. */
data class NoteTrashUiState(
    val notes: List<TrashedNote> = emptyList(),
    val isLoading: Boolean = true,
    val message: NoteTrashMessage? = null,
)

/** Owns the notes trash: the list, restoring, deleting forever, emptying and the 30-day purge. */
class NoteTrashViewModel(
    private val repository: NotesRepository,
) : ViewModel() {

    private val message = MutableStateFlow<NoteTrashMessage?>(null)

    private val trash: Flow<List<TrashedNote>> = flow {
        // Drop what has been in the trash for over 30 days first, so the list never shows it.
        runCatching { repository.purgeExpiredTrash() }
        emitAll(repository.observeTrash())
    }.catch { throwable ->
        message.value = NoteTrashMessage.Error(throwable.message ?: "Could not load the trash")
        emit(emptyList())
    }

    val uiState: StateFlow<NoteTrashUiState> =
        combine(trash, message) { notes, message ->
            NoteTrashUiState(notes = notes, isLoading = false, message = message)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = NoteTrashUiState(),
        )

    fun restore(note: TrashedNote) = launchCatching {
        repository.restore(note)
        message.value = NoteTrashMessage.Restored
    }

    fun deleteForever(note: TrashedNote) = launchCatching {
        repository.deleteForever(note)
        message.value = NoteTrashMessage.DeletedForever
    }

    fun emptyTrash() = launchCatching {
        repository.emptyTrash()
        message.value = NoteTrashMessage.Emptied
    }

    fun consumeMessage() {
        message.value = null
    }

    private fun launchCatching(block: suspend () -> Unit) {
        viewModelScope.launch {
            runCatching { block() }
                .onFailure { message.value = NoteTrashMessage.Error(it.message ?: "Could not change the trash") }
        }
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        /** Factory so the Activity can hand in the repository from the [com.example.multi.di.ServiceLocator]. */
        fun factory(repository: NotesRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(NoteTrashViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return NoteTrashViewModel(repository) as T
                }
            }
    }
}

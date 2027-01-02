package com.example.multi.ui.attachments

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.multi.data.attachments.Attachment
import com.example.multi.data.attachments.AttachmentsRepository
import com.example.multi.data.attachments.FilesException
import com.example.multi.data.attachments.FilesOf
import com.example.multi.data.sync.SyncProblem
import com.example.multi.ui.components.Message
import com.example.multi.ui.components.MessageKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Immutable snapshot that the files on a page render from. */
data class AttachmentsUiState(
    /** What the [files] are on. Files of another one never show, not even for a moment. */
    val item: FilesOf? = null,
    val files: List<Attachment> = emptyList(),
    /** What to ask before a file is deleted, or null. */
    val question: DeleteQuestion? = null,
    /** What to tell the person, such as why a file wasn't attached. */
    val message: Message? = null,
)

/** Whether to delete [file] for everyone, which it takes when the person removes the [last] copy from this phone too. */
data class DeleteQuestion(val file: Attachment, val last: Boolean) {

    val title: String get() = if (last) "Delete the last copy?" else "Delete this attachment?"

    val detail: String
        get() = when {
            last -> "No other device has “${file.name}” yet, so removing it from this phone deletes it for good, for everyone."
            file.isShared -> "“${file.name}” is deleted from every device, for everyone who can see it."
            else -> "“${file.name}” is only on this phone, so this deletes it for good."
        }
}

/** What a page does with the files on it. [AttachmentsViewModel] does it; previews and tests pass a stand-in. */
interface AttachmentActions {
    /** Gets [file] from another device, or says why it doesn't come. */
    fun get(file: Attachment)

    /** Removes [file] from this phone only, or asks first when it's the last one. */
    fun removeFromPhone(file: Attachment)

    fun askToDelete(file: Attachment)

    /** Lets go of why AI Multi refused [file]: one that it didn't take goes to it again. */
    fun clearProblem(file: Attachment)
}

/**
 * Owns the files on the page of a task or a note (#865): which there are and
 * how far they've come, adding the ones that the person picks, getting one from
 * another device, and deleting one, which asks first.
 *
 * What a page started goes on when it closes. Only the message about it is lost.
 */
class AttachmentsViewModel(private val repository: AttachmentsRepository) : ViewModel(), AttachmentActions {

    private val item = MutableStateFlow<FilesOf?>(null)
    private val question = MutableStateFlow<DeleteQuestion?>(null)
    private val message = MutableStateFlow<Message?>(null)

    private class Shown(val item: FilesOf?, val files: List<Attachment>)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val shown: Flow<Shown> = item.flatMapLatest { item ->
        if (item == null) return@flatMapLatest flowOf(Shown(null, emptyList()))
        repository.observeFilesOn(item).map { Shown(item, it) }.catch {
            say("Couldn't load the attachments")
            emit(Shown(item, emptyList()))
        }
    }

    val uiState: StateFlow<AttachmentsUiState> = combine(shown, question, message) { shown, question, message ->
        AttachmentsUiState(shown.item, shown.files, question, message)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = AttachmentsUiState(),
    )

    /** The page is [item]'s now, or a new note's that isn't saved yet when it's null. */
    fun show(item: FilesOf?) {
        if (this.item.value == item) return
        this.item.value = item
        question.value = null
    }

    /**
     * Adds the files that the person [picked], by their URIs, to what [to] gives, which can be a note that's saved only for
     * them. It gives null when there's nothing to add them to, and says why itself. [then] runs once they're all there, or
     * aren't going to be, but not when the page closes before.
     */
    fun add(picked: List<String>, to: suspend () -> FilesOf?, then: () -> Unit = {}) {
        if (picked.isEmpty()) return
        tell("Something went wrong. Try again.") {
            val item = to() ?: return@tell null
            try {
                refusalMessage(repository.add(item, picked))?.let(::problem)
            } finally {
                if (currentCoroutineContext().isActive) then()
            }
        }
    }

    override fun get(file: Attachment) = tell("Something went wrong with “${file.name}”. Try again.") {
        repository.get(file.uuid)?.words()?.let(::problem)
    }

    override fun removeFromPhone(file: Attachment) = tell("Something went wrong with “${file.name}”. Try again.") {
        try {
            if (repository.removeFromPhone(file.uuid)) {
                Message("Removed “${file.name}” from this phone.")
            } else {
                question.value = DeleteQuestion(file, last = true)
                null
            }
        } catch (e: FilesException) {
            val why = when {
                e.words != null -> e.words
                e.problem == SyncProblem.Unavailable ->
                    "This phone isn't connected to AI Multi, which knows whether another device has “${file.name}”."
                else -> "Couldn't reach AI Multi. Check your connection, then try again."
            }
            problem(why)
        }
    }

    override fun askToDelete(file: Attachment) {
        question.value = DeleteQuestion(file, last = false)
    }

    /** Deletes [file] for everyone: the person said yes to the [AttachmentsUiState.question]. [then] runs once it's gone. */
    fun delete(file: Attachment, then: () -> Unit = {}) {
        question.value = null
        tell("Couldn't delete “${file.name}”. Try again.") {
            repository.delete(file.uuid)
            then()
            null
        }
    }

    /** The person said no to the [AttachmentsUiState.question]. */
    fun keep() {
        question.value = null
    }

    override fun clearProblem(file: Attachment) = tell("Something went wrong with “${file.name}”. Try again.") {
        repository.clearProblem(file.uuid)
        null
    }

    /** Tells the person what didn't work, such as that no app can open a file. */
    fun say(text: String) {
        message.value = problem(text)
    }

    fun consumeMessage() {
        message.value = null
    }

    /** Does something and tells the person what it gives, if anything, or what [failed]. */
    private fun tell(failed: String, action: suspend () -> Message?) {
        viewModelScope.launch {
            val said = try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problem(failed)
            }
            if (said != null) message.value = said
        }
    }

    private fun problem(text: String) = Message(text, kind = MessageKind.ERROR)

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        fun factory(repository: AttachmentsRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer { AttachmentsViewModel(repository) }
        }
    }
}

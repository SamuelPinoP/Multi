package com.example.multi.ui.tasks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.TaskStatus
import com.example.multi.data.TasksRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate

/** A task as its sheet holds it while it's written, before it's saved. */
data class TaskDraft(
    /** The task being edited, or null for a new one. */
    val taskId: Long? = null,
    val title: String = "",
    val description: String = "",
    val status: TaskStatus = TaskStatus.TODO,
    val priority: TaskPriority = TaskPriority.NONE,
    val dueDate: LocalDate? = null,
) {
    val isNew: Boolean get() = taskId == null

    /** A task needs a title. */
    val canSave: Boolean get() = title.isNotBlank()

    fun toTask() = Task(
        id = taskId ?: 0L,
        title = title.trim(),
        description = description.trim(),
        status = status,
        priority = priority,
        dueDate = dueDate,
    )

    companion object {
        fun of(task: Task) = TaskDraft(task.id, task.title, task.description, task.status, task.priority, task.dueDate)
    }
}

/** What the task list tells the person after an action, in a snackbar. */
sealed interface TasksMessage {
    /** [taskId] was checked off; Undo gives it back its [previousStatus]. */
    data class Completed(val taskId: Long, val previousStatus: TaskStatus) : TasksMessage

    /** [taskId] went to the trash; Undo brings it back. */
    data class MovedToTrash(val taskId: Long) : TasksMessage

    /** Discard threw away [draft]; Undo opens its sheet again with it. */
    data class DraftDiscarded(val draft: TaskDraft) : TasksMessage

    data class Error(val text: String) : TasksMessage
}

/** Immutable snapshot the task list and its sheet render from. */
data class TasksUiState(
    val sections: List<TaskSection> = emptyList(),
    /** The day the sections and due dates are counted from. */
    val today: LocalDate,
    val isLoading: Boolean = true,
    /** The task open in the sheet, or null when the sheet is closed. */
    val editor: TaskDraft? = null,
    val message: TasksMessage? = null,
) {
    val openCount: Int get() = sections.filter { it.kind != TaskSectionKind.DONE }.sumOf { it.tasks.size }
    val overdueCount: Int get() = sections.firstOrNull { it.kind == TaskSectionKind.OVERDUE }?.tasks?.size ?: 0
    val isEmpty: Boolean get() = !isLoading && sections.isEmpty()
}

/**
 * Owns the task list and its sheet: the tasks in their groups, creating and
 * editing a task, checking it off or opening it again, moving it to the trash,
 * and Undo.
 *
 * A sheet closed without saving keeps what was typed in it, the new task's and
 * each task's apart, so it comes back when that sheet opens again while the
 * screen is open. Only Discard throws it away, and its Undo brings it back.
 *
 * @param clock injected, so tests choose the day.
 */
class TasksViewModel(
    private val repository: TasksRepository,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ViewModel() {

    private val editor = MutableStateFlow<TaskDraft?>(null)
    private val message = MutableStateFlow<TasksMessage?>(null)

    /** What was typed in sheets closed without saving: the new task's under null, each task's under its ID. */
    private val keptDrafts = mutableMapOf<Long?, TaskDraft>()

    private val tasks = repository.observeTasks().catch {
        message.value = TasksMessage.Error("Couldn't load the tasks")
        emit(emptyList())
    }

    val uiState: StateFlow<TasksUiState> =
        combine(tasks, editor, message) { tasks, editor, message ->
            val today = LocalDate.now(clock)
            TasksUiState(
                sections = taskSections(tasks, today),
                today = today,
                isLoading = false,
                editor = editor,
                message = message,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = TasksUiState(today = LocalDate.now(clock)),
        )

    /** Opens the sheet for a new task, with what was typed in it before if it was closed without saving. */
    fun newTask() {
        editor.value = keptDrafts[null] ?: TaskDraft()
    }

    /** Opens the sheet for [task], with the edits typed before if it was closed without saving. */
    fun openTask(task: Task) {
        editor.value = keptDrafts[task.id] ?: TaskDraft.of(task)
    }

    /** Something was typed or picked in the open sheet. */
    fun updateDraft(draft: TaskDraft) {
        if (editor.value?.taskId == draft.taskId) editor.value = draft
    }

    /** Closes the sheet with ×, Back or a swipe, keeping what was typed for when it opens again. */
    fun closeEditor() {
        val draft = editor.value ?: return
        keptDrafts[draft.taskId] = draft
        editor.value = null
    }

    /** Closes the sheet and throws away what was typed in it, with Undo when that was anything. */
    fun discardEditor() {
        val draft = editor.value ?: return
        keptDrafts.remove(draft.taskId)
        editor.value = null
        if (draft != savedDraft(draft.taskId)) message.value = TasksMessage.DraftDiscarded(draft)
    }

    /** How [taskId]'s sheet opens with nothing typed in it: empty for a new task, or the task as saved. */
    private fun savedDraft(taskId: Long?): TaskDraft? =
        if (taskId == null) {
            TaskDraft()
        } else {
            uiState.value.sections.firstNotNullOfOrNull { section -> section.tasks.find { it.id == taskId } }
                ?.let(TaskDraft::of)
        }

    /** Saves the open sheet, as a new task or as the task's edits, and closes it. */
    fun saveEditor() {
        val draft = editor.value?.takeIf { it.canSave } ?: return
        keptDrafts.remove(draft.taskId)
        editor.value = null
        viewModelScope.launch {
            runCatching {
                if (draft.isNew) repository.insert(draft.toTask()) else repository.update(draft.toTask())
            }.onFailure {
                // Nothing typed is lost: the sheet opens again with it.
                keptDrafts[draft.taskId] = draft
                if (editor.value == null) editor.value = draft
                message.value = TasksMessage.Error("Couldn't save the task")
            }
        }
    }

    /** Moves the task open in the sheet to the trash, and closes the sheet. */
    fun moveToTrash() {
        val taskId = editor.value?.taskId ?: return
        keptDrafts.remove(taskId)
        editor.value = null
        launchCatching("Couldn't move the task to the trash") {
            repository.moveToTrash(taskId)
            message.value = TasksMessage.MovedToTrash(taskId)
        }
    }

    /** Checks [task] off, or opens it again if it is done. */
    fun toggleDone(task: Task) {
        if (task.isDone) {
            setStatus(task.id, TaskStatus.TODO)
        } else {
            setStatus(task.id, TaskStatus.DONE) { message.value = TasksMessage.Completed(task.id, task.status) }
        }
    }

    /** Undoes what [message] said was done. */
    fun undo(message: TasksMessage) {
        when (message) {
            is TasksMessage.Completed -> setStatus(message.taskId, message.previousStatus)
            is TasksMessage.MovedToTrash -> launchCatching("Couldn't bring the task back") {
                repository.restore(message.taskId)
            }
            is TasksMessage.DraftDiscarded -> {
                // Kept for its sheet, and shown at once unless another sheet is open.
                keptDrafts[message.draft.taskId] = message.draft
                if (editor.value == null) editor.value = message.draft
            }
            is TasksMessage.Error -> Unit
        }
    }

    fun consumeMessage() {
        message.value = null
    }

    private fun setStatus(taskId: Long, status: TaskStatus, then: () -> Unit = {}) {
        // A sheet closed with edits to this task shows its new status when it opens again.
        keptDrafts[taskId]?.let { keptDrafts[taskId] = it.copy(status = status) }
        launchCatching("Couldn't change the task") {
            repository.setStatus(taskId, status)
            then()
        }
    }

    private fun launchCatching(error: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            runCatching { block() }.onFailure { message.value = TasksMessage.Error(error) }
        }
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        /** Factory so the Activity can hand in the repository from the [com.example.multi.di.ServiceLocator]. */
        fun factory(repository: TasksRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(TasksViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return TasksViewModel(repository) as T
                }
            }
    }
}

package com.example.multi.ui.tasks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.Label
import com.example.multi.LabelColor
import com.example.multi.Project
import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.TaskStatus
import com.example.multi.data.NameRejectedException
import com.example.multi.data.TasksRepository
import com.example.multi.data.rebased
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

/** A task as its sheet holds it while it's written, before it's saved. */
data class TaskDraft(
    /** The task being edited, or null for a new one. */
    val taskId: Long? = null,
    val title: String = "",
    val description: String = "",
    val status: TaskStatus = TaskStatus.TODO,
    val priority: TaskPriority = TaskPriority.NONE,
    val dueDate: LocalDate? = null,
    /** The project the task is in, or null for none. */
    val projectUuid: String? = null,
    /** The task's labels, all in its scope: see [Task.labelUuids]. */
    val labelUuids: Set<String> = emptySet(),
    /**
     * Why to check [dueDate]: it was understood from a spoken request and is a
     * guess (#738). It isn't saved, and goes once the date is picked.
     */
    val dateNote: String? = null,
    /** The task it's a subtask of (see [Task.parentUuid]), which the sheet doesn't change. */
    val parentUuid: String? = null,
    /** The person it's assigned to, one of its project's members, or null for nobody. */
    val assigneeId: String? = null,
    /** The subtask being typed under the task, which saving the sheet adds too. */
    val newSubtask: String = "",
) {
    val isNew: Boolean get() = taskId == null

    val isSubtask: Boolean get() = parentUuid != null

    /** A task needs a title. */
    val canSave: Boolean get() = title.isNotBlank()

    /**
     * This draft moved into the project [projectUuid], or out of any when it is
     * null. As on AI Multi, it keeps only the labels of its new scope: that
     * project's, or the personal ones. It's for nobody there yet.
     */
    fun inProject(projectUuid: String?, labels: List<Label>): TaskDraft {
        val inScope = labels.filter { it.projectUuid == projectUuid }.mapTo(HashSet()) { it.uuid }
        return copy(
            projectUuid = projectUuid,
            labelUuids = labelUuids.filterTo(LinkedHashSet()) { it in inScope },
            assigneeId = assigneeId.takeIf { projectUuid == this.projectUuid },
        )
    }

    fun toTask() = Task(
        id = taskId ?: 0L,
        title = title.trim(),
        description = description.trim(),
        status = status,
        priority = priority,
        dueDate = dueDate,
        projectUuid = projectUuid,
        labelUuids = labelUuids,
        parentUuid = parentUuid,
        assigneeId = assigneeId,
    )

    companion object {
        fun of(task: Task) = TaskDraft(
            task.id, task.title, task.description, task.status, task.priority, task.dueDate, task.projectUuid, task.labelUuids,
            parentUuid = task.parentUuid, assigneeId = task.assigneeId,
        )

        /**
         * A new task's sheet before anything is typed. When the list is
         * filtered to one project, or no project, the task starts there, and
         * with the label it is filtered to if that is one of its scope's, so
         * that once saved it shows in the list.
         */
        fun newIn(filter: TaskListFilter, labels: List<Label>): TaskDraft {
            if (filter.projects.size > 1) return TaskDraft()
            val projectUuid = filter.projects.singleOrNull()
            val label = filter.labels.singleOrNull()?.takeIf { uuid -> labels.any { it.uuid == uuid && it.projectUuid == projectUuid } }
            return TaskDraft(projectUuid = projectUuid, labelUuids = setOfNotNull(label))
        }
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
    /** The tasks the filters show, in their groups. */
    val sections: List<TaskSection> = emptyList(),
    /** The day the sections and due dates are counted from. */
    val today: LocalDate,
    val isLoading: Boolean = true,
    /** The task open in the sheet, or null when the sheet is closed. */
    val editor: TaskDraft? = null,
    val message: TasksMessage? = null,
    /** Every task in use, whatever the filters show. */
    val tasks: List<Task> = emptyList(),
    /** The labels in use, by name. */
    val labels: List<Label> = emptyList(),
    /** The projects in use, by name. */
    val projects: List<Project> = emptyList(),
    /** What the Project and Labels filters show, without the projects and labels that are gone. */
    val filter: TaskListFilter = TaskListFilter(),
    /** The phone's time zone, which says the day a task was done on. */
    val zone: ZoneId = ZoneId.systemDefault(),
) {
    val family = TaskFamily(tasks, projects)

    /** The task open in the sheet, as it's saved, or null when it's a new one. */
    val editedTask: Task? get() = editor?.taskId?.let { id -> tasks.find { it.id == id } }

    val labelsByUuid: Map<String, Label> = labels.associateBy { it.uuid }
    val projectsByUuid: Map<String, Project> = projects.associateBy { it.uuid }

    val openCount: Int get() = sections.filter { it.kind != TaskSectionKind.DONE }.sumOf { it.tasks.size }
    val overdueCount: Int get() = sections.firstOrNull { it.kind == TaskSectionKind.OVERDUE }?.tasks?.size ?: 0

    /** No task at all yet. When the filters only hide them, the list says so instead. */
    val isEmpty: Boolean get() = !isLoading && tasks.isEmpty()

    /** [task]'s labels, by name, leaving out any that is gone. */
    fun labelsOf(task: Task): List<Label> = labels.filter { it.uuid in task.labelUuids }
}

/**
 * Owns the task list and its sheet: the tasks in their groups, the Project and
 * Labels filters, creating and editing a task with its project and labels,
 * checking it off or opening it again, moving it to the trash, and Undo; and
 * creating, renaming, recoloring and deleting labels, and creating projects,
 * from the sheet's pickers.
 *
 * A sheet closed without saving keeps what was typed in it, the new task's and
 * each task's apart, so it comes back when that sheet opens again while the
 * screen is open. Only Discard throws it away, and its Undo brings it back.
 *
 * Sync can change a task while its sheet is open or keeps something typed.
 * Saving the sheet saves only what was edited in it, and opening it again
 * shows the rest as it is now.
 *
 * A subtask opened from its task's sheet has a sheet of its own, and closing
 * that one, whichever way, goes back to its task's, with what was typed there.
 *
 * @param clock injected, so tests choose the day.
 */
class TasksViewModel(
    private val repository: TasksRepository,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ViewModel(), TaskOrganizer, SubtaskActions {

    private val editor = MutableStateFlow<TaskDraft?>(null)
    private val message = MutableStateFlow<TasksMessage?>(null)
    private val filter = MutableStateFlow(TaskListFilter())

    /** What was typed in sheets closed without saving: the new task's under null, each task's under its ID. */
    private val keptDrafts = mutableMapOf<Long?, TaskDraft>()

    /** Each task whose sheet was opened, by ID, as it was then. */
    private val opened = mutableMapOf<Long, Task>()

    /** The task whose sheet the open subtask's goes back to, by ID, or null when it wasn't opened from there. */
    private var openedFrom: Long? = null

    private fun <T> Flow<List<T>>.orNone(error: String) = catch {
        message.value = TasksMessage.Error(error)
        emit(emptyList())
    }

    private class Library(val tasks: List<Task>, val labels: List<Label>, val projects: List<Project>)

    private val library = combine(
        repository.observeTasks().orNone("Couldn't load the tasks"),
        repository.observeLabels().orNone("Couldn't load the labels"),
        repository.observeProjects().orNone("Couldn't load the projects"),
        ::Library,
    )

    val uiState: StateFlow<TasksUiState> =
        combine(library, editor, message, filter) { library, editor, message, filter ->
            val today = LocalDate.now(clock)
            val shown = filter.keepOnly(
                projectUuids = library.projects.mapTo(HashSet()) { it.uuid },
                labelUuids = library.labels.mapTo(HashSet()) { it.uuid },
            )
            TasksUiState(
                sections = taskSections(library.tasks.filter(shown::matches).withoutShownSubtasks(), today),
                today = today,
                isLoading = false,
                editor = editor,
                message = message,
                tasks = library.tasks,
                labels = library.labels,
                projects = library.projects,
                filter = shown,
                zone = clock.zone,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = TasksUiState(today = LocalDate.now(clock), zone = clock.zone),
        )

    /** Shows only the tasks in any of [projects], where null is "No project"; none shows them all. */
    fun setProjectFilter(projects: Set<String?>) {
        filter.value = filter.value.copy(projects = projects)
    }

    /** Shows only the tasks with any of the labels [labels]; none shows them all. */
    fun setLabelFilter(labels: Set<String>) {
        filter.value = filter.value.copy(labels = labels)
    }

    fun clearFilters() {
        filter.value = TaskListFilter()
    }

    /**
     * Opens the sheet for a new task, with what was typed in it before if it
     * was closed without saving, or else in the project and label the list is
     * filtered to (see [TaskDraft.newIn]).
     */
    fun newTask() {
        openedFrom = null
        editor.value = keptDrafts[null] ?: emptyNewTask()
    }

    /**
     * Opens the sheet for a new task filled in with [draft], such as one
     * understood from a spoken request. Nothing is saved until Create task.
     */
    fun newTask(draft: TaskDraft) {
        openedFrom = null
        editor.value = draft.copy(taskId = null)
    }

    private fun emptyNewTask(): TaskDraft = uiState.value.let { TaskDraft.newIn(it.filter, it.labels) }

    /** Opens the sheet for [task], with the edits typed before if it was closed without saving. */
    fun openTask(task: Task) {
        openedFrom = null
        val kept = keptDrafts[task.id]
        val before = opened[task.id]
        opened[task.id] = task
        editor.value = when {
            kept == null || before == null -> TaskDraft.of(task)
            before == task -> kept
            else -> TaskDraft.of(kept.toTask().rebased(from = before, onto = task)).copy(newSubtask = kept.newSubtask)
        }
    }

    /** The open sheet closes: a subtask's that was opened from its task's sheet goes back to that one. */
    private fun leaveSheet() {
        val parent = openedFrom?.let { id -> uiState.value.tasks.find { it.id == id } }
        openedFrom = null
        if (parent == null) editor.value = null else openTask(parent)
    }

    /** Shows [draft]'s sheet again, unless another one was opened meanwhile, which keeps it for later. */
    private fun reopen(draft: TaskDraft) {
        keptDrafts[draft.taskId] = draft
        val open = editor.value
        val parent = open?.taskId?.takeIf { draft.isSubtask && opened[it]?.uuid == draft.parentUuid }
        if (open != null && parent == null) return
        if (open != null) keptDrafts[parent] = open
        openedFrom = parent
        editor.value = draft
    }

    /** Opens the sheet of [subtask], from the sheet of its task. */
    override fun openSubtask(subtask: Task) {
        val parent = editor.value?.takeIf { it.taskId != subtask.id } ?: return
        keptDrafts[parent.taskId] = parent
        openTask(subtask)
        openedFrom = parent.taskId
    }

    /** Opens the sheet of the task that the open one is a subtask of. */
    override fun openParent() {
        val subtask = editor.value ?: return
        val parent = uiState.value.tasks.find { it.uuid == subtask.parentUuid } ?: return
        keptDrafts[subtask.taskId] = subtask
        openTask(parent)
    }

    override fun addSubtask(title: String, onFailure: () -> Unit) {
        val parent = editor.value?.taskId?.let(opened::get) ?: return
        viewModelScope.launch {
            runCatching { repository.insert(Task(title = title.trim(), parentUuid = parent.uuid)) }.onFailure {
                message.value = TasksMessage.Error("Couldn't add the subtask")
                onFailure()
            }
        }
    }

    /** Checks [subtask] off, or opens it again: it stays where it is in the sheet, so there's nothing to undo. */
    override fun toggleSubtask(subtask: Task) = setStatus(subtask.id, if (subtask.isDone) TaskStatus.TODO else TaskStatus.DONE)

    /**
     * Something was typed or picked in the open sheet. What it still sends once it has closed, such as the keyboard
     * letting go of the word being typed as the title field goes, doesn't open it again (#818).
     */
    fun updateDraft(draft: TaskDraft) {
        val open = editor.value ?: return
        if (open.taskId == draft.taskId) editor.value = draft
    }

    /** Closes the sheet with ×, Back or a swipe, keeping what was typed for when it opens again. */
    fun closeEditor() {
        val draft = editor.value ?: return
        keptDrafts[draft.taskId] = draft
        leaveSheet()
    }

    /** Closes the sheet and throws away what was typed in it, with Undo when that was anything. */
    fun discardEditor() {
        val draft = editor.value ?: return
        keptDrafts.remove(draft.taskId)
        leaveSheet()
        // With nothing typed in it, a sheet is empty for a new task, or the task as it was opened.
        val untouched = draft.taskId?.let { TaskDraft.of(opened.getValue(it)) } ?: emptyNewTask()
        if (draft != untouched) message.value = TasksMessage.DraftDiscarded(draft)
    }

    /** Saves the open sheet, as a new task or as the task's edits, and closes it. */
    fun saveEditor() {
        val draft = editor.value?.takeIf { it.canSave } ?: return
        keptDrafts.remove(draft.taskId)
        leaveSheet()
        viewModelScope.launch {
            runCatching {
                val task = draft.toTask()
                if (draft.isNew) {
                    repository.insert(task)
                } else {
                    val before = opened.getValue(task.id)
                    repository.update(task, from = before)
                    // One typed without tapping Add is meant to be saved too.
                    val subtask = draft.newSubtask.trim()
                    if (subtask.isNotEmpty()) repository.insert(Task(title = subtask, parentUuid = before.uuid))
                }
            }.onFailure {
                // Nothing typed is lost: the sheet opens again with it.
                reopen(draft)
                message.value = TasksMessage.Error("Couldn't save the task")
            }
        }
    }

    /** Moves the task open in the sheet to the trash, and closes the sheet. */
    fun moveToTrash() {
        val taskId = editor.value?.taskId ?: return
        keptDrafts.remove(taskId)
        leaveSheet()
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
                reopen(message.draft)
            }
            is TasksMessage.Error -> Unit
        }
    }

    fun consumeMessage() {
        message.value = null
    }

    /**
     * Creates a label named [name] in a task's scope, the project
     * [projectUuid]'s or the personal labels, for the sheet's label picker to
     * add to the task. Fails with what to tell the person, such as that the
     * name is taken.
     */
    override suspend fun createLabel(name: String, projectUuid: String?): Result<Label> =
        saying("Couldn't create the label") { repository.createLabel(name, projectUuid) }

    /** Renames the label [uuid]. Fails with what to tell the person, such as that the name is taken. */
    override suspend fun renameLabel(uuid: String, name: String): Result<Unit> =
        saying("Couldn't rename the label") { repository.renameLabel(uuid, name) }

    override fun recolorLabel(uuid: String, color: LabelColor) {
        launchCatching("Couldn't change the label's color") { repository.recolorLabel(uuid, color) }
    }

    /** Deletes the label [uuid] for good: every task loses it, as on AI Multi. */
    override fun deleteLabel(uuid: String) {
        // Sheets closed with it show the labels they have left when they open again.
        keptDrafts.replaceAll { _, draft -> draft.copy(labelUuids = draft.labelUuids - uuid) }
        launchCatching("Couldn't delete the label") { repository.deleteLabel(uuid) }
    }

    /**
     * Creates a project named [name], with the first palette color no project
     * uses yet, for the sheet's project picker to put the task in. Fails with
     * what to tell the person.
     */
    override suspend fun createProject(name: String): Result<Project> = saying("Couldn't create the project") {
        val color = LabelColor.next(uiState.value.projects.map { it.color })
        repository.insertProject(Project(uuid = "", name = name, color = color.value))
    }

    /** Runs [block], and fails with the reason a name was rejected, or else with [error]. */
    private suspend fun <T> saying(error: String, block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (cause: CancellationException) {
            throw cause
        } catch (cause: NameRejectedException) {
            Result.failure(cause)
        } catch (cause: Exception) {
            Result.failure(IllegalStateException(error, cause))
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

        /** Factory so the screen can hand in the repository from the [com.example.multi.di.ServiceLocator]. */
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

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
import com.example.multi.data.DraftStore
import com.example.multi.data.NameRejectedException
import com.example.multi.data.TasksRepository
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.Reading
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
     * guess (#738). It isn't saved with the task, and goes once the date is picked.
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

/** What the task list tells the person after an action. */
sealed interface TasksMessage {
    /** [task] was checked off; Undo gives it back the status it has here. */
    data class Completed(val task: Task) : TasksMessage

    /** [task] went to the trash; Undo brings it back. */
    data class MovedToTrash(val task: Task) : TasksMessage

    /** Discard threw away what was typed in [sheet]; Undo opens it again. */
    data class DraftDiscarded(val sheet: TaskSheet) : TasksMessage

    data class Error(val text: String) : TasksMessage
}

/** Immutable snapshot the task list and its sheet render from. */
data class TasksUiState(
    /** The tasks the filters show, in their groups. */
    val sections: List<TaskSection> = emptyList(),
    /** The day the sections and due dates are counted from. */
    val today: LocalDate,
    val isLoading: Boolean = true,
    /** The tasks couldn't be read. */
    val loadFailed: Boolean = false,
    /** The sheet, or null while it's closed. */
    val sheet: TaskSheet? = null,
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

    /** The task open in the sheet, as it's written there, or null when the sheet is closed. */
    val editor: TaskDraft? get() = sheet?.draft

    /** The task open in the sheet, as it's saved, or null when it's a new one. */
    val editedTask: Task? get() = editor?.taskId?.let { id -> tasks.find { it.id == id } }

    val labelsByUuid: Map<String, Label> = labels.associateBy { it.uuid }
    val projectsByUuid: Map<String, Project> = projects.associateBy { it.uuid }

    val openCount: Int get() = sections.filter { it.kind != TaskSectionKind.DONE }.sumOf { it.tasks.size }
    val overdueCount: Int get() = sections.firstOrNull { it.kind == TaskSectionKind.OVERDUE }?.tasks?.size ?: 0

    /** No task at all yet. When the filters only hide them, the list says so instead. */
    val isEmpty: Boolean get() = !isLoading && !loadFailed && tasks.isEmpty()

    /** The list with all the tasks of the project [uuid] and no others, whatever the filters show (#901). */
    fun ofProject(uuid: String): TasksUiState {
        val inProject = tasks.filter { it.projectUuid == uuid }
        return copy(sections = taskSections(inProject.withoutShownSubtasks(), today), tasks = inProject, filter = TaskListFilter())
    }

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
 * What is typed is kept in [drafts] at every change, the new task's and each
 * task's apart, and which sheet is open too, so it comes back after the app
 * closes or the phone restarts (#816). Closing the sheet keeps it for the next
 * time that sheet opens. Saving, Discard and deleting the task drop it, and
 * Discard's Undo brings it back.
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
    private val drafts: DraftStore,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val reading: Reading = Reading(),
) : ViewModel(), TaskOrganizer, SubtaskActions {

    private val sheet = MutableStateFlow<TaskSheet?>(null)
    private val message = MutableStateFlow<TasksMessage?>(null)
    private val filter = MutableStateFlow(TaskListFilter())

    private var openings = 0

    /** The boxes whose sheet is being saved: what they still keep is for that one only. */
    private val saving = mutableSetOf<String>()

    private fun <T> Flow<List<T>>.orNone(error: String) = catch {
        message.value = TasksMessage.Error(error)
        emit(emptyList())
    }

    /** Reads the tasks again, after they couldn't be. */
    fun retry() = reading.again()

    private class Library(
        val tasks: List<Task> = emptyList(),
        val labels: List<Label> = emptyList(),
        val projects: List<Project> = emptyList(),
    )

    private val library = reading.of {
        combine(
            repository.observeTasks(),
            repository.observeLabels().orNone("Couldn't load the labels"),
            repository.observeProjects().orNone("Couldn't load the projects"),
            ::Library,
        )
    }

    val uiState: StateFlow<TasksUiState> =
        combine(library, sheet, message, filter) { read, sheet, message, filter ->
            val library = read.getOrDefault(Library())
            val today = LocalDate.now(clock)
            val shown = filter.keepOnly(
                projectUuids = library.projects.mapTo(HashSet()) { it.uuid },
                labelUuids = library.labels.mapTo(HashSet()) { it.uuid },
            )
            TasksUiState(
                sections = taskSections(library.tasks.filter(shown::matches).withoutShownSubtasks(), today),
                today = today,
                isLoading = false,
                loadFailed = read.isFailure,
                sheet = sheet,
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
    fun newTask() = newTask(uiState.value.filter)

    /** The same from the page of the project [projectUuid] (#901), where a new task starts in that one while it's there. */
    fun newTaskIn(projectUuid: String) {
        val projects = uiState.value.projectsByUuid
        newTask(TaskListFilter(projects = setOf(projectUuid)).keepOnly(projects.keys, labelUuids = emptySet()))
    }

    private fun newTask(filter: TaskListFilter) {
        val left = TaskSheet.ofNew(kept(NEW_TASK_BOX))
        open(if (left.changes.isEmpty()) TaskSheet(task = null, start = TaskDraft.newIn(filter, uiState.value.labels)) else left)
    }

    /**
     * Opens the sheet for a new task filled in with [draft], such as one
     * understood from a spoken request, instead of what was typed in it
     * before. Nothing is saved until Create task. A request that says nothing
     * about the task opens it as the + does.
     */
    fun newTask(draft: TaskDraft) {
        if (draft == TaskDraft()) return newTask()
        open(TaskSheet(task = null, start = TaskDraft(), draft = draft.copy(taskId = null)))
    }

    /** Opens the sheet for [task], with the edits typed before if it was closed without saving. */
    fun openTask(task: Task) = open(TaskSheet.of(task, kept(taskBox(task.id))))

    private fun openSubtask(subtask: Task, parentId: Long?) =
        open(TaskSheet.of(subtask, kept(taskBox(subtask.id))).copy(parentId = parentId))

    private fun kept(box: String): Map<String, String> = if (box in saving) emptyMap() else drafts.draft(box).orEmpty()

    private fun open(sheet: TaskSheet) {
        drafts.setOpenBox(SHEET, sheet.box)
        drafts.setOpenBox(PARENT_SHEET, sheet.parentId?.let(::taskBox))
        show(sheet.copy(opening = ++openings))
    }

    /** Shows the open sheet as [changed], and keeps what is in it on the phone. */
    private fun show(changed: TaskSheet) {
        sheet.value = changed
        drafts.keep(changed.box, changed.kept)
    }

    /**
     * Opens the sheet that was open when the app closed, as it was. If its task was deleted meanwhile, as sync can do,
     * that is the sheet it would have gone back to, or none.
     */
    fun reopen() {
        if (sheet.value != null) return
        val box = drafts.openBox(SHEET) ?: return
        if (box == NEW_TASK_BOX) return open(TaskSheet.ofNew(kept(box)))
        val parentBox = drafts.openBox(PARENT_SHEET)
        launchCatching("Couldn't open the task") {
            val task = taskIdOf(box)?.let { repository.getTask(it) }
            val parent = parentBox?.let(::taskIdOf)?.let { repository.getTask(it) }
            when {
                // Meanwhile the person opened another one, or a link its screen.
                sheet.value != null || drafts.openBox(SHEET) != box -> Unit
                task != null -> openSubtask(task, parentId = parent?.id)
                parent != null -> openTask(parent)
                else -> leaveClosed()
            }
        }
    }

    /**
     * Leaves the sheet that was open when the app closed as it is, since the app opens on something else, such as a
     * reminder's screen. What was typed in it waits for the next time it opens.
     */
    fun leaveClosed() {
        if (sheet.value != null) return
        drafts.setOpenBox(SHEET, null)
        drafts.setOpenBox(PARENT_SHEET, null)
    }

    /** The open sheet closes: a subtask's that was opened from its task's sheet goes back to that one. */
    private fun leaveSheet() {
        val parent = sheet.value?.parentId?.let { id -> uiState.value.tasks.find { it.id == id } }
        if (parent != null) return openTask(parent)
        sheet.value = null
        leaveClosed()
    }

    /**
     * Shows [closed] again with everything in it, over the sheet of the task it's a subtask of if that one is open.
     * Another sheet that was opened meanwhile stays, and what was typed waits in its box.
     */
    private fun bringBack(closed: TaskSheet) {
        val open = sheet.value
        when {
            open == null -> open(closed.copy(parentId = null))
            open.task != null && open.task.uuid == closed.draft.parentUuid -> open(closed.copy(parentId = open.task.id))
            open.box != closed.box -> drafts.keep(closed.box, closed.kept)
            // Its own sheet, open again. What the person has typed there since stays.
            open.changes.isEmpty() -> open(closed.copy(parentId = open.parentId))
        }
    }

    /** Opens the sheet of [subtask], from the sheet of its task. */
    override fun openSubtask(subtask: Task) {
        val parent = sheet.value?.task?.takeIf { it.id != subtask.id } ?: return
        openSubtask(subtask, parentId = parent.id)
    }

    /** Opens the sheet of the task that the open one is a subtask of. */
    override fun openParent() {
        val subtask = sheet.value?.draft ?: return
        openTask(uiState.value.tasks.find { it.uuid == subtask.parentUuid } ?: return)
    }

    override fun addSubtask(title: String, onFailure: () -> Unit) {
        val parent = sheet.value?.task ?: return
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
        val open = sheet.value ?: return
        if (open.draft.taskId == draft.taskId) show(open.copy(draft = draft))
    }

    /** Closes the sheet with ×, Back or a swipe, keeping what was typed for when it opens again. */
    fun closeEditor() {
        val closed = sheet.value ?: return
        // With nothing typed in it, a new task's sheet starts where the list is filtered to then.
        if (closed.changes.isEmpty()) drafts.drop(closed.box)
        leaveSheet()
    }

    /** Closes the sheet and throws away what was typed in it, with Undo when that was anything. */
    fun discardEditor() {
        val closed = sheet.value ?: return
        drafts.drop(closed.box)
        leaveSheet()
        if (closed.changes.isNotEmpty()) message.value = TasksMessage.DraftDiscarded(closed)
    }

    /**
     * Saves the open sheet, as a new task or as the task's edits, and closes it. What was typed stays on the phone until
     * it's saved: if it can't be, the sheet opens again with it.
     */
    fun saveEditor() {
        val closed = sheet.value?.takeIf { it.draft.canSave } ?: return
        saving += closed.box
        leaveSheet()
        viewModelScope.launch {
            val isSaved = try {
                save(closed)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            } finally {
                saving -= closed.box
            }
            if (!isSaved) {
                bringBack(closed)
                message.value = TasksMessage.Error("Couldn't save the task")
            } else if (sheet.value?.box != closed.box) {
                // Unless that sheet is open again already, and keeps its own text there.
                drafts.drop(closed.box)
            }
        }
    }

    private suspend fun save(sheet: TaskSheet) {
        val task = sheet.draft.toTask()
        if (sheet.task == null) {
            repository.insert(task)
            return
        }
        repository.update(task, from = sheet.task)
        // One typed without tapping Add is meant to be saved too.
        val subtask = sheet.draft.newSubtask.trim()
        if (subtask.isNotEmpty()) repository.insert(Task(title = subtask, parentUuid = sheet.task.uuid))
    }

    /** Moves the task open in the sheet to the trash, and closes the sheet. */
    fun moveToTrash() {
        val task = sheet.value?.task ?: return
        drafts.drop(taskBox(task.id))
        leaveSheet()
        launchCatching("Couldn't move the task to the trash") {
            repository.moveToTrash(task.id)
            message.value = TasksMessage.MovedToTrash(task)
        }
    }

    /** Checks [task] off, or opens it again if it is done. */
    fun toggleDone(task: Task) {
        if (task.isDone) {
            setStatus(task.id, TaskStatus.TODO)
        } else {
            setStatus(task.id, TaskStatus.DONE) { message.value = TasksMessage.Completed(task) }
        }
    }

    /** Marks [task] in progress, unless it is already, and opens its sheet, as Start does in Home's band (#904). */
    fun start(task: Task) {
        if (task.status == TaskStatus.IN_PROGRESS) return openTask(task)
        launchCatching("Couldn't start the task") {
            repository.setStatus(task.id, TaskStatus.IN_PROGRESS)
            repository.getTask(task.id)?.let(::openTask)
        }
    }

    /** Undoes what [message] said was done. */
    fun undo(message: TasksMessage) {
        when (message) {
            is TasksMessage.Completed -> setStatus(message.task.id, message.task.status)
            is TasksMessage.MovedToTrash -> launchCatching("Couldn't bring the task back") {
                repository.restore(message.task.id)
            }
            is TasksMessage.DraftDiscarded -> bringBack(message.sheet)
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
        val box = taskBox(taskId)
        if (sheet.value?.box != box) drafts.draft(box)?.let { drafts.keep(box, it - TASK_STATUS) }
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

        // The sheet opens over every screen, so in the drafts it has a place of its own among the screens that keep the
        // box left open on them, and so does the sheet that a subtask's goes back to.
        private const val SHEET = "task-sheet"
        private const val PARENT_SHEET = "task-sheet-parent"

        /** Factory so the shell can hand in what the [com.example.multi.di.ServiceLocator] provides. */
        fun factory(repository: TasksRepository, drafts: DraftStore): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(TasksViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return TasksViewModel(repository, drafts, reading = ServiceLocator.reading) as T
                }
            }
    }
}

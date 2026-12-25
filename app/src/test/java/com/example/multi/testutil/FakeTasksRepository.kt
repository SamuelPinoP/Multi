package com.example.multi.testutil

import com.example.multi.LABELS_PER_SCOPE_MAX
import com.example.multi.LABELS_PER_TASK_MAX
import com.example.multi.Label
import com.example.multi.LabelColor
import com.example.multi.Project
import com.example.multi.Task
import com.example.multi.TaskStatus
import com.example.multi.TrashedTask
import com.example.multi.cleanLabelName
import com.example.multi.cleanProjectName
import com.example.multi.data.NameRejectedException
import com.example.multi.data.SearchWords
import com.example.multi.data.TasksRepository
import com.example.multi.data.rebased
import com.example.multi.labelNameKey
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * In-memory [TasksRepository] for fast, deterministic unit tests. Like Room, it
 * writes when a task was created, completed and last changed with its own clock,
 * and when a project last changed, keeps a task
 * in the trash with its ID, leaves a task that is no longer where a write
 * expects it as it is, and keeps a task's project and labels as Room does:
 * a project in use, and the labels in use in the task's scope. New labels and
 * projects get the uuids `label-1`, `project-1` and so on. Give the tasks and
 * the trash different IDs, and the trash the last one deleted first.
 */
class FakeTasksRepository(
    initial: List<Task> = emptyList(),
    private val now: () -> Long = { 0L },
    labels: List<Label> = emptyList(),
    projects: List<Project> = emptyList(),
    initialTrash: List<TrashedTask> = emptyList(),
) : TasksRepository {

    private val tasks = MutableStateFlow(initial)
    private val trash = MutableStateFlow(initialTrash)
    private val labels = MutableStateFlow(labels)
    private val projects = MutableStateFlow(projects)
    private var nextId = ((initial.map { it.id } + initialTrash.map { it.task.id }).maxOrNull() ?: 0L) + 1
    private var nextUuid = 1

    val currentTasks: List<Task> get() = tasks.value
    val currentTrash: List<TrashedTask> get() = trash.value
    val currentLabels: List<Label> get() = labels.value
    val currentProjects: List<Project> get() = projects.value

    var purgeCallCount = 0
        private set

    /** When true, [observeTasks], [search] and [observeTrash] fail, to exercise the error messages. */
    var failObserve = false

    /** When true, every write fails, to exercise the error messages. */
    var failWrites = false

    override fun observeTasks(): Flow<List<Task>> {
        if (failObserve) return flow { throw IllegalStateException("boom") }
        return tasks.asStateFlow()
    }

    override fun search(words: SearchWords): Flow<List<Task>> = observeTasks().map { tasks ->
        // Takes (virtual) time like a real database read, so code that doesn't wait for it fails tests.
        delay(1)
        tasks.filter { words.areIn(it.title, it.description) }
    }

    override suspend fun getTask(id: Long): Task? {
        delay(1)
        return tasks.value.firstOrNull { it.id == id }
    }

    override suspend fun insert(task: Task): Long {
        write()
        val id = nextId++
        val time = now()
        val parent = task.parentUuid?.let(::kept)
        check(parent?.parentUuid == null) { "A subtask can't have subtasks" }
        tasks.value = tasks.value + organized(task.copy(parentUuid = parent?.uuid)).copy(
            id = id,
            uuid = "task-$id",
            createdAt = time,
            completedAt = if (task.isDone) time else null,
            updatedAt = time,
        )
        return id
    }

    override suspend fun update(task: Task, from: Task) {
        write()
        val before = tasks.value.firstOrNull { it.id == task.id } ?: return
        val edited = organized(task.rebased(from = from, onto = before))
        val moves = edited.projectUuid != before.projectUuid
        fun moved(other: Task) =
            if (moves && other.parentUuid == before.uuid && before.uuid.isNotEmpty()) {
                other.copy(projectUuid = edited.projectUuid, labelUuids = emptySet(), assigneeId = null, updatedAt = now())
            } else {
                other
            }
        tasks.value = tasks.value.map { saved ->
            if (saved.id != task.id) moved(saved)
            else edited.copy(createdAt = saved.createdAt, completedAt = completedAt(saved, edited.status), updatedAt = now())
        }
        trash.value = trash.value.map { it.copy(task = moved(it.task)) }
    }

    /** What sync does (#741): changes the task with this [id], without waiting for anyone. */
    fun sync(id: Long, change: Task.() -> Task) {
        tasks.value = tasks.value.map { if (it.id == id) it.change() else it }
    }

    /** What sync does (#741): changes the project with this [uuid], or takes it away when [change] gives null. */
    fun syncProject(uuid: String, change: Project.() -> Project?) {
        projects.value = projects.value.mapNotNull { if (it.uuid == uuid) it.change() else it }
    }

    override suspend fun setStatus(id: Long, status: TaskStatus) {
        write()
        tasks.value = tasks.value.map { saved ->
            if (saved.id == id) saved.copy(status = status, completedAt = completedAt(saved, status), updatedAt = now()) else saved
        }
    }

    override suspend fun moveToTrash(id: Long) {
        write()
        val task = tasks.value.firstOrNull { it.id == id } ?: return
        tasks.value = tasks.value - task
        trash.value = listOf(TrashedTask(task, now())) + trash.value
    }

    override fun observeTrash(): Flow<List<TrashedTask>> {
        if (failObserve) return flow { throw IllegalStateException("boom") }
        return trash.asStateFlow()
    }

    override suspend fun restore(id: Long) {
        write()
        val trashed = trash.value.firstOrNull { it.task.id == id } ?: return
        trash.value = trash.value - trashed
        tasks.value = tasks.value + trashed.task.copy(updatedAt = now())
    }

    override suspend fun deleteForever(id: Long) {
        write()
        trash.value = trash.value.filterNot { it.task.id == id }
        freeSubtasksOfDeletedTasks()
    }

    /** The subtasks of a task that was deleted for good are tasks of their own, as Room leaves them without AI Multi. */
    private fun freeSubtasksOfDeletedTasks() {
        fun Task.freed() = if (parentUuid != null && kept(parentUuid) == null) copy(parentUuid = null) else this
        tasks.value = tasks.value.map { it.freed() }
        trash.value = trash.value.map { it.copy(task = it.task.freed()) }
    }

    override suspend fun emptyTrash() {
        write()
        trash.value = emptyList()
        freeSubtasksOfDeletedTasks()
    }

    override suspend fun purgeExpiredTrash(retentionMillis: Long) {
        purgeCallCount++
        delay(1)
        trash.value = trash.value.filter { it.deleted >= now() - retentionMillis }
        freeSubtasksOfDeletedTasks()
    }

    override fun observeLabels(): Flow<List<Label>> =
        labels.map { all -> all.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }) }

    override suspend fun createLabel(name: String, projectUuid: String?): Label {
        write()
        val clean = cleanLabelName(name) ?: throw NameRejectedException.labelName()
        val scope = labels.value.filter { it.projectUuid == projectUuid }
        rejectTakenName(scope, clean, renaming = null)
        if (scope.size >= LABELS_PER_SCOPE_MAX) throw NameRejectedException.tooManyLabels()
        val label = Label("label-${nextUuid++}", clean, LabelColor.next(scope.map { it.color }).value, projectUuid)
        labels.value = labels.value + label
        return label
    }

    override suspend fun renameLabel(uuid: String, name: String) {
        write()
        val clean = cleanLabelName(name) ?: throw NameRejectedException.labelName()
        val label = labels.value.firstOrNull { it.uuid == uuid } ?: return
        rejectTakenName(labels.value.filter { it.projectUuid == label.projectUuid }, clean, renaming = uuid)
        labels.value = labels.value.map { if (it.uuid == uuid) it.copy(name = clean) else it }
    }

    override suspend fun recolorLabel(uuid: String, color: LabelColor) {
        write()
        labels.value = labels.value.map { if (it.uuid == uuid) it.copy(color = color.value) else it }
    }

    override suspend fun deleteLabel(uuid: String) {
        write()
        labels.value = labels.value.filterNot { it.uuid == uuid }
        tasks.value = tasks.value.map { it.copy(labelUuids = it.labelUuids - uuid) }
        trash.value = trash.value.map { it.copy(task = it.task.copy(labelUuids = it.task.labelUuids - uuid)) }
    }

    override fun observeProjects(): Flow<List<Project>> =
        projects.map { all -> all.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }) }

    override suspend fun insertProject(project: Project): Project {
        write()
        val name = cleanProjectName(project.name) ?: throw NameRejectedException.projectName()
        val saved = project.copy(uuid = "project-${nextUuid++}", name = name, updatedAt = now())
        projects.value = projects.value + saved
        return saved
    }

    override suspend fun updateProject(project: Project) {
        write()
        val name = cleanProjectName(project.name) ?: throw NameRejectedException.projectName()
        projects.value = projects.value.map {
            if (it.uuid == project.uuid) project.copy(name = name, members = it.members, updatedAt = now()) else it
        }
    }

    /** The task with this [uuid], in use or in the trash. */
    private fun kept(uuid: String): Task? = (tasks.value + trash.value.map { it.task }).firstOrNull { it.uuid == uuid }

    /**
     * [task] with its project only while that is in use, or its parent's, only those labels in use in its scope, and its
     * assignee only while they are in the project, as Room keeps them.
     */
    private fun organized(task: Task): Task {
        val parent = task.parentUuid?.let(::kept)
        val project = projects.value.firstOrNull { it.uuid == if (parent == null) task.projectUuid else parent.projectUuid }
        val projectUuid = project?.uuid
        val inScope = labels.value.filter { it.projectUuid == projectUuid }.map { it.uuid }.toSet()
        return task.copy(
            projectUuid = projectUuid,
            labelUuids = task.labelUuids.filter { it in inScope }.take(LABELS_PER_TASK_MAX).toSet(),
            assigneeId = task.assigneeId?.takeIf { id -> project?.members.orEmpty().any { it.id == id } },
        )
    }

    private fun rejectTakenName(scope: List<Label>, name: String, renaming: String?) {
        scope.firstOrNull { it.uuid != renaming && labelNameKey(it.name) == labelNameKey(name) }
            ?.let { throw NameRejectedException.taken(it.name) }
    }

    private fun completedAt(saved: Task, status: TaskStatus): Long? = when {
        status != TaskStatus.DONE -> null
        saved.isDone -> saved.completedAt
        else -> now()
    }

    /**
     * Fails when [failWrites] is set, then takes (virtual) time like a real
     * database write, so code that doesn't wait for a write fails tests.
     */
    private suspend fun write() {
        if (failWrites) throw IllegalStateException("disk full")
        delay(1)
    }
}

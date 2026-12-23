package com.example.multi.data

import androidx.room.withTransaction
import com.example.multi.LABELS_PER_SCOPE_MAX
import com.example.multi.LABELS_PER_TASK_MAX
import com.example.multi.LABEL_NAME_MAX
import com.example.multi.Label
import com.example.multi.LabelColor
import com.example.multi.PROJECT_NAME_MAX
import com.example.multi.Project
import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.TaskStatus
import com.example.multi.TrashedTask
import com.example.multi.cleanLabelName
import com.example.multi.cleanProjectName
import com.example.multi.data.attachments.AttachedFiles
import com.example.multi.labelNameKey
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Single source of truth for tasks, the tasks in the trash, and the labels and
 * projects that organize them.
 *
 * Callers work with the plain [Task], [Label] and [Project] models and never
 * see an entity or a DAO, so the task screens are unit-tested against a fake
 * ([FakeTasksRepository] in the test source set).
 */
interface TasksRepository {

    /** Emits the tasks in use, with their labels, in no particular order, and re-emits on every change. */
    fun observeTasks(): Flow<List<Task>>

    /**
     * Emits the tasks with every one of [words] in their title or their
     * description (#765), in no particular order, and re-emits on every change.
     * There has to be a word to look for.
     */
    fun search(words: SearchWords): Flow<List<Task>>

    /** The task with this [id] as it is saved, or null if there is none or it is deleted. */
    suspend fun getTask(id: Long): Task?

    /**
     * Saves [task] as a new task, created now, and returns its ID. It is
     * completed now if its status is done. It goes in its project if that is
     * in use, and gets those of its labels that are in use in its scope (see
     * [Task.labelUuids]), at most [LABELS_PER_TASK_MAX], and its assignee if
     * they are in that project. A subtask, with a [Task.parentUuid], goes in
     * its parent's project.
     *
     * @throws IllegalStateException when its parent is a subtask itself.
     */
    suspend fun insert(task: Task): Long

    /**
     * Saves what the person changed of a task's title, description, status,
     * priority, due date, project, labels and assignee: [task] is the task as
     * they have it now, and [from] as they opened it. What they left alone
     * stays as it is saved, which may be newer if sync changed it meanwhile. It
     * keeps its project, labels and assignee as [insert] does, and a task
     * deleted meanwhile stays deleted. See [setStatus] for what its status does
     * to when it was completed.
     *
     * A task that moves to another project takes its subtasks with it, which
     * lose their labels and their assignee, as on AI Multi. A subtask stays in
     * its parent's project.
     */
    suspend fun update(task: Task, from: Task)

    /**
     * Gives the task [id] this [status]. A task becomes completed now when its
     * status becomes done, keeps when it was completed while it stays done, and
     * is no longer completed once it is open again, as on AI Multi.
     */
    suspend fun setStatus(id: Long, status: TaskStatus)

    /**
     * Moves the task [id] to the trash, with the time it was deleted. It keeps
     * its ID and `uuid`. Its subtasks stay in use, as on AI Multi, and are its
     * subtasks again once it's restored.
     */
    suspend fun moveToTrash(id: Long)

    /** Emits the trash, most recently deleted first, and re-emits on every change. */
    fun observeTrash(): Flow<List<TrashedTask>>

    /** Puts the task [id] back among the tasks, as it was. A task no longer in the trash stays as it is. */
    suspend fun restore(id: Long)

    /**
     * Deletes the task [id], which is in the trash, for good. Its subtasks are
     * tasks of their own from then on, except those that AI Multi has: it
     * deletes them with their task, and the next sync brings that here.
     */
    suspend fun deleteForever(id: Long)

    /** Deletes everything in the trash for good, each task as [deleteForever] does. */
    suspend fun emptyTrash()

    /** Deletes for good the tasks that have been in the trash longer than [retentionMillis], as [deleteForever] does. */
    suspend fun purgeExpiredTrash(retentionMillis: Long = DEFAULT_TRASH_RETENTION_MILLIS)

    /** Emits the labels in use, by name ignoring case, and re-emits on every change. */
    fun observeLabels(): Flow<List<Label>>

    /**
     * Creates a label named [name] in a scope, the project [projectUuid]'s or
     * the personal labels when it is null, with the first palette color that
     * scope isn't using yet, and returns it.
     *
     * @throws NameRejectedException when the name is empty or too long, another
     *   label in that scope has it ignoring case, or the scope already has
     *   [LABELS_PER_SCOPE_MAX] labels.
     */
    suspend fun createLabel(name: String, projectUuid: String?): Label

    /** Renames the label [uuid]. @throws NameRejectedException as [createLabel] does. */
    suspend fun renameLabel(uuid: String, name: String)

    /** Gives the label [uuid] another [color] from the palette. */
    suspend fun recolorLabel(uuid: String, color: LabelColor)

    /**
     * Deletes the label [uuid] for good, as AI Multi does: every task that has
     * it loses it, and the tasks themselves stay. Labels have no trash.
     */
    suspend fun deleteLabel(uuid: String)

    /** Emits the projects in use with the people in them, by name ignoring case, and re-emits on every change. */
    fun observeProjects(): Flow<List<Project>>

    /**
     * Saves [project] as a new project, created now, with its name, color and
     * status, and returns it with its new uuid.
     *
     * @throws NameRejectedException when its name is empty or longer than [PROJECT_NAME_MAX].
     */
    suspend fun insertProject(project: Project): Project

    /**
     * Saves [project]'s name, color and status. A project deleted meanwhile
     * stays deleted. @throws NameRejectedException as [insertProject] does.
     */
    suspend fun updateProject(project: Project)

    companion object {
        /** Tasks in the trash are kept for 30 days, as notes and events are. */
        const val DEFAULT_TRASH_RETENTION_MILLIS: Long = NotesRepository.DEFAULT_TRASH_RETENTION_MILLIS
    }
}

/** Why a label's or project's name can't be saved, in AI Multi's words, for the person to read. */
class NameRejectedException(message: String) : IllegalArgumentException(message) {
    companion object {
        fun labelName() = NameRejectedException("Give the label a name of up to $LABEL_NAME_MAX characters.")
        fun projectName() = NameRejectedException("Give the project a name of up to $PROJECT_NAME_MAX characters.")
        fun taken(existingName: String) = NameRejectedException("“$existingName” already exists.")
        fun tooManyLabels() = NameRejectedException("There are already $LABELS_PER_SCOPE_MAX labels here. Delete one first.")
    }
}

/**
 * When a task given [status] was completed, as AI Multi decides it: now when
 * it becomes done, unchanged while it stays done, and never while it is open.
 */
internal fun completedAt(saved: TaskEntity?, status: TaskStatus, now: Long): Long? = when {
    status != TaskStatus.DONE -> null
    saved?.status == TaskStatus.DONE -> saved.completedAt
    else -> now
}

/**
 * Room-backed [TasksRepository].
 *
 * It is the only code that writes a task's, label's or project's `uuid`,
 * `createdAt`, `updatedAt`, `deletedAt` and `purged`, and a task's
 * `completedAt` (see the top of `EventDatabase.kt`).
 *
 * @param attachedFiles where the files attached to tasks (#864) are, to delete them with their tasks. AI Multi says when the
 *   ones that it has can go.
 * @param ioDispatcher injected so tests run the database work on their own thread.
 * @param now injected clock, so the times it writes are testable.
 */
class RoomTasksRepository(
    private val database: EventDatabase,
    private val attachedFiles: AttachedFiles,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
) : TasksRepository {

    private val taskDao = database.taskDao()
    private val labelDao = database.labelDao()
    private val projectDao = database.projectDao()

    override fun observeTasks(): Flow<List<Task>> =
        taskDao.observeTasks().map { rows -> rows.map(TaskWithLabels::toModel) }

    override fun search(words: SearchWords): Flow<List<Task>> =
        taskDao.search(words.query("*", "tasks", listOf("title", "description"))).map { rows -> rows.map(TaskWithLabels::toModel) }

    override suspend fun getTask(id: Long): Task? = withContext(ioDispatcher) {
        database.withTransaction {
            taskDao.getTask(id)?.let { it.toModel(taskDao.getLabelUuids(it.uuid)) }
        }
    }

    override suspend fun insert(task: Task): Long = withContext(ioDispatcher) {
        database.withTransaction {
            val time = now()
            val uuid = newUuid()
            val parent = task.parentUuid?.let { taskDao.getKept(it) }
            check(parent?.parentUuid == null) { "A subtask can't have subtasks" }
            val projectUuid = if (parent == null) projectInUse(task.projectUuid) else parent.projectUuid
            val id = taskDao.insert(
                task.copy(id = 0L).toEntity(
                    uuid = uuid,
                    createdAt = time,
                    completedAt = completedAt(saved = null, task.status, time),
                    updatedAt = time,
                    projectUuid = projectUuid,
                    parentUuid = parent?.uuid,
                    assigneeId = memberOf(projectUuid, task.assigneeId),
                )
            )
            setLabels(uuid, projectUuid, task.labelUuids)
            id
        }
    }

    override suspend fun update(task: Task, from: Task): Unit = withContext(ioDispatcher) {
        // Read and written in one transaction, so a task that is deleted meanwhile stays deleted.
        database.withTransaction {
            val saved = taskDao.getTask(task.id) ?: return@withTransaction
            val edited = task.rebased(from = from, onto = saved.toModel(taskDao.getLabelUuids(saved.uuid)))
            val time = now()
            val projectUuid = if (saved.parentUuid == null) projectInUse(edited.projectUuid) else saved.projectUuid
            val moves = projectUuid != saved.projectUuid
            // Someone this phone hasn't heard of yet can be assigned on AI Multi, so only a change is checked.
            val keepsAssignee = !moves && edited.assigneeId == saved.assigneeId
            taskDao.update(
                edited.toEntity(
                    uuid = saved.uuid,
                    createdAt = saved.createdAt,
                    completedAt = completedAt(saved, edited.status, time),
                    updatedAt = time,
                    projectUuid = projectUuid,
                    parentUuid = saved.parentUuid,
                    assigneeId = if (keepsAssignee) saved.assigneeId else memberOf(projectUuid, edited.assigneeId),
                )
            )
            setLabels(saved.uuid, projectUuid, edited.labelUuids)
            if (moves) {
                taskDao.clearLabelsOfSubtasks(saved.uuid, projectUuid)
                taskDao.moveSubtasks(saved.uuid, projectUuid, time)
            }
        }
    }

    /** [projectUuid] while that project is in use, or null: a task never goes in a project that is gone. */
    private suspend fun projectInUse(projectUuid: String?): String? =
        projectUuid?.takeIf { projectDao.getProject(it) != null }

    /** [assigneeId] while they are in the project [projectUuid], or null: a task is only assigned to someone in its project. */
    private suspend fun memberOf(projectUuid: String?, assigneeId: String?): String? =
        assigneeId?.takeIf { projectUuid != null && projectDao.hasMember(projectUuid, it) }

    /**
     * Gives the task [taskUuid] exactly those of [labelUuids] that are in use in
     * its scope, the project [projectUuid]'s labels or the personal ones, at
     * most [LABELS_PER_TASK_MAX], as AI Multi allows.
     */
    private suspend fun setLabels(taskUuid: String, projectUuid: String?, labelUuids: Set<String>) {
        val inScope = labelDao.getLabelsInScope(projectUuid).mapTo(HashSet()) { it.uuid }
        taskDao.clearLabels(taskUuid)
        taskDao.insertLabels(
            labelUuids.filter { it in inScope }.take(LABELS_PER_TASK_MAX).map { TaskLabelEntity(taskUuid, it) }
        )
    }

    override suspend fun setStatus(id: Long, status: TaskStatus): Unit = withContext(ioDispatcher) {
        database.withTransaction {
            val saved = taskDao.getTask(id) ?: return@withTransaction
            val time = now()
            taskDao.update(saved.copy(status = status, completedAt = completedAt(saved, status, time), updatedAt = time))
        }
    }

    override suspend fun moveToTrash(id: Long): Unit = withContext(ioDispatcher) {
        taskDao.moveToTrash(id, time = now())
    }

    override fun observeTrash(): Flow<List<TrashedTask>> =
        taskDao.observeTrash().map { rows -> rows.map(TaskWithLabels::toTrashedTask) }

    override suspend fun restore(id: Long): Unit = withContext(ioDispatcher) {
        taskDao.restore(id, time = now())
    }

    override suspend fun deleteForever(id: Long): Unit = withContext(ioDispatcher) {
        deleteForGood {
            taskDao.clearLabelsInTrash(id)
            taskDao.purge(id, time = now())
        }
    }

    override suspend fun emptyTrash(): Unit = withContext(ioDispatcher) {
        purgeTrash(deletedBefore = Long.MAX_VALUE, time = now())
    }

    override suspend fun purgeExpiredTrash(retentionMillis: Long): Unit = withContext(ioDispatcher) {
        val time = now()
        purgeTrash(deletedBefore = time - retentionMillis, time = time)
    }

    /** Deletes for good the tasks in the trash deleted before [deletedBefore], with which labels they had. */
    private suspend fun purgeTrash(deletedBefore: Long, time: Long) = deleteForGood {
        taskDao.clearLabelsOfTrash(deletedBefore)
        taskDao.purgeTrash(deletedBefore, time)
    }

    /** Runs [purge], which deletes tasks for good, and then deletes the files that were on them. */
    private suspend fun deleteForGood(purge: suspend () -> Unit) {
        val attached = database.withTransaction {
            purge()
            taskDao.freeSubtasksOfDeletedTasks()
            database.attachmentDao().takeFilesOfPurged()
        }
        attached.forEach(attachedFiles::delete)
    }

    override fun observeLabels(): Flow<List<Label>> =
        labelDao.observeLabels().map { rows -> rows.map(LabelEntity::toModel) }

    override suspend fun createLabel(name: String, projectUuid: String?): Label = withContext(ioDispatcher) {
        val clean = cleanLabelName(name) ?: throw NameRejectedException.labelName()
        database.withTransaction {
            check(projectUuid == null || projectDao.getProject(projectUuid) != null) { "No project $projectUuid" }
            val scope = labelDao.getLabelsInScope(projectUuid)
            rejectTakenName(scope, clean, renaming = null)
            if (scope.size >= LABELS_PER_SCOPE_MAX) throw NameRejectedException.tooManyLabels()
            val time = now()
            val label = LabelEntity(
                name = clean,
                color = LabelColor.next(scope.map { it.color }).value,
                projectUuid = projectUuid,
                createdAt = time,
                uuid = newUuid(),
                updatedAt = time,
            )
            labelDao.insert(label)
            label.toModel()
        }
    }

    override suspend fun renameLabel(uuid: String, name: String): Unit = withContext(ioDispatcher) {
        val clean = cleanLabelName(name) ?: throw NameRejectedException.labelName()
        database.withTransaction {
            val label = labelDao.getLabel(uuid) ?: return@withTransaction
            rejectTakenName(labelDao.getLabelsInScope(label.projectUuid), clean, renaming = uuid)
            labelDao.rename(uuid, clean, now())
        }
    }

    /** Throws when a label in [scope], other than the one [renaming], is called [name] ignoring case. */
    private fun rejectTakenName(scope: List<LabelEntity>, name: String, renaming: String?) {
        scope.firstOrNull { it.uuid != renaming && labelNameKey(it.name) == labelNameKey(name) }
            ?.let { throw NameRejectedException.taken(it.name) }
    }

    override suspend fun recolorLabel(uuid: String, color: LabelColor): Unit = withContext(ioDispatcher) {
        labelDao.recolor(uuid, color.value, now())
    }

    override suspend fun deleteLabel(uuid: String): Unit = withContext(ioDispatcher) {
        database.withTransaction {
            labelDao.getLabel(uuid) ?: return@withTransaction
            val time = now()
            // The tasks that had it changed too, so sync sends them with the labels they have left.
            taskDao.touchTasksWithLabel(uuid, time)
            taskDao.removeLabelFromTasks(uuid)
            labelDao.delete(uuid, time)
        }
    }

    override fun observeProjects(): Flow<List<Project>> =
        projectDao.observeProjects().map { rows -> rows.map(ProjectWithMembers::toModel) }

    override suspend fun insertProject(project: Project): Project = withContext(ioDispatcher) {
        val name = cleanProjectName(project.name) ?: throw NameRejectedException.projectName()
        val time = now()
        val entity = ProjectEntity(
            name = name,
            description = "",
            color = project.color?.lowercase(Locale.ROOT),
            status = project.status,
            priority = TaskPriority.NONE,
            createdAt = time,
            uuid = newUuid(),
            updatedAt = time,
        )
        projectDao.insert(entity)
        entity.toModel()
    }

    override suspend fun updateProject(project: Project): Unit = withContext(ioDispatcher) {
        val name = cleanProjectName(project.name) ?: throw NameRejectedException.projectName()
        projectDao.update(project.uuid, name, project.color?.lowercase(Locale.ROOT), project.status.name, now())
    }
}

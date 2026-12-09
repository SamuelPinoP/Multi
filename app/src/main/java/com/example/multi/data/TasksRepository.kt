package com.example.multi.data

import androidx.room.withTransaction
import com.example.multi.Task
import com.example.multi.TaskStatus
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Single source of truth for tasks and the tasks in the trash.
 *
 * Callers work with the plain [Task] model and never see an entity or a DAO,
 * so the task screens are unit-tested against a fake ([FakeTasksRepository] in
 * the test source set).
 */
interface TasksRepository {

    /** Emits the tasks in use, in no particular order, and re-emits on every change. */
    fun observeTasks(): Flow<List<Task>>

    /** The task with this [id] as it is saved, or null if there is none or it is deleted. */
    suspend fun getTask(id: Long): Task?

    /**
     * Saves [task] as a new task, created now, and returns its ID. It is
     * completed now if its status is done.
     */
    suspend fun insert(task: Task): Long

    /**
     * Saves the edits to [task]: its title, description, status, priority and
     * due date. A task deleted meanwhile stays deleted. See [setStatus] for
     * what its status does to when it was completed.
     */
    suspend fun update(task: Task)

    /**
     * Gives the task [id] this [status]. A task becomes completed now when its
     * status becomes done, keeps when it was completed while it stays done, and
     * is no longer completed once it is open again, as on AI Multi.
     */
    suspend fun setStatus(id: Long, status: TaskStatus)

    /** Moves the task [id] to the trash, with the time it was deleted. It keeps its ID and `uuid`. */
    suspend fun moveToTrash(id: Long)

    /** Puts the task [id] back among the tasks, as it was. A task no longer in the trash stays as it is. */
    suspend fun restore(id: Long)

    /** Deletes for good the tasks that have been in the trash longer than [retentionMillis]. */
    suspend fun purgeExpiredTrash(retentionMillis: Long = DEFAULT_TRASH_RETENTION_MILLIS)

    companion object {
        /** Tasks in the trash are kept for 30 days, as notes and events are. */
        const val DEFAULT_TRASH_RETENTION_MILLIS: Long = NotesRepository.DEFAULT_TRASH_RETENTION_MILLIS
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
 * It is the only code that writes a task's `uuid`, `createdAt`, `completedAt`,
 * `updatedAt`, `deletedAt` and `purged` (see the top of `EventDatabase.kt`).
 *
 * @param ioDispatcher injected so tests run the database work on their own thread.
 * @param now injected clock, so the times it writes are testable.
 */
class RoomTasksRepository(
    private val database: EventDatabase,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
) : TasksRepository {

    private val taskDao = database.taskDao()

    override fun observeTasks(): Flow<List<Task>> =
        taskDao.observeTasks().map { entities -> entities.map(TaskEntity::toModel) }

    override suspend fun getTask(id: Long): Task? = withContext(ioDispatcher) {
        taskDao.getTask(id)?.toModel()
    }

    override suspend fun insert(task: Task): Long = withContext(ioDispatcher) {
        val time = now()
        taskDao.insert(
            task.copy(id = 0L).toEntity(
                uuid = newUuid(),
                createdAt = time,
                completedAt = completedAt(saved = null, task.status, time),
                updatedAt = time,
            )
        )
    }

    override suspend fun update(task: Task): Unit = withContext(ioDispatcher) {
        // Read and written in one transaction, so a task that is deleted meanwhile stays deleted.
        database.withTransaction {
            val saved = taskDao.getTask(task.id) ?: return@withTransaction
            val time = now()
            taskDao.update(
                task.toEntity(
                    uuid = saved.uuid,
                    createdAt = saved.createdAt,
                    completedAt = completedAt(saved, task.status, time),
                    updatedAt = time,
                )
            )
        }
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

    override suspend fun restore(id: Long): Unit = withContext(ioDispatcher) {
        taskDao.restore(id, time = now())
    }

    override suspend fun purgeExpiredTrash(retentionMillis: Long): Unit = withContext(ioDispatcher) {
        val time = now()
        taskDao.purgeTrash(deletedBefore = time - retentionMillis, time = time)
    }
}

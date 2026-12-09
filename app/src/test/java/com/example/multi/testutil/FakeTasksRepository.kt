package com.example.multi.testutil

import com.example.multi.Task
import com.example.multi.TaskStatus
import com.example.multi.data.TasksRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow

/**
 * In-memory [TasksRepository] for fast, deterministic unit tests. Like Room, it
 * writes when a task was created and completed with its own clock, keeps a task
 * in the trash with its ID, and leaves a task that is no longer where a write
 * expects it as it is.
 */
class FakeTasksRepository(
    initial: List<Task> = emptyList(),
    private val now: () -> Long = { 0L },
) : TasksRepository {

    /** A task in the trash, as Room keeps it, and when it was deleted. */
    data class Trashed(val task: Task, val deleted: Long)

    private val tasks = MutableStateFlow(initial)
    private val trash = MutableStateFlow<List<Trashed>>(emptyList())
    private var nextId = (initial.maxOfOrNull { it.id } ?: 0L) + 1

    val currentTasks: List<Task> get() = tasks.value
    val currentTrash: List<Trashed> get() = trash.value

    var purgeCallCount = 0
        private set

    /** When true, [observeTasks] fails, to exercise the error messages. */
    var failObserve = false

    /** When true, every write fails, to exercise the error messages. */
    var failWrites = false

    override fun observeTasks(): Flow<List<Task>> {
        if (failObserve) return flow { throw IllegalStateException("boom") }
        return tasks.asStateFlow()
    }

    override suspend fun getTask(id: Long): Task? {
        delay(1)
        return tasks.value.firstOrNull { it.id == id }
    }

    override suspend fun insert(task: Task): Long {
        write()
        val id = nextId++
        val time = now()
        tasks.value = tasks.value + task.copy(
            id = id,
            createdAt = time,
            completedAt = if (task.isDone) time else null,
        )
        return id
    }

    override suspend fun update(task: Task) {
        write()
        tasks.value = tasks.value.map { saved ->
            if (saved.id != task.id) {
                saved
            } else {
                task.copy(createdAt = saved.createdAt, completedAt = completedAt(saved, task.status))
            }
        }
    }

    override suspend fun setStatus(id: Long, status: TaskStatus) {
        write()
        tasks.value = tasks.value.map { saved ->
            if (saved.id == id) saved.copy(status = status, completedAt = completedAt(saved, status)) else saved
        }
    }

    override suspend fun moveToTrash(id: Long) {
        write()
        val task = tasks.value.firstOrNull { it.id == id } ?: return
        tasks.value = tasks.value - task
        trash.value = listOf(Trashed(task, now())) + trash.value
    }

    override suspend fun restore(id: Long) {
        write()
        val trashed = trash.value.firstOrNull { it.task.id == id } ?: return
        trash.value = trash.value - trashed
        tasks.value = tasks.value + trashed.task
    }

    override suspend fun purgeExpiredTrash(retentionMillis: Long) {
        purgeCallCount++
        delay(1)
        trash.value = trash.value.filter { it.deleted >= now() - retentionMillis }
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

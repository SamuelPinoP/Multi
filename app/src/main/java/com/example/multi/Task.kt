package com.example.multi

import java.time.LocalDate

/**
 * A task, shaped like AI Multi's `Task` so that sync can map one to the other.
 *
 * The repository writes [createdAt] and [completedAt]: a new task is created
 * when it is saved, and a task's [completedAt] is when its [status] became
 * [TaskStatus.DONE], or null while it is open. Both are read back, never taken
 * from what is saved.
 *
 * @property dueDate the day the task is due, with no time, or null when it has none.
 */
data class Task(
    val id: Long = 0L,
    val title: String,
    val description: String = "",
    val status: TaskStatus = TaskStatus.TODO,
    val priority: TaskPriority = TaskPriority.NONE,
    val dueDate: LocalDate? = null,
    val completedAt: Long? = null,
    val createdAt: Long = 0L,
) {
    val isDone: Boolean get() = status == TaskStatus.DONE
}

/** Where a task is, with AI Multi's names, which the database stores as they are. */
enum class TaskStatus { TODO, IN_PROGRESS, DONE }

/**
 * How pressing a task is, lowest first, with AI Multi's names, which the
 * database stores as they are.
 */
enum class TaskPriority { NONE, LOW, MEDIUM, HIGH, URGENT }

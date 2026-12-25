package com.example.multi

import java.time.LocalDate

/**
 * A task, shaped like AI Multi's `Task` so that sync can map one to the other.
 *
 * The repository writes [createdAt], [completedAt] and [updatedAt]: a new task
 * is created when it is saved, a task's [completedAt] is when its [status]
 * became [TaskStatus.DONE], or null while it is open, and [updatedAt] is when it
 * last changed, here or on AI Multi. All are read back, never taken from what is
 * saved.
 *
 * @property dueDate the day the task is due, with no time, or null when it has none.
 * @property projectUuid the uuid of the [Project] the task is in, or null when it is in none.
 * @property labelUuids the uuids of the task's [Label]s. They are all in its
 *   scope, as on AI Multi: its project's labels, or the personal ones when it
 *   is in no project. The repository saves only those.
 * @property uuid the task's permanent ID, by which its subtasks refer to it.
 *   The repository gives it when the task is created and never changes it.
 * @property parentUuid the uuid of the task this one is a subtask of, or null
 *   for a task of its own (#855). A subtask is in its parent's project and has
 *   no subtasks, as on AI Multi. It stays when its parent is deleted.
 * @property assigneeId the ID of the [ProjectMember] the task is assigned to,
 *   who is in its project, or null for nobody.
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
    val projectUuid: String? = null,
    val labelUuids: Set<String> = emptySet(),
    val uuid: String = "",
    val parentUuid: String? = null,
    val assigneeId: String? = null,
    val updatedAt: Long = 0L,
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

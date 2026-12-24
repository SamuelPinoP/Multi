package com.example.multi.ui.tasks

import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.TaskStatus
import com.example.multi.util.toDayOrNull

/** The box of the sheet for a new task. */
const val NEW_TASK_BOX = "task:new"

/** The box of task [id]'s sheet. */
fun taskBox(id: Long) = "task:$id"

/** The task whose sheet [box] is, or null if it's another box. */
fun taskIdOf(box: String): Long? = box.takeIf { it.startsWith("task:") }?.removePrefix("task:")?.toLongOrNull()

/**
 * The task sheet, open.
 *
 * @property task the task it edits, as it was when the sheet opened, or null for a new one.
 * @property start what the sheet shows before the person changes anything.
 * @property draft what it shows now.
 * @property parentId the task whose sheet this one goes back to, by ID, when it's a subtask's that was opened from there.
 * @property opening goes up each time a sheet opens, so one that comes back is drawn anew.
 */
data class TaskSheet(
    val task: Task?,
    val start: TaskDraft,
    val draft: TaskDraft = start,
    val parentId: Long? = null,
    val opening: Int = 0,
) {
    /** The sheet's name among the boxes that keep what was typed in them. */
    val box: String get() = task?.let { taskBox(it.id) } ?: NEW_TASK_BOX

    /** What the person changed, field by field. */
    val changes: Map<String, String> get() = draft.changesFrom(start)

    /**
     * What its box keeps: the changes and, for a new task, the project and the label it started with, since the list
     * may be filtered to others the next time.
     */
    val kept: Map<String, String>
        get() = if (task != null) changes else changes + start.changesFrom(TaskDraft()).mapKeys { (name, _) -> START + name }

    companion object {
        /** The sheet of [task], with the changes that its box [kept] on top. */
        fun of(task: Task, kept: Map<String, String>): TaskSheet {
            val start = TaskDraft.of(task)
            return TaskSheet(task, start, draft = start.with(kept))
        }

        /** The sheet of a new task, as its box [kept] it. */
        fun ofNew(kept: Map<String, String>): TaskSheet {
            val start = TaskDraft().with(kept.filterKeys { it.startsWith(START) }.mapKeys { (name, _) -> name.removePrefix(START) })
            return TaskSheet(task = null, start, draft = start.with(kept))
        }
    }
}

/** The field of the sheet's box that keeps the status picked in it. */
internal const val TASK_STATUS = "status"

private const val START = "start."

private const val TITLE = "title"
private const val DESCRIPTION = "description"
private const val PRIORITY = "priority"
private const val DUE_DATE = "dueDate"
private const val DATE_NOTE = "dateNote"
private const val PROJECT = "project"
private const val ASSIGNEE = "assignee"
private const val TYPED_SUBTASK = "newSubtask"
private const val LABELS_ADDED = "labelsAdded"
private const val LABELS_REMOVED = "labelsRemoved"

/** Every field that is one value, by name. Which task it's a subtask of isn't one: the sheet doesn't change it. */
private fun TaskDraft.fields(): Map<String, String> = mapOf(
    TITLE to title,
    DESCRIPTION to description,
    TASK_STATUS to status.name,
    PRIORITY to priority.name,
    DUE_DATE to dueDate?.toString().orEmpty(),
    DATE_NOTE to dateNote.orEmpty(),
    PROJECT to projectUuid.orEmpty(),
    ASSIGNEE to assigneeId.orEmpty(),
    TYPED_SUBTASK to newSubtask,
)

/**
 * What changed since this draft was [start], by name. Of the labels, that's which were added and which were taken off, so
 * that they go with those that sync brings meanwhile, as when the task is saved (`Task.rebased()`).
 */
private fun TaskDraft.changesFrom(start: TaskDraft): Map<String, String> {
    val before = start.fields()
    val labels = mapOf(LABELS_ADDED to labelUuids - start.labelUuids, LABELS_REMOVED to start.labelUuids - labelUuids)
    return fields().filter { (name, value) -> before[name] != value } +
        labels.filterValues { it.isNotEmpty() }.mapValues { (_, uuids) -> uuids.joinToString(" ") }
}

/** This draft with [changes] on top, as [changesFrom] gave them. What can't be read stays as it is. */
private fun TaskDraft.with(changes: Map<String, String>): TaskDraft {
    fun orNone(name: String, now: String?): String? = if (name in changes) changes[name]?.ifEmpty { null } else now
    fun labels(name: String): Set<String> = changes[name]?.split(" ").orEmpty().toSet()
    return copy(
        title = changes[TITLE] ?: title,
        description = changes[DESCRIPTION] ?: description,
        status = TaskStatus.entries.find { it.name == changes[TASK_STATUS] } ?: status,
        priority = TaskPriority.entries.find { it.name == changes[PRIORITY] } ?: priority,
        dueDate = if (changes[DUE_DATE] == "") null else changes[DUE_DATE]?.toDayOrNull() ?: dueDate,
        dateNote = orNone(DATE_NOTE, dateNote),
        projectUuid = orNone(PROJECT, projectUuid),
        assigneeId = orNone(ASSIGNEE, assigneeId),
        newSubtask = changes[TYPED_SUBTASK] ?: newSubtask,
        labelUuids = labelUuids + labels(LABELS_ADDED) - labels(LABELS_REMOVED),
    )
}

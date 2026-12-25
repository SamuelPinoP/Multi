package com.example.multi.ui.planner

import com.example.multi.Note
import com.example.multi.Project
import com.example.multi.ProjectStatus
import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.data.chats.ProjectChat
import com.example.multi.ui.notes.noteTitle
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.Locale

/*
 * The Smart Planner's rules, as plain code the tests can run. They are AI
 * Multi's, from its `smart-planner.ts`, with its words, so the same account
 * gets the same suggestion in both (#904). There is no AI in them.
 *
 * What the phone doesn't know isn't in them yet: which tasks wait for another
 * (#922), and an event's project (#929). Coming events, how many suggestions a
 * section shows and a project's count of open tasks come with the Planner page
 * (#935), the only place that shows them.
 */

/** Something the planner says to do next. */
sealed interface PlannerSuggestion {
    val title: String

    /** Why, in AI Multi's words. */
    val reason: String

    data class OfTask(val task: Task, override val reason: String) : PlannerSuggestion {
        override val title: String get() = task.title
    }

    data class OfNote(val noteId: Long, override val title: String, override val reason: String) : PlannerSuggestion

    data class OfProject(val projectUuid: String, override val title: String, override val reason: String) : PlannerSuggestion

    data class OfChat(val projectId: String, override val title: String, override val reason: String) : PlannerSuggestion
}

/** How many notes the planner looks at: those edited last. */
const val PLANNER_NOTES = 5

private const val PLANNER_TASKS = 80
private const val SOON_DAYS = 7L
private val RECENT = Duration.ofDays(7)
private val STALE = Duration.ofDays(5)

/** By due date, those with none last; then by priority, Urgent first; then the one that changed last. */
private val PLANNER_ORDER: Comparator<Task> =
    compareBy<Task, LocalDate?>(nullsLast()) { it.dueDate }
        .thenByDescending { it.priority }
        .thenByDescending { it.updatedAt }
        .thenByDescending { it.id }

/**
 * What to do at [now], the most pressing first: the tasks that are overdue, due
 * today and due within a week; then every open task by how much it matters, so
 * a task can come twice, as in the planner's sections; the notes edited in the
 * last week; the active projects with overdue tasks or without a change for
 * days; and the chats with a message in the last week.
 *
 * @param notes the ones edited last, the latest first, [PLANNER_NOTES] at most.
 */
fun plannerSuggestions(
    tasks: List<Task>,
    projects: List<Project>,
    notes: List<Note>,
    chats: List<ProjectChat>,
    now: ZonedDateTime,
): List<PlannerSuggestion> {
    val today = now.toLocalDate()
    val weekAgo = now.toInstant().minus(RECENT).toEpochMilli()
    val projectNames = projects.associate { it.uuid to it.name }
    val open = tasks.filterNot { it.isDone }.sortedWith(PLANNER_ORDER)
    val planned = open.take(PLANNER_TASKS)
    val soon = planned.filter { task -> task.dueDate?.let { it <= today.plusDays(SOON_DAYS) } == true }
    return buildList {
        (soon + planned.sortedBy { it.weight(today) }).mapTo(this) { task ->
            PlannerSuggestion.OfTask(task, taskReason(task, projectNames[task.projectUuid], today))
        }
        notes.filter { it.updatedAt >= weekAgo }.mapTo(this) { note ->
            PlannerSuggestion.OfNote(
                noteId = note.id,
                title = "Turn note into action: " + noteTitle(note.header, note.content, isAudio = note.audioFile != null),
                reason = "Recently updated note may contain decisions or next steps worth converting into work.",
            )
        }
        val overdue = open.filter { task -> task.dueDate?.let { it < today } == true }.groupingBy { it.projectUuid }.eachCount()
        projects.filter { it.status == ProjectStatus.ACTIVE }.sortedByDescending { it.updatedAt }.mapNotNullTo(this) { project ->
            projectReason(project, overdue[project.uuid] ?: 0, now)
                ?.let { PlannerSuggestion.OfProject(project.uuid, title = "Review ${project.name}", reason = it) }
        }
        chats.filter { chat -> chat.last?.let { it.at >= weekAgo } == true }.sortedByDescending { it.last?.at }.mapTo(this) { chat ->
            PlannerSuggestion.OfChat(
                projectId = chat.projectId,
                title = "Respond or act on ${chat.name} discussion",
                reason = "Recent project chat activity may need an owner, reply, or next step.",
            )
        }
    }
}

/** Where an open task goes in the planner's Suggested Focus: 0 for what matters most, as a task that is late does. */
private fun Task.weight(today: LocalDate): Int = when {
    dueDate?.let { it < today } == true || priority >= TaskPriority.HIGH -> 0
    priority == TaskPriority.MEDIUM -> 1
    else -> 2
}

private fun taskReason(task: Task, project: String?, today: LocalDate): String {
    val days = task.dueDate?.let { ChronoUnit.DAYS.between(today, it) }
    return when {
        days == null -> {
            val priority = if (task.priority == TaskPriority.NONE) "" else "${task.priority.name.lowercase(Locale.ROOT)} priority "
            "Active ${priority}task${project?.let { " in $it" }.orEmpty()}."
        }
        days < 0 -> "Overdue by ${dayCount(-days)}."
        days == 0L -> "Due today; schedule it before flexible work."
        else -> "Due in ${dayCount(days)}."
    }
}

/** Why [project] needs a look, with [overdue] of its tasks late, or null when it doesn't. */
private fun projectReason(project: Project, overdue: Int, now: ZonedDateTime): String? = when {
    overdue > 0 -> "$overdue overdue project ${if (overdue == 1) "task" else "tasks"} need follow-up."
    project.updatedAt < now.toInstant().minus(STALE).toEpochMilli() -> "Active project has not changed in several days."
    else -> null
}

private fun dayCount(count: Long): String = if (count == 1L) "1 day" else "$count days"

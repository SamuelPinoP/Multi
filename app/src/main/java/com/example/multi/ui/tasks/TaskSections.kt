package com.example.multi.ui.tasks

import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.TaskStatus
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/*
 * How the task list groups, orders and describes tasks, as plain code the
 * tests can run: the words and groups are AI Multi's.
 */

/** The task list's groups, in the order it shows them. */
enum class TaskSectionKind(val title: String) {
    OVERDUE("Overdue"),
    TODAY("Today"),
    UPCOMING("Upcoming"),
    NO_DATE("No due date"),
    DONE("Done"),
}

data class TaskSection(val kind: TaskSectionKind, val tasks: List<Task>)

/** Most pressing first: by due date, the ones with none last; then by priority, Urgent first; then oldest first. */
private val OPEN_ORDER: Comparator<Task> =
    compareBy<Task, LocalDate?>(nullsLast()) { it.dueDate }
        .thenByDescending { it.priority }
        .thenBy { it.createdAt }
        .thenBy { it.id }

/** The most recently done first. */
private val DONE_ORDER: Comparator<Task> =
    compareByDescending<Task> { it.completedAt ?: Long.MIN_VALUE }.thenByDescending { it.id }

/**
 * Groups [tasks] as the list shows them on [today]: the open ones overdue, due
 * today, upcoming and with no due date, each most pressing first, and then the
 * done ones. Empty groups are left out.
 */
fun taskSections(tasks: List<Task>, today: LocalDate): List<TaskSection> {
    val (done, open) = tasks.partition { it.isDone }
    val openByKind = open.sortedWith(OPEN_ORDER).groupBy { task ->
        val due = task.dueDate
        when {
            due == null -> TaskSectionKind.NO_DATE
            due < today -> TaskSectionKind.OVERDUE
            due == today -> TaskSectionKind.TODAY
            else -> TaskSectionKind.UPCOMING
        }
    }
    return buildList {
        TaskSectionKind.entries.forEach { kind -> openByKind[kind]?.let { add(TaskSection(kind, it)) } }
        if (done.isNotEmpty()) add(TaskSection(TaskSectionKind.DONE, done.sortedWith(DONE_ORDER)))
    }
}

/** The segmented control above the list: every task, the open ones, or the done ones. */
enum class TaskFilter(val label: String) {
    ALL("All"),
    ACTIVE("Active"),
    DONE("Done"),
}

/** The groups this [filter] shows. */
fun List<TaskSection>.filteredBy(filter: TaskFilter): List<TaskSection> = when (filter) {
    TaskFilter.ALL -> this
    TaskFilter.ACTIVE -> filter { it.kind != TaskSectionKind.DONE }
    TaskFilter.DONE -> filter { it.kind == TaskSectionKind.DONE }
}

/** What a due date means, which its color says too: late, today, within a week, or later. */
enum class DueTone { OVERDUE, TODAY, SOON, LATER }

data class DueLabel(val text: String, val tone: DueTone)

/**
 * How a task's [due] date shows on [today], as on AI Multi: "3 days late",
 * "Yesterday", "Today", "Tomorrow", then "Fri, Dec 11", with the year when
 * it isn't this year's.
 */
fun dueLabel(due: LocalDate, today: LocalDate, locale: Locale = Locale.getDefault()): DueLabel {
    val days = ChronoUnit.DAYS.between(today, due)
    return when {
        days < -1 -> DueLabel("${-days} days late", DueTone.OVERDUE)
        days == -1L -> DueLabel("Yesterday", DueTone.OVERDUE)
        days == 0L -> DueLabel("Today", DueTone.TODAY)
        days == 1L -> DueLabel("Tomorrow", DueTone.SOON)
        else -> DueLabel(formatDate(due, today, "EEE, MMM d", locale), if (days < 7) DueTone.SOON else DueTone.LATER)
    }
}

/** A due date in a property chip: "Today", "Tomorrow", "Yesterday", or "Thu, Dec 10". */
fun dueChipLabel(due: LocalDate, today: LocalDate, locale: Locale = Locale.getDefault()): String =
    when (ChronoUnit.DAYS.between(today, due)) {
        -1L -> "Yesterday"
        0L -> "Today"
        1L -> "Tomorrow"
        else -> formatDate(due, today, "EEE, MMM d", locale)
    }

/**
 * The due date in a task's row: [dueLabel] while the task is open, and only the
 * day once it's done, since a done task is no longer late: "Sat, Dec 5", not
 * "2 days late". Null when the task has no due date.
 */
fun rowDueLabel(task: Task, today: LocalDate, locale: Locale = Locale.getDefault()): DueLabel? {
    val due = task.dueDate ?: return null
    return if (task.isDone) DueLabel(dueChipLabel(due, today, locale), DueTone.LATER) else dueLabel(due, today, locale)
}

/**
 * What TalkBack says for a task in the list: its title, due date, priority and
 * status, such as "Pay the electricity bill, overdue, due yesterday, high
 * priority, to do".
 */
fun taskDescription(task: Task, today: LocalDate, locale: Locale = Locale.getDefault()): String {
    val due = task.dueDate
    val days = due?.let { ChronoUnit.DAYS.between(today, it) }
    val dueWords = when {
        due == null || days == null -> "no due date"
        days == -1L -> "due yesterday"
        days < -1 -> "due ${-days} days ago"
        days == 0L -> "due today"
        days == 1L -> "due tomorrow"
        else -> "due " + formatDate(due, today, "EEEE, MMMM d", locale)
    }
    val overdue = !task.isDone && days != null && days < 0
    return listOfNotNull(
        task.title,
        "overdue".takeIf { overdue },
        dueWords,
        task.priority.spokenLabel,
        task.status.label.lowercase(Locale.ENGLISH),
    ).joinToString(", ")
}

private fun formatDate(date: LocalDate, today: LocalDate, pattern: String, locale: Locale): String =
    DateTimeFormatter.ofPattern(if (date.year == today.year) pattern else "$pattern, yyyy", locale).format(date)

/** The priority as the picker and the chip name it. */
val TaskPriority.label: String
    get() = when (this) {
        TaskPriority.NONE -> "No priority"
        TaskPriority.LOW -> "Low"
        TaskPriority.MEDIUM -> "Medium"
        TaskPriority.HIGH -> "High"
        TaskPriority.URGENT -> "Urgent"
    }

private val TaskPriority.spokenLabel: String
    get() = if (this == TaskPriority.NONE) "no priority" else "${label.lowercase(Locale.ENGLISH)} priority"

/** The status as the picker and the chip name it. */
val TaskStatus.label: String
    get() = when (this) {
        TaskStatus.TODO -> "To do"
        TaskStatus.IN_PROGRESS -> "In progress"
        TaskStatus.DONE -> "Done"
    }

/** The order the priority picker offers them in, as AI Multi's does: none first, then most urgent. */
val PRIORITY_MENU_ORDER: List<TaskPriority> =
    listOf(TaskPriority.NONE, TaskPriority.URGENT, TaskPriority.HIGH, TaskPriority.MEDIUM, TaskPriority.LOW)

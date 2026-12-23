package com.example.multi.ui.assistant

import com.example.multi.TaskPriority
import com.example.multi.data.assistant.ExistingTask
import com.example.multi.data.assistant.ItemRef
import com.example.multi.data.assistant.ProposalStep
import com.example.multi.data.assistant.TaskEdit
import com.example.multi.data.assistant.needs
import com.example.multi.ui.tasks.dueChipLabel
import com.example.multi.ui.tasks.label
import com.example.multi.util.formatDate
import com.example.multi.util.formatTime
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

/** What a change does, which its icon and color show. */
internal enum class StepTone { NEW, DONE, CHANGE, TRASH }

/** A value of a task before and after a change, such as "Due date" from "Today" to "Tomorrow". */
internal data class EditRow(val name: String, val from: String, val to: String)

/**
 * A change as a proposal's card shows it, with AI Multi's words.
 *
 * @property step its index in the proposal.
 * @property depth how far it's indented, under the new project or task it goes in: 0 to 2.
 * @property verb such as "New task" or "Mark as done".
 * @property details such as "Home · Due tomorrow", or empty.
 * @property text a new item's own text, or null.
 */
internal data class StepRow(
    val step: Int,
    val depth: Int,
    val verb: String,
    val title: String,
    val details: String,
    val text: String? = null,
    val edits: List<EditRow> = emptyList(),
    val tone: StepTone = StepTone.NEW,
)

/** The card's rows: each change right under the new project or task that it goes in. */
internal fun List<ProposalStep>.toRows(today: LocalDate, is24Hour: Boolean, locale: Locale = Locale.getDefault()): List<StepRow> {
    val children = needs().withIndex().groupBy({ it.value.firstOrNull() }, { it.index })
    val words = StepWords(today, is24Hour, locale)
    val rows = mutableListOf<StepRow>()
    fun add(step: Int, depth: Int) {
        rows += words.row(step, depth, this[step])
        children[step]?.forEach { add(it, (depth + 1).coerceAtMost(MAX_DEPTH)) }
    }
    children[null]?.forEach { add(it, depth = 0) }
    return rows
}

private const val MAX_DEPTH = 2

private class StepWords(private val today: LocalDate, private val is24Hour: Boolean, private val locale: Locale) {

    fun row(index: Int, depth: Int, step: ProposalStep): StepRow = when (step) {
        is ProposalStep.NewProject -> StepRow(index, depth, "New project", step.name, details = "", text = step.description)
        is ProposalStep.NewTask -> StepRow(
            step = index,
            depth = depth,
            verb = if (step.isSuggested) "Suggested subtask" else if (step.parent != null) "New subtask" else "New task",
            title = step.title,
            details = details(
                // A subtask is always in its task's project.
                step.parent?.let { "Under ${it.name}" } ?: place(step.project),
                due(step.dueDate),
                priority(step.priority),
            ),
            text = step.description,
        )
        is ProposalStep.NewEvent -> StepRow(
            step = index,
            depth = depth,
            verb = "New event",
            title = step.title,
            details = details(formatDate(step.date, today, "EEEE, MMMM d", locale), time(step), step.project?.name),
            text = step.description,
        )
        is ProposalStep.NewNote ->
            StepRow(index, depth, "New note", step.title, details = step.project?.name.orEmpty(), text = step.text)
        is ProposalStep.EditTask ->
            existing(index, depth, "Change", step.task, StepTone.CHANGE).copy(edits = step.edits.map { it.row() })
        is ProposalStep.FinishTask -> existing(index, depth, "Mark as done", step.task, StepTone.DONE)
        is ProposalStep.TrashTask -> existing(index, depth, "Move to the Trash", step.task, StepTone.TRASH)
        is ProposalStep.Unknown -> StepRow(
            step = index,
            depth = depth,
            verb = "Another change",
            title = "This version of the app can’t show it",
            details = "It stays out of what you apply here",
            tone = StepTone.CHANGE,
        )
    }

    private fun existing(index: Int, depth: Int, verb: String, task: ExistingTask, tone: StepTone) =
        StepRow(index, depth, verb, task.title, details(task.project ?: PERSONAL, due(task.dueDate)), tone = tone)

    private fun details(vararg parts: String?) = parts.filterNot { it.isNullOrEmpty() }.joinToString(" · ")

    private fun place(project: ItemRef?) = project?.name ?: PERSONAL

    private fun due(date: LocalDate?): String? = date?.let { "Due " + day(it) }

    /** "today", "tomorrow", "yesterday" or "Thu, Dec 17". */
    private fun day(date: LocalDate): String {
        val label = dueChipLabel(date, today, locale)
        return if (ChronoUnit.DAYS.between(today, date) in -1..1) label.lowercase(locale) else label
    }

    private fun priority(priority: TaskPriority): String? =
        if (priority == TaskPriority.NONE) null else priority.label + " priority"

    private fun time(event: ProposalStep.NewEvent): String {
        val start = event.start?.let { formatTime(it, is24Hour, locale) } ?: return "All day"
        return event.end?.let { "$start to ${formatTime(it, is24Hour, locale)}" } ?: start
    }

    private fun TaskEdit.row(): EditRow = when (this) {
        is TaskEdit.Title -> EditRow("Title", from, to)
        is TaskEdit.Description -> EditRow("Description", from.orNone(), to.orNone())
        is TaskEdit.DueDate -> EditRow("Due date", from.orNone(), to.orNone())
        is TaskEdit.Priority -> EditRow("Priority", from.orNone(), to.orNone())
        is TaskEdit.Status -> EditRow("Status", from.label, to.label)
        is TaskEdit.Project -> EditRow("Project", place(from), place(to))
    }

    private fun String?.orNone() = if (isNullOrBlank()) NONE else this
    private fun LocalDate?.orNone() = this?.let { dueChipLabel(it, today, locale) } ?: NONE
    private fun TaskPriority.orNone() = if (this == TaskPriority.NONE) NONE else label

    private companion object {
        const val PERSONAL = "Personal"
        const val NONE = "None"
    }
}

/** What a step needs and the person left out: "Needs the “Garden” project". */
internal fun needsText(maker: ProposalStep): String = when (maker) {
    is ProposalStep.NewProject -> "Needs the “${maker.name}” project"
    is ProposalStep.NewTask -> "Needs the “${maker.title}” task"
    else -> "Needs a change that’s left out"
}

/** What an applied step did, as the card lists them: its title. */
internal fun ProposalStep.title(): String = when (this) {
    is ProposalStep.NewProject -> name
    is ProposalStep.NewTask -> title
    is ProposalStep.NewEvent -> title
    is ProposalStep.NewNote -> title
    is ProposalStep.EditTask -> task.title
    is ProposalStep.FinishTask -> task.title
    is ProposalStep.TrashTask -> task.title
    is ProposalStep.Unknown -> "Another change"
}

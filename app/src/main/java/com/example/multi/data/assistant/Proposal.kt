package com.example.multi.data.assistant

import com.example.multi.TaskPriority
import com.example.multi.TaskStatus
import java.time.LocalDate
import java.time.LocalTime

/** Where a proposal is, by AI Multi's names. Only the person moves it on from [PENDING]. */
enum class ProposalState {
    PENDING,
    APPLIED,
    CANCELLED,

    /** AI Multi couldn't apply it. Nothing changed. */
    FAILED,

    /** Nobody applied it within the hour. AI Multi says so, when the person tries. */
    EXPIRED,
}

/**
 * The changes that an answer proposes. The assistant can't make any: they
 * happen on AI Multi once the person applies the ones they picked.
 *
 * @property applied the steps that were applied, by index.
 * @property error why AI Multi couldn't apply it.
 * @property json the proposal as AI Multi sent it, which is how the phone keeps it.
 */
data class Proposal(
    val id: String,
    val state: ProposalState,
    val steps: List<ProposalStep>,
    val applied: List<Int> = emptyList(),
    val error: String? = null,
    val json: String,
)

/** What a change points at: an item of AI Multi's, or one that another step makes, whose [ProposalStep.makes] is [madeBy]. */
data class ItemRef(val name: String, val madeBy: String? = null)

/** A task that AI Multi has, with its project and due date when the change was proposed. */
data class ExistingTask(val title: String, val project: String?, val dueDate: LocalDate?)

/** One field of a task, as it was when the change was proposed and as it will be. */
sealed interface TaskEdit {
    data class Title(val from: String, val to: String) : TaskEdit
    data class Description(val from: String?, val to: String?) : TaskEdit
    data class DueDate(val from: LocalDate?, val to: LocalDate?) : TaskEdit
    data class Priority(val from: TaskPriority, val to: TaskPriority) : TaskEdit
    data class Status(val from: TaskStatus, val to: TaskStatus) : TaskEdit
    data class Project(val from: ItemRef?, val to: ItemRef?) : TaskEdit
}

/** One change of a [Proposal]. */
sealed interface ProposalStep {

    /** The name that other steps point at what this one makes by, such as "new-1". Null when it makes nothing. */
    val makes: String? get() = null

    /** The new items that this step goes in: first the one that the card shows it under. */
    val pointsAt: List<ItemRef> get() = emptyList()

    data class NewProject(override val makes: String, val name: String, val description: String?) : ProposalStep

    /** @property isSuggested whether it's only offered, so it starts unpicked. */
    data class NewTask(
        override val makes: String,
        val title: String,
        val description: String?,
        val dueDate: LocalDate?,
        val priority: TaskPriority,
        val project: ItemRef?,
        val parent: ItemRef?,
        val isSuggested: Boolean,
    ) : ProposalStep {
        override val pointsAt get() = listOfNotNull(parent, project)
    }

    /** @property start when it starts, or null for an event that lasts the whole day. */
    data class NewEvent(
        override val makes: String,
        val title: String,
        val date: LocalDate,
        val start: LocalTime?,
        val end: LocalTime?,
        val description: String?,
        val project: ItemRef?,
    ) : ProposalStep {
        override val pointsAt get() = listOfNotNull(project)
    }

    data class NewNote(override val makes: String, val title: String, val text: String?, val project: ItemRef?) : ProposalStep {
        override val pointsAt get() = listOfNotNull(project)
    }

    data class EditTask(val task: ExistingTask, val edits: List<TaskEdit>) : ProposalStep {
        override val pointsAt get() = edits.mapNotNull { (it as? TaskEdit.Project)?.to }
    }

    data class FinishTask(val task: ExistingTask) : ProposalStep

    data class TrashTask(val task: ExistingTask) : ProposalStep

    /** A change that this version of Multi can't show, so it doesn't let the person apply it either. */
    data class Unknown(override val makes: String?) : ProposalStep
}

/**
 * Whether a step will be applied.
 *
 * @property needs the index of the step it goes in, which is left out, so this one has to be too. Null when none is.
 */
data class StepChoice(val isPicked: Boolean, val needs: Int?)

/**
 * The steps that each step needs, by index: the ones that make the new project
 * or task it goes in. The first is the one that the card shows it under.
 */
fun List<ProposalStep>.needs(): List<List<Int>> {
    val makers = mutableMapOf<String, Int>()
    return mapIndexed { index, step ->
        val needs = step.pointsAt.mapNotNull { ref -> ref.madeBy?.let(makers::get) }.distinct()
        step.makes?.let { makers[it] = index }
        needs
    }
}

/** What will happen to each step while the person leaves out [leftOut]: a step that goes in one of those stays out with it. */
fun List<ProposalStep>.choices(leftOut: Set<Int>): List<StepChoice> {
    val missing = mutableListOf<Int?>()
    needs().forEach { needs -> missing += needs.firstNotNullOfOrNull { if (it in leftOut) it else missing[it] } }
    return mapIndexed { index, step ->
        StepChoice(isPicked = missing[index] == null && index !in leftOut && step !is ProposalStep.Unknown, needs = missing[index])
    }
}

/** The steps left out before the person picks anything: the ones that are only suggested, and the ones that can't be shown. */
fun List<ProposalStep>.leftOutAtFirst(): Set<Int> =
    indices.filter { this[it].isSuggested || this[it] is ProposalStep.Unknown }.toSet()

/**
 * The steps left out once the person picks step [index], or leaves it out. A
 * step that is picked again brings back the ones that go in it, except those
 * that are only suggested.
 */
fun List<ProposalStep>.toggled(leftOut: Set<Int>, index: Int): Set<Int> {
    if (this[index] is ProposalStep.Unknown) return leftOut
    if (index !in leftOut) return leftOut + index
    val back = mutableSetOf(index)
    needs().forEachIndexed { step, needs ->
        if (needs.any { it in back } && !this[step].isSuggested && this[step] !is ProposalStep.Unknown) back += step
    }
    return leftOut - back
}

private val ProposalStep.isSuggested: Boolean get() = this is ProposalStep.NewTask && isSuggested

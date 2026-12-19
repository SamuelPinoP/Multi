package com.example.multi.ui.trash

import androidx.compose.runtime.Immutable
import com.example.multi.Label
import com.example.multi.Project
import com.example.multi.Task
import com.example.multi.TrashedEvent
import com.example.multi.TrashedNote
import com.example.multi.TrashedTask
import com.example.multi.data.NotesRepository
import com.example.multi.ui.notes.noteTitle
import com.example.multi.ui.tasks.spokenList

/*
 * What the Trash (#764) lists, and how it says it, as plain code the tests can run.
 */

/** What the trash keeps, in the order the Trash's filter has them. Weekly goals have no trash. */
enum class TrashKind(val noun: String) {
    NOTE("Note"),
    EVENT("Event"),
    TASK("Task"),
    ;

    /** "Notes", "Events" or "Tasks". */
    val plural: String get() = noun + "s"

    /** "1 note", or "3 notes". */
    fun counted(count: Int): String = "$count " + (if (count == 1) noun else plural).lowercase()
}

/** A deleted note, event or task, as the Trash lists it. */
@Immutable
sealed interface TrashItem {
    val kind: TrashKind

    /** Its ID, among those of its [kind]. */
    val id: Long
    val title: String

    /** When it was deleted. */
    val deleted: Long

    /** Tells it from every other item: a note and an event can have the same [id]. */
    val key: String get() = "$kind-$id"
}

data class DeletedNote(val note: TrashedNote) : TrashItem {
    override val kind = TrashKind.NOTE
    override val id = note.id
    override val title = noteTitle(note.header, note.content, isAudio = note.audioFile != null)
    override val deleted = note.deleted
}

data class DeletedEvent(val event: TrashedEvent) : TrashItem {
    override val kind = TrashKind.EVENT
    override val id = event.id
    override val title = event.title
    override val deleted = event.deleted
}

/** A deleted task, with the [project] and [labels] it has, leaving out any that is gone. */
data class DeletedTask(
    val task: Task,
    override val deleted: Long,
    val project: Project? = null,
    val labels: List<Label> = emptyList(),
) : TrashItem {
    override val kind = TrashKind.TASK
    override val id = task.id
    override val title = task.title
}

/** Everything in the trash as one list, the last one deleted first. The tasks take their names from [projects] and [labels]. */
fun trashItems(
    notes: List<TrashedNote>,
    events: List<TrashedEvent>,
    tasks: List<TrashedTask>,
    projects: List<Project> = emptyList(),
    labels: List<Label> = emptyList(),
): List<TrashItem> {
    val deletedTasks = tasks.map { (task, deleted) ->
        DeletedTask(
            task = task,
            deleted = deleted,
            project = projects.firstOrNull { it.uuid == task.projectUuid },
            labels = labels.filter { it.uuid in task.labelUuids },
        )
    }
    return (notes.map(::DeletedNote) + events.map(::DeletedEvent) + deletedTasks).sortedByDescending { it.deleted }
}

/** The items of this [kind], or all of them when it's null. */
fun List<TrashItem>.ofKind(kind: TrashKind?): List<TrashItem> = if (kind == null) this else filter { it.kind == kind }

/** How many of each kind these items are: "3 notes, 1 event and 2 tasks". */
fun List<TrashItem>.counted(): String =
    spokenList(TrashKind.entries.mapNotNull { kind -> count { it.kind == kind }.takeIf { it > 0 }?.let(kind::counted) }).orEmpty()

private const val DAY_MILLIS = 24 * 60 * 60 * 1000L

/** How long items stay in the trash: the same for notes, events and tasks. */
const val TRASH_DAYS = (NotesRepository.DEFAULT_TRASH_RETENTION_MILLIS / DAY_MILLIS).toInt()

/** With this many days left or fewer, an item is about to leave the trash, and its days stand out. */
const val LAST_DAYS = 7

/** How many days an item [deleted] then has left at [now], counting today: from [TRASH_DAYS] down to 1. */
fun daysLeft(deleted: Long, now: Long): Int {
    val left = deleted + NotesRepository.DEFAULT_TRASH_RETENTION_MILLIS - now
    return Math.floorDiv(left + DAY_MILLIS - 1, DAY_MILLIS).coerceIn(1L, TRASH_DAYS.toLong()).toInt()
}

/** "1 day left", or "29 days left". */
fun daysLeftText(days: Int): String = if (days == 1) "1 day left" else "$days days left"

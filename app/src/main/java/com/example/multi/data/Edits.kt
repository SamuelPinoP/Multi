package com.example.multi.data

import com.example.multi.Event
import com.example.multi.Note
import com.example.multi.Task
import com.example.multi.util.capitalizeSentences

/*
 * What saving an edit comes to. Sync (#741) can change an item while the
 * person has it open, so an edit isn't the whole item as it is on screen: it
 * is what the person changed since the item was opened, put on top of the item
 * as it is saved now, as a rebase does.
 */

/** This value if the person changed it [from] what it was, or else the one to put the edit [onto]. */
private fun <T> T.rebased(from: T, onto: T): T = if (this == from) onto else this

/** This event as the person has it, with what they changed [from] the one they opened put [onto] the saved one. */
internal fun Event.rebased(from: Event, onto: Event): Event = copy(
    title = title.rebased(from.title, onto.title),
    description = description.rebased(from.description, onto.description),
    date = date.rebased(from.date, onto.date),
    address = address.rebased(from.address, onto.address),
    notificationHour = notificationHour.rebased(from.notificationHour, onto.notificationHour),
    notificationMinute = notificationMinute.rebased(from.notificationMinute, onto.notificationMinute),
    notificationEnabled = notificationEnabled.rebased(from.notificationEnabled, onto.notificationEnabled),
    startTime = startTime.rebased(from.startTime, onto.startTime),
)

/**
 * This task as the person has it, with what they changed [from] the one they
 * opened put [onto] the saved one. Labels that were added or taken away on
 * both sides all count. A person doesn't change which task it's a subtask of.
 */
internal fun Task.rebased(from: Task, onto: Task): Task = copy(
    title = title.rebased(from.title, onto.title),
    description = description.rebased(from.description, onto.description),
    status = status.rebased(from.status, onto.status),
    priority = priority.rebased(from.priority, onto.priority),
    dueDate = dueDate.rebased(from.dueDate, onto.dueDate),
    projectUuid = projectUuid.rebased(from.projectUuid, onto.projectUuid),
    labelUuids = onto.labelUuids + (labelUuids - from.labelUuids) - (from.labelUuids - labelUuids),
    uuid = onto.uuid,
    parentUuid = onto.parentUuid,
    assigneeId = assigneeId.rebased(from.assigneeId, onto.assigneeId),
)

/**
 * Whether this note has the title and the text of [other]. The rest, such as
 * where it was read to, stays on the phone, so changing only that leaves the
 * note's `updatedAt`: by it, sync finds the later of two changes.
 */
internal fun Note.syncsAs(other: Note): Boolean = sameNoteText(header, other.header) && sameNoteText(content, other.content)

/** Whether this event is [other] but for its reminder, which stays on the phone and leaves `updatedAt` too. */
internal fun Event.syncsAs(other: Event): Boolean = this == other.copy(
    notificationHour = notificationHour,
    notificationMinute = notificationMinute,
    notificationEnabled = notificationEnabled,
)

/** A note that an edit was put on, and the text that the edit replaced, or null when it replaced none of sync's. */
internal class RebasedNote(val note: Note, val lostText: String?)

/** This note as the person has it, with what they changed [from] the one they opened put [onto] the saved one. */
internal fun Note.rebased(from: Note, onto: Note): RebasedNote {
    fun String.rebasedText(from: String, onto: String) = if (sameNoteText(this, from) && !sameNoteText(this, onto)) onto else this
    val bothWrote = !sameNoteText(content, from.content) && !sameNoteText(onto.content, from.content)
    val added = if (bothWrote) onto.content.addedTo(from.content) else null
    return RebasedNote(
        note = copy(
            header = header.rebasedText(from.header, onto.header),
            content = if (added != null) content.withParagraph(added) else content.rebasedText(from.content, onto.content),
        ),
        lostText = if (bothWrote && added == null) lostText(onto.content, winner = content) else null,
    )
}

/**
 * The paragraphs that this text of a note has after all of [from], or null when that isn't all that changed. The words of a
 * recording come in like this, also while the person writes (#907).
 */
private fun String.addedTo(from: String): String? {
    val before = if (from.isBlank()) "" else from.trimEnd() + "\n\n"
    return if (startsWith(before)) removePrefix(before) else null
}

/** Whether a note's two titles or texts are the same to a person. */
internal fun sameNoteText(one: String, other: String): Boolean = noteTextKey(one) == noteTextKey(other)

/**
 * What a note's title or text is compared by. The editor trims a note and
 * starts its sentences with a capital as soon as it opens it, which isn't a
 * change the person made.
 */
internal fun noteTextKey(text: String): String = text.trim().capitalizeSentences()

/**
 * Whether [text] is [from] with nothing but the capitals that opening a note put in it until #1004: one after every
 * period, `!`, `?` and `;`, also inside a link ("https://docs.Python.Org") and after a number ("3.5 Km"). Opening isn't a
 * change, so AI Multi never got those.
 */
internal fun hasOnlyOldCapitals(text: String, from: String): Boolean {
    var startsSentence = true
    val opened = from.trim().map { c ->
        val starts = startsSentence && c.isLetter()
        startsSentence = (startsSentence && !starts) || c in ".!?;\n"
        if (starts) c.uppercaseChar() else c
    }
    return text.trim() == opened.joinToString("")
}

/** The [text] of a note that the [winner] replaces, to keep it, or null if all of it is in there. */
internal fun lostText(text: String, winner: String): String? = text.trim().takeIf { it !in winner }

/**
 * This text of a note with [words] after it, as a paragraph of their own (#905), under the [heading] that the words of a
 * note's second recording and of the ones after it have (#907).
 */
internal fun String.withParagraph(words: String, heading: String? = null): String {
    val paragraph = if (heading == null) words else "$heading\n$words"
    return when {
        words.isBlank() -> this
        isBlank() -> paragraph
        else -> trimEnd() + "\n\n" + paragraph
    }
}

/**
 * This text of a note with all the words of its recording, [to], in place of
 * the ones it was saved with, [from], before the last ones were in (#905). If
 * those were changed meanwhile, they stay as they are, and what came after
 * them goes at the end. Words that are the first of theirs go there too, under
 * their [heading].
 */
internal fun String.withLastWords(from: String, to: String, heading: String? = null): String {
    if (to.isBlank() || to == from) return this
    if (from.isBlank()) return withParagraph(to, heading)
    val start = lastIndexOf(from)
    return if (start >= 0) replaceRange(start, start + from.length, to) else withParagraph(to.removePrefix(from).trim())
}

/** A note of its own for [text], which a later text of this note replaced. It goes right under this one in the list. */
internal fun Note.conflictCopy(text: String, time: Long): Note =
    Note(header = "$header (conflict copy)".trim(), content = text, created = time, lastOpened = lastOpened - 1)

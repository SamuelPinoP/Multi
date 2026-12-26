package com.example.multi.ui.notes

import androidx.compose.runtime.Immutable
import com.example.multi.Note
import com.example.multi.ui.events.eventIdOf
import com.example.multi.util.TextMetrics
import com.example.multi.util.formatDate
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** How much of a note's text its preview in the list keeps: more than two lines of a card show. */
internal const val PREVIEW_LENGTH = 240

/** The event a note is attached to, with that event's title, or null when the event is gone. */
data class LinkedEvent(val id: Long, val title: String?)

/**
 * A note as the notes list shows it (#762): its [title], the start of its
 * text as its [preview], how many [words] its text has, and what it holds.
 */
@Immutable
data class NoteItem(
    val note: Note,
    /** See [noteTitle]. */
    val title: String,
    /** The text after the line [title] came from, on one line. */
    val preview: String,
    val words: Int,
    /** The event the note is attached to, or null. */
    val event: LinkedEvent?,
    /** Whether the note is a file imported from the phone, which opens in another app. */
    val isFile: Boolean,
    /** How many files are on the note (#865). */
    val files: Int = 0,
    /** How long its recording is, in milliseconds, or null when it has none or that isn't known (#905). */
    val length: Long? = null,
    /** Whether the last words of its recording are still coming in (#905). */
    val isWriting: Boolean = false,
) {
    val id: Long get() = note.id

    /** Whether the note has a recording: it's a voice note (#737). */
    val isAudio: Boolean get() = note.audioFile != null

    /** When the note's title or text last changed. */
    val edited: Long get() = note.updatedAt
}

/**
 * [note] as the list shows it, with its event's title from [eventTitles], by event ID, how many [files] it has, and how
 * long its recording is from [lengths], by the recording's name; [writing] has the recordings whose words are coming in.
 */
fun noteItem(
    note: Note,
    eventTitles: Map<Long, String> = emptyMap(),
    files: Int = 0,
    lengths: Map<String, Long> = emptyMap(),
    writing: Set<String> = emptySet(),
): NoteItem {
    val lines = note.content.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }
    val eventId = note.attachmentUri?.let(::eventIdOf)
    return NoteItem(
        note = note,
        title = noteTitle(note.header, note.content, isAudio = note.audioFile != null),
        preview = preview(if (note.header.isBlank()) lines.drop(1) else lines),
        words = TextMetrics.wordCount(note.content),
        event = eventId?.let { LinkedEvent(it, eventTitles[it]) },
        isFile = note.attachmentUri != null && eventId == null,
        files = files,
        length = note.audioFile?.let(lengths::get),
        isWriting = note.audioFile in writing,
    )
}

/** What a list calls a note: its title, the [header], or else its first line, or "Voice note" or "Untitled note". */
fun noteTitle(header: String, content: String, isAudio: Boolean): String =
    header.trim()
        .ifEmpty { content.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty() }
        .ifEmpty { if (isAudio) "Voice note" else "Untitled note" }

/** [lines] on one line, up to [PREVIEW_LENGTH] characters: only as many lines are read as that takes. */
private fun preview(lines: Sequence<String>): String {
    val text = StringBuilder()
    for (line in lines) {
        if (text.isNotEmpty()) text.append(' ')
        text.append(line)
        if (text.length >= PREVIEW_LENGTH) break
    }
    return text.take(PREVIEW_LENGTH).toString()
}

/**
 * When a note was [edited], as of [now]: "Edited just now" within a minute,
 * then "Edited today", "Edited yesterday", or its day, such as "Edited Dec 5",
 * with the year when it isn't this one.
 */
fun editedLabel(
    edited: Long,
    now: Long,
    zone: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
): String {
    val day = Instant.ofEpochMilli(edited).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val time = when {
        now - edited in 0 until JUST_NOW_MILLIS -> "just now"
        day == today -> "today"
        day == today.minusDays(1) -> "yesterday"
        else -> formatDate(day, today, "MMM d", locale)
    }
    return "Edited $time"
}

private const val JUST_NOW_MILLIS = 60_000L

/** "1 note" or "14 notes". */
fun notesCount(count: Int): String = if (count == 1) "1 note" else "$count notes"

/** "1 word" or "72 words". */
fun wordsLabel(count: Int): String = if (count == 1) "1 word" else "$count words"

/** The imported file that this note is, which opens in another app, or null when it's a note like any other. */
internal val Note.fileUri: String? get() = attachmentUri?.takeIf { eventIdOf(it) == null }

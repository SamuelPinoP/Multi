package com.example.multi.ui.voice

import android.content.Context
import android.content.Intent
import com.example.multi.EXTRA_AUTO_CREATE_EVENT
import com.example.multi.EXTRA_NOTE_CONTENT
import com.example.multi.EXTRA_NOTE_CURSOR
import com.example.multi.EXTRA_NOTE_HEADER
import com.example.multi.EventsActivity
import com.example.multi.NoteEditorActivity
import com.example.multi.TasksActivity
import com.example.multi.ui.tasks.TaskDraft
import java.time.LocalDate
import java.time.LocalTime

private const val EXTRA_VOICE_TITLE = "extra_voice_title"
private const val EXTRA_VOICE_DESCRIPTION = "extra_voice_description"
private const val EXTRA_VOICE_DATE = "extra_voice_date"
private const val EXTRA_VOICE_TIME = "extra_voice_time"
private const val EXTRA_VOICE_DATE_NOTE = "extra_voice_date_note"

/**
 * What the new-event form starts with when it opens from a spoken request
 * (#738). Until events get a start time (#769), the time said is the
 * reminder's.
 */
data class EventPrefill(
    val title: String,
    val description: String = "",
    val date: LocalDate? = null,
    val reminder: LocalTime? = null,
    /** Why to check [date]: see [VoiceCommand.dateNote]. */
    val dateNote: String? = null,
)

/**
 * Opens the editor for [command], filled in: the new-event form on the Events
 * list, the new-task sheet on the task list, or a new note. Nothing is saved
 * there until the person taps the button that saves; a note, like every note,
 * is kept when it's left. Null when [command] doesn't say what to make.
 */
fun voiceCommandIntent(context: Context, command: VoiceCommand): Intent? = when (command.target) {
    VoiceTarget.EVENT -> Intent(context, EventsActivity::class.java)
        .putExtra(EXTRA_AUTO_CREATE_EVENT, true)
        .putVoiceExtras(command)
        .putExtra(EXTRA_VOICE_TIME, command.time?.toSecondOfDay() ?: -1)
    VoiceTarget.TASK -> Intent(context, TasksActivity::class.java).putVoiceExtras(command)
    VoiceTarget.NOTE -> Intent(context, NoteEditorActivity::class.java)
        .putExtra(EXTRA_NOTE_HEADER, command.title)
        .putExtra(EXTRA_NOTE_CONTENT, command.description)
        .putExtra(EXTRA_NOTE_CURSOR, command.description.length)
    null -> null
}

private fun Intent.putVoiceExtras(command: VoiceCommand): Intent =
    putExtra(EXTRA_VOICE_TITLE, command.title)
        .putExtra(EXTRA_VOICE_DESCRIPTION, command.description)
        .putExtra(EXTRA_VOICE_DATE, command.date?.toString())
        .putExtra(EXTRA_VOICE_DATE_NOTE, command.dateNote)

/** The new task a spoken request asked for, or null when this intent isn't one. */
fun Intent.voiceTaskDraft(): TaskDraft? {
    val title = getStringExtra(EXTRA_VOICE_TITLE) ?: return null
    return TaskDraft(
        title = title,
        description = getStringExtra(EXTRA_VOICE_DESCRIPTION).orEmpty(),
        dueDate = getStringExtra(EXTRA_VOICE_DATE)?.let(LocalDate::parse),
        dateNote = getStringExtra(EXTRA_VOICE_DATE_NOTE),
    )
}

/** The new event a spoken request asked for, or null when this intent isn't one. */
fun Intent.voiceEventPrefill(): EventPrefill? {
    val title = getStringExtra(EXTRA_VOICE_TITLE) ?: return null
    return EventPrefill(
        title = title,
        description = getStringExtra(EXTRA_VOICE_DESCRIPTION).orEmpty(),
        date = getStringExtra(EXTRA_VOICE_DATE)?.let(LocalDate::parse),
        reminder = getIntExtra(EXTRA_VOICE_TIME, -1).takeIf { it >= 0 }?.let { LocalTime.ofSecondOfDay(it.toLong()) },
        dateNote = getStringExtra(EXTRA_VOICE_DATE_NOTE),
    )
}

/** Takes the spoken request out of this intent once it's been opened, so it doesn't open again. */
fun Intent.removeVoiceExtras() {
    listOf(EXTRA_VOICE_TITLE, EXTRA_VOICE_DESCRIPTION, EXTRA_VOICE_DATE, EXTRA_VOICE_TIME, EXTRA_VOICE_DATE_NOTE)
        .forEach(::removeExtra)
}

package com.example.multi.ui.voice

import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.tasks.TaskDraft
import java.time.LocalDate
import java.time.LocalTime

/**
 * What the sheet for a new event starts with when it opens from a spoken request
 * (#738). The time said is when the event starts (#769), and its reminder is at
 * that time too, as it was before events had one.
 */
data class EventPrefill(
    val title: String = "",
    val description: String = "",
    val date: LocalDate? = null,
    val reminder: LocalTime? = null,
    /** Why to check [date]: see [VoiceCommand.dateNote]. */
    val dateNote: String? = null,
    val startTime: LocalTime? = null,
)

/**
 * The editor for this spoken request, filled in: the event sheet on the
 * calendar, the new-task sheet on the task list, or a new note. Nothing is
 * saved there until the person taps the button that saves; a note, like every
 * note, is kept when it's left. Null when the request doesn't say what to make.
 */
fun VoiceCommand.screen(): Screen? = when (target) {
    VoiceTarget.EVENT -> Screen.Calendar(
        newEvent = EventPrefill(
            title = title, description = description, date = date, reminder = time, dateNote = dateNote, startTime = time,
        ),
    )
    VoiceTarget.TASK -> Screen.Tasks(
        newTask = TaskDraft(title = title, description = description, dueDate = date, dateNote = dateNote),
    )
    VoiceTarget.NOTE -> Screen.NewNote(title = title, text = description)
    null -> null
}

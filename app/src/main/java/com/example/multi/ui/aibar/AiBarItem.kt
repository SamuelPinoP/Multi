package com.example.multi.ui.aibar

import com.example.multi.Event
import com.example.multi.Note
import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.tasks.TaskDraft
import com.example.multi.ui.voice.EventPrefill
import com.example.multi.ui.voice.VoiceTarget
import com.example.multi.ui.voice.VoiceWords
import com.example.multi.ui.voice.parseVoiceCommand
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeParseException

/**
 * What Send makes of the AI bar's text (#759): a task, an event or a note,
 * understood on the phone, as a spoken request is (#738). Nothing is saved
 * until the person taps Save, and its card shows exactly what will be.
 *
 * @property title the task's or event's title, or the note's header.
 * @property description the task's or event's description, or the note's text.
 * @property date a task's due day or an event's day.
 * @property time when an event starts (#769), and when its reminder goes off.
 * @property priority a task's, which the card can set.
 * @property dateNote what to check when [date] is a guess. It goes once a day is picked.
 */
data class AiBarItem(
    val target: VoiceTarget,
    val title: String,
    val description: String = "",
    val date: LocalDate? = null,
    val time: LocalTime? = null,
    val priority: TaskPriority = TaskPriority.NONE,
    val dateNote: String? = null,
) {
    /** A task and an event need a title; a note, a header or some text. */
    val canSave: Boolean
        get() = title.isNotBlank() || (target == VoiceTarget.NOTE && description.isNotBlank())

    /** The editor that Edit opens, filled in, as for a spoken request: New task, the event sheet or a new note. */
    fun editor(): Screen = when (target) {
        VoiceTarget.TASK -> Screen.Tasks(
            newTask = TaskDraft(title = title, description = description, priority = priority, dueDate = date, dateNote = dateNote),
        )
        VoiceTarget.EVENT -> Screen.Calendar(newEvent = EventPrefill(title, description, date, time, dateNote, time))
        VoiceTarget.NOTE -> Screen.NewNote(title = title, text = description)
    }

    fun task(): Task = Task(title = title.trim(), description = description.trim(), priority = priority, dueDate = date)

    /** The event, which starts and has its reminder at [time] when there is one. */
    fun event(): Event = Event(title = title.trim(), description = description.trim(), date = date?.toString(), startTime = time).apply {
        time?.let { setNotificationTime(it.hour, it.minute) }
    }

    fun note(): Note = Note(header = title.trim(), content = description.trim())

    /** This item as the bar keeps it on the phone, field by field: what isn't set is left out. */
    fun fields(): Map<String, String> = buildMap {
        put(KIND, target.name)
        put(TITLE, title)
        if (description.isNotEmpty()) put(DESCRIPTION, description)
        date?.let { put(DATE, it.toString()) }
        time?.let { put(TIME, it.toString()) }
        if (priority != TaskPriority.NONE) put(PRIORITY, priority.name)
        dateNote?.let { put(DATE_NOTE, it) }
    }

    companion object {
        private const val KIND = "kind"
        private const val TITLE = "title"
        private const val DESCRIPTION = "description"
        private const val DATE = "date"
        private const val TIME = "time"
        private const val PRIORITY = "priority"
        private const val DATE_NOTE = "dateNote"

        /**
         * What Send makes of [text] on [today], in the phone's [words]: what
         * the sentence says to make, or a task when it doesn't, as the bar's
         * placeholder says.
         */
        fun of(text: String, today: LocalDate, words: VoiceWords): AiBarItem {
            val said = parseVoiceCommand(text, today, words = words)
            val target = said.target ?: VoiceTarget.TASK
            val command = if (said.target != null) said else parseVoiceCommand(text, today, target, words)
            return AiBarItem(target, command.title, command.description, command.date, command.time, dateNote = command.dateNote)
        }

        /** The item that [fields] keep, or null when they keep none. A field that can't be read is left empty. */
        fun of(fields: Map<String, String>): AiBarItem? {
            val target = VoiceTarget.entries.firstOrNull { it.name == fields[KIND] } ?: return null
            return AiBarItem(
                target = target,
                title = fields[TITLE].orEmpty(),
                description = fields[DESCRIPTION].orEmpty(),
                date = fields[DATE]?.let { readOrNull { LocalDate.parse(it) } },
                time = fields[TIME]?.let { readOrNull { LocalTime.parse(it) } },
                priority = TaskPriority.entries.firstOrNull { it.name == fields[PRIORITY] } ?: TaskPriority.NONE,
                dateNote = fields[DATE_NOTE],
            )
        }

        private fun <T> readOrNull(read: () -> T): T? = try {
            read()
        } catch (e: DateTimeParseException) {
            null
        }
    }
}

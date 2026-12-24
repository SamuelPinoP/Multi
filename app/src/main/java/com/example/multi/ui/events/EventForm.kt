package com.example.multi.ui.events

import com.example.multi.Event
import com.example.multi.ui.voice.EventPrefill
import com.example.multi.util.toTimeOrNull
import java.time.LocalDate
import java.time.LocalTime

/**
 * What the event sheet shows: the text, the day or the weekdays the event
 * repeats on, when it starts, the address and the reminder's time. It's also
 * what the sheet's box keeps as a draft ([fields]) until it's saved (#757).
 */
data class EventForm(
    val title: String = "",
    val description: String = "",
    val address: String = "",
    /** The day picked, as yyyy-MM-dd, or the words the event's date was saved in, if they list no weekdays. */
    val date: String? = null,
    /** Why to check [date], when a spoken request guessed it. */
    val dateNote: String? = null,
    /** "Every" or "Every other", for the [days] checked. */
    val repeat: String? = null,
    /** The weekdays checked, Sunday first. */
    val days: List<Boolean> = NO_DAYS,
    /** The reminder's hour and minute. */
    val reminder: Pair<Int, Int>? = null,
    /** When the event starts, or null when it lasts all day (#769). */
    val startTime: LocalTime? = null,
) {

    /** An event needs a title. */
    val canSave: Boolean get() = title.isNotBlank()

    /** Whether the event repeats, on the weekdays checked. */
    val repeats: Boolean get() = days.any { it }

    /** Whether it repeats every other week, instead of every week. */
    val isEveryOther: Boolean get() = repeat == EVERY_OTHER

    /** The event's date: the weekdays checked, as "Every Monday and Thursday", or else [date]. */
    val shownDate: String?
        get() {
            val names = WEEKDAYS.filterIndexed { index, _ -> days[index] }
            if (names.isEmpty()) return date
            val list = when (names.size) {
                1 -> names.first()
                2 -> "${names[0]} and ${names[1]}"
                else -> names.dropLast(1).joinToString(", ") + " and " + names.last()
            }
            return if (repeat in REPEATS) "$repeat $list" else list
        }

    /** The form with the event on [day], once. */
    fun on(day: LocalDate) = copy(date = day.toString(), dateNote = null, repeat = null, days = NO_DAYS)

    /** The form with the event on the weekdays [days], Sunday first: every week, or [everyOther] one. */
    fun repeating(days: List<Boolean>, everyOther: Boolean) =
        copy(date = null, dateNote = null, repeat = if (everyOther) EVERY_OTHER else EVERY, days = days)

    /** [event] with what the form says in its place. What the form shows as it was saved stays just as it was. */
    fun applyTo(event: Event): Event {
        val opened = of(event)
        val edited = event.copy(
            title = if (title == opened.title) event.title else title.trim(),
            description = if (description == opened.description) event.description else description.trim(),
            date = shownDate,
            address = if (address == opened.address) event.address else address.trim().ifEmpty { null },
            startTime = startTime,
        )
        if (reminder == opened.reminder) return edited
        return edited.copy(
            notificationHour = reminder?.first,
            notificationMinute = reminder?.second,
            notificationEnabled = reminder != null,
        )
    }

    /** Every field, by name, as the form's box keeps them. */
    fun fields(): Map<String, String> = mapOf(
        TITLE to title,
        DESCRIPTION to description,
        ADDRESS to address,
        DATE to date.orEmpty(),
        DATE_NOTE to dateNote.orEmpty(),
        REPEAT to repeat.orEmpty(),
        DAYS to days.joinToString("") { if (it) "1" else "0" },
        REMINDER to reminder?.let { (hour, minute) -> "$hour:$minute" }.orEmpty(),
        START_TIME to startTime?.toString().orEmpty(),
    )

    companion object {
        private val NO_DAYS = List(7) { false }
        private val WEEKDAYS = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
        private const val EVERY = "Every"
        private const val EVERY_OTHER = "Every other"
        private val REPEATS = setOf(EVERY, EVERY_OTHER)

        private const val TITLE = "title"
        private const val DESCRIPTION = "description"
        private const val ADDRESS = "address"
        private const val DATE = "date"
        private const val DATE_NOTE = "dateNote"
        private const val REPEAT = "repeat"
        private const val DAYS = "days"
        private const val REMINDER = "reminder"
        private const val START_TIME = "startTime"

        /** The form [fields] describe. What can't be read, as from an older version, is left empty. */
        fun of(fields: Map<String, String>) = EventForm(
            title = fields[TITLE].orEmpty(),
            description = fields[DESCRIPTION].orEmpty(),
            address = fields[ADDRESS].orEmpty(),
            date = fields[DATE]?.takeIf { it.isNotEmpty() },
            dateNote = fields[DATE_NOTE]?.takeIf { it.isNotEmpty() },
            repeat = fields[REPEAT]?.takeIf { it in REPEATS },
            days = fields[DAYS]?.takeIf { it.length == 7 && it.all { day -> day == '0' || day == '1' } }
                ?.map { it == '1' } ?: NO_DAYS,
            reminder = fields[REMINDER]?.split(':')?.mapNotNull { it.toIntOrNull() }
                ?.takeIf { it.size == 2 && it[0] in 0..23 && it[1] in 0..59 }?.let { it[0] to it[1] },
            startTime = fields[START_TIME]?.toTimeOrNull(),
        )

        /** The sheet's form for [event], as it's saved. A date such as "Every Monday" has its weekday checked. */
        fun of(event: Event): EventForm {
            val form = EventForm(
                title = event.title,
                description = event.description,
                address = event.address.orEmpty(),
                date = event.date,
                reminder = event.reminderTime?.let { it.hour to it.minute },
                startTime = event.startTime,
            )
            val repeating = form.weekdaysOf(event.date.orEmpty())
            // Words of another shape stay as they are, so that saving the event leaves them alone.
            return if (repeating.shownDate == event.date) repeating else form
        }

        /** This form, repeating on the weekdays that [words] lists the way [shownDate] does. */
        private fun EventForm.weekdaysOf(words: String): EventForm {
            val repeat = REPEATS.filter { words.startsWith("$it ") }.maxByOrNull { it.length }
            val names = words.removePrefix(repeat.orEmpty()).trim().split(", ", " and ")
            return copy(date = null, repeat = repeat, days = WEEKDAYS.map { it in names })
        }

        /** The form of a new event filled in from a spoken request. */
        fun of(prefill: EventPrefill) = EventForm(
            title = prefill.title,
            description = prefill.description,
            date = prefill.date?.toString(),
            dateNote = prefill.dateNote,
            reminder = prefill.reminder?.let { it.hour to it.minute },
            startTime = prefill.startTime,
        )
    }
}

/** The box of the sheet for a new event. */
const val NEW_EVENT_BOX = "event:new"

/** The box of the sheet that edits event [id]. */
fun eventBox(id: Long) = "event:$id"

/** The event that [box] edits, or null if it's another box. */
fun eventIdOf(box: String): Long? = box.takeIf { it.startsWith("event:") }?.removePrefix("event:")?.toLongOrNull()

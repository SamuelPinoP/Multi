package com.example.multi.ui.events

import com.example.multi.Event
import com.example.multi.ui.voice.EventPrefill
import java.io.Serializable

/**
 * What the new-event form and the event dialog show: the text, the date or the
 * weekdays the event repeats on, and in the new-event form the reminder's time.
 * It's also what their box keeps as a draft ([fields]) until it's saved (#757).
 */
data class EventForm(
    val title: String = "",
    val description: String = "",
    val address: String = "",
    /** The day picked, as yyyy-MM-dd, or the event's date as it was saved, such as "Every Monday". */
    val date: String? = null,
    /** Why to check [date], when a spoken request guessed it. */
    val dateNote: String? = null,
    /** "Every" or "Every other", for the [days] checked. */
    val repeat: String? = null,
    /** The weekdays checked, Sunday first. */
    val days: List<Boolean> = NO_DAYS,
    /** The reminder's hour and minute. */
    val reminder: Pair<Int, Int>? = null,
) : Serializable {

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

    /** The form with weekday [index] (0 is Sunday) [checked] or not. */
    fun withDay(index: Int, checked: Boolean) = copy(days = days.toMutableList().also { it[index] = checked })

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
    )

    companion object {
        private val NO_DAYS = List(7) { false }
        private val WEEKDAYS = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
        private val REPEATS = setOf("Every", "Every other")

        private const val TITLE = "title"
        private const val DESCRIPTION = "description"
        private const val ADDRESS = "address"
        private const val DATE = "date"
        private const val DATE_NOTE = "dateNote"
        private const val REPEAT = "repeat"
        private const val DAYS = "days"
        private const val REMINDER = "reminder"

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
        )

        /** The event dialog's form for [event], as it's saved. */
        fun of(event: Event) = EventForm(
            title = event.title,
            description = event.description,
            address = event.address.orEmpty(),
            date = event.date,
        )

        /** The new-event form filled in from a spoken request. */
        fun of(prefill: EventPrefill) = EventForm(
            title = prefill.title,
            description = prefill.description,
            date = prefill.date?.toString(),
            dateNote = prefill.dateNote,
            reminder = prefill.reminder?.let { it.hour to it.minute },
        )

        /**
         * What the new-event form opens with: what a spoken request ([prefill]) said,
         * or else the draft its box [kept], and on top the [date] picked before it
         * opened. The home screen's wheel opens the form with nothing said.
         */
        fun opening(prefill: EventPrefill?, kept: Map<String, String>, date: String?): EventForm {
            val form = prefill?.takeIf { it != EventPrefill() }?.let { of(it) } ?: of(kept)
            return if (date == null) form else form.copy(date = date, dateNote = null)
        }
    }
}

/** The box of the new-event form, which the Events list and the events calendar share. */
const val NEW_EVENT_BOX = "event:new"

/** The box of the dialog that edits event [id]. */
fun eventBox(id: Long) = "event:$id"

/** The event that [box] edits, or null if it's another box. */
fun eventIdOf(box: String): Long? = box.takeIf { it.startsWith("event:") }?.removePrefix("event:")?.toLongOrNull()

package com.example.multi.ui.voice

import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.YearMonth

/** What a spoken request makes. */
enum class VoiceTarget { EVENT, TASK, NOTE }

/**
 * A spoken request, understood: what to make and what goes in its editor.
 * Nothing is saved until the person taps the editor's button.
 *
 * @property target what to make, or null when the sentence doesn't say.
 * @property title the event's or task's title, or the note's header.
 * @property description the event's or task's description, or the note's text.
 * @property date the day said, for an event or a task.
 * @property time the time said, for an event only: a task has a day and no time.
 * @property dateNote what the editor says when [date] is a guess, so the person can fix it.
 */
data class VoiceCommand(
    val target: VoiceTarget?,
    val title: String,
    val description: String = "",
    val date: LocalDate? = null,
    val time: LocalTime? = null,
    val dateNote: String? = null,
)

/**
 * Understands [text], a sentence the person said, with rules and no AI, on
 * the phone (#738): what to make, a day and a time, and the rest as the title
 * and the description. [today] is the day "tomorrow" and "Friday" count from.
 * When [target] is given, the sentence makes that, whatever it says.
 *
 * The words it knows are in [words], so another language is another
 * [VoiceWords]. The rules:
 * - It makes an event, a task or a note when the sentence starts with one,
 *   as in "create an event" or "new task", or says where to put it, as in
 *   "to my tasks" or "on my calendar". "Schedule" makes an event.
 * - The first day said is the date: today, tonight, tomorrow, a weekday (this
 *   one or the next), "the 12th", "December 12", "the 12th of December" and
 *   "12/24", month first. A day without a year is the next one from today on.
 *   When a weekday and a day of the month disagree, as in "Friday the 12th"
 *   when the 12th is a Saturday, the day of the month wins and [VoiceCommand.dateNote]
 *   says so. A day that doesn't exist, such as February 30, stays in the title.
 * - An event takes the first time said: "at 5", "at 5 pm", "17:30" or "noon".
 *   An hour without am or pm is in the afternoon from 1 to 7, and in the
 *   evening after "tonight". A task drops its time, as on AI Multi.
 * - What follows "saying" or "description" is the description; a note with
 *   neither keeps everything as its text.
 */
fun parseVoiceCommand(
    text: String,
    today: LocalDate,
    target: VoiceTarget? = null,
    words: VoiceWords = EnglishVoiceWords,
): VoiceCommand = VoiceParser(tokenize(text), today, words).parse(target)

private class Token(val raw: String, val key: String)

private val P_M = Regex("""(?i)\b([ap])\.\s?m\.?""")
private val GLUED_MERIDIEM = Regex("""(?i)\b(\d{1,2}(?::\d{2})?)([ap]m)\b""")
private val CLOCK = Regex("""^(\d{1,2})(?::(\d{2}))?$""")
private val SLASH_DATE = Regex("""^(\d{1,2})/(\d{1,2})(?:/(\d{2}|\d{4}))?$""")
private val NUMBER = Regex("""^\d{1,2}$""")
private val YEAR = Regex("""^\d{4}$""")
private const val EDGE_PUNCTUATION = ",.;:!?\"'“”‘’()"

private fun tokenize(text: String): List<Token> =
    text.replace('’', '\'')
        .replace(P_M) { "${it.groupValues[1]}m" }
        .replace(GLUED_MERIDIEM) { "${it.groupValues[1]} ${it.groupValues[2]}" }
        .split(Regex("\\s+"))
        .filter { it.isNotEmpty() }
        .map { Token(it, it.lowercase().trim { c -> !c.isLetterOrDigit() }) }
        .filter { it.key.isNotEmpty() }

private fun List<Token>.text(): String =
    joinToString(" ") { it.raw }.trim { it.isWhitespace() || it in EDGE_PUNCTUATION }

private fun String.capitalized(): String = replaceFirstChar { it.titlecase() }

private class VoiceParser(tokens: List<Token>, private val today: LocalDate, private val words: VoiceWords) {

    private val tokens = tokens.toMutableList()

    private class DateMatch(val end: Int, val date: LocalDate, val note: String? = null, val tonight: Boolean = false)

    fun parse(asTarget: VoiceTarget?): VoiceCommand {
        dropFillers()
        val said = whatToMake()
        val target = asTarget ?: said
        if (target == null) return VoiceCommand(null, tokens.text().capitalized())

        val marker = descriptionMarker()
        val title = if (marker == null) tokens else tokens.subList(0, marker.first).dropLastWhile { it.key in words.descriptionLeads }.toMutableList()
        val description = marker?.let { (_, end) -> tokens.subList(end, tokens.size).dropWhile { it.key in words.descriptionFillers }.text() }.orEmpty()

        if (target == VoiceTarget.NOTE) {
            val header = title.cleanTitle()
            return if (marker == null) {
                VoiceCommand(target, "", header.capitalized())
            } else {
                VoiceCommand(target, header.capitalized(), description.capitalized())
            }
        }

        val titleTokens = title.toMutableList()
        val date = takeDate(titleTokens)
        val time = takeTime(titleTokens, tonight = date?.tonight == true)
        return VoiceCommand(
            target = target,
            title = titleTokens.cleanTitle().capitalized(),
            description = description.capitalized(),
            date = date?.date,
            time = time.takeIf { target == VoiceTarget.EVENT },
            dateNote = date?.note,
        )
    }

    private fun key(list: List<Token>, i: Int): String? = list.getOrNull(i)?.key

    private fun List<Token>.phraseAt(i: Int, phrase: List<String>): Boolean =
        phrase.indices.all { getOrNull(i + it)?.key == phrase[it] }

    /** The length of the longest of [phrases] at [i], or 0 when none is there. */
    private fun List<Token>.anyPhraseAt(i: Int, phrases: Iterable<List<String>>): Int =
        phrases.filter { phraseAt(i, it) }.maxOfOrNull { it.size } ?: 0

    private fun dropFillers() {
        while (true) {
            val length = tokens.anyPhraseAt(0, words.fillers)
            if (length == 0) return
            repeat(length) { tokens.removeAt(0) }
        }
    }

    /** What the sentence says to make, taking those words out of it, or null when it doesn't say. */
    private fun whatToMake(): VoiceTarget? = madeAtStart() ?: madeInList()

    /** "Create an event…", "New task…", "Schedule…". */
    private fun madeAtStart(): VoiceTarget? {
        var i = tokens.anyPhraseAt(0, words.verbs)
        if (i == 0 && key(tokens, 0) in words.eventVerbs) {
            tokens.removeAt(0)
            while (key(tokens, 0) in words.articles) tokens.removeAt(0)
            return VoiceTarget.EVENT
        }
        while (key(tokens, i) in words.articles) i++
        val noun = words.targets.keys.filter { tokens.phraseAt(i, it) }.maxByOrNull { it.size } ?: return null
        repeat(i + noun.size) { tokens.removeAt(0) }
        dropFillers()
        return words.targets.getValue(noun)
    }

    /** "…to my tasks", "…on my calendar", said anywhere. The verb that starts the sentence goes too. */
    private fun madeInList(): VoiceTarget? {
        for (i in tokens.indices) {
            if (key(tokens, i) !in words.listPrepositions || key(tokens, i + 1) !in words.listOwners) continue
            val list = words.lists.keys.filter { tokens.phraseAt(i + 2, it) }.maxByOrNull { it.size } ?: continue
            repeat(2 + list.size) { tokens.removeAt(i) }
            repeat(tokens.anyPhraseAt(0, words.verbs)) { tokens.removeAt(0) }
            return words.lists.getValue(list)
        }
        return null
    }

    /** Where the description's marker starts, and where the description itself does. */
    private fun descriptionMarker(): Pair<Int, Int>? {
        for (i in tokens.indices) {
            val length = tokens.anyPhraseAt(i, words.descriptionMarkers)
            if (length > 0) return i to i + length
        }
        return null
    }

    private fun List<Token>.cleanTitle(): String =
        dropWhile { it.key in words.titleLeads }.dropLastWhile { it.key in words.titleTails }.text()

    // Dates.

    /** Takes the first date out of [list]. */
    private fun takeDate(list: MutableList<Token>): DateMatch? {
        for (i in list.indices) {
            val match = dateAt(list, i) ?: continue
            repeat(match.end - i) { list.removeAt(i) }
            return match
        }
        return null
    }

    private fun dateAt(list: List<Token>, i: Int): DateMatch? {
        var j = i
        while (key(list, j) in words.datePrepositions) j++
        val next = key(list, j) in words.next
        if (next || key(list, j) in words.thisWeek) j++
        val k = key(list, j) ?: return null

        val afterTomorrow = list.anyPhraseAt(j, words.dayAfterTomorrow)
        if (afterTomorrow > 0) return DateMatch(j + afterTomorrow, today.plusDays(2))
        if (k in words.today) return DateMatch(j + 1, today)
        if (k in words.tonight) return DateMatch(j + 1, today, tonight = true)
        if (k in words.tomorrow) return DateMatch(j + 1, today.plusDays(1))

        words.weekdays[k]?.let { weekday -> return weekdayAt(list, j + 1, weekday, next) }

        // "the 12th", "the 12th of December". Without a month, only "12th" is a day: "the second draft" and "the 12" aren't.
        if (k in words.dayLeads) {
            val day = dayOfMonth(key(list, j + 1)) ?: return null
            withMonth(list, j + 2, day.value)?.let { return it }
            return if (day.ordinal && !day.word) DateMatch(j + 2, nextDayOfMonth(day.value) ?: return null) else null
        }
        // "12th of December", "12 December".
        dayOfMonth(k)?.let { day -> return withMonth(list, j + 1, day.value) }
        // "December 12", "December 12th 2027".
        words.months[k]?.let { month ->
            val day = dayOfMonth(key(list, j + 1)) ?: return null
            return monthDay(list, j + 2, month, day.value)
        }
        SLASH_DATE.matchEntire(k)?.let { slash ->
            val (month, day, year) = slash.destructured
            val monthOf = month.toInt().takeIf { it in 1..12 }?.let(Month::of) ?: return null
            val date = if (year.isEmpty()) {
                nextDate(monthOf, day.toInt())
            } else {
                dateOf(year.toInt().let { if (it < 100) 2000 + it else it }, monthOf, day.toInt())
            }
            return DateMatch(j + 1, date ?: return null)
        }
        return null
    }

    /** [weekday], said just before [k]: alone, or with its day of the month as in "Saturday the 12th". */
    private fun weekdayAt(list: List<Token>, k: Int, weekday: DayOfWeek, next: Boolean): DateMatch? {
        val lead = key(list, k) in words.dayLeads
        val day = dayOfMonth(key(list, if (lead) k + 1 else k))?.takeIf { lead || it.ordinal }
        if (day != null) {
            val end = if (lead) k + 2 else k + 1
            val match = withMonth(list, end, day.value)
                ?: DateMatch(end, nextDayOfMonth(day.value) ?: return null)
            return match.checked(weekday)
        }
        words.months[key(list, k)]?.let { month ->
            val monthDay = dayOfMonth(key(list, k + 1))?.let { monthDay(list, k + 2, month, it.value) }
            if (monthDay != null) return monthDay.checked(weekday)
        }
        val ahead = (weekday.value - today.dayOfWeek.value + 7) % 7
        return DateMatch(k, today.plusDays(if (next && ahead == 0) 7L else ahead.toLong()))
    }

    private fun DateMatch.checked(said: DayOfWeek): DateMatch =
        if (date.dayOfWeek == said) this else DateMatch(end, date, words.weekdayMismatch(said, date))

    /** The month after a day of the month, as in "of December" or "December", at [i]. */
    private fun withMonth(list: List<Token>, i: Int, day: Int): DateMatch? {
        val of = key(list, i) in words.ofMonth
        val month = words.months[key(list, if (of) i + 1 else i)] ?: return null
        return monthDay(list, if (of) i + 2 else i + 1, month, day)
    }

    /** [month] and [day], with the year at [i] if one is said there. */
    private fun monthDay(list: List<Token>, i: Int, month: Month, day: Int): DateMatch? {
        val year = key(list, i)?.takeIf { YEAR.matches(it) }?.toInt()?.takeIf { it in 2000..2100 }
        val date = if (year != null) dateOf(year, month, day) else nextDate(month, day)
        return DateMatch(if (year != null) i + 1 else i, date ?: return null)
    }

    /** A day of the month: "12th" and "twelfth" are [ordinal], "twelfth" is a [word], and a bare "12" is neither. */
    private class Day(val value: Int, val ordinal: Boolean, val word: Boolean = false)

    private fun dayOfMonth(key: String?): Day? {
        key ?: return null
        words.ordinals[key]?.let { return Day(it, ordinal = true, word = true) }
        if (NUMBER.matches(key)) return key.toInt().takeIf { it in 1..31 }?.let { Day(it, ordinal = false) }
        val suffix = key.takeLast(2)
        val number = key.dropLast(2)
        if (suffix in words.ordinalSuffixes && NUMBER.matches(number)) {
            return number.toInt().takeIf { it in 1..31 }?.let { Day(it, ordinal = true) }
        }
        return null
    }

    /** The next [day] of a month from today on. */
    private fun nextDayOfMonth(day: Int): LocalDate? =
        (0L..12L).asSequence()
            .map { YearMonth.from(today).plusMonths(it) }
            .filter { day <= it.lengthOfMonth() }
            .map { it.atDay(day) }
            .firstOrNull { !it.isBefore(today) }

    /** The next [month] [day] from today on, this year or next. */
    private fun nextDate(month: Month, day: Int): LocalDate? =
        listOf(today.year, today.year + 1).firstNotNullOfOrNull { year ->
            dateOf(year, month, day)?.takeIf { !it.isBefore(today) }
        }

    private fun dateOf(year: Int, month: Month, day: Int): LocalDate? =
        try {
            LocalDate.of(year, month, day)
        } catch (_: DateTimeException) {
            null
        }

    // Times.

    /** Takes the first time out of [list]. */
    private fun takeTime(list: MutableList<Token>, tonight: Boolean): LocalTime? {
        for (i in list.indices) {
            val (end, time) = timeAt(list, i, tonight) ?: continue
            repeat(end - i) { list.removeAt(i) }
            return time
        }
        return null
    }

    private fun timeAt(list: List<Token>, i: Int, tonight: Boolean): Pair<Int, LocalTime>? {
        val at = key(list, i) in words.timePrepositions
        val j = if (at) i + 1 else i
        val k = key(list, j) ?: return null
        if (k in words.noon) return j + 1 to LocalTime.NOON
        if (k in words.midnight) return j + 1 to LocalTime.MIDNIGHT

        val clock = CLOCK.matchEntire(k)
        val hour = clock?.groupValues?.get(1)?.toInt() ?: words.hourWords[k] ?: return null
        val minutes = clock?.groupValues?.get(2)?.takeIf { it.isNotEmpty() }?.toInt()
        var end = j + 1
        if (key(list, end) in words.oClock) end++
        val half = when {
            key(list, end) in words.am -> Half.AM.also { end++ }
            key(list, end) in words.pm -> Half.PM.also { end++ }
            else -> {
                val morning = list.anyPhraseAt(end, words.morning)
                val evening = list.anyPhraseAt(end, words.evening)
                end += morning + evening
                if (morning > 0) Half.AM else if (evening > 0) Half.PM else null
            }
        }
        // A bare number is a time only after "at", with am or pm, or as 17:30.
        if (!at && half == null && minutes == null) return null
        val time = timeOf(hour, minutes ?: 0, half, tonight) ?: return null
        return end to time
    }

    private enum class Half { AM, PM }

    private fun timeOf(hour: Int, minute: Int, half: Half?, tonight: Boolean): LocalTime? {
        if (minute !in 0..59) return null
        val hour24 = when {
            half != null -> if (hour in 1..12) hour % 12 + if (half == Half.PM) 12 else 0 else return null
            hour == 0 || hour in 13..23 -> hour
            hour !in 1..12 -> return null
            tonight -> hour % 12 + 12
            hour in 1..7 -> hour + 12
            else -> hour
        }
        return LocalTime.of(hour24, minute)
    }
}

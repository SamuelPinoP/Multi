package com.example.multi.ui.voice

import java.text.Normalizer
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
 * The words it knows are in [words], one [VoiceWords] for each language:
 * [EnglishVoiceWords] and [SpanishVoiceWords]. The rules, in English:
 * - It makes an event, a task or a note when the sentence starts with one, as
 *   in "create an event" or "new task", or when it starts with a verb and says
 *   where to put it, as in "add milk to my tasks". "Schedule" makes an event.
 * - The first day said is the date: today, tonight, tomorrow, a weekday (this
 *   one or the next), "the 12th", "December 12", "the 12th of December", and
 *   "12/24" in the language's order. A day without a year is the next one from
 *   today on. When a weekday and a day of the month disagree, as in "Friday the
 *   12th" when the 12th is a Saturday, the day of the month wins and
 *   [VoiceCommand.dateNote] says so. A day that doesn't exist, such as
 *   February 30, stays in the title.
 * - An event takes the first time said: "at 5", "at 5 pm", "17:30" or "noon".
 *   An hour without am or pm is in the part of the day said, as in "tomorrow
 *   morning at 6", and otherwise in the afternoon from 1 to 7. A task drops
 *   its time, as on AI Multi.
 * - What follows "saying" or "with the description" is the description; a
 *   note with neither keeps everything as its text.
 */
fun parseVoiceCommand(
    text: String,
    today: LocalDate,
    target: VoiceTarget? = null,
    words: VoiceWords = EnglishVoiceWords,
): VoiceCommand = VoiceParser(tokenize(text), today, words).parse(target)

/** A word as [VoiceWords] match it: in lower case, without accents and without the punctuation around it. */
internal fun keyOf(word: String): String =
    Normalizer.normalize(word.lowercase(), Normalizer.Form.NFD).replace(ACCENTS, "").trim { !it.isLetterOrDigit() }

private class Token(val raw: String, val key: String)

private val ACCENTS = Regex("""\p{Mn}+""")
private val SPACES = Regex("""[\s\p{Z}]+""")
// "p.m.", "p. m." and "7p.m." are "pm"; then "3pm" and "5:30pm" are "3 pm" and "5:30 pm".
private val P_M = Regex("""(?i)(?<!\p{L})([ap])\.[\s\p{Z}]?m\.?(?!\p{L})""")
private val GLUED_MERIDIEM = Regex("""(?i)\b(\d{1,2}(?::\d{2})?)([ap]m)\b""")
private val CLOCK = Regex("""^(\d{1,2})(?::(\d{2}))?$""")
private val SLASH_DATE = Regex("""^(\d{1,2})/(\d{1,2})(?:/(\d{2}|\d{4}))?$""")
private val NUMBER = Regex("""^\d{1,2}$""")
private val YEAR = Regex("""^\d{4}$""")
private val YEARS = 2000..2100
private const val EDGE_PUNCTUATION = ",.;:!?¿¡\"'“”‘’«»()"

private fun tokenize(text: String): List<Token> =
    text.replace('’', '\'')
        .replace(P_M) { "${it.groupValues[1]}m" }
        .replace(GLUED_MERIDIEM) { "${it.groupValues[1]} ${it.groupValues[2]}" }
        .split(SPACES)
        .map { Token(it, keyOf(it)) }
        .filter { it.key.isNotEmpty() }

private fun List<Token>.text(): String =
    joinToString(" ") { it.raw }.trim { it.isWhitespace() || it in EDGE_PUNCTUATION }

private fun String.capitalized(): String = replaceFirstChar { it.titlecase() }

private class VoiceParser(tokens: List<Token>, private val today: LocalDate, private val words: VoiceWords) {

    private val tokens = tokens.toMutableList()

    /** A date said up to [end], what the editor says when it's a guess, and the [part] of the day said with it. */
    private class DateMatch(val end: Int, val date: LocalDate, val note: String? = null, val part: DayPart? = null)

    /** A day of the month said up to [end]: digits as in "12", [suffixed] as in "12th", or a [word] as in "twelfth". */
    private class Day(val value: Int, val end: Int, val suffixed: Boolean = false, val word: Boolean = false)

    fun parse(asTarget: VoiceTarget?): VoiceCommand {
        dropFillers()
        dropTrailingFillers()
        val said = whatToMake()
        val target = asTarget ?: said
        if (target == null) return VoiceCommand(null, tokens.text().capitalized())

        val marker = descriptionMarker()
        val title = tokens.subList(0, marker?.first ?: tokens.size).toMutableList()
        val description = marker?.let { (_, end) -> tokens.subList(end, tokens.size).dropWhile { it.key in words.descriptionFillers }.text() }.orEmpty()

        if (target == VoiceTarget.NOTE) {
            val header = title.cleanTitle()
            return if (marker == null) {
                VoiceCommand(target, "", header.capitalized())
            } else {
                VoiceCommand(target, header.capitalized(), description.capitalized())
            }
        }

        val date = takeDate(title)
        val time = takeTime(title, date?.part)
        return VoiceCommand(
            target = target,
            title = title.cleanTitle().capitalized(),
            description = description.capitalized(),
            date = date?.date,
            time = time.takeIf { target == VoiceTarget.EVENT },
            dateNote = date?.note,
        )
    }

    private fun key(list: List<Token>, i: Int): String? = list.getOrNull(i)?.key

    private fun List<Token>.phraseAt(i: Int, phrase: List<String>): Boolean =
        i >= 0 && phrase.indices.all { getOrNull(i + it)?.key == phrase[it] }

    /** The length of the longest of [phrases] at [i], or 0 when none is there. */
    private fun List<Token>.anyPhraseAt(i: Int, phrases: Iterable<List<String>>): Int =
        phrases.filter { phraseAt(i, it) }.maxOfOrNull { it.size } ?: 0

    /** The longest of [phrases] at [i], as its length and what it means, or null when none is there. */
    private fun <T> List<Token>.meaningAt(i: Int, phrases: Map<List<String>, T>): Pair<Int, T>? =
        phrases.entries.filter { phraseAt(i, it.key) }.maxByOrNull { it.key.size }?.let { it.key.size to it.value }

    private fun dropFillers() {
        while (true) {
            val length = tokens.anyPhraseAt(0, words.fillers)
            if (length == 0) return
            repeat(length) { tokens.removeAt(0) }
        }
    }

    private fun dropTrailingFillers() {
        while (true) {
            val length = words.trailingFillers.filter { tokens.phraseAt(tokens.size - it.size, it) }.maxOfOrNull { it.size } ?: return
            repeat(length) { tokens.removeAt(tokens.lastIndex) }
        }
    }

    /** What the sentence says to make, taking those words out of it, or null when it doesn't say. */
    private fun whatToMake(): VoiceTarget? = madeAtStart() ?: madeInList()

    /** "Create an event…", "New task…", "Schedule…", and where to put it if that's said too, as in "add an event to my calendar". */
    private fun madeAtStart(): VoiceTarget? {
        val verb = tokens.anyPhraseAt(0, words.verbs)
        val schedule = verb == 0 && key(tokens, 0) in words.eventVerbs
        var i = if (schedule) 1 else verb
        while (key(tokens, i) in words.articles) i++
        val noun = words.targets.keys.filter { tokens.phraseAt(i, it) }.maxByOrNull { it.size }
        val target = noun?.let(words.targets::getValue) ?: VoiceTarget.EVENT.takeIf { schedule } ?: return null
        repeat(i + (noun?.size ?: 0)) { tokens.removeAt(0) }
        takeList(from = 0, target)
        dropFillers()
        return target
    }

    /** "Add milk to my tasks", "Put the dentist on my calendar": a verb, then where to put it. Both go. */
    private fun madeInList(): VoiceTarget? {
        val verb = tokens.anyPhraseAt(0, words.verbs)
        if (verb == 0) return null
        val made = takeList(from = verb) ?: return null
        repeat(verb) { tokens.removeAt(0) }
        return made
    }

    /** Takes out the last place to put things said from [from] on, such as "to my tasks", that makes [target] if given. */
    private fun takeList(from: Int, target: VoiceTarget? = null): VoiceTarget? {
        for (i in tokens.indices.reversed()) {
            if (i < from) return null
            val list = words.lists.entries
                .filter { (phrase, made) -> (target == null || made == target) && tokens.phraseAt(i, phrase) }
                .maxByOrNull { it.key.size } ?: continue
            repeat(list.key.size) { tokens.removeAt(i) }
            return list.value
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

    /** The title: the words left, without one that leads to it, as "called" does. */
    private fun List<Token>.cleanTitle(): String = drop(anyPhraseAt(0, words.titleLeads)).text()

    // Dates.

    /** Takes the first date out of [list], with the part of the day said right after it, as in "tomorrow morning". */
    private fun takeDate(list: MutableList<Token>): DateMatch? {
        for (i in list.indices) {
            val found = dateAt(list, i) ?: continue
            val match = list.meaningAt(found.end, words.datePeriods)
                ?.let { (length, part) -> DateMatch(found.end + length, found.date, found.note, part) }
                ?: found
            repeat(match.end - i) { list.removeAt(i) }
            return match
        }
        return null
    }

    private fun dateAt(list: List<Token>, i: Int): DateMatch? {
        var j = i
        while (key(list, j) in words.datePrepositions) j++
        // "Tomorrow", "tonight", but not "mañana" in "por la mañana", which is the morning.
        list.meaningAt(j, words.relativeDays)?.let { (length, day) ->
            if (key(list, j - 1) !in words.notDateAfter) return DateMatch(j + length, today.plusDays(day.days), part = day.part)
        }
        weekdayFrom(list, j)?.let { return it }
        // "The 12th of December", "12 December". Without a month, a day needs its lead, as in "the 12th".
        var d = j
        var lead = false
        while (key(list, d) in words.dayLeads) {
            lead = true
            d++
        }
        dayAt(list, d)?.let { day ->
            monthAt(list, day.end)?.let { (end, month) -> return monthDay(list, end, month, day.value) }
            val alone = lead && !day.word && (day.suffixed || words.plainDays && !isTime(list, d))
            return if (alone) DateMatch(day.end, nextDayOfMonth(day.value) ?: return null) else null
        }
        val k = key(list, d) ?: return null
        // "December 12", "December the 12th, 2027".
        words.months[k]?.let { month ->
            var m = d + 1
            while (key(list, m) in words.dayLeads) m++
            val day = dayAt(list, m) ?: return null
            return monthDay(list, day.end, month, day.value)
        }
        SLASH_DATE.matchEntire(k)?.let { slash -> return DateMatch(d + 1, slashDate(slash) ?: return null) }
        return null
    }

    /** A weekday said at [i], as in "Friday", "next Friday" or "el próximo viernes", or null when none is. */
    private fun weekdayFrom(list: List<Token>, i: Int): DateMatch? {
        var j = i
        while (key(list, j) in words.weekdayLeads) j++
        var next = false
        while (true) {
            val k = key(list, j)
            if (k in words.next) next = true else if (k !in words.thisWeek) break
            j++
        }
        val weekday = words.weekdays[key(list, j)] ?: return null
        return weekdayAt(list, j + 1, weekday, next)
    }

    /** [weekday], said just before [k]: alone, as the next one, or with its day of the month as in "Saturday the 12th". */
    private fun weekdayAt(list: List<Token>, k: Int, weekday: DayOfWeek, next: Boolean): DateMatch? {
        var d = k
        var lead = false
        while (key(list, d) in words.dayLeads) {
            lead = true
            d++
        }
        dayAt(list, d)?.let { day ->
            monthAt(list, day.end)?.let { (end, month) -> return monthDay(list, end, month, day.value)?.checked(weekday) }
            val counts = when {
                day.suffixed -> true
                day.word -> lead
                else -> (lead || words.plainDays) && !isTime(list, d)
            }
            if (counts) return DateMatch(day.end, nextDayOfMonth(day.value) ?: return null).checked(weekday)
        }
        // "Friday December 12".
        words.months[key(list, k)]?.let { month ->
            var m = k + 1
            while (key(list, m) in words.dayLeads) m++
            dayAt(list, m)?.let { day -> return monthDay(list, day.end, month, day.value)?.checked(weekday) }
        }
        val later = list.anyPhraseAt(k, words.nextAfterWeekday)
        val ahead = (weekday.value - today.dayOfWeek.value + 7) % 7
        val days = if ((next || later > 0) && ahead == 0) 7 else ahead
        return DateMatch(k + later, today.plusDays(days.toLong()))
    }

    private fun DateMatch.checked(said: DayOfWeek): DateMatch =
        if (date.dayOfWeek == said) this else DateMatch(end, date, words.weekdayMismatch(said, date), part)

    /** The month said at [i], as in "December" or "of December", and where it ends. */
    private fun monthAt(list: List<Token>, i: Int): Pair<Int, Month>? {
        val of = if (key(list, i) in words.ofMonth) 1 else 0
        val month = words.months[key(list, i + of)] ?: return null
        return i + of + 1 to month
    }

    /**
     * [month] [day], in the year said at [i] if one is, as in "December 12 2027"
     * or "12 de diciembre de 2027", or null when there's no such day.
     */
    private fun monthDay(list: List<Token>, i: Int, month: Month, day: Int): DateMatch? {
        val lead = if (key(list, i) in words.yearLeads && yearAt(list, i + 1) != null) 1 else 0
        val year = yearAt(list, i + lead)
        val date = if (year == null) nextDate(month, day) else dateOf(year, month, day)
        return DateMatch(if (year == null) i else i + lead + 1, date ?: return null)
    }

    private fun yearAt(list: List<Token>, i: Int): Int? =
        key(list, i)?.takeIf { YEAR.matches(it) }?.toInt()?.takeIf { it in YEARS }

    private fun dayAt(list: List<Token>, i: Int): Day? {
        list.meaningAt(i, words.dayWords)?.let { (length, value) -> return Day(value, i + length, word = true) }
        val key = key(list, i) ?: return null
        if (NUMBER.matches(key)) return key.toInt().takeIf { it in 1..31 }?.let { Day(it, i + 1) }
        val suffix = words.ordinalSuffixes.firstOrNull { key.endsWith(it) && NUMBER.matches(key.dropLast(it.length)) } ?: return null
        return key.dropLast(suffix.length).toInt().takeIf { it in 1..31 }?.let { Day(it, i + 1, suffixed = true) }
    }

    /** Whether a time starts at [i], as "5" does in "Friday 5 pm": then it isn't a day of the month. */
    private fun isTime(list: List<Token>, i: Int): Boolean = timeAt(list, i, datePart = null) != null

    /** 12/24, month first or day first as the language says it; when that's no month, the other way round. */
    private fun slashDate(slash: MatchResult): LocalDate? {
        val (first, second, yearSaid) = slash.destructured
        var month = (if (words.dayFirst) second else first).toInt()
        var day = (if (words.dayFirst) first else second).toInt()
        if (month !in 1..12) month = day.also { day = month }
        if (month !in 1..12) return null
        val year = yearSaid.takeIf { it.isNotEmpty() }?.toInt()?.let { if (it < 100) 2000 + it else it }
        return when {
            year == null -> nextDate(Month.of(month), day)
            year in YEARS -> dateOf(year, Month.of(month), day)
            else -> null
        }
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

    /** Takes the first time out of [list]. An hour alone is in [datePart], the part of the day said with the date. */
    private fun takeTime(list: MutableList<Token>, datePart: DayPart?): LocalTime? {
        for (i in list.indices) {
            val (end, time) = timeAt(list, i, datePart) ?: continue
            repeat(end - i) { list.removeAt(i) }
            return time
        }
        return null
    }

    /** The time said at [i] and where it ends. Its part of the day can come first, as in "in the evening at 7". */
    private fun timeAt(list: List<Token>, i: Int, datePart: DayPart?): Pair<Int, LocalTime>? {
        list.meaningAt(i, words.dayParts)?.let { (length, part) ->
            clockAt(list, i + length, before = part, datePart)?.let { return it }
        }
        return clockAt(list, i, before = null, datePart)
    }

    /** "At 5", "5 pm", "17:30", "noon", "a las 5 y media de la tarde": an hour, its minutes and its part of the day. */
    private fun clockAt(list: List<Token>, i: Int, before: DayPart?, datePart: DayPart?): Pair<Int, LocalTime>? {
        val at = list.anyPhraseAt(i, words.timePrepositions)
        val j = i + at
        list.anyPhraseAt(j, words.noon).takeIf { it > 0 }?.let { return j + it to LocalTime.NOON }
        list.anyPhraseAt(j, words.midnight).takeIf { it > 0 }?.let { return j + it to LocalTime.MIDNIGHT }
        val k = key(list, j) ?: return null
        val clock = CLOCK.matchEntire(k)
        val hour = clock?.groupValues?.get(1)?.toInt() ?: words.hourWords[k] ?: return null
        val minutes = clock?.groupValues?.get(2)?.takeIf { it.isNotEmpty() }?.toInt()
        var end = j + 1
        var offset = 0
        val sign = words.minuteJoins[key(list, end)]
        val joined = if (minutes == null && sign != null) minutesAt(list, end + 1) else null
        if (sign != null && joined != null) {
            offset = sign * joined
            end += 2
        }
        end += list.anyPhraseAt(end, words.oClock)
        val said = list.meaningAt(end, words.dayParts)
        if (said != null) end += said.first
        // A number alone is a time only after "at", with a part of the day, or as in 17:30.
        if (at == 0 && before == null && said == null && minutes == null) return null
        val time = timeOf(hour, minutes ?: 0, said?.second ?: before ?: datePart) ?: return null
        return end to time.plusMinutes(offset.toLong())
    }

    /** Minutes after a join, as "20", "veinte" or "media" in "a las 5 y media". */
    private fun minutesAt(list: List<Token>, i: Int): Int? {
        val key = key(list, i) ?: return null
        val minutes = words.minuteWords[key] ?: key.takeIf { NUMBER.matches(it) }?.toInt()
        return minutes?.takeIf { it in 1..59 }
    }

    private fun timeOf(hour: Int, minute: Int, part: DayPart?): LocalTime? {
        if (minute !in 0..59) return null
        val hour24 = when {
            hour == 0 || hour in 13..23 -> hour
            hour !in 1..12 -> return null
            part == DayPart.MORNING -> hour % 12
            part == DayPart.AFTERNOON -> hour % 12 + 12
            part == DayPart.NIGHT -> if (hour == 12) 0 else if (hour <= 4) hour else hour + 12
            hour <= 7 -> hour + 12
            else -> hour
        }
        return LocalTime.of(hour24, minute)
    }
}

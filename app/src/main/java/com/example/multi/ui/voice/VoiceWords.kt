package com.example.multi.ui.voice

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month

/**
 * Every word [parseVoiceCommand] knows, for one language, so another language
 * is one more instance of this class. Words are lower case; a phrase of
 * several words is a list.
 */
class VoiceWords(
    /** Said before the request, such as "please" or "can you": dropped. */
    val fillers: List<List<String>>,
    /** Verbs that start a request, such as "create" or "add". */
    val verbs: List<List<String>>,
    /** Words between the verb and what to make, such as "a" or "new". */
    val articles: Set<String>,
    /** What to make, by the noun that names it. */
    val targets: Map<List<String>, VoiceTarget>,
    /** A verb that makes an event without naming it, such as "schedule". */
    val eventVerbs: Set<String>,
    /** "to my tasks", "on my calendar": where to put it, said anywhere. */
    val listPrepositions: Set<String>,
    val listOwners: Set<String>,
    val lists: Map<List<String>, VoiceTarget>,
    /** Words between what to make and its title, such as "called". */
    val titleLeads: Set<String>,
    /** Words left dangling at the end of a title once its date is gone, such as "on". */
    val titleTails: Set<String>,
    /** Words that start the description, such as "saying". */
    val descriptionMarkers: List<List<String>>,
    /** Words before a description marker that go with it, such as "with". */
    val descriptionLeads: Set<String>,
    /** Words after a description marker, such as "is". */
    val descriptionFillers: Set<String>,
    /** Words before a date, such as "on" or "due". */
    val datePrepositions: Set<String>,
    /** "next Friday": the first Friday after today. */
    val next: Set<String>,
    /** "this Friday": the first Friday from today on. */
    val thisWeek: Set<String>,
    val today: Set<String>,
    /** Today, with a time in the evening. */
    val tonight: Set<String>,
    val tomorrow: Set<String>,
    val dayAfterTomorrow: List<List<String>>,
    /** Between a weekday and its day of the month, such as "the". */
    val dayLeads: Set<String>,
    /** Between a day of the month and its month, such as "of". */
    val ofMonth: Set<String>,
    val weekdays: Map<String, DayOfWeek>,
    val months: Map<String, Month>,
    /** Days of the month said as words, such as "second". They count only beside a weekday or a month. */
    val ordinals: Map<String, Int>,
    /** "1st", "2nd": a day of the month written with digits. */
    val ordinalSuffixes: Set<String>,
    /** Before a time, such as "at". */
    val timePrepositions: Set<String>,
    val hourWords: Map<String, Int>,
    val am: Set<String>,
    val pm: Set<String>,
    /** After an hour, such as "o'clock": dropped. */
    val oClock: Set<String>,
    /** "in the morning", "in the evening": which half of the day. */
    val morning: List<List<String>>,
    val evening: List<List<String>>,
    val noon: Set<String>,
    val midnight: Set<String>,
    /**
     * What the editor says when the weekday said isn't the day of the month's:
     * the weekday said, and the date chosen.
     */
    val weekdayMismatch: (said: DayOfWeek, chosen: LocalDate) -> String,
)

private fun phrases(vararg text: String): List<List<String>> = text.map { it.split(' ') }

private val ENGLISH_ORDINALS: Map<String, Int> = run {
    val ones = listOf(
        "first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth", "tenth",
        "eleventh", "twelfth", "thirteenth", "fourteenth", "fifteenth", "sixteenth", "seventeenth",
        "eighteenth", "nineteenth", "twentieth",
    )
    buildMap {
        ones.forEachIndexed { i, word -> put(word, i + 1) }
        ones.take(9).forEachIndexed { i, word -> put("twenty-$word", 21 + i) }
        put("thirtieth", 30)
        put("thirty-first", 31)
    }
}

/** English, the language of the first release (#738). */
val EnglishVoiceWords = VoiceWords(
    fillers = phrases(
        "hey multi", "ok multi", "okay multi", "please", "ok", "okay", "can you", "could you", "would you",
        "will you", "i want to", "i'd like to", "i would like to", "i need to", "let's", "go ahead and",
    ),
    verbs = phrases("create", "add", "make", "new", "set up", "put", "write", "take", "start", "open"),
    articles = setOf("a", "an", "the", "new", "my", "another"),
    targets = mapOf(
        listOf("event") to VoiceTarget.EVENT,
        listOf("task") to VoiceTarget.TASK,
        listOf("to-do") to VoiceTarget.TASK,
        listOf("todo") to VoiceTarget.TASK,
        listOf("to", "do") to VoiceTarget.TASK,
        listOf("note") to VoiceTarget.NOTE,
    ),
    eventVerbs = setOf("schedule"),
    listPrepositions = setOf("to", "on", "in", "onto"),
    listOwners = setOf("my", "the"),
    lists = mapOf(
        listOf("tasks") to VoiceTarget.TASK,
        listOf("task", "list") to VoiceTarget.TASK,
        listOf("to-do", "list") to VoiceTarget.TASK,
        listOf("todo", "list") to VoiceTarget.TASK,
        listOf("to", "do", "list") to VoiceTarget.TASK,
        listOf("calendar") to VoiceTarget.EVENT,
        listOf("events") to VoiceTarget.EVENT,
        listOf("notes") to VoiceTarget.NOTE,
    ),
    titleLeads = setOf("called", "named", "titled", "about", "to", "for", "that"),
    titleTails = setOf("on", "at", "for", "by", "due", "and", "with", "in", "of", "this", "next"),
    descriptionMarkers = phrases("description", "details", "saying", "that says"),
    descriptionLeads = setOf("with", "and", "the", "a"),
    descriptionFillers = setOf("is", "of"),
    datePrepositions = setOf("on", "for", "by", "due"),
    next = setOf("next"),
    thisWeek = setOf("this", "coming"),
    today = setOf("today"),
    tonight = setOf("tonight"),
    tomorrow = setOf("tomorrow"),
    dayAfterTomorrow = phrases("the day after tomorrow", "day after tomorrow"),
    dayLeads = setOf("the"),
    ofMonth = setOf("of"),
    weekdays = mapOf(
        "monday" to DayOfWeek.MONDAY, "mon" to DayOfWeek.MONDAY,
        "tuesday" to DayOfWeek.TUESDAY, "tue" to DayOfWeek.TUESDAY, "tues" to DayOfWeek.TUESDAY,
        "wednesday" to DayOfWeek.WEDNESDAY, "wed" to DayOfWeek.WEDNESDAY,
        "thursday" to DayOfWeek.THURSDAY, "thu" to DayOfWeek.THURSDAY, "thur" to DayOfWeek.THURSDAY,
        "thurs" to DayOfWeek.THURSDAY,
        "friday" to DayOfWeek.FRIDAY, "fri" to DayOfWeek.FRIDAY,
        "saturday" to DayOfWeek.SATURDAY, "sat" to DayOfWeek.SATURDAY,
        "sunday" to DayOfWeek.SUNDAY, "sun" to DayOfWeek.SUNDAY,
    ),
    months = mapOf(
        "january" to Month.JANUARY, "jan" to Month.JANUARY,
        "february" to Month.FEBRUARY, "feb" to Month.FEBRUARY,
        "march" to Month.MARCH, "mar" to Month.MARCH,
        "april" to Month.APRIL, "apr" to Month.APRIL,
        "may" to Month.MAY,
        "june" to Month.JUNE, "jun" to Month.JUNE,
        "july" to Month.JULY, "jul" to Month.JULY,
        "august" to Month.AUGUST, "aug" to Month.AUGUST,
        "september" to Month.SEPTEMBER, "sep" to Month.SEPTEMBER, "sept" to Month.SEPTEMBER,
        "october" to Month.OCTOBER, "oct" to Month.OCTOBER,
        "november" to Month.NOVEMBER, "nov" to Month.NOVEMBER,
        "december" to Month.DECEMBER, "dec" to Month.DECEMBER,
    ),
    ordinals = ENGLISH_ORDINALS,
    ordinalSuffixes = setOf("st", "nd", "rd", "th"),
    timePrepositions = setOf("at"),
    hourWords = listOf(
        "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
    ).withIndex().associate { (i, word) -> word to i + 1 },
    am = setOf("am"),
    pm = setOf("pm"),
    oClock = setOf("o'clock", "oclock"),
    morning = phrases("in the morning"),
    evening = phrases("in the afternoon", "in the evening", "at night"),
    noon = setOf("noon", "midday"),
    midnight = setOf("midnight"),
    weekdayMismatch = { said, chosen ->
        val weekday = { day: DayOfWeek -> day.name.lowercase().replaceFirstChar(Char::uppercaseChar) }
        val month = chosen.month.name.lowercase().replaceFirstChar(Char::uppercaseChar)
        "You said ${weekday(said)}, but $month ${chosen.dayOfMonth} is a ${weekday(chosen.dayOfWeek)}. Check the date."
    },
)

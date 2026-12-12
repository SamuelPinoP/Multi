package com.example.multi.ui.voice

import com.example.multi.ui.voice.DayPart.AFTERNOON
import com.example.multi.ui.voice.DayPart.MORNING
import com.example.multi.ui.voice.DayPart.NIGHT
import com.example.multi.ui.voice.VoiceTarget.EVENT
import com.example.multi.ui.voice.VoiceTarget.NOTE
import com.example.multi.ui.voice.VoiceTarget.TASK
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

/**
 * A part of the day, said with a time or after a day. An hour in the
 * [MORNING] is am; in the [AFTERNOON], which runs into the evening, pm; and
 * at [NIGHT], 5 to 11 are pm, 12 is midnight and 1 to 4 are am.
 */
enum class DayPart { MORNING, AFTERNOON, NIGHT }

/** A day counted from today, as "tomorrow" is, and the part of the day it says, as "tonight" does. */
class RelativeDay(val days: Long, val part: DayPart? = null)

/**
 * Every word [parseVoiceCommand] knows in one language, so another language
 * is one more instance. Words are written as they're said, and a phrase is
 * words with spaces between them. They're matched ignoring case and accents:
 * "Sábado" and "sabado" are the same word.
 *
 * @param language the language's code, such as "es", which [voiceWordsFor] picks by.
 * @param fillers said before the request, such as "please" or "can you": dropped.
 * @param trailingFillers said after it, such as "please": dropped.
 * @param verbs start a request, such as "create" or "add".
 * @param articles come between the verb and what to make, such as "a" or "new".
 * @param targets what to make, by the noun that names it.
 * @param eventVerbs make an event without naming it, such as "schedule".
 * @param lists where to put what's made, such as "to my tasks". With a verb, they say what to make.
 * @param titleLeads come between what to make and its title, such as "called": dropped.
 * @param descriptionMarkers start the description, such as "saying".
 * @param descriptionFillers come right after a description marker, such as "that": dropped.
 * @param datePrepositions come before a day, such as "on" or "due".
 * @param next before a weekday: "next Tuesday", said on a Tuesday, is a week away, not today.
 * @param nextAfterWeekday the same, said after it, as in "el martes que viene".
 * @param thisWeek before a weekday, which is then the first from today on, as in "this Friday".
 * @param relativeDays days counted from today, such as "tomorrow".
 * @param notDateAfter words that make a relative day something else, as "la" makes
 *   "mañana" the morning in "por la mañana", not tomorrow.
 * @param weekdayLeads come before a weekday, such as "el" in "el viernes".
 * @param dayLeads come before a day of the month, such as "the" in "the 12th".
 * @param plainDays whether a number alone is a day of the month after a day lead or a
 *   weekday, as in "el 12" or "el sábado 12". Otherwise it needs a suffix, as in "the 12th".
 * @param ofMonth come between a day of the month and its month, such as "of".
 * @param yearLeads come between a month and its year, such as "de".
 * @param dayFirst whether 12/11 is the 12th of November, rather than December 11.
 * @param weekdays the days of the week, by name.
 * @param months the months, by name.
 * @param dayWords days of the month said as words, such as "twelfth". They count with
 *   their month, or after a weekday and a day lead as in "Saturday the twelfth", so
 *   "the second draft" and "Friday first thing" aren't dates.
 * @param ordinalSuffixes come after a number that is a day of the month, such as "th" in "12th".
 * @param timePrepositions come before a time, such as "at".
 * @param hourWords hours said as words, such as "five".
 * @param minuteJoins come between an hour and its minutes: 1 adds them, as "y" does in
 *   "a las 5 y 20", and −1 takes them away, as "menos" does in "a las 5 menos cuarto".
 * @param minuteWords minutes said as words after a join, such as "cuarto" (15).
 * @param oClock come after an hour, such as "o'clock": dropped.
 * @param dayParts the part of the day said with a time, before or after it, such as "pm" or "in the morning".
 * @param datePeriods the part of the day said right after a day, such as "morning" in "tomorrow morning".
 * @param noon noon, a time without another word.
 * @param midnight midnight, likewise.
 * @param weekdayMismatch what the editor says when the weekday said isn't the chosen day's.
 */
class VoiceWords(
    val language: String,
    fillers: List<String>,
    trailingFillers: List<String>,
    verbs: List<String>,
    articles: List<String>,
    targets: Map<String, VoiceTarget>,
    eventVerbs: List<String>,
    lists: Map<String, VoiceTarget>,
    titleLeads: List<String>,
    descriptionMarkers: List<String>,
    descriptionFillers: List<String>,
    datePrepositions: List<String>,
    next: List<String>,
    nextAfterWeekday: List<String>,
    thisWeek: List<String>,
    relativeDays: Map<String, RelativeDay>,
    notDateAfter: List<String>,
    weekdayLeads: List<String>,
    dayLeads: List<String>,
    val plainDays: Boolean,
    ofMonth: List<String>,
    yearLeads: List<String>,
    val dayFirst: Boolean,
    weekdays: Map<String, DayOfWeek>,
    months: Map<String, Month>,
    dayWords: Map<String, Int>,
    ordinalSuffixes: List<String>,
    timePrepositions: List<String>,
    hourWords: Map<String, Int>,
    minuteJoins: Map<String, Int>,
    minuteWords: Map<String, Int>,
    oClock: List<String>,
    dayParts: Map<String, DayPart>,
    datePeriods: Map<String, DayPart>,
    noon: List<String>,
    midnight: List<String>,
    internal val weekdayMismatch: (said: DayOfWeek, chosen: LocalDate) -> String,
) {
    internal val fillers = fillers.map(::phrase)
    internal val trailingFillers = trailingFillers.map(::phrase)
    internal val verbs = verbs.map(::phrase)
    internal val articles = words(articles)
    internal val targets = targets.mapKeys { phrase(it.key) }
    internal val eventVerbs = words(eventVerbs)
    internal val lists = lists.mapKeys { phrase(it.key) }
    internal val titleLeads = titleLeads.map(::phrase)
    internal val descriptionMarkers = descriptionMarkers.map(::phrase)
    internal val descriptionFillers = words(descriptionFillers)
    internal val datePrepositions = words(datePrepositions)
    internal val next = words(next)
    internal val nextAfterWeekday = nextAfterWeekday.map(::phrase)
    internal val thisWeek = words(thisWeek)
    internal val relativeDays = relativeDays.mapKeys { phrase(it.key) }
    internal val notDateAfter = words(notDateAfter)
    internal val weekdayLeads = words(weekdayLeads)
    internal val dayLeads = words(dayLeads)
    internal val ofMonth = words(ofMonth)
    internal val yearLeads = words(yearLeads)
    internal val weekdays = weekdays.mapKeys { keyOf(it.key) }
    internal val months = months.mapKeys { keyOf(it.key) }
    internal val dayWords = dayWords.mapKeys { phrase(it.key) }
    internal val ordinalSuffixes = words(ordinalSuffixes)
    internal val timePrepositions = timePrepositions.map(::phrase)
    internal val hourWords = hourWords.mapKeys { keyOf(it.key) }
    internal val minuteJoins = minuteJoins.mapKeys { keyOf(it.key) }
    internal val minuteWords = minuteWords.mapKeys { keyOf(it.key) }
    internal val oClock = oClock.map(::phrase)
    internal val dayParts = dayParts.mapKeys { phrase(it.key) }
    internal val datePeriods = datePeriods.mapKeys { phrase(it.key) }
    internal val noon = noon.map(::phrase)
    internal val midnight = midnight.map(::phrase)
}

/**
 * The words for [locale]'s language, the one the phone listens in: Spanish
 * for Spanish, and English for every other language.
 */
fun voiceWordsFor(locale: Locale): VoiceWords = when (locale.language) {
    SpanishVoiceWords.language -> SpanishVoiceWords
    else -> EnglishVoiceWords
}

/** [text] as the words it's matched by: "Por favor" is "por", "favor". */
private fun phrase(text: String): List<String> = text.split(' ').filter { it.isNotEmpty() }.map(::keyOf)

private fun words(list: List<String>): Set<String> = list.mapTo(HashSet(), ::keyOf)

/** Every "[preposition] [owner] [noun]", such as "to my tasks", for what its noun makes. An owner can be "". */
private fun listPhrases(prepositions: List<String>, owners: List<String>, nouns: Map<String, VoiceTarget>): Map<String, VoiceTarget> =
    buildMap {
        for (preposition in prepositions) for (owner in owners) for ((noun, made) in nouns) put("$preposition $owner $noun", made)
    }

/** [words] as the numbers from 1 on. */
private fun numbers(vararg words: String): Map<String, Int> = words.withIndex().associate { (i, word) -> word to i + 1 }

private val ENGLISH_ORDINALS: Map<String, Int> = run {
    val ordinals = listOf(
        "first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth", "tenth",
        "eleventh", "twelfth", "thirteenth", "fourteenth", "fifteenth", "sixteenth", "seventeenth",
        "eighteenth", "nineteenth", "twentieth",
    )
    buildMap {
        ordinals.forEachIndexed { i, word -> put(word, i + 1) }
        ordinals.take(9).forEachIndexed { i, word ->
            put("twenty-$word", 21 + i)
            put("twenty $word", 21 + i)
        }
        put("thirtieth", 30)
        put("thirty-first", 31)
        put("thirty first", 31)
    }
}

private val ENGLISH_DAY_PARTS = mapOf(
    "in the morning" to MORNING, "in the afternoon" to AFTERNOON, "in the evening" to AFTERNOON, "at night" to NIGHT,
)

/** English, the language of the first release (#738). */
val EnglishVoiceWords = VoiceWords(
    language = "en",
    fillers = listOf(
        "hey multi", "ok multi", "okay multi", "please", "ok", "okay", "can you", "could you", "would you",
        "will you", "i want to", "i'd like to", "i would like to", "i need to", "let's", "go ahead and",
    ),
    trailingFillers = listOf("please"),
    verbs = listOf("create", "add", "make", "new", "set up", "put", "write", "take", "start", "open"),
    articles = listOf("a", "an", "the", "new", "my", "another"),
    targets = mapOf("event" to EVENT, "task" to TASK, "to-do" to TASK, "todo" to TASK, "to do" to TASK, "note" to NOTE),
    eventVerbs = listOf("schedule"),
    lists = listPhrases(
        prepositions = listOf("to", "on", "in", "onto", "into"),
        owners = listOf("my", "the"),
        nouns = mapOf(
            "tasks" to TASK, "task list" to TASK, "to-do list" to TASK, "todo list" to TASK, "to do list" to TASK,
            "calendar" to EVENT, "events" to EVENT, "notes" to NOTE,
        ),
    ),
    titleLeads = listOf("called", "named", "titled", "about", "to", "for", "that", "of"),
    descriptionMarkers = listOf(
        "with description", "with the description", "with a description", "with details", "with the details",
        "the description is", "and the description is", "saying", "that says",
    ),
    descriptionFillers = listOf("is", "of", "that"),
    datePrepositions = listOf("on", "for", "by", "due"),
    next = listOf("next"),
    nextAfterWeekday = emptyList(),
    thisWeek = listOf("this", "coming"),
    relativeDays = mapOf(
        "today" to RelativeDay(0), "tonight" to RelativeDay(0, NIGHT), "this morning" to RelativeDay(0, MORNING),
        "this afternoon" to RelativeDay(0, AFTERNOON), "this evening" to RelativeDay(0, AFTERNOON),
        "tomorrow" to RelativeDay(1), "day after tomorrow" to RelativeDay(2), "the day after tomorrow" to RelativeDay(2),
    ),
    notDateAfter = emptyList(),
    weekdayLeads = emptyList(),
    dayLeads = listOf("the"),
    plainDays = false,
    ofMonth = listOf("of"),
    yearLeads = emptyList(),
    dayFirst = false,
    // Not "sat" and "sun": they're words too, as in "a sun hat".
    weekdays = mapOf(
        "monday" to DayOfWeek.MONDAY, "mon" to DayOfWeek.MONDAY,
        "tuesday" to DayOfWeek.TUESDAY, "tue" to DayOfWeek.TUESDAY, "tues" to DayOfWeek.TUESDAY,
        "wednesday" to DayOfWeek.WEDNESDAY, "wed" to DayOfWeek.WEDNESDAY,
        "thursday" to DayOfWeek.THURSDAY, "thu" to DayOfWeek.THURSDAY, "thur" to DayOfWeek.THURSDAY,
        "thurs" to DayOfWeek.THURSDAY,
        "friday" to DayOfWeek.FRIDAY, "fri" to DayOfWeek.FRIDAY,
        "saturday" to DayOfWeek.SATURDAY,
        "sunday" to DayOfWeek.SUNDAY,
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
    dayWords = ENGLISH_ORDINALS,
    ordinalSuffixes = listOf("st", "nd", "rd", "th"),
    timePrepositions = listOf("at", "at around", "at about", "around"),
    hourWords = numbers("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve"),
    minuteJoins = emptyMap(),
    minuteWords = emptyMap(),
    oClock = listOf("o'clock", "oclock"),
    dayParts = ENGLISH_DAY_PARTS + mapOf("am" to MORNING, "pm" to AFTERNOON),
    datePeriods = ENGLISH_DAY_PARTS + mapOf(
        "morning" to MORNING, "afternoon" to AFTERNOON, "evening" to AFTERNOON, "night" to NIGHT,
    ),
    noon = listOf("noon", "midday"),
    midnight = listOf("midnight"),
    weekdayMismatch = { said, chosen ->
        val name = { day: DayOfWeek -> day.getDisplayName(TextStyle.FULL, Locale.ENGLISH) }
        val month = chosen.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        "You said ${name(said)}, but $month ${chosen.dayOfMonth} is a ${name(chosen.dayOfWeek)}. Check the date."
    },
)

private val SPANISH: Locale = Locale.forLanguageTag("es")

private val SPANISH_NUMBERS = numbers(
    "uno", "dos", "tres", "cuatro", "cinco", "seis", "siete", "ocho", "nueve", "diez", "once", "doce", "trece",
    "catorce", "quince", "dieciséis", "diecisiete", "dieciocho", "diecinueve", "veinte", "veintiuno", "veintidós",
    "veintitrés", "veinticuatro", "veinticinco", "veintiséis", "veintisiete", "veintiocho", "veintinueve", "treinta",
)

private val SPANISH_DAY_PARTS = mapOf(
    "de la mañana" to MORNING, "por la mañana" to MORNING, "en la mañana" to MORNING, "a la mañana" to MORNING,
    "de la madrugada" to MORNING, "en la madrugada" to MORNING, "de madrugada" to MORNING,
    "de la tarde" to AFTERNOON, "por la tarde" to AFTERNOON, "en la tarde" to AFTERNOON, "a la tarde" to AFTERNOON,
    "de la noche" to NIGHT, "por la noche" to NIGHT, "en la noche" to NIGHT, "a la noche" to NIGHT,
)

private val SPANISH_LIST_NOUNS = mapOf(
    "tareas" to TASK, "lista de tareas" to TASK, "pendientes" to TASK, "lista de pendientes" to TASK,
    "calendario" to EVENT, "agenda" to EVENT, "eventos" to EVENT, "notas" to NOTE,
)

/** Spanish (#738): "Crea un evento el sábado 12, viaje de campamento". */
val SpanishVoiceWords = VoiceWords(
    language = "es",
    fillers = listOf(
        "oye multi", "hey multi", "ok multi", "okey multi", "hola multi", "por favor", "porfa", "porfavor",
        "ok", "okey", "vale", "me puedes", "me podrías", "puedes", "podrías", "quiero", "quisiera", "necesito",
        "me gustaría", "vamos a",
    ),
    trailingFillers = listOf("por favor", "porfa", "porfavor"),
    verbs = listOf(
        "crea", "crear", "créame", "cree", "añade", "añadir", "añádeme", "añada", "agrega", "agregar", "agrégame",
        "agregue", "pon", "poner", "ponme", "ponga", "apunta", "apuntar", "apúntame", "apunte", "anota", "anotar",
        "anótame", "anote", "haz", "hacer", "hazme", "haga", "escribe", "escribir", "escríbeme", "escriba", "toma",
        "tomar", "tome", "guarda", "guardar", "guárdame", "guarde", "abre", "abrir", "abra", "mete", "meter",
        "registra", "registrar", "nuevo", "nueva",
    ),
    articles = listOf("un", "una", "el", "la", "nuevo", "nueva", "mi", "otro", "otra"),
    targets = mapOf("evento" to EVENT, "tarea" to TASK, "pendiente" to TASK, "nota" to NOTE),
    eventVerbs = listOf("programa", "programar", "prográmame", "programe", "agenda", "agendar", "agéndame", "agende"),
    lists = listPhrases(listOf("a", "en", "para"), listOf("mi", "mis", "la", "el", "las", "los"), SPANISH_LIST_NOUNS) +
        listPhrases(listOf("al"), listOf(""), SPANISH_LIST_NOUNS),
    // Not "llamado" and "llamada": they're words too, as in "una llamada con Ana".
    titleLeads = listOf(
        "que se llama", "que se llame", "titulado", "titulada", "con el título", "con el nombre", "con título",
        "sobre", "acerca de", "para", "de", "que",
    ),
    descriptionMarkers = listOf(
        "con descripción", "con la descripción", "con una descripción", "con detalles", "con los detalles",
        "la descripción es", "y la descripción es", "diciendo", "que diga", "que dice",
    ),
    descriptionFillers = listOf("es", "de", "que"),
    datePrepositions = listOf("para", "antes", "del", "hasta", "de"),
    next = listOf("próximo", "próxima", "siguiente"),
    nextAfterWeekday = listOf("que viene", "próximo", "próxima", "siguiente"),
    thisWeek = listOf("este", "esta"),
    relativeDays = mapOf(
        "hoy" to RelativeDay(0), "esta mañana" to RelativeDay(0, MORNING), "esta tarde" to RelativeDay(0, AFTERNOON),
        "esta noche" to RelativeDay(0, NIGHT), "mañana" to RelativeDay(1), "pasado mañana" to RelativeDay(2),
    ),
    notDateAfter = listOf("la", "las"),
    weekdayLeads = listOf("el", "día"),
    dayLeads = listOf("el", "día"),
    plainDays = true,
    ofMonth = listOf("de", "del"),
    yearLeads = listOf("de", "del"),
    dayFirst = true,
    weekdays = mapOf(
        "lunes" to DayOfWeek.MONDAY, "martes" to DayOfWeek.TUESDAY, "miércoles" to DayOfWeek.WEDNESDAY,
        "jueves" to DayOfWeek.THURSDAY, "viernes" to DayOfWeek.FRIDAY, "sábado" to DayOfWeek.SATURDAY,
        "domingo" to DayOfWeek.SUNDAY,
    ),
    months = mapOf(
        "enero" to Month.JANUARY, "febrero" to Month.FEBRUARY, "marzo" to Month.MARCH, "abril" to Month.APRIL,
        "mayo" to Month.MAY, "junio" to Month.JUNE, "julio" to Month.JULY, "agosto" to Month.AUGUST,
        "septiembre" to Month.SEPTEMBER, "setiembre" to Month.SEPTEMBER, "octubre" to Month.OCTOBER,
        "noviembre" to Month.NOVEMBER, "diciembre" to Month.DECEMBER,
    ),
    dayWords = SPANISH_NUMBERS + mapOf("treinta y uno" to 31, "primero" to 1),
    ordinalSuffixes = listOf("º", "ro", "er"),
    timePrepositions = listOf(
        "a las", "a la", "sobre las", "sobre la", "hacia las", "como a las", "a eso de las", "para las", "para la",
    ),
    hourWords = numbers("una", "dos", "tres", "cuatro", "cinco", "seis", "siete", "ocho", "nueve", "diez", "once", "doce") +
        ("uno" to 1),
    minuteJoins = mapOf("y" to 1, "menos" to -1),
    minuteWords = SPANISH_NUMBERS + mapOf("media" to 30, "cuarto" to 15),
    oClock = listOf("en punto", "horas", "hrs", "h"),
    dayParts = SPANISH_DAY_PARTS + mapOf("am" to MORNING, "pm" to AFTERNOON),
    datePeriods = SPANISH_DAY_PARTS,
    noon = listOf("mediodía", "medio día", "al mediodía", "al medio día", "a mediodía", "a medio día"),
    midnight = listOf("medianoche", "a medianoche"),
    weekdayMismatch = { said, chosen ->
        val name = { day: DayOfWeek -> day.getDisplayName(TextStyle.FULL, SPANISH) }
        val month = chosen.month.getDisplayName(TextStyle.FULL, SPANISH)
        "Dijiste ${name(said)}, pero el ${chosen.dayOfMonth} de $month es ${name(chosen.dayOfWeek)}. Revisa la fecha."
    },
)

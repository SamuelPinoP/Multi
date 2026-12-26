package com.example.multi.ui.search

import androidx.compose.runtime.Immutable
import com.example.multi.Event
import com.example.multi.Note
import com.example.multi.Project
import com.example.multi.Task
import com.example.multi.WeeklyGoal
import com.example.multi.completedDays
import com.example.multi.data.FoundNotes
import com.example.multi.data.SearchWords
import com.example.multi.ui.calendar.dayToShow
import com.example.multi.ui.calendar.repeatText
import com.example.multi.ui.goals.daysDoneDescription
import com.example.multi.ui.notes.editedLabel
import com.example.multi.ui.notes.fileUri
import com.example.multi.ui.notes.noteTitle
import com.example.multi.ui.tasks.dueChipLabel
import com.example.multi.ui.tasks.spokenList
import com.example.multi.ui.tasks.taskDescription
import com.example.multi.ui.tasks.taskSections
import com.example.multi.util.BY_START_TIME
import com.example.multi.util.formatDate
import com.example.multi.weekNumber
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

/*
 * What Search (#765) shows of the items it found, as plain code the tests can
 * run: their order, the part of their text with the words, and what they say.
 */

/** The kinds of items Search finds, in the order it lists them. */
enum class SearchKind(val title: String) {
    TASKS("Tasks"),
    EVENTS("Events"),
    NOTES("Notes"),
    GOALS("Goals"),
}

/** How many items of each kind Search lists, until "Show all". */
const val FEW_RESULTS = 5

/** An item that Search found, with what its row shows and what opening it takes. */
@Immutable
sealed interface SearchResult {
    val id: Long
    val title: String

    /** The part of the item's text with the words that [title] doesn't have, or null when it has them all. */
    val excerpt: String?
}

data class TaskResult(val task: Task, val project: Project?, override val excerpt: String?) : SearchResult {
    override val id: Long get() = task.id
    override val title: String get() = task.title
}

data class EventResult(val event: Event, override val excerpt: String?) : SearchResult {
    override val id: Long get() = event.id
    override val title: String get() = event.title
}

/**
 * @property edited when the note's title or text last changed.
 * @property fileUri the imported file that the note is, or null when it's a note like any other.
 */
data class NoteResult(
    override val id: Long,
    override val title: String,
    val edited: Long,
    val isAudio: Boolean,
    val fileUri: String?,
    override val excerpt: String?,
) : SearchResult

/**
 * @property description why the goal matters.
 * @property daysDone how many days of this week it was done.
 */
data class GoalResult(
    val goal: WeeklyGoal,
    val description: String,
    val daysDone: Int,
    override val excerpt: String?,
) : SearchResult {
    override val id: Long get() = goal.id
    override val title: String get() = goal.header
}

/**
 * The items of one [kind] that Search found.
 *
 * @property results the ones listed: the first few, or all of them.
 * @property count how many there are, listed or not.
 * @property failed whether they couldn't be read.
 */
@Immutable
data class SearchGroup(val kind: SearchKind, val results: List<SearchResult>, val count: Int, val failed: Boolean = false)

/** The [tasks] found, up to [limit]: those with the [words] in their title first, and each part in the task list's order. */
internal fun taskGroup(tasks: List<Task>, projects: List<Project>, words: SearchWords, today: LocalDate, limit: Int): SearchGroup {
    val projectsByUuid = projects.associateBy { it.uuid }
    val ordered = taskSections(tasks, today).flatMap { it.tasks }.titlesFirst(words) { it.title }
    return SearchGroup(
        kind = SearchKind.TASKS,
        results = ordered.take(limit).map { task ->
            TaskResult(task, task.projectUuid?.let(projectsByUuid::get), excerpt(task.description, words, task.title))
        },
        count = ordered.size,
    )
}

/**
 * The [events] found, up to [limit]: those with the [words] in their title
 * first. In each part, the ones to come are first and then the past ones, the
 * nearest to [today] first in both, and then the ones without a day. Those on
 * one day go by their start time, after the ones that last all of it.
 */
internal fun eventGroup(events: List<Event>, words: SearchWords, today: LocalDate, limit: Int): SearchGroup {
    val ordered = events.map { event -> event to dayToShow(event, from = today)?.let { ChronoUnit.DAYS.between(today, it) } }
        .sortedWith(
            compareBy<Pair<Event, Long?>>(
                { (_, days) -> if (days == null) 2 else if (days < 0) 1 else 0 },
                { (_, days) -> abs(days ?: 0) },
            ).thenBy(BY_START_TIME) { (event, _) -> event }.thenBy { (event, _) -> event.id },
        )
        .map { (event, _) -> event }
        .titlesFirst(words) { it.title }
    return SearchGroup(
        kind = SearchKind.EVENTS,
        // Its address is in its row already.
        results = ordered.take(limit).map { EventResult(it, excerpt(it.description, words, it.title, it.address)) },
        count = ordered.size,
    )
}

/** The notes [found], in the order they were read. */
internal fun noteGroup(found: FoundNotes, words: SearchWords): SearchGroup =
    SearchGroup(kind = SearchKind.NOTES, results = found.notes.map { noteResult(it, words) }, count = found.count)

private fun noteResult(note: Note, words: SearchWords): NoteResult {
    val title = noteTitle(note.header, note.content, isAudio = note.audioFile != null)
    // Without a title of its own, the note's first line is its title: what comes after it says more.
    val rest = if (note.header.isBlank()) note.content.substringAfter(title) else note.content
    return NoteResult(
        id = note.id,
        title = title,
        edited = note.updatedAt,
        isAudio = note.audioFile != null,
        fileUri = note.fileUri,
        excerpt = excerpt(rest, words, title) ?: excerpt(note.content, words, title),
    )
}

/**
 * The goals among [goals] with all the [words] in their name or in why they
 * matter, their [description], up to [limit]: the ones with them in their name first.
 */
internal fun goalGroup(
    goals: List<WeeklyGoal>,
    description: (Long) -> String,
    words: SearchWords,
    today: LocalDate,
    limit: Int,
): SearchGroup {
    val week = weekNumber(today)
    val found = goals.map { it to description(it.id) }
        .filter { (goal, why) -> words.areIn(goal.header, why) }
        .titlesFirst(words) { (goal, _) -> goal.header }
    return SearchGroup(
        kind = SearchKind.GOALS,
        results = found.take(limit).map { (goal, why) ->
            GoalResult(goal, why, daysDone = if (goal.weekNumber == week) goal.completedDays else 0, excerpt(why, words, goal.header))
        },
        count = found.size,
    )
}

/** These items, those with every one of the [words] in their [title] first, and otherwise in the order they were. */
private fun <T> List<T>.titlesFirst(words: SearchWords, title: (T) -> String): List<T> = sortedByDescending { words.areIn(title(it)) }

/**
 * The part of [text] with the first of the [words] that the row doesn't show
 * in [shown], such as the title: on one line, with "…" where it's cut. It's
 * null when the row shows them all.
 */
internal fun excerpt(text: String, words: SearchWords, vararg shown: String?): String? {
    val seen = shown.map { it.orEmpty().take(SHOWN_LENGTH) }
    val whole = text.trim()
    val found = words.words
        .filter { word -> seen.none { it.contains(word, ignoreCase = true) } }
        .map { whole.indexOf(it, ignoreCase = true) }
        .filter { it >= 0 }
        .minOrNull() ?: return null
    val start = excerptStart(whole, found)
    var end = (start + EXCERPT_LENGTH).coerceAtMost(whole.length)
    if (end < whole.length && whole[end].isLowSurrogate()) end--
    val part = whole.substring(start, end).trim().replace(SPACES, " ")
    return (if (start > 0) "…" else "") + part + (if (end < whole.length) "…" else "")
}

/** Where the excerpt with the word [found] in [text] starts: at a word a little before it, so the line says what it's about. */
private fun excerptStart(text: String, found: Int): Int {
    if (found <= EXCERPT_BEFORE) return 0
    val earliest = found - EXCERPT_BEFORE
    val space = (earliest until found).firstOrNull { text[it].isWhitespace() }
    return when {
        space != null -> space + 1
        // In the middle of something long, such as a link, but never of one character.
        text[earliest].isLowSurrogate() -> earliest + 1
        else -> earliest
    }
}

/** About as much of a title as the two lines of its row show: a word after that isn't seen there. */
private const val SHOWN_LENGTH = 80
private const val EXCERPT_LENGTH = 160
private const val EXCERPT_BEFORE = 32
private val SPACES = Regex("""\s+""")

/** "12 results", "1 result" or "No results". */
internal fun resultsCount(count: Int): String = when (count) {
    0 -> "No results"
    1 -> "1 result"
    else -> "$count results"
}

/**
 * The line over the results: how many there are, and which kinds couldn't be
 * searched. It's empty until there's a word to look for.
 */
internal fun resultsSummary(state: SearchUiState): String = summary(state, resultsCount(state.count)).joinToString(" · ")

/**
 * What TalkBack says for [resultsSummary]: "12 results for milk". With the
 * words, it's another text each time they change, so TalkBack says it also when
 * there are as many results as before.
 */
internal fun spokenSummary(state: SearchUiState): String =
    summary(state, "${resultsCount(state.count)} for ${state.words}").joinToString(". ")

private fun summary(state: SearchUiState, count: String): List<String> {
    if (state.words.isEmpty) return emptyList()
    val failed = spokenList(state.failed.map { it.title.lowercase() })?.let { "Couldn't search your $it" }
    return listOfNotNull(count.takeIf { state.count > 0 || failed == null }, failed)
}

/**
 * The line under a result's title: an event's day, or how it repeats, and its
 * address; when a note was edited, and whether it's a recording or a file; or
 * how many days of this week a goal was done. A task's has colors (`TaskDetails`).
 */
internal fun resultDetails(result: SearchResult, today: LocalDate, now: Long, locale: Locale = Locale.getDefault()): String = when (result) {
    is TaskResult -> null
    is EventResult -> listOfNotNull(
        repeatText(result.event) ?: dayToShow(result.event, from = today)?.let { dueChipLabel(it, today, locale) } ?: "No date",
        result.event.address?.takeIf { it.isNotBlank() },
    )
    is NoteResult -> listOfNotNull(
        result.edited.takeIf { it > 0 }?.let { editedLabel(it, now, locale = locale) },
        "Voice note".takeIf { result.isAudio },
        "File".takeIf { result.fileUri != null },
    )
    is GoalResult -> listOf(daysDoneDescription(result.daysDone, result.goal.frequency))
}.orEmpty().joinToString(" · ")

/**
 * What TalkBack says for a result, such as "Dentist, tomorrow, at 2 Elm St",
 * or "Groceries, edited yesterday. Milk, eggs and bread".
 */
internal fun resultDescription(result: SearchResult, today: LocalDate, now: Long, locale: Locale = Locale.getDefault()): String {
    val row = when (result) {
        is TaskResult -> taskDescription(result.task, today, locale, project = result.project?.name)
        is EventResult -> listOfNotNull(
            result.title,
            spokenDay(result.event, today, locale),
            result.event.address?.takeIf { it.isNotBlank() }?.let { "at $it" },
        ).joinToString(", ")
        is NoteResult -> listOfNotNull(
            result.title,
            "voice note".takeIf { result.isAudio },
            "file".takeIf { result.fileUri != null },
            result.edited.takeIf { it > 0 }?.let { editedLabel(it, now, locale = locale).replaceFirstChar(Char::lowercase) },
        ).joinToString(", ")
        is GoalResult -> "${result.title}, ${daysDoneDescription(result.daysDone, result.goal.frequency)}"
    }
    return listOfNotNull(row, result.excerpt?.trim('…')).joinToString(". ")
}

/** When [event] is: "every Monday", "tomorrow", "Wednesday, December 9" or "no date". */
private fun spokenDay(event: Event, today: LocalDate, locale: Locale): String {
    repeatText(event)?.let { return it.replaceFirstChar { letter -> letter.lowercase(locale) } }
    val day = dayToShow(event, from = today) ?: return "no date"
    return when (ChronoUnit.DAYS.between(today, day)) {
        -1L -> "yesterday"
        0L -> "today"
        1L -> "tomorrow"
        else -> formatDate(day, today, "EEEE, MMMM d", locale)
    }
}

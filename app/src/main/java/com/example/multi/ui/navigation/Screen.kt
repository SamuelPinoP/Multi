package com.example.multi.ui.navigation

import android.net.Uri
import android.os.Bundle
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavType
import androidx.navigation.navArgument
import com.example.multi.data.chats.isChatId
import com.example.multi.ui.calendar.CalendarView
import com.example.multi.ui.tasks.TaskDraft
import com.example.multi.ui.tasks.TaskStat
import com.example.multi.ui.trash.TrashKind
import com.example.multi.ui.voice.EventPrefill
import java.time.LocalDate
import java.time.LocalTime

/**
 * A screen of the app and what it opens with: a destination of [MultiApp]'s
 * navigation graph, with typed arguments.
 *
 * Arguments are IDs and the few words a new item starts with, never a saved
 * item's contents: the screen reads those from its repository.
 */
sealed interface Screen {

    /** This screen's route, with its arguments filled in. */
    val route: String

    data object Home : Screen {
        override val route = "home"
    }

    /** Search (#765), which opens over the screen that has its button, in the same section. */
    data object Search : Screen {
        override val route = "search"
    }

    data object Notes : Screen {
        override val route = "notes"
    }

    /** The editor with the saved note [id]. */
    data class Note(val id: Long) : Screen {
        override val route = "note/$id"
    }

    /** The editor with a new note, which starts with [title] and [text]. */
    data class NewNote(val title: String = "", val text: String = "") : Screen {
        override val route = filled("new-note", TITLE to title, DESCRIPTION to text)
    }

    /** The editor with note [id] from the trash, which can only be read. */
    data class TrashedNote(val id: Long) : Screen {
        override val route = "trashed-note/$id"
    }

    /**
     * The recording page (#737). A voice note made there starts with what was
     * [said] to the AI bar before (#905), and goes to the note [noteId], or
     * becomes one of its own.
     */
    data class AudioNote(val said: String = "", val noteId: Long? = null) : Screen {
        override val route = filled("audio-note", SAID to said, NOTE_ID to noteId)
    }

    /**
     * The task list. A [newTask], such as one understood from a spoken request,
     * opens in the task sheet over the screen in front instead (#758), with its
     * title, description, due date and date note. A [stat] lists only the
     * tasks that number on Home counts (#760), and a [projectUuid] only that
     * project's, which the menu opens until projects have a page (#926).
     */
    data class Tasks(val newTask: TaskDraft? = null, val stat: TaskStat? = null, val projectUuid: String? = null) : Screen {
        override val route = filled(
            "tasks",
            CREATE to true.takeIf { newTask != null },
            TITLE to newTask?.title,
            DESCRIPTION to newTask?.description,
            DATE to newTask?.dueDate,
            DATE_NOTE to newTask?.dateNote,
            STAT to stat?.name,
            PROJECT_ID to projectUuid,
        )
    }

    data object Projects : Screen {
        override val route = "projects"
    }

    /** The chats of the person's projects on AI Multi (#858), in the menu. */
    data object Chats : Screen {
        override val route = "chats"
    }

    /** The chat of the project with this ID, which is its `uuid` on the phone. */
    data class Chat(val projectId: String) : Screen {
        override val route = "chat/$projectId"
    }

    /**
     * The calendar (#761): its agenda, its month or its goals, as [view] says,
     * or else the one the person used last. It opens on [day], such as a
     * reminder's, instead of today; with event [eventId] open; or with the
     * sheet for a new event filled in from [newEvent].
     */
    data class Calendar(
        val view: CalendarView? = null,
        val day: LocalDate? = null,
        val eventId: Long? = null,
        val newEvent: EventPrefill? = null,
    ) : Screen {
        override val route = filled(
            "calendar",
            VIEW to view?.name,
            DAY to day,
            EVENT_ID to eventId,
            CREATE to true.takeIf { newEvent != null },
            TITLE to newEvent?.title,
            DESCRIPTION to newEvent?.description,
            DATE to newEvent?.date,
            TIME to newEvent?.reminder?.toSecondOfDay(),
            START_TIME to newEvent?.startTime?.toSecondOfDay(),
            DATE_NOTE to newEvent?.dateNote,
        )
    }

    /** Weekly Goals. It starts with goal [goalId] open. */
    data class WeeklyGoals(val goalId: Long? = null) : Screen {
        override val route = filled("goals", GOAL_ID to goalId)
    }

    /** The past weeks' goals. */
    data object Record : Screen {
        override val route = "record"
    }

    /** Signing in to AI Multi, and out (#740), opened from Settings. */
    data object Account : Screen {
        override val route = "account"
    }

    /** What is on the phone but not in the account (#908), opened from Settings and the AI Multi page. */
    data object OnlyHere : Screen {
        override val route = "only-here"
    }

    /** The AI page (#766): the chat with AI Multi's assistant. */
    data object Assistant : Screen {
        override val route = "assistant"
    }

    /** The Trash (#764): the deleted notes, events and tasks, or only those of one [kind] at first. */
    data class Trash(val kind: TrashKind? = null) : Screen {
        override val route = filled("trash", KIND to kind?.name)
    }

    /** The menu's Settings: the theme, AI Multi and what version this is. */
    data object Settings : Screen {
        override val route = "settings"
    }
}

private const val NOTE_ID = "noteId"
private const val PROJECT_ID = "projectId"
private const val EVENT_ID = "eventId"
private const val GOAL_ID = "goalId"
private const val CREATE = "create"
private const val TITLE = "title"
private const val DESCRIPTION = "description"
private const val DATE = "date"
private const val TIME = "time"
private const val START_TIME = "startTime"
private const val DATE_NOTE = "dateNote"
private const val STAT = "stat"
private const val VIEW = "view"
private const val DAY = "day"
private const val KIND = "kind"
private const val SAID = "said"

/** [path] with the [arguments] that have a value. */
private fun filled(path: String, vararg arguments: Pair<String, Any?>): String {
    val given = arguments.filter { (_, value) -> value != null && value != "" }
    if (given.isEmpty()) return path
    return given.joinToString(separator = "&", prefix = "$path?") { (name, value) -> "$name=${Uri.encode(value.toString())}" }
}

/**
 * A kind of [Screen] in the navigation graph: the [pattern] its routes have,
 * its typed [arguments], and how to [read] the screen back from them.
 */
internal class ScreenType(
    private val path: String,
    val arguments: List<NamedNavArgument> = emptyList(),
    val read: (Bundle) -> Screen,
) {
    val pattern: String = path + arguments
        .filter { "{${it.name}}" !in path }
        .joinToString(separator = "&") { "${it.name}={${it.name}}" }
        .let { if (it.isEmpty()) "" else "?$it" }

    /** The screen of this kind at [route], which is a path without arguments after it, or null if it isn't one. */
    fun at(route: String): Screen? {
        val names = path.split('/')
        val values = route.split('/')
        if (names.size != values.size) return null
        val found = Bundle()
        names.zip(values).forEach { (name, value) ->
            when {
                // What a path has in it is an ID: a project's is text, and the others are numbers.
                name == "{$PROJECT_ID}" -> found.putString(PROJECT_ID, value.takeIf(::isChatId) ?: return null)
                name.startsWith('{') -> found.putLong(name.trim('{', '}'), value.toLongOrNull() ?: return null)
                name != value -> return null
            }
        }
        return read(found)
    }
}

private fun id(name: String) = navArgument(name) { type = NavType.LongType }

private fun optionalId(name: String) = navArgument(name) {
    type = NavType.LongType
    defaultValue = NONE
}

private fun flag(name: String) = navArgument(name) {
    type = NavType.BoolType
    defaultValue = false
}

private fun text(name: String) = navArgument(name) {
    type = NavType.StringType
    nullable = true
    defaultValue = null
}

private const val NONE = -1L

private fun Bundle.idOrNull(name: String): Long? = getLong(name, NONE).takeIf { it != NONE }

private fun Bundle.date(name: String = DATE): LocalDate? = getString(name)?.let(LocalDate::parse)

/** Every screen of the app, by kind: what [MultiApp]'s navigation graph is made of. */
internal object ScreenTypes {
    val home = ScreenType("home") { Screen.Home }
    val search = ScreenType("search") { Screen.Search }
    val notes = ScreenType("notes") { Screen.Notes }
    val note = ScreenType("note/{$NOTE_ID}", listOf(id(NOTE_ID))) { Screen.Note(it.getLong(NOTE_ID)) }
    val newNote = ScreenType("new-note", listOf(text(TITLE), text(DESCRIPTION))) {
        Screen.NewNote(it.getString(TITLE).orEmpty(), it.getString(DESCRIPTION).orEmpty())
    }
    val trashedNote = ScreenType("trashed-note/{$NOTE_ID}", listOf(id(NOTE_ID))) { Screen.TrashedNote(it.getLong(NOTE_ID)) }
    val audioNote = ScreenType("audio-note", listOf(text(SAID), optionalId(NOTE_ID))) {
        Screen.AudioNote(it.getString(SAID).orEmpty(), it.idOrNull(NOTE_ID))
    }
    val tasks = ScreenType(
        "tasks",
        listOf(flag(CREATE), text(TITLE), text(DESCRIPTION), text(DATE), text(DATE_NOTE), text(STAT), text(PROJECT_ID)),
    ) {
        Screen.Tasks(
            newTask = if (!it.getBoolean(CREATE)) {
                null
            } else {
                TaskDraft(
                    title = it.getString(TITLE).orEmpty(),
                    description = it.getString(DESCRIPTION).orEmpty(),
                    dueDate = it.date(),
                    dateNote = it.getString(DATE_NOTE),
                )
            },
            stat = TaskStat.entries.firstOrNull { stat -> stat.name == it.getString(STAT) },
            projectUuid = it.getString(PROJECT_ID),
        )
    }
    val projects = ScreenType("projects") { Screen.Projects }
    val chats = ScreenType("chats") { Screen.Chats }
    val chat = ScreenType("chat/{$PROJECT_ID}", listOf(navArgument(PROJECT_ID) { type = NavType.StringType })) {
        Screen.Chat(it.getString(PROJECT_ID).orEmpty())
    }
    val calendar = ScreenType(
        "calendar",
        listOf(
            text(VIEW), text(DAY), optionalId(EVENT_ID), flag(CREATE), text(TITLE), text(DESCRIPTION), text(DATE),
            optionalId(TIME), optionalId(START_TIME), text(DATE_NOTE),
        ),
    ) {
        Screen.Calendar(
            view = CalendarView.entries.firstOrNull { view -> view.name == it.getString(VIEW) },
            day = it.date(DAY),
            eventId = it.idOrNull(EVENT_ID),
            newEvent = if (!it.getBoolean(CREATE)) {
                null
            } else {
                EventPrefill(
                    title = it.getString(TITLE).orEmpty(),
                    description = it.getString(DESCRIPTION).orEmpty(),
                    date = it.date(),
                    reminder = it.idOrNull(TIME)?.let(LocalTime::ofSecondOfDay),
                    dateNote = it.getString(DATE_NOTE),
                    startTime = it.idOrNull(START_TIME)?.let(LocalTime::ofSecondOfDay),
                )
            },
        )
    }
    val weeklyGoals = ScreenType("goals", listOf(optionalId(GOAL_ID))) { Screen.WeeklyGoals(it.idOrNull(GOAL_ID)) }
    val record = ScreenType("record") { Screen.Record }
    val account = ScreenType("account") { Screen.Account }
    val onlyHere = ScreenType("only-here") { Screen.OnlyHere }
    val assistant = ScreenType("assistant") { Screen.Assistant }
    val trash = ScreenType("trash", listOf(text(KIND))) {
        Screen.Trash(TrashKind.entries.firstOrNull { kind -> kind.name == it.getString(KIND) })
    }
    val settings = ScreenType("settings") { Screen.Settings }

    val all = listOf(
        home, search, notes, note, newNote, trashedNote, audioNote, tasks, projects, chats, chat, calendar,
        weeklyGoals, record, account, onlyHere, assistant, trash, settings,
    )

    /** The kind of [screen]. */
    fun of(screen: Screen): ScreenType = all.first { it.at(screen.route.substringBefore('?')) != null }
}

/** The screens that one Calendar (#761) and one Trash (#764) took the place of, for a phone that updates with one of them open. */
private val replaced = mapOf(
    "events" to Screen.Calendar(view = CalendarView.AGENDA),
    "calendar-menu" to Screen.Calendar(),
    "events-calendar" to Screen.Calendar(view = CalendarView.MONTH),
    "goals-calendar" to Screen.Calendar(view = CalendarView.GOALS),
    "note-trash" to Screen.Trash(),
    "event-trash" to Screen.Trash(),
)

/**
 * The screen at [route], a [Screen.route] without what comes after its `?`, or
 * null when the app has no such screen, as after an update that took it away.
 */
internal fun screenAt(route: String): Screen? = ScreenTypes.all.firstNotNullOfOrNull { it.at(route) } ?: replaced[route]

/** The screen this entry of the back stack shows. */
internal fun NavBackStackEntry.screen(): Screen {
    val type = ScreenTypes.all.first { it.pattern == destination.route }
    return type.read(arguments ?: Bundle.EMPTY)
}

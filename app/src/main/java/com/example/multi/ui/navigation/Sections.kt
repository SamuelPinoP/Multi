package com.example.multi.ui.navigation

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController

/**
 * A part of the app with a back stack of its own (#758). Home, Tasks,
 * Calendar and Projects are the tabs at the bottom, as on AI Multi (#897);
 * Notes, AI, Chats, Weekly Goals and Trash are only in the menu, and Settings
 * in the account sheet that it opens (#901). Those light no tab. Each starts
 * on its [root].
 *
 * @property label its name in the tabs and the menu, which is the web's.
 */
enum class Section(val root: Screen, val label: String, val isTab: Boolean = false) {
    HOME(Screen.Home, "Home", isTab = true),
    TASKS(Screen.Tasks(), "Tasks", isTab = true),
    CALENDAR(Screen.Calendar(), "Calendar", isTab = true),
    PROJECTS(Screen.Projects, "Projects", isTab = true),
    NOTES(Screen.Notes, "Notes"),
    AI(Screen.Assistant, "AI"),
    CHATS(Screen.Chats, "Chats"),
    WEEKLY_GOALS(Screen.WeeklyGoals(), "Goals"),
    TRASH(Screen.Trash(), "Trash"),
    SETTINGS(Screen.Settings, "Settings"),
    ;

    /** The pattern of [root]'s destination in the navigation graph. */
    internal val pattern: String get() = ScreenTypes.of(root).pattern

    companion object {
        /** The tabs, in their order at the bottom of the screen. */
        val tabs: List<Section> = entries.filter { it.isTab }
    }
}

/**
 * The section that [this] screen opens in when it's asked for from outside
 * the section in front: by a link, by Home, or when the app reopens without a
 * section kept for it. Inside a section, a screen opens over the one in front.
 */
fun Screen.section(): Section = when (this) {
    Screen.Home, Screen.Search -> Section.HOME
    is Screen.Tasks -> Section.TASKS
    Screen.Assistant -> Section.AI
    Screen.Projects -> Section.PROJECTS
    Screen.Chats, is Screen.Chat -> Section.CHATS
    Screen.Notes, is Screen.Note, is Screen.NewNote, is Screen.AudioNote -> Section.NOTES
    is Screen.Trash, is Screen.TrashedNote -> Section.TRASH
    is Screen.Calendar -> Section.CALENDAR
    is Screen.WeeklyGoals, Screen.Record -> Section.WEEKLY_GOALS
    Screen.Settings, Screen.Account, Screen.OnlyHere -> Section.SETTINGS
}

/**
 * Whether [this] screen is [section]'s first one, opened with something to
 * show: the Calendar tab's one page, on a reminder's day or with a new event.
 * It takes that screen's place, instead of opening over it.
 */
private fun Screen.isFirstOf(section: Section): Boolean =
    this == section.root || (section == Section.CALENDAR && this is Screen.Calendar)

/** Whether [this] screen in front shows what [asked] would: there's only one recording, whatever its page opened with (#905). */
private fun Screen?.shows(asked: Screen): Boolean = this == asked || (this is Screen.AudioNote && asked is Screen.AudioNote)

/** Whether [entry] is Home. */
internal fun isHome(entry: NavBackStackEntry?): Boolean = entry?.destination?.route == Section.HOME.pattern

/**
 * Whether [entry] is Search or the AI Multi page, which the top bar opens over
 * the screen in front, or what that page opens in its place. Over Home, any
 * other screen is the first one of its section.
 */
internal fun opensOverHome(entry: NavBackStackEntry): Boolean =
    entry.screen() in setOf(Screen.Search, Screen.Account, Screen.OnlyHere)

/**
 * Whether [entry], the screen in front of [controller], is the first screen of
 * its section, or Home: those show the menu's ☰ instead of ←.
 */
internal fun isTopLevel(entry: NavBackStackEntry, controller: NavController): Boolean = isHome(entry) ||
    (controller.currentBackStackEntry?.id == entry.id && isHome(controller.previousBackStackEntry) && !opensOverHome(entry))

/**
 * Moves between the [Section]s, in [controller]'s one back stack (#758). It
 * always starts with Home, followed by the screens of the section in front:
 * while that is Home, only Search and what opens from it (#765), or the AI
 * Multi page (#895). The screens of the other sections wait apart: the
 * navigation library saves them, with their state and ViewModels, and brings
 * them back when their section opens again, scrolled where they were.
 *
 * Back pops the screens of the section in front, then goes to Home, then
 * leaves the app.
 *
 * @param section holds the section in front, so that it can be saved with
 *   [controller]'s screens and come back with them.
 */
class Sections(
    private val controller: NavController,
    private val section: MutableState<Section> = mutableStateOf(Section.HOME),
) {
    init {
        // Home shows no section's screens: Back from a section's first screen gets there, too.
        controller.addOnDestinationChangedListener { _, destination, _ ->
            if (destination.route == Section.HOME.pattern) section.value = Section.HOME
        }
    }

    /** The section in front. Reading it in a composable redraws that when it changes. */
    val current: Section get() = section.value

    /**
     * Opens [section], as its tab or its item in the menu does, with the
     * screens it had when the person left it, or its first one. When it is
     * the section in front already, goes back to its first screen.
     *
     * @return true when [section]'s first screen was in front already, so
     *   that screen goes back to its top.
     */
    fun open(section: Section): Boolean {
        if (section == current) return !popToFirst()
        switchTo(section)
        return false
    }

    /**
     * Shows [screen] in its [section][Screen.section], as a link from outside
     * the app does: over the screens that section has, unless it is the
     * screen in front already. A section's first screen closes the ones over
     * it instead, and the calendar with something to show is a new first one.
     */
    fun show(screen: Screen) {
        val section = screen.section()
        if (section != current) switchTo(section)
        if (screen == section.root) {
            popToFirst()
        } else if (screen.isFirstOf(section)) {
            controller.navigate(screen.route) { popUpTo(Section.HOME.pattern) }
        } else if (!controller.currentBackStackEntry?.screen().shows(screen)) {
            controller.navigate(screen.route)
        }
    }

    /**
     * Opens [screen] in [section] over Home, as the app does when it starts.
     * A screen kept as Home's, such as a note opened from Search, opens in its own section.
     */
    fun start(screen: Screen, section: Section) {
        val shown = if (section == Section.HOME && screen != Section.HOME.root) screen.section() else section
        this.section.value = shown
        if (shown != Section.HOME && !screen.isFirstOf(shown)) controller.navigate(shown.root.route)
        if (screen != Section.HOME.root) controller.navigate(screen.route)
    }

    /**
     * Puts [section] in front. The screens of the one that was there are kept
     * for when it opens again, unless it was Home, which keeps none.
     *
     * The section changes first: whoever watches the screen in front, such as
     * what the app keeps for reopening it, can see it before this goes on.
     */
    private fun switchTo(section: Section) {
        val keep = current != Section.HOME
        this.section.value = section
        if (section == Section.HOME) {
            controller.popBackStack(Section.HOME.pattern, inclusive = false, saveState = keep)
        } else {
            controller.navigate(section.root.route) {
                popUpTo(Section.HOME.pattern) { saveState = keep }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    /**
     * Closes the screens over the first one of the section in front.
     *
     * @return whether there were any.
     */
    private fun popToFirst(): Boolean {
        var popped = false
        while (controller.currentBackStackEntry?.let { isTopLevel(it, controller) } == false) {
            if (!controller.popBackStack()) break
            popped = true
        }
        return popped
    }
}

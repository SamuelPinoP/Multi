package com.example.multi.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.createGraph
import com.example.multi.AccountDestination
import com.example.multi.AudioNoteDestination
import com.example.multi.CalendarDestination
import com.example.multi.CalendarMenuDestination
import com.example.multi.EventTrashDestination
import com.example.multi.EventsDestination
import com.example.multi.HomeDestination
import com.example.multi.KizCalendarDestination
import com.example.multi.NoteEditorDestination
import com.example.multi.NoteTrashDestination
import com.example.multi.NotesDestination
import com.example.multi.ProjectsDestination
import com.example.multi.RecordDestination
import com.example.multi.TasksDestination
import com.example.multi.WeeklyGoalsCalendarDestination
import com.example.multi.WeeklyGoalsDestination
import com.example.multi.ui.theme.MultiMotion
import com.example.multi.util.LastVisitedPreferences
import kotlinx.coroutines.flow.Flow

/**
 * The whole app: every [Screen], in one navigation graph that starts on the
 * home screen.
 *
 * @param first the screen to open on ([MainViewModel.firstScreen]), with the
 *   home screen below it, so Back goes there. An app that Android brings back,
 *   or whose activity it makes again, still has its screens and stays on them.
 * @param links the screens asked for from outside while the app is open.
 */
@Composable
fun MultiApp(first: Screen, links: Flow<Screen>) {
    val context = LocalContext.current
    val controller = rememberNavController()
    // Saved with the controller's screens, as false: only an app that has none yet opens the first one.
    val isNew = rememberSaveable(saver = Saver<Boolean, Boolean>(save = { false }, restore = { it })) { true }
    val viewModelStoreOwner = checkNotNull(LocalViewModelStoreOwner.current)
    val graph = remember(controller) {
        controller.createGraph(startDestination = ScreenTypes.home.pattern) { screens(controller) }.also { graph ->
            // Set here, before NavHost does it, so the app's first frame is already the first screen.
            controller.setViewModelStore(viewModelStoreOwner.viewModelStore)
            controller.graph = graph
            if (isNew) controller.openLink(first)
        }
    }
    LaunchedEffect(controller) {
        links.collect { controller.openLink(it) }
    }
    LaunchedEffect(controller) {
        controller.currentBackStackEntryFlow.collect { LastVisitedPreferences.setLastVisited(context, it.screen()) }
    }
    NavHost(
        navController = controller,
        graph = graph,
        enterTransition = { comeIn(from = 1) },
        exitTransition = { stayBelow(to = -1) },
        popEnterTransition = { comeBack(from = -1) },
        popExitTransition = { goOut(to = 1) },
    )
}

private fun NavGraphBuilder.screens(controller: NavHostController) {
    screen(ScreenTypes.home, controller) { _, navigator -> HomeDestination(navigator) }

    screen(ScreenTypes.notes, controller) { _, navigator -> NotesDestination(navigator) }
    screen(ScreenTypes.noteTrash, controller) { _, navigator -> NoteTrashDestination(navigator) }
    screen(ScreenTypes.note, controller) { screen, navigator -> NoteEditorDestination(screen, navigator) }
    screen(ScreenTypes.newNote, controller) { screen, navigator -> NoteEditorDestination(screen, navigator) }
    screen(ScreenTypes.trashedNote, controller) { screen, navigator -> NoteEditorDestination(screen, navigator) }
    screen(ScreenTypes.audioNote, controller) { _, navigator -> AudioNoteDestination(navigator) }

    screen(ScreenTypes.tasks, controller) { screen, navigator -> TasksDestination(screen as Screen.Tasks, navigator) }
    screen(ScreenTypes.projects, controller) { _, navigator -> ProjectsDestination(navigator) }

    screen(ScreenTypes.events, controller) { screen, navigator -> EventsDestination(screen as Screen.Events, navigator) }
    screen(ScreenTypes.eventTrash, controller) { _, navigator -> EventTrashDestination(navigator) }
    screen(ScreenTypes.calendarMenu, controller) { _, navigator -> CalendarMenuDestination(navigator) }
    screen(ScreenTypes.calendar, controller) { _, navigator -> CalendarDestination(navigator) }
    screen(ScreenTypes.eventsCalendar, controller) { _, navigator -> KizCalendarDestination(navigator) }

    screen(ScreenTypes.weeklyGoals, controller) { screen, navigator ->
        WeeklyGoalsDestination(screen as Screen.WeeklyGoals, navigator)
    }
    screen(ScreenTypes.goalsCalendar, controller) { _, navigator -> WeeklyGoalsCalendarDestination(navigator) }
    screen(ScreenTypes.record, controller) { _, _ -> RecordDestination() }

    screen(ScreenTypes.account, controller) { _, navigator -> AccountDestination(navigator) }
}

/** Adds the screens of one [type]. Each one's ViewModels live as long as it's in the back stack. */
private fun NavGraphBuilder.screen(
    type: ScreenType,
    controller: NavHostController,
    content: @Composable (Screen, Navigator) -> Unit,
) {
    composable(route = type.pattern, arguments = type.arguments) { entry ->
        val context = LocalContext.current
        content(
            remember(entry) { entry.screen() },
            remember(controller, entry) { Navigator(controller, entry) { LastVisitedPreferences.setLastVisited(context, it) } },
        )
    }
}

// Screens move as Android's own activities do: the new one slides in a little from the side while it
// appears, over the old one, and Back takes it away the same way.

private typealias ScreenChange = AnimatedContentTransitionScope<NavBackStackEntry>

private const val SLIDE_FRACTION = 10

private fun ScreenChange.comeIn(from: Int): EnterTransition =
    slideInHorizontally(tween(MultiMotion.DurationMedium, easing = MultiMotion.EasingEmphasized)) { from * it / SLIDE_FRACTION } +
        fadeIn(tween(MultiMotion.DurationFast))

private fun ScreenChange.stayBelow(to: Int): ExitTransition =
    slideOutHorizontally(tween(MultiMotion.DurationMedium, easing = MultiMotion.EasingEmphasized)) { to * it / SLIDE_FRACTION }

private fun ScreenChange.comeBack(from: Int): EnterTransition =
    slideInHorizontally(tween(MultiMotion.DurationMedium, easing = MultiMotion.EasingEmphasized)) { from * it / SLIDE_FRACTION }

private fun ScreenChange.goOut(to: Int): ExitTransition =
    slideOutHorizontally(tween(MultiMotion.DurationMedium, easing = MultiMotion.EasingEmphasized)) { to * it / SLIDE_FRACTION } +
        fadeOut(tween(MultiMotion.DurationFast))

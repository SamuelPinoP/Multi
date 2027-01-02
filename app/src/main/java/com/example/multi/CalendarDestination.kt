package com.example.multi

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.calendar.CalendarActions
import com.example.multi.ui.calendar.CalendarScreen
import com.example.multi.ui.calendar.CalendarView
import com.example.multi.ui.calendar.CalendarViewModel
import com.example.multi.ui.components.Message
import com.example.multi.ui.components.MessageKind
import com.example.multi.ui.components.Messages
import com.example.multi.ui.events.EventEditorHost
import com.example.multi.ui.events.EventEditorViewModel
import com.example.multi.ui.goals.GoalsCalendarUiState
import com.example.multi.ui.goals.GoalsCalendarViewModel
import com.example.multi.ui.navigation.LocalPageChrome
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.ScrollsToTopOnReselect
import com.example.multi.ui.navigation.ShellViewModel
import com.example.multi.ui.tasks.TasksViewModel
import com.example.multi.util.LastCalendarPreferences
import kotlinx.coroutines.flow.drop

/**
 * The Calendar tab (#761): the agenda, the month and the goals done, with the
 * event sheet over them. It only renders: [CalendarViewModel] owns the page,
 * [EventEditorViewModel] the sheet, and the app's one [TasksViewModel] opens a
 * task in its sheet and checks one off. [screen] says what it opens with; what
 * the sheet and the tasks tell the person shows in the shell's [messages].
 */
@Composable
fun CalendarDestination(
    screen: Screen.Calendar,
    navigator: Navigator,
    tasks: TasksViewModel,
    shell: ShellViewModel,
    messages: Messages,
) {
    val context = LocalContext.current
    val viewModel: CalendarViewModel = viewModel(
        factory = CalendarViewModel.factory(
            context = context,
            showsTasks = shell.calendarTasks,
            // A day or an event is on the agenda. A new event opens over the view the person used last.
            startView = screen.view
                ?: CalendarView.AGENDA.takeIf { screen.day != null || screen.eventId != null }
                ?: LastCalendarPreferences.getLastView(context)
                ?: CalendarView.AGENDA,
            startDay = screen.day,
        ),
    )
    val editor: EventEditorViewModel = viewModel(
        factory = EventEditorViewModel.factory(
            events = ServiceLocator.provideEventsRepository(context),
            notes = ServiceLocator.provideNotesRepository(context),
            reminders = ServiceLocator.provideEventReminders(context),
            drafts = ServiceLocator.provideDraftStore(context),
        ),
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    // Once: after that, the sheet that was open comes back.
    var opened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        viewModel.shown()
        when {
            opened -> editor.reopen()
            screen.newEvent != null -> editor.newEvent(screen.newEvent, day = state.selected)
            screen.eventId != null -> editor.openEvent(screen.eventId) { viewModel.showDayOf(it) }
            screen.day != null || screen.view != null -> editor.leaveClosed()
            else -> editor.reopen()
        }
        opened = true
    }
    // The tab opens on the view that was on screen last.
    LaunchedEffect(state.view) { LastCalendarPreferences.setLastView(context, state.view) }
    state.errorMessage?.let { message ->
        LaunchedEffect(message) {
            viewModel.consumeError()
            messages.say(Message(message, kind = MessageKind.ERROR))
        }
    }

    val actions = remember(viewModel, editor, tasks, navigator) {
        CalendarActions(
            onShowView = { viewModel.show(it) },
            onSelectDay = { viewModel.select(it) },
            onNewEvent = { editor.newEvent(viewModel.uiState.value.selected) },
            onOpenEvent = { editor.openEvent(it) },
            onOpenTask = { tasks.openTask(it) },
            onToggleDone = { tasks.toggleDone(it) },
            onShowLaterDays = { viewModel.showLaterDays() },
            onOpenGoals = { goalId -> navigator.open(Screen.WeeklyGoals(goalId)) },
        )
    }

    // Each view keeps its own place.
    val listStates = CalendarView.entries.associateWith { rememberLazyListState() }
    val listState = listStates.getValue(state.view)
    ScrollsToTopOnReselect(listState)
    // A day selected from further down, as when an event was moved there, shows from the top.
    LaunchedEffect(listState) {
        snapshotFlow { state.selected }.drop(1).collect {
            if (listState.firstVisibleItemIndex > CALENDAR_ITEM) listState.scrollToItem(0)
        }
    }

    val goals = if (state.view == CalendarView.GOALS) goalsDone(messages) else null
    SegmentPage(
        title = "Calendar",
        onBack = navigator::back,
        showsTitle = false,
        isLoading = state.isLoading || goals?.isLoading == true,
    ) {
        CalendarScreen(
            state = state,
            range = viewModel.range,
            actions = actions,
            listState = listState,
            goals = goals ?: GoalsCalendarUiState(),
            showsTitle = LocalPageChrome.current.isTopLevel,
        )
    }
    EventEditorHost(
        viewModel = editor,
        today = state.today,
        noteTitles = state.noteTitles,
        messages = messages,
        onMoved = { viewModel.showDayOf(it) },
        onOpenNote = { navigator.open(Screen.Note(it)) },
    )
}

/** Where the week or the month is in the page's list, under the title and the views. */
private const val CALENDAR_ITEM = 1

/** The goals done each day. Their ViewModel starts the new week when it's made, so that's only once the Goals view shows. */
@Composable
private fun goalsDone(messages: Messages): GoalsCalendarUiState {
    val context = LocalContext.current
    val viewModel: GoalsCalendarViewModel = viewModel(
        factory = GoalsCalendarViewModel.factory(ServiceLocator.provideWeeklyGoalsRepository(context)),
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    state.errorMessage?.let { message ->
        LaunchedEffect(message) {
            viewModel.consumeError()
            messages.say(Message(message, kind = MessageKind.ERROR))
        }
    }
    return state
}

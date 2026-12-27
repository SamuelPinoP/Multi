package com.example.multi

import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.components.collectTyped
import com.example.multi.ui.home.HomeActions
import com.example.multi.ui.home.HomeMessage
import com.example.multi.ui.home.HomeScreen
import com.example.multi.ui.home.HomeViewModel
import com.example.multi.ui.navigation.LocalPageChrome
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.ScrollsToTopOnReselect
import com.example.multi.ui.navigation.Section
import com.example.multi.ui.planner.PlannerSuggestion
import com.example.multi.ui.tasks.TasksViewModel
import com.example.multi.util.SignInOfferPreferences
import kotlinx.coroutines.launch

/**
 * The Home tab: today at a glance (#760). It only renders: [HomeViewModel]
 * reads the events, tasks, notes, chats and goals, and the app's one
 * [TasksViewModel] opens a task in its sheet, starts one (#904) and checks one
 * off, with its Undo on the shell's [snackbars]. An event opens on the Calendar
 * tab (#826), and a note or a chat in its own section.
 */
@Composable
fun HomeDestination(
    navigator: Navigator,
    tasks: TasksViewModel,
    snackbars: SnackbarHostState,
) {
    val context = LocalContext.current
    val viewModel: HomeViewModel = viewModel(
        factory = HomeViewModel.factory(
            tasks = ServiceLocator.provideTasksRepository(context),
            events = ServiceLocator.provideEventsRepository(context),
            notes = ServiceLocator.provideNotesRepository(context),
            chats = ServiceLocator.provideProjectChats(context),
            goals = ServiceLocator.provideWeeklyGoalsRepository(context),
            goalsPreferences = ServiceLocator.provideWeeklyGoalsPreferences(context),
            drafts = ServiceLocator.provideDraftStore(context),
            account = ServiceLocator.provideAiMultiAccount(context),
            isCardPutAway = { SignInOfferPreferences.isCardPutAway(context) },
            keepCardPutAway = { SignInOfferPreferences.setCardPutAway(context) },
        ),
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val quickAddText by viewModel.quickAddText.collectTyped()
    // Each time Home shows: the day and the goals' order may have changed meanwhile.
    LaunchedEffect(Unit) { viewModel.shown() }
    val scrollState = rememberScrollState()
    ScrollsToTopOnReselect(scrollState)

    val scope = rememberCoroutineScope()
    uiState.message?.let { message ->
        LaunchedEffect(message) {
            viewModel.consumeMessage()
            // Shown apart from this effect, so the next message doesn't cut its action short.
            scope.launch {
                snackbars.currentSnackbarData?.dismiss()
                when (message) {
                    is HomeMessage.Added -> {
                        val result = snackbars.showSnackbar("Task added", "Edit", duration = SnackbarDuration.Short)
                        if (result == SnackbarResult.ActionPerformed) tasks.openTask(message.task)
                    }
                    is HomeMessage.Error -> snackbars.showSnackbar(message.text)
                }
            }
        }
    }

    val openAccount = LocalPageChrome.current.openAccount
    val actions = remember(viewModel, tasks, navigator, openAccount) {
        HomeActions(
            onType = { viewModel.typeQuickAdd(it) },
            onAdd = { viewModel.addQuickTask() },
            onPickDate = { viewModel.pickQuickAddDate(it) },
            onPickPriority = { viewModel.pickQuickAddPriority(it) },
            onOpenStat = { navigator.go(Screen.Tasks(stat = it)) },
            onOpenTasks = { navigator.open(Section.TASKS) },
            onOpenTask = { tasks.openTask(it) },
            onToggleDone = { tasks.toggleDone(it) },
            onOpenGoals = { navigator.open(Section.WEEKLY_GOALS) },
            onOpenEvent = { navigator.go(Screen.Calendar(eventId = it.id)) },
            onOpenCalendar = { navigator.open(Section.CALENDAR) },
            onSuggested = { suggestion ->
                when (suggestion) {
                    is PlannerSuggestion.OfTask -> tasks.start(suggestion.task)
                    is PlannerSuggestion.OfNote -> navigator.go(Screen.Note(suggestion.noteId))
                    is PlannerSuggestion.OfProject -> navigator.open(Section.PROJECTS)
                    is PlannerSuggestion.OfChat -> navigator.go(Screen.Chat(suggestion.projectId))
                }
            },
            onSignIn = openAccount,
            onNotNow = { viewModel.putCardAway() },
        )
    }

    SegmentPage(title = "Home", onBack = navigator::back, showsTitle = false, isLoading = uiState.isLoading) {
        HomeScreen(state = uiState, quickAddText = quickAddText, actions = actions, scrollState = scrollState)
    }
}

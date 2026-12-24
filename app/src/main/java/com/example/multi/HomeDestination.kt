package com.example.multi

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.components.collectTyped
import com.example.multi.ui.home.HomeActions
import com.example.multi.ui.home.HomeMessage
import com.example.multi.ui.home.HomeScreen
import com.example.multi.ui.home.HomeViewModel
import com.example.multi.ui.navigation.LeaveEffect
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.ScrollsToTopOnReselect
import com.example.multi.ui.navigation.Section
import com.example.multi.ui.tasks.TasksViewModel
import com.example.multi.ui.voice.DictationViewModel
import com.example.multi.ui.voice.ListeningPanel
import com.example.multi.ui.voice.MicrophoneButton
import com.example.multi.ui.voice.SpokenRequests
import com.example.multi.ui.voice.VoiceCommands
import kotlinx.coroutines.launch

/**
 * The Home tab: today at a glance (#760). It only renders: [HomeViewModel]
 * reads the events, tasks and goals, and the app's one [TasksViewModel] opens a
 * task in its sheet and checks one off, with its Undo on the shell's
 * [snackbars]. An event opens on the Calendar tab (#826).
 * Its microphone takes a spoken request, such as "Create an event on Saturday
 * the 12th", to AI Multi's assistant when the phone is connected ([spoken],
 * #744), or turns it into the editor of what it asks for, filled in (#738),
 * with [say] telling why when the assistant couldn't take it.
 */
@Composable
fun HomeDestination(
    navigator: Navigator,
    tasks: TasksViewModel,
    snackbars: SnackbarHostState,
    spoken: SpokenRequests? = null,
    say: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val viewModel: HomeViewModel = viewModel(
        factory = HomeViewModel.factory(
            tasks = ServiceLocator.provideTasksRepository(context),
            events = ServiceLocator.provideEventsRepository(context),
            goals = ServiceLocator.provideWeeklyGoalsRepository(context),
            goalsPreferences = ServiceLocator.provideWeeklyGoalsPreferences(context),
            drafts = ServiceLocator.provideDraftStore(context),
        ),
    )
    val dictation: DictationViewModel = viewModel(
        factory = DictationViewModel.factory(ServiceLocator.provideSpeechToText(context)),
    )
    val voice = dictation.takeIf { it.available }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val quickAddText by viewModel.quickAddText.collectTyped()
    // Each time Home shows: the day, the greeting and the goals' order may have changed meanwhile.
    LaunchedEffect(Unit) { viewModel.shown() }
    // What was said before leaving opens its editor when Home is back.
    LeaveEffect { dictation.stop() }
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

    val actions = remember(viewModel, tasks, navigator) {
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
        )
    }

    SegmentPage(
        title = "Home",
        onBack = navigator::back,
        showsTitle = false,
        actions = { if (voice != null) MicrophoneButton(voice, label = "Say what to create") },
    ) {
        Box(Modifier.fillMaxSize()) {
            HomeScreen(state = uiState, quickAddText = quickAddText, actions = actions, scrollState = scrollState)
            if (voice != null) {
                VoiceCommands(voice, onOpen = { navigator.go(it) }, spoken = spoken, say = say)
                ListeningPanel(
                    dictation = voice,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
}

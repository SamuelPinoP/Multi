package com.example.multi

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.home.HomeViewModel
import com.example.multi.ui.navigation.LeaveEffect
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.theme.LegacyMultiTheme
import com.example.multi.ui.voice.DictationViewModel

/** The home screen: the [MedallionScreen], which opens the app's sections. */
@Composable
fun HomeDestination(navigator: Navigator) {
    val context = LocalContext.current
    // Also drops what has been in the notes, events and tasks trash for over 30 days.
    val viewModel: HomeViewModel = viewModel(
        factory = HomeViewModel.factory(
            notesRepository = ServiceLocator.provideNotesRepository(context),
            eventsRepository = ServiceLocator.provideEventsRepository(context),
            weeklyGoalsRepository = ServiceLocator.provideWeeklyGoalsRepository(context),
            tasksRepository = ServiceLocator.provideTasksRepository(context),
        ),
    )
    // Spoken requests, such as "Create an event on Saturday the 12th" (#738).
    val dictation: DictationViewModel = viewModel(
        factory = DictationViewModel.factory(ServiceLocator.provideSpeechToText(context)),
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    // What was said before leaving opens its editor when Home is back.
    LeaveEffect { dictation.stop() }

    LegacyMultiTheme(darkTheme = ThemePreferences.isDarkTheme(context)) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets.safeDrawing,
        ) { innerPadding ->
            Box(modifier = Modifier.padding(innerPadding)) {
                MedallionScreen(
                    uiState = uiState,
                    lastOpenedNote = viewModel::lastOpenedNote,
                    onOpen = navigator::open,
                    dictation = dictation.takeIf { it.available },
                    offersAccount = ServiceLocator.provideAiMultiAccount(context) != null,
                )
            }
        }
    }
}

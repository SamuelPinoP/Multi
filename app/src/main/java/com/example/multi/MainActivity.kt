package com.example.multi

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.activity.viewModels
import androidx.compose.material.Scaffold
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.home.HomeViewModel
import com.example.multi.ui.theme.LegacyMultiTheme
import com.example.multi.ui.voice.DictationViewModel

/**
 * Main entry point of the application.
 *
 * Hosts the [MedallionScreen] which provides navigation to the various
 * feature segments.
 */

class MainActivity : ComponentActivity() {
    // Also drops what has been in the notes, events and tasks trash for over 30 days.
    private val viewModel: HomeViewModel by viewModels {
        HomeViewModel.factory(
            notesRepository = ServiceLocator.provideNotesRepository(this),
            eventsRepository = ServiceLocator.provideEventsRepository(this),
            weeklyGoalsRepository = ServiceLocator.provideWeeklyGoalsRepository(this),
            tasksRepository = ServiceLocator.provideTasksRepository(this),
        )
    }

    // Spoken requests, such as "Create an event on Saturday the 12th" (#738).
    private val dictation: DictationViewModel by viewModels {
        DictationViewModel.factory(ServiceLocator.provideSpeechToText(this))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scheduleDailyActivityReminder(this)
        enableEdgeToEdge()
        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            LegacyMultiTheme(darkTheme = ThemePreferences.isDarkTheme(this)) {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    contentWindowInsets = WindowInsets.safeDrawing
                ) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding)) {
                        MedallionScreen(
                            uiState = uiState,
                            lastOpenedNote = viewModel::lastOpenedNote,
                            dictation = dictation.takeIf { it.available },
                        )
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // What was said before leaving opens its editor when Home is back.
        dictation.stop()
    }

    companion object {
        const val EXTRA_SKIP_LAST_VISITED = "extra_skip_last_visited"
    }
}

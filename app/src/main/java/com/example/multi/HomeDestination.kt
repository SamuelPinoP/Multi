package com.example.multi

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.components.MultiCard
import com.example.multi.ui.home.HomeUiState
import com.example.multi.ui.home.HomeViewModel
import com.example.multi.ui.home.eventsLine
import com.example.multi.ui.home.goalsLine
import com.example.multi.ui.home.greeting
import com.example.multi.ui.home.notesLine
import com.example.multi.ui.navigation.LeaveEffect
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.ScrollsToTopOnReselect
import com.example.multi.ui.navigation.Section
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.voice.DictationViewModel
import com.example.multi.ui.voice.ListeningPanel
import com.example.multi.ui.voice.MicrophoneButton
import com.example.multi.ui.voice.VoiceCommands
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The Home tab (#758): the day, a greeting, and the events, this week's goals
 * and the notes, each of which opens its own section. Its microphone turns a
 * spoken request, such as "Create an event on Saturday the 12th", into the
 * editor of what it asks for, filled in (#738). AI Multi's dashboard comes in
 * #760.
 */
@Composable
fun HomeDestination(navigator: Navigator) {
    val context = LocalContext.current
    val viewModel: HomeViewModel = viewModel(
        factory = HomeViewModel.factory(
            notesRepository = ServiceLocator.provideNotesRepository(context),
            eventsRepository = ServiceLocator.provideEventsRepository(context),
            weeklyGoalsRepository = ServiceLocator.provideWeeklyGoalsRepository(context),
        ),
    )
    val dictation: DictationViewModel = viewModel(
        factory = DictationViewModel.factory(ServiceLocator.provideSpeechToText(context)),
    )
    val voice = dictation.takeIf { it.available }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    // What was said before leaving opens its editor when Home is back.
    LeaveEffect { dictation.stop() }
    val scrollState = rememberScrollState()
    ScrollsToTopOnReselect(scrollState)

    SegmentPage(
        title = "Home",
        onBack = navigator::back,
        showsTitle = false,
        actions = { if (voice != null) MicrophoneButton(voice, label = "Say what to create") },
    ) {
        Box(Modifier.fillMaxSize()) {
            HomeScreen(
                uiState = uiState,
                scrollState = scrollState,
                onOpenEvents = { navigator.go(Screen.Events()) },
                onOpenGoals = { navigator.open(Section.WEEKLY_GOALS) },
                onOpenNotes = { navigator.open(Section.NOTES) },
            )
            if (voice != null) {
                VoiceCommands(voice, onOpen = { navigator.go(it) })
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

@Composable
private fun HomeScreen(
    uiState: HomeUiState,
    scrollState: ScrollState,
    onOpenEvents: () -> Unit,
    onOpenGoals: () -> Unit,
    onOpenNotes: () -> Unit,
) {
    val colors = MultiTheme.colors
    val now = remember { LocalDateTime.now() }
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp)),
    ) {
        Column {
            Text(
                text = DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.getDefault()).format(now),
                style = MultiTheme.typography.secondary,
                color = colors.muted,
            )
            Text(
                text = greeting(now.toLocalTime()),
                style = MultiTheme.typography.greeting,
                color = colors.ink,
                modifier = Modifier.semantics { heading() },
            )
        }
        Spacer(Modifier.height(4.dp))
        HomeCard(Icons.Outlined.CalendarMonth, "Events", eventsLine(uiState.events), onOpenEvents)
        HomeCard(Icons.Outlined.Flag, "Weekly Goals", goalsLine(uiState.goals), onOpenGoals)
        HomeCard(Icons.Outlined.Description, "Notes", notesLine(uiState.notesCount), onOpenNotes)
    }
}

/** A card that opens a section: its icon, its name, and a line on what it holds. */
@Composable
private fun HomeCard(icon: ImageVector, title: String, line: String, onClick: () -> Unit) {
    val colors = MultiTheme.colors
    MultiCard(contentPadding = PaddingValues(0.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Icon(icon, contentDescription = null, tint = colors.accent, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MultiTheme.typography.cardTitle, color = colors.ink)
                Text(line, style = MultiTheme.typography.secondary, color = colors.muted)
            }
            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = colors.muted)
        }
    }
}

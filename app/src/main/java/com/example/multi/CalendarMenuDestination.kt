package com.example.multi

import com.example.multi.di.ServiceLocator
import com.example.multi.ui.aibar.LocalAiBarSpace
import com.example.multi.ui.drafts.DraftsViewModel
import com.example.multi.ui.events.CreateEventViewModel
import com.example.multi.ui.events.NEW_EVENT_BOX
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.Screen
import com.example.multi.util.LastCalendarPreferences

/** The Calendar tab's first screen (#758): chooses the events, a calendar, or a day to add an event on. */
@Composable
fun CalendarMenuDestination(navigator: Navigator) {
    val context = LocalContext.current
    val createEventViewModel: CreateEventViewModel = viewModel(
        factory = CreateEventViewModel.factory(
            ServiceLocator.provideEventsRepository(context),
            ServiceLocator.provideEventReminders(context),
            ServiceLocator.provideDraftStore(context),
        ),
    )
    val drafts: DraftsViewModel = viewModel(
        factory = DraftsViewModel.factory(ServiceLocator.provideDraftStore(context), Screen.CalendarMenu.route),
    )
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        LastCalendarPreferences.setLastCalendar(context, Screen.CalendarMenu)
    }
    SegmentPage(title = "Calendar", onBack = navigator::back, drawsBehindAiBar = true) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            MaterialTheme.colorScheme.surface,
                            MaterialTheme.colorScheme.surfaceVariant
                        )
                    )
                )
                .padding(bottom = LocalAiBarSpace.current),
            contentAlignment = Alignment.Center
        ) {
            CalendarMenuScreen(createEventViewModel, drafts, onOpen = navigator::open)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarMenuScreen(createEventViewModel: CreateEventViewModel, drafts: DraftsViewModel, onOpen: (Screen) -> Unit) {
    var showPicker by rememberSaveable { mutableStateOf(false) }
    val pickerState = rememberDatePickerState()
    // The new-event form opens again if it was open when the person left (#757).
    var showCreateDialog by rememberSaveable { mutableStateOf(drafts.leftOpen == NEW_EVENT_BOX) }
    var createDate by rememberSaveable { mutableStateOf<String?>(null) }

    if (showPicker) {
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    showPicker = false
                    pickerState.selectedDateMillis?.let { millis ->
                        createDate = java.time.Instant.ofEpochMilli(millis)
                            .atZone(java.time.ZoneOffset.UTC)
                            .toLocalDate()
                            .toString()
                        showCreateDialog = true
                    }
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) { Text("Cancel") }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // The events list, which the medallion opened until the tabs (#758); Calendar's Agenda view in #761.
        MenuCardButton(
            label = "Events",
            icon = Icons.AutoMirrored.Filled.List,
            gradient = Brush.verticalGradient(
                listOf(
                    MaterialTheme.colorScheme.primaryContainer,
                    MaterialTheme.colorScheme.tertiaryContainer
                )
            ),
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            shape = RoundedCornerShape(topEnd = 32.dp, bottomStart = 32.dp),
            onClick = { onOpen(Screen.Events()) },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        )

        MenuCardButton(
            label = "Events in Calendar",
            icon = Icons.Default.Event,
            gradient = Brush.verticalGradient(
                listOf(
                    MaterialTheme.colorScheme.primaryContainer,
                    MaterialTheme.colorScheme.secondaryContainer
                )
            ),
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            shape = RoundedCornerShape(24.dp),
            onClick = { onOpen(Screen.EventsCalendar) },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        )

        MenuCardButton(
            label = "Weekly Goals View",
            icon = Icons.Default.Flag,
            gradient = Brush.verticalGradient(
                listOf(
                    MaterialTheme.colorScheme.secondaryContainer,
                    MaterialTheme.colorScheme.tertiaryContainer
                )
            ),
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            shape = CutCornerShape(16.dp),
            onClick = { onOpen(Screen.GoalsCalendar) },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        )

        MenuCardButton(
            label = "Calendar Display",
            icon = Icons.Default.CalendarMonth,
            gradient = Brush.verticalGradient(
                listOf(
                    MaterialTheme.colorScheme.tertiaryContainer,
                    MaterialTheme.colorScheme.primaryContainer
                )
            ),
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            shape = RoundedCornerShape(topStart = 32.dp, bottomEnd = 32.dp),
            onClick = { showPicker = true },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        )
    }

    if (showCreateDialog) {
        CreateEventDialog(
            viewModel = createEventViewModel,
            drafts = drafts,
            onDismiss = { showCreateDialog = false },
            onCreated = { _: Event -> showCreateDialog = false },
            initialDate = createDate
        )
    }
}

@Composable
private fun MenuCardButton(
    label: String,
    icon: ImageVector,
    gradient: Brush,
    contentColor: Color,
    shape: Shape,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    ElevatedCard(
        onClick = onClick,
        shape = shape,
        colors = CardDefaults.elevatedCardColors(containerColor = Color.Transparent),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(gradient)
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(48.dp), tint = contentColor)
                Spacer(modifier = Modifier.height(8.dp))
                Text(label, style = MaterialTheme.typography.titleMedium, color = contentColor)
            }
        }
    }
}


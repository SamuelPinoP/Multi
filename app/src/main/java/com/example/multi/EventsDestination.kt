package com.example.multi

import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.drafts.DraftsViewModel
import com.example.multi.ui.events.CreateEventViewModel
import com.example.multi.ui.events.NEW_EVENT_BOX
import com.example.multi.ui.events.eventBox
import com.example.multi.ui.events.eventIdOf
import com.example.multi.ui.events.EventsMessage
import com.example.multi.ui.events.EventsUiState
import com.example.multi.ui.events.EventsViewModel
import com.example.multi.util.openAddressInMaps
import com.example.multi.util.showModernToast
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.voice.EventPrefill
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.Screen
import java.util.Calendar

/** The list of events. It starts with what [screen] asks for: an event's dialog, or the new-event form filled in. */
@Composable
fun EventsDestination(screen: Screen.Events, navigator: Navigator) {
    val context = LocalContext.current
    val viewModel: EventsViewModel = viewModel(
        factory = EventsViewModel.factory(
            ServiceLocator.provideEventsRepository(context),
            ServiceLocator.provideNotesRepository(context),
            ServiceLocator.provideEventReminders(context),
        ),
    )
    val createEventViewModel: CreateEventViewModel = viewModel(
        factory = CreateEventViewModel.factory(
            ServiceLocator.provideEventsRepository(context),
            ServiceLocator.provideEventReminders(context),
            ServiceLocator.provideDraftStore(context),
        ),
    )
    val drafts: DraftsViewModel = viewModel(
        factory = DraftsViewModel.factory(ServiceLocator.provideDraftStore(context), Screen.Events().route),
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showAttachDialog by rememberSaveable { mutableStateOf(false) }
    uiState.message?.let { message ->
        LaunchedEffect(message) {
            context.showEventsMessage(message)
            viewModel.consumeMessage()
        }
    }
    uiState.noteToOpen?.let { note ->
        LaunchedEffect(note) {
            navigator.open(Screen.Note(note.id))
            viewModel.consumeNoteToOpen()
        }
    }
    SegmentPage(
        title = "Events",
        onBack = navigator::back,
        overflowItems = { onDismiss ->
            DropdownMenuItem(
                text = { Text("Attach Note") },
                onClick = {
                    onDismiss()
                    showAttachDialog = true
                }
            )
            DropdownMenuItem(
                text = { Text("Trash") },
                onClick = {
                    onDismiss()
                    navigator.open(Screen.EventTrash)
                }
            )
        },
    ) {
        EventsScreen(
            uiState = uiState,
            openEventId = screen.eventId,
            startWithCreate = screen.newEvent != null,
            voicePrefill = screen.newEvent,
            createEventViewModel = createEventViewModel,
            drafts = drafts,
            onOpen = navigator::open,
            onEdit = viewModel::edit,
            onMoveToTrash = viewModel::moveToTrash,
            onRemoveNotification = viewModel::removeNotification,
            onSetNotificationTime = viewModel::setNotificationTime,
        )
        if (showAttachDialog) {
            AttachNoteDialog(
                events = uiState.eventsWithoutNote,
                onDismiss = { showAttachDialog = false },
                onAttach = { event ->
                    showAttachDialog = false
                    viewModel.attachNote(event)
                }
            )
        }
    }
}

@Composable
private fun EventsScreen(
    uiState: EventsUiState,
    openEventId: Long?,
    startWithCreate: Boolean,
    voicePrefill: EventPrefill?,
    createEventViewModel: CreateEventViewModel,
    drafts: DraftsViewModel,
    onOpen: (Screen) -> Unit,
    onEdit: (event: Event, title: String, description: String, date: String?, address: String?) -> Unit,
    onMoveToTrash: (Event) -> Unit,
    onRemoveNotification: (Event) -> Unit,
    onSetNotificationTime: (event: Event, hour: Int, minute: Int) -> Unit,
) {
    val events = uiState.events
    val notes = uiState.attachedNotes
    val context = LocalContext.current
    var editingEventId by rememberSaveable { mutableStateOf<Long?>(null) }
    // What the screen was asked to show comes first; or else the box that was open when the person left it (#757).
    val leftOpen = drafts.leftOpen.takeIf { openEventId == null && !startWithCreate }
    var showCreateDialog by rememberSaveable { mutableStateOf(startWithCreate || leftOpen == NEW_EVENT_BOX) }
    // A spoken request fills in the first new-event form only.
    var prefillUsed by rememberSaveable { mutableStateOf(false) }
    var pendingOpenEventId by rememberSaveable { mutableStateOf(openEventId ?: leftOpen?.let(::eventIdOf)) }
    var pendingNotificationEvent by remember { mutableStateOf<Event?>(null) }
    // Open the event the screen was asked to show, once the events have loaded.
    LaunchedEffect(uiState.isLoading, pendingOpenEventId) {
        val id = pendingOpenEventId
        if (id != null && !uiState.isLoading) {
            if (events.any { it.id == id }) editingEventId = id else drafts.closed(eventBox(id))
            pendingOpenEventId = null
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsIndexed(events) { index, event ->
                val hasNotification = event.notificationEnabled && event.getFormattedNotificationTime() != null
                val accentColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                ElevatedCard(
                    elevation = CardDefaults.elevatedCardElevation(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (hasNotification) {
                                Modifier.border(
                                    width = 1.dp,
                                    color = accentColor,
                                    shape = MaterialTheme.shapes.medium
                                )
                            } else {
                                Modifier
                            }
                        )
                        .clickable { editingEventId = event.id }
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        val titleStyle = MaterialTheme.typography.titleMedium
                        val formattedTime = event.getFormattedNotificationTime()
                        var notificationMenuExpanded by remember(event.id) { mutableStateOf(false) }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${index + 1}. ${event.title}",
                                style = if (hasNotification) {
                                    titleStyle.copy(fontWeight = FontWeight.SemiBold)
                                } else {
                                    titleStyle
                                },
                                modifier = Modifier.weight(1f)
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (hasNotification) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
                                    )
                                }
                                Box {
                                    Icon(
                                        imageVector = if (hasNotification) {
                                            Icons.Filled.Notifications
                                        } else {
                                            Icons.Outlined.NotificationsNone
                                        },
                                        contentDescription = if (hasNotification) {
                                            "Notification enabled"
                                        } else {
                                            "Notification disabled"
                                        },
                                        tint = if (hasNotification) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clickable { notificationMenuExpanded = true }
                                    )
                                    DropdownMenu(
                                        expanded = notificationMenuExpanded,
                                        onDismissRequest = { notificationMenuExpanded = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Add notification") },
                                            enabled = !hasNotification,
                                            onClick = {
                                                notificationMenuExpanded = false
                                                if (!hasNotification) {
                                                    pendingNotificationEvent = event
                                                }
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Edit notification time") },
                                            enabled = hasNotification,
                                            onClick = {
                                                notificationMenuExpanded = false
                                                if (hasNotification) {
                                                    pendingNotificationEvent = event
                                                }
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Remove notification") },
                                            enabled = hasNotification,
                                            onClick = {
                                                notificationMenuExpanded = false
                                                if (hasNotification) {
                                                    onRemoveNotification(event)
                                                }
                                            }
                                        )
                                    }
                                }
                                formattedTime?.let {
                                    Text(
                                        text = it,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        if (event.description.isNotBlank()) {
                            Text(
                                text = event.description,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        event.date?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                        event.address?.takeIf { it.isNotBlank() }?.let { addr ->
                            Text(
                                text = addr,
                                color = MultiTheme.colors.accent,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier
                                    .padding(top = 4.dp)
                                    .clickable { openAddressInMaps(context, addr) }
                            )
                        }
                        notes[event.id]?.let { note ->
                            Text(
                                text = "Note attached",
                                color = MultiTheme.colors.success,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier
                                    .padding(top = 4.dp)
                                    .clickable { onOpen(Screen.Note(note.id)) }
                            )
                        }
                    }
                }
            }
        }

        pendingNotificationEvent?.let { event ->
            DisposableEffect(event) {
                val calendar = Calendar.getInstance()
                val initialHour = event.notificationHour ?: calendar.get(Calendar.HOUR_OF_DAY)
                val initialMinute = event.notificationMinute ?: calendar.get(Calendar.MINUTE)
                val dialog = TimePickerDialog(
                    context,
                    { _, selectedHour, selectedMinute ->
                        onSetNotificationTime(event, selectedHour, selectedMinute)
                    },
                    initialHour,
                    initialMinute,
                    true
                )
                dialog.setOnDismissListener { pendingNotificationEvent = null }
                dialog.show()
                // It's a window of the activity, not of this screen: without this, it would stay over the next screen.
                onDispose { dialog.dismiss() }
            }
        }

        if (uiState.isEmpty) {
            val composition by rememberLottieComposition(
                LottieCompositionSpec.RawRes(R.raw.events)
            )
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                LottieAnimation(
                    composition = composition,
                    iterations = LottieConstants.IterateForever,
                    modifier = Modifier.size(200.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "No events yet",
                    style = MaterialTheme.typography.bodyLarge.copy(
                        color = MultiTheme.colors.muted,
                        fontSize = 18.sp
                    )
                )
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 68.dp, start = 16.dp, end = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ExtendedFloatingActionButton(
                onClick = { showCreateDialog = true },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Add Event") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
            ExtendedFloatingActionButton(
                onClick = { onOpen(Screen.EventsCalendar) },
                icon = { Icon(Icons.Default.CalendarMonth, contentDescription = null) },
                text = { Text("Calendar") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        }

        val editingEvent = editingEventId?.let { id -> events.firstOrNull { it.id == id } }
        if (editingEvent != null) {
            EventDialog(
                initial = editingEvent,
                drafts = drafts,
                onDismiss = { editingEventId = null },
                onSave = { opened, title, desc, date, addr ->
                    editingEventId = null
                    onEdit(opened, title, desc, date, addr)
                },
                onDelete = {
                    editingEventId = null
                    onMoveToTrash(editingEvent)
                }
            )
        }

        if (showCreateDialog) {
            CreateEventDialog(
                viewModel = createEventViewModel,
                drafts = drafts,
                onDismiss = {
                    showCreateDialog = false
                    prefillUsed = true
                },
                onCreated = {
                    showCreateDialog = false
                    prefillUsed = true
                },
                prefill = voicePrefill.takeUnless { prefillUsed },
            )
        }
    }
}

@Composable
private fun AttachNoteDialog(
    events: List<Event>,
    onDismiss: () -> Unit,
    onAttach: (Event) -> Unit
) {
    var selectedIndex by remember { mutableIntStateOf(-1) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = { if (selectedIndex >= 0) onAttach(events[selectedIndex]) },
                enabled = selectedIndex >= 0
            ) { Text("OK") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
        text = {
            if (events.isEmpty()) {
                Text("No events available")
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 300.dp)
                ) {
                    itemsIndexed(events) { index, event ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedIndex = index }
                                .padding(vertical = 4.dp)
                        ) {
                            RadioButton(
                                selected = selectedIndex == index,
                                onClick = { selectedIndex = index }
                            )
                            Text(event.title, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        },
        title = { Text("Attach Note") }
    )
}

/** Shows what an [EventsMessage] says. The Events list and the events calendar share it. */
internal fun Context.showEventsMessage(message: EventsMessage) {
    when (message) {
        EventsMessage.NotificationScheduled -> showModernToast("Notification scheduled")
        EventsMessage.NotificationUpdated -> showModernToast("Notification time updated")
        EventsMessage.NotificationRemoved -> showModernToast("Notification removed")
        EventsMessage.NotificationFailed -> showModernToast("Failed to schedule notification")
        EventsMessage.ExactAlarmPermissionNeeded -> requestExactAlarmPermission()
        is EventsMessage.Error -> showModernToast(message.text)
    }
}

package com.example.multi

import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import androidx.activity.viewModels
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.events.CreateEventViewModel
import com.example.multi.ui.events.EventsMessage
import com.example.multi.ui.events.EventsUiState
import com.example.multi.ui.events.EventsViewModel
import com.example.multi.util.openAddressInMaps
import com.example.multi.util.showModernToast
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.voice.EventPrefill
import com.example.multi.ui.voice.removeVoiceExtras
import com.example.multi.ui.voice.voiceEventPrefill
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition
import java.util.Calendar

const val EXTRA_DATE = "extra_date"
const val EXTRA_EVENT_ID = "extra_event_id"
const val EXTRA_AUTO_CREATE_EVENT = "extra_auto_create_event"

/** Activity displaying the list of user events. */
class EventsActivity : SegmentActivity("Events") {
    override val hasOverflowMenu: Boolean get() = true

    private val viewModel: EventsViewModel by viewModels {
        EventsViewModel.factory(
            ServiceLocator.provideEventsRepository(this),
            ServiceLocator.provideNotesRepository(this),
            ServiceLocator.provideEventReminders(this),
        )
    }
    private val createEventViewModel: CreateEventViewModel by viewModels {
        CreateEventViewModel.factory(
            ServiceLocator.provideEventsRepository(this),
            ServiceLocator.provideEventReminders(this),
        )
    }
    private val showAttachDialogState = mutableStateOf(false)

    @Composable
    override fun SegmentContent() {
        val uiState by viewModel.uiState.collectAsStateWithLifecycle()
        val context = LocalContext.current
        val showAttachDialog by showAttachDialogState
        val openEventId = remember { intent.getLongExtra(EXTRA_EVENT_ID, -1L).takeIf { it >= 0 } }
        val startWithCreate = remember { intent.getBooleanExtra(EXTRA_AUTO_CREATE_EVENT, false) }
        val voicePrefill = remember { intent.voiceEventPrefill() }
        LaunchedEffect(Unit) { intent.removeExtra(EXTRA_EVENT_ID) }
        LaunchedEffect(Unit) { intent.removeExtra(EXTRA_AUTO_CREATE_EVENT) }
        LaunchedEffect(Unit) { intent.removeVoiceExtras() }
        uiState.message?.let { message ->
            LaunchedEffect(message) {
                context.showEventsMessage(message)
                viewModel.consumeMessage()
            }
        }
        uiState.noteToOpen?.let { note ->
            LaunchedEffect(note) {
                context.openAttachedNote(note)
                viewModel.consumeNoteToOpen()
            }
        }
        EventsScreen(
            uiState = uiState,
            openEventId = openEventId,
            startWithCreate = startWithCreate,
            voicePrefill = voicePrefill,
            createEventViewModel = createEventViewModel,
            onEdit = viewModel::edit,
            onMoveToTrash = viewModel::moveToTrash,
            onRemoveNotification = viewModel::removeNotification,
            onSetNotificationTime = viewModel::setNotificationTime,
        )
        if (showAttachDialog) {
            AttachNoteDialog(
                events = uiState.eventsWithoutNote,
                onDismiss = { showAttachDialogState.value = false },
                onAttach = { event ->
                    showAttachDialogState.value = false
                    viewModel.attachNote(event)
                }
            )
        }
    }

    @Composable
    override fun OverflowMenuItems(onDismiss: () -> Unit) {
        val context = LocalContext.current
        DropdownMenuItem(
            text = { Text("Attach Note") },
            onClick = {
                onDismiss()
                showAttachDialogState.value = true
            }
        )
        DropdownMenuItem(
            text = { Text("Trash") },
            onClick = {
                onDismiss()
                context.startActivity(android.content.Intent(context, EventTrashActivity::class.java))
            }
        )
    }
}

@Composable
private fun EventsScreen(
    uiState: EventsUiState,
    openEventId: Long?,
    startWithCreate: Boolean,
    voicePrefill: EventPrefill?,
    createEventViewModel: CreateEventViewModel,
    onEdit: (event: Event, title: String, description: String, date: String?, address: String?) -> Unit,
    onMoveToTrash: (Event) -> Unit,
    onRemoveNotification: (Event) -> Unit,
    onSetNotificationTime: (event: Event, hour: Int, minute: Int) -> Unit,
) {
    val events = uiState.events
    val notes = uiState.attachedNotes
    val context = LocalContext.current
    var editingEventId by remember { mutableStateOf<Long?>(null) }
    var showCreateDialog by remember { mutableStateOf(startWithCreate) }
    // A spoken request fills in the first new-event form only.
    var createPrefill by remember { mutableStateOf(voicePrefill) }
    var pendingOpenEventId by remember { mutableStateOf(openEventId) }
    var pendingNotificationEvent by remember { mutableStateOf<Event?>(null) }
    // Open the event the screen was asked to show, once the events have loaded.
    LaunchedEffect(uiState.isLoading, pendingOpenEventId) {
        val id = pendingOpenEventId
        if (id != null && !uiState.isLoading) {
            if (events.any { it.id == id }) editingEventId = id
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
                                    .clickable {
                                        val intent = Intent(context, NoteEditorActivity::class.java)
                                        intent.putExtra(EXTRA_NOTE_ID, note.id)
                                        intent.putExtra(EXTRA_NOTE_HEADER, note.header)
                                        intent.putExtra(EXTRA_NOTE_CONTENT, note.content)
                                        intent.putExtra(EXTRA_NOTE_CREATED, note.created)
                                        intent.putExtra(EXTRA_NOTE_SCROLL, note.scroll)
                                        intent.putExtra(EXTRA_NOTE_CURSOR, note.cursor)
                                        intent.putExtra(EXTRA_NOTE_ATTACHMENT_URI, note.attachmentUri)
                                        intent.putExtra(EXTRA_NOTE_AUDIO_FILE, note.audioFile)
                                        context.startActivity(intent)
                                    }
                            )
                        }
                    }
                }
            }
        }

        pendingNotificationEvent?.let { event ->
            LaunchedEffect(event) {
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
                onClick = {
                    context.startActivity(
                        android.content.Intent(context, KizCalendarActivity::class.java)
                    )
                },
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
                onDismiss = { editingEventId = null },
                onSave = { title, desc, date, addr ->
                    editingEventId = null
                    onEdit(editingEvent, title, desc, date, addr)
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
                onDismiss = {
                    showCreateDialog = false
                    createPrefill = null
                },
                onCreated = {
                    showCreateDialog = false
                    createPrefill = null
                },
                prefill = createPrefill,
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
    var selectedIndex by remember { mutableStateOf(-1) }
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

private fun Context.openAttachedNote(note: Note) {
    val intent = Intent(this, NoteEditorActivity::class.java)
    intent.putExtra(EXTRA_NOTE_ID, note.id)
    intent.putExtra(EXTRA_NOTE_HEADER, note.header)
    intent.putExtra(EXTRA_NOTE_CONTENT, note.content)
    intent.putExtra(EXTRA_NOTE_CREATED, note.created)
    intent.putExtra(EXTRA_NOTE_ATTACHMENT_URI, note.attachmentUri)
    intent.putExtra(EXTRA_NOTE_AUDIO_FILE, note.audioFile)
    startActivity(intent)
}

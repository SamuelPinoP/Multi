package com.example.multi.ui.events

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.multi.Event
import com.example.multi.ui.components.SwitchTrack
import com.example.multi.ui.tasks.EditorSheet
import com.example.multi.ui.tasks.LINE_BREAK
import com.example.multi.ui.tasks.OPEN_DELAY_MS
import com.example.multi.ui.tasks.PlainTextField
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.util.formatTime
import com.example.multi.util.openAddressInMaps
import com.example.multi.util.requestExactAlarmPermission
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * The event sheet over the calendar, while [viewModel] has one open, and what
 * it tells the person, in [snackbars], with Undo.
 *
 * @param noteTitles the titles of the notes that events have, by the event's ID.
 * @param onMoved shows the day of an event just saved, when it's new or on another day than before.
 * @param onOpenNote opens the note with this ID.
 */
@Composable
fun EventEditorHost(
    viewModel: EventEditorViewModel,
    today: LocalDate,
    noteTitles: Map<Long, String>,
    snackbars: SnackbarHostState,
    onMoved: (Event) -> Unit,
    onOpenNote: (Long) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    state.message?.let { message ->
        LaunchedEffect(message) {
            viewModel.consumeMessage()
            if (message is EventEditorMessage.Saved && message.isMoved) onMoved(message.event)
            if (message is EventEditorMessage.AlarmPermissionNeeded) return@LaunchedEffect context.requestExactAlarmPermission()
            // Shown apart from this effect, so the next message doesn't cut its Undo short.
            scope.launch {
                snackbars.currentSnackbarData?.dismiss()
                val result = when (message) {
                    is EventEditorMessage.Saved -> snackbars.showSnackbar("Event saved")
                    is EventEditorMessage.MovedToTrash ->
                        snackbars.showSnackbar("Event moved to the trash", "Undo", duration = SnackbarDuration.Long)
                    is EventEditorMessage.DraftDiscarded ->
                        snackbars.showSnackbar("Draft discarded", "Undo", duration = SnackbarDuration.Short)
                    is EventEditorMessage.Error -> snackbars.showSnackbar(message.text)
                    EventEditorMessage.AlarmPermissionNeeded -> null
                }
                if (result == SnackbarResult.ActionPerformed) viewModel.undo(message)
            }
        }
    }
    state.noteToOpen?.let { noteId ->
        LaunchedEffect(noteId) {
            viewModel.consumeNoteToOpen()
            onOpenNote(noteId)
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    state.sheet?.let { sheet ->
        // A sheet that comes back, as after a save that failed, slides in as a new one.
        key(sheet.opening) {
            EventEditorSheet(
                sheet = sheet,
                today = today,
                noteTitle = sheet.event?.let { noteTitles[it.id] },
                onChange = { viewModel.change(sheet.opening, it) },
                onReminderSet = {
                    // From Android 13 on, notifications wait for the person's OK.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                        PackageManager.PERMISSION_GRANTED
                    ) {
                        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                },
                onSave = viewModel::save,
                onDiscard = viewModel::discard,
                onClose = viewModel::close,
                onMoveToTrash = viewModel::moveToTrash,
                onOpenNote = viewModel::openNote,
            )
        }
    }
}

/** What the event sheet picks in a dialog. */
private enum class EventPicker { DATE, START_TIME, REMINDER }

/**
 * DESIGN.md's event sheet (#761), which creates and edits events: the title
 * and description, then a row for the day or the repeat, the start time
 * (#769), the reminder, the address with its way to Maps, and the note of a
 * saved event.
 *
 * The sheet holds what is typed and hands every change to [onChange], so the
 * ViewModel always has the draft to save or keep. Closing it keeps the draft;
 * only Discard throws it away.
 *
 * @param noteTitle the title of the event's note, or null when it has none.
 * @param onReminderSet a reminder was turned on: Android may have to be asked to show notifications.
 */
@Composable
internal fun EventEditorSheet(
    sheet: EventSheet,
    today: LocalDate,
    noteTitle: String?,
    onChange: (EventForm) -> Unit,
    onReminderSet: () -> Unit,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onClose: () -> Unit,
    onMoveToTrash: () -> Unit,
    onOpenNote: () -> Unit,
) {
    val colors = MultiTheme.colors
    val context = LocalContext.current
    val is24Hour = DateFormat.is24HourFormat(context)

    // What the sheet shows: the draft it opened with, then every change typed or picked in it.
    var form by remember { mutableStateOf(sheet.form) }
    var title by remember { mutableStateOf(TextFieldValue(form.title, TextRange(form.title.length))) }
    var description by remember { mutableStateOf(TextFieldValue(form.description, TextRange(form.description.length))) }
    var address by remember { mutableStateOf(TextFieldValue(form.address, TextRange(form.address.length))) }
    var picking by rememberSaveable { mutableStateOf<EventPicker?>(null) }
    fun change(next: EventForm) {
        form = next
        onChange(next)
    }

    val titleFocus = remember { FocusRequester() }
    if (sheet.isNew && sheet.form.title.isEmpty()) {
        LaunchedEffect(Unit) {
            // Once the sheet is on screen, so the keyboard comes up with it.
            delay(OPEN_DELAY_MS)
            runCatching { titleFocus.requestFocus() }
        }
    }

    EditorSheet(
        title = if (sheet.isNew) "New event" else "Edit event",
        saveText = "Save event",
        canSave = form.canSave,
        onSave = onSave,
        onDiscard = onDiscard,
        onClose = onClose,
        onMoveToTrash = if (sheet.isNew) null else onMoveToTrash,
        aboveFooter = {
            sheet.error?.let { error ->
                Text(
                    text = error,
                    style = MultiTheme.typography.secondary,
                    color = colors.danger,
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        },
    ) { hideThen ->
        PlainTextField(
            value = title,
            onValueChange = { typed ->
                // A title is one line, even when it wraps or is pasted with line breaks.
                title = typed.copy(text = typed.text.replace(LINE_BREAK, ' '))
                change(form.copy(title = title.text))
            },
            placeholder = "Event title",
            label = "Title",
            textStyle = MultiTheme.typography.itemTitle,
            imeAction = ImeAction.Next,
            modifier = Modifier.focusRequester(titleFocus),
        )
        PlainTextField(
            value = description,
            onValueChange = {
                description = it
                change(form.copy(description = it.text))
            },
            placeholder = "Add a description",
            label = "Description",
            textStyle = MultiTheme.typography.body,
            textColor = colors.muted,
        )
        SheetRow(
            icon = Icons.Outlined.CalendarToday,
            text = form.dateText(today),
            detail = form.dateDetail(today),
            onClick = { picking = EventPicker.DATE },
            onClickLabel = "Change the date",
        )
        form.dateNote?.let { note ->
            Text(
                text = note,
                style = MultiTheme.typography.secondary,
                color = colors.warning,
                modifier = Modifier.padding(start = 50.dp, end = 16.dp, bottom = 12.dp),
            )
        }
        StartTimeRow(
            time = form.startTime,
            is24Hour = is24Hour,
            onPickTime = { picking = EventPicker.START_TIME },
            onClear = { change(form.copy(startTime = null)) },
        )
        ReminderRow(
            time = form.reminder?.let { (hour, minute) -> LocalTime.of(hour, minute) },
            is24Hour = is24Hour,
            onPickTime = { picking = EventPicker.REMINDER },
            onTurnOff = { change(form.copy(reminder = null)) },
        )
        AddressRow(
            address = address,
            onType = { typed ->
                address = typed.copy(text = typed.text.replace(LINE_BREAK, ' '))
                change(form.copy(address = address.text))
            },
            onOpenMaps = { openAddressInMaps(context, address.text) },
        )
        if (!sheet.isNew) {
            SheetRow(
                icon = Icons.Outlined.Description,
                text = noteTitle ?: "Add a note",
                detail = if (noteTitle == null) null else "Note",
                onClick = { hideThen(onOpenNote) },
                onClickLabel = if (noteTitle == null) "Add a note" else "Open the note",
            )
        }
    }

    when (picking) {
        EventPicker.DATE -> EventDateDialog(form, today, onPick = { change(it) }, onDismiss = { picking = null })
        EventPicker.START_TIME -> StartTimeDialog(
            time = form.startTime ?: suggestedReminder(form, LocalDateTime.now()),
            is24Hour = is24Hour,
            onPick = { change(form.copy(startTime = it)) },
            onDismiss = { picking = null },
        )
        EventPicker.REMINDER -> ReminderTimeDialog(
            time = form.reminder?.let { (hour, minute) -> LocalTime.of(hour, minute) } ?: suggestedReminder(form, LocalDateTime.now()),
            is24Hour = is24Hour,
            onPick = { time ->
                val turnsOn = form.reminder == null
                change(form.copy(reminder = time.hour to time.minute))
                if (turnsOn) onReminderSet()
            },
            onDismiss = { picking = null },
        )
        null -> Unit
    }
}

/** A row of the sheet that a tap opens: an [icon] in `muted`, the [text] with an optional [detail] under it, and ›. */
@Composable
private fun SheetRow(icon: ImageVector, text: String, detail: String?, onClick: () -> Unit, onClickLabel: String) {
    val colors = MultiTheme.colors
    HorizontalDivider(color = colors.line)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = onClickLabel, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
    ) {
        Icon(icon, contentDescription = null, tint = colors.muted, modifier = Modifier.size(20.dp))
        RowText(text, detail, Modifier.weight(1f))
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = colors.muted, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun RowText(text: String, detail: String?, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    Column(modifier) {
        Text(
            text = text,
            style = MultiTheme.typography.body.copy(lineHeight = 21.sp),
            color = colors.ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (detail != null) Text(detail, style = MultiTheme.typography.secondary, color = colors.muted)
    }
}

/** When the event starts: a tap picks the time, and × clears it. Without one, the event lasts all day. */
@Composable
private fun StartTimeRow(time: LocalTime?, is24Hour: Boolean, onPickTime: () -> Unit, onClear: () -> Unit) {
    if (time == null) {
        SheetRow(Icons.Outlined.Schedule, "Add a start time", detail = null, onClick = onPickTime, onClickLabel = "Add a start time")
        return
    }
    val colors = MultiTheme.colors
    HorizontalDivider(color = colors.line)
    Row(verticalAlignment = Alignment.CenterVertically) {
        TimeRow(
            icon = Icons.Outlined.Schedule,
            text = formatTime(time, is24Hour),
            detail = "Starts (optional)",
            onClick = onPickTime,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onClear) {
            Icon(Icons.Default.Close, contentDescription = "Clear the start time", tint = colors.muted, modifier = Modifier.size(18.dp))
        }
    }
}

/** The reminder: a tap on its time changes it, and the switch turns it on, which asks for the time, or off. */
@Composable
private fun ReminderRow(time: LocalTime?, is24Hour: Boolean, onPickTime: () -> Unit, onTurnOff: () -> Unit) {
    val colors = MultiTheme.colors
    HorizontalDivider(color = colors.line)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 12.dp)) {
        TimeRow(
            icon = Icons.Outlined.Notifications,
            text = "Reminder",
            detail = if (time == null) "Off" else formatTime(time, is24Hour),
            onClick = onPickTime,
            modifier = Modifier.weight(1f),
        )
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .toggleable(value = time != null, role = Role.Switch) { on -> if (on) onPickTime() else onTurnOff() }
                .semantics { contentDescription = "Reminder" },
        ) { SwitchTrack(on = time != null) }
    }
}

/** The part of a row that a tap picks a time from: an [icon] in `muted`, the [text] and the [detail] under it. */
@Composable
private fun TimeRow(icon: ImageVector, text: String, detail: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier
            .clickable(onClickLabel = "Change the time", onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
    ) {
        Icon(icon, contentDescription = null, tint = MultiTheme.colors.muted, modifier = Modifier.size(20.dp))
        RowText(text, detail)
    }
}

/** The address, typed in place, and Open in Maps once there is one. */
@Composable
private fun AddressRow(address: TextFieldValue, onType: (TextFieldValue) -> Unit, onOpenMaps: () -> Unit) {
    val colors = MultiTheme.colors
    val textStyle = MultiTheme.typography.body.copy(lineHeight = 21.sp)
    HorizontalDivider(color = colors.line)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 4.dp),
    ) {
        Icon(Icons.Outlined.Place, contentDescription = null, tint = colors.muted, modifier = Modifier.size(20.dp))
        BasicTextField(
            value = address,
            onValueChange = onType,
            textStyle = textStyle.copy(color = colors.ink),
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            decorationBox = { field ->
                Box(
                    contentAlignment = Alignment.CenterStart,
                    modifier = Modifier
                        .heightIn(min = 56.dp)
                        .padding(start = 14.dp, top = 6.dp, bottom = 6.dp),
                ) {
                    if (address.text.isEmpty()) Text("Add an address", style = textStyle, color = colors.muted)
                    field()
                }
            },
            modifier = Modifier
                .weight(1f)
                .semantics { contentDescription = "Address" },
        )
        if (address.text.isNotBlank()) OpenInMapsButton(onOpenMaps)
    }
}

/** "Open in Maps", beside an event's address. */
@Composable
internal fun OpenInMapsButton(onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 12.dp)) {
        Text("Open in Maps", style = MultiTheme.typography.body.copy(fontSize = 14.sp, fontWeight = FontWeight(600)))
        Icon(
            Icons.AutoMirrored.Outlined.OpenInNew,
            contentDescription = null,
            modifier = Modifier
                .padding(start = 5.dp)
                .size(15.dp),
        )
    }
}

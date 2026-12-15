package com.example.multi

import android.Manifest
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Map
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.multi.ui.events.CreateEventResult
import com.example.multi.ui.events.CreateEventViewModel
import com.example.multi.ui.events.EventForm
import com.example.multi.ui.events.NEW_EVENT_BOX
import com.example.multi.ui.drafts.DraftsViewModel
import com.example.multi.ui.drafts.KeepDraft
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.voice.EventPrefill
import com.example.multi.util.capitalizeSentences
import com.example.multi.util.openAddressInMaps
import com.example.multi.util.showModernToast
import java.util.Calendar
import com.example.multi.ui.components.optionButtonColors

/**
 * The new-event form, shared by the Events list and the calendar screens. It
 * keeps the form's text, and [drafts] keeps it on the phone until the event is
 * created or the form is cancelled (#757): Back or a tap outside closes it, and
 * it opens again with what was typed. [viewModel] saves the event and
 * schedules its reminder. With [prefill], from a spoken request, it starts
 * filled in with what was said, and says why to check the date when that was a
 * guess.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateEventDialog(
    viewModel: CreateEventViewModel,
    drafts: DraftsViewModel,
    onDismiss: () -> Unit,
    onCreated: (Event) -> Unit,
    initialDate: String? = null,
    prefill: EventPrefill? = null,
) {
    // What the form shows when nothing was typed in it: what it keeps is what differs from this.
    val empty = remember { EventForm().fields() }
    var form by rememberSaveable {
        mutableStateOf(EventForm.opening(prefill, drafts.opening(NEW_EVENT_BOX, empty), initialDate))
    }
    KeepDraft(drafts, NEW_EVENT_BOX, empty) { form.fields() }
    var showPicker by rememberSaveable { mutableStateOf(false) }
    val pickerState = rememberDatePickerState()
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    // The time picker is a window of the activity, so it has to be closed with this dialog.
    var timePicker by remember { mutableStateOf<TimePickerDialog?>(null) }
    DisposableEffect(viewModel) {
        onDispose {
            timePicker?.dismiss()
            viewModel.onDialogClosed()
        }
    }
    uiState.result?.let { result ->
        LaunchedEffect(result) {
            when (result) {
                is CreateEventResult.Created -> {
                    drafts.done(NEW_EVENT_BOX)
                    onCreated(result.event)
                    context.showModernToast(
                        if (result.event.notificationEnabled) {
                            "Event created with notification scheduled!"
                        } else {
                            "Event created without notification!"
                        }
                    )
                    onDismiss()
                }
                CreateEventResult.ReminderFailed -> context.showModernToast("Failed to schedule notification")
                CreateEventResult.ExactAlarmPermissionNeeded -> context.requestExactAlarmPermission()
                is CreateEventResult.Error -> context.showModernToast(result.text)
            }
            viewModel.consumeResult()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    AlertDialog(
        onDismissRequest = {
            drafts.closed(NEW_EVENT_BOX)
            onDismiss()
        },
        confirmButton = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        val time = form.reminder
                        if (form.title.isNotBlank() && time != null) {
                            viewModel.create(
                                Event(
                                    title = form.title,
                                    description = form.description,
                                    date = form.shownDate,
                                    address = form.address
                                ).apply { setNotificationTime(time.first, time.second) }
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = form.title.isNotBlank() && form.reminder != null
                ) { Text("Create with Notification") }
                OutlinedButton(
                    onClick = {
                        if (form.title.isNotBlank()) {
                            viewModel.create(
                                Event(
                                    title = form.title,
                                    description = form.description,
                                    date = form.shownDate,
                                    address = form.address
                                )
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = form.title.isNotBlank()
                ) { Text("Create without Notification") }
                TextButton(
                    onClick = {
                        drafts.done(NEW_EVENT_BOX)
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Cancel") }
            }
        },
        text = {
            Column {
                OutlinedTextField(
                    value = form.title,
                    onValueChange = { form = form.copy(title = it.capitalizeSentences()) },
                    label = { Text("Title") },
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions.Default.copy(
                        capitalization = KeyboardCapitalization.Sentences
                    )
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = form.description,
                    onValueChange = { form = form.copy(description = it.capitalizeSentences()) },
                    label = { Text("Description") },
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions.Default.copy(
                        capitalization = KeyboardCapitalization.Sentences
                    )
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = form.address,
                        onValueChange = { form = form.copy(address = it) },
                        label = { Text("Address") },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        keyboardOptions = KeyboardOptions.Default.copy(
                            capitalization = KeyboardCapitalization.Sentences
                        )
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    IconButton(onClick = { openAddressInMaps(context, form.address) }) {
                        Icon(
                            imageVector = Icons.Filled.Map,
                            contentDescription = "Open in Maps"
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { showPicker = true }) { Text("Date") }
                    form.shownDate?.let { Text(it, modifier = Modifier.padding(start = 8.dp)) }
                }
                // Only while the date shown is the one guessed: weekdays to repeat on replace it.
                form.dateNote?.takeIf { form.shownDate == form.date }?.let { note ->
                    Text(
                        text = note,
                        style = MultiTheme.typography.secondary,
                        color = MultiTheme.colors.warning,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { form = form.copy(repeat = "Every") },
                        colors = optionButtonColors(selected = form.repeat == "Every")
                    ) { Text("Every") }
                    Button(
                        onClick = { form = form.copy(repeat = "Every other") },
                        colors = optionButtonColors(selected = form.repeat == "Every other")
                    ) { Text("Every Other") }
                }
                Spacer(modifier = Modifier.height(8.dp))
                val scrollState = rememberScrollState()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(scrollState),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val letters = listOf("S", "M", "T", "W", "T", "F", "S")
                    for (i in 0..6) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Checkbox(
                                checked = form.days[i],
                                onCheckedChange = { form = form.withDay(i, it) }
                            )
                            Text(letters[i])
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                OutlinedButton(
                    onClick = {
                        val calendar = Calendar.getInstance()
                        val hour = calendar.get(Calendar.HOUR_OF_DAY)
                        val minute = calendar.get(Calendar.MINUTE)
                        timePicker = TimePickerDialog(
                            context,
                            { _, selectedHour, selectedMinute ->
                                form = form.copy(reminder = Pair(selectedHour, selectedMinute))
                            },
                            hour,
                            minute,
                            true
                        ).also { it.show() }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = form.reminder?.let { (hour, minute) ->
                            "Notification Time: ${String.format("%02d:%02d", hour, minute)}"
                        } ?: "Set Notification Time"
                    )
                }
            }
        }
    )

    if (showPicker) {
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    showPicker = false
                    pickerState.selectedDateMillis?.let { millis ->
                        form = form.copy(date = pickedDate(millis), dateNote = null)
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
}

/** The day [millis] that a date picker gives, as yyyy-MM-dd. */
internal fun pickedDate(millis: Long): String =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        java.time.Instant.ofEpochMilli(millis)
            .atZone(java.time.ZoneOffset.UTC)
            .toLocalDate()
            .toString()
    } else {
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
        fmt.format(java.util.Date(millis))
    }

/**
 * Opens Android's "Alarms & reminders" setting, which Android 12 and newer need
 * before a reminder can be scheduled, and says why.
 */
internal fun Context.requestExactAlarmPermission() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
    }
    showModernToast("Please grant 'Alarms & reminders' permission to schedule exact notifications.")
}

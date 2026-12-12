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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.multi.ui.events.CreateEventResult
import com.example.multi.ui.events.CreateEventViewModel
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.voice.EventPrefill
import com.example.multi.util.capitalizeSentences
import com.example.multi.util.openAddressInMaps
import com.example.multi.util.showModernToast
import java.util.Calendar
import com.example.multi.ui.components.optionButtonColors

/**
 * The new-event form, shared by the Events list and the calendar screens. It
 * keeps the form's text; [viewModel] saves the event and schedules its reminder.
 * With [prefill], from a spoken request, it starts filled in, and says why to
 * check the date when that was a guess.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateEventDialog(
    viewModel: CreateEventViewModel,
    onDismiss: () -> Unit,
    onCreated: (Event) -> Unit,
    initialDate: String? = null,
    prefill: EventPrefill? = null,
) {
    var title by rememberSaveable { mutableStateOf(prefill?.title.orEmpty()) }
    var description by rememberSaveable { mutableStateOf(prefill?.description.orEmpty()) }
    var address by rememberSaveable { mutableStateOf("") }
    var selectedDate by rememberSaveable { mutableStateOf(prefill?.date?.toString() ?: initialDate) }
    var dateNote by rememberSaveable { mutableStateOf(prefill?.dateNote) }
    var showPicker by rememberSaveable { mutableStateOf(false) }
    val pickerState = rememberDatePickerState()
    var repeatOption by rememberSaveable { mutableStateOf<String?>(null) }
    val dayChecks = rememberDayChecks()
    val previewDate by remember {
        derivedStateOf {
            val daysFull = listOf(
                "Sunday",
                "Monday",
                "Tuesday",
                "Wednesday",
                "Thursday",
                "Friday",
                "Saturday"
            )
            val selectedNames = daysFull.filterIndexed { index, _ -> dayChecks[index] }
            if (selectedNames.isNotEmpty()) {
                val prefix = when (repeatOption) {
                    "Every" -> "Every"
                    "Every other" -> "Every other"
                    else -> ""
                }
                val dayString = when (selectedNames.size) {
                    1 -> selectedNames.first()
                    2 -> "${selectedNames[0]} and ${selectedNames[1]}"
                    else -> selectedNames.dropLast(1).joinToString(", ") + " and " + selectedNames.last()
                }
                if (prefix.isNotEmpty()) "$prefix $dayString" else dayString
            } else {
                selectedDate
            }
        }
    }
    var notificationTime by rememberSaveable { mutableStateOf(prefill?.reminder?.let { it.hour to it.minute }) }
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
        onDismissRequest = onDismiss,
        confirmButton = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        val time = notificationTime
                        if (title.isNotBlank() && time != null) {
                            viewModel.create(
                                Event(
                                    title = title,
                                    description = description,
                                    date = previewDate,
                                    address = address
                                ).apply { setNotificationTime(time.first, time.second) }
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = title.isNotBlank() && notificationTime != null
                ) { Text("Create with Notification") }
                OutlinedButton(
                    onClick = {
                        if (title.isNotBlank()) {
                            viewModel.create(
                                Event(
                                    title = title,
                                    description = description,
                                    date = previewDate,
                                    address = address
                                )
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = title.isNotBlank()
                ) { Text("Create without Notification") }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Cancel") }
            }
        },
        text = {
            Column {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.capitalizeSentences() },
                    label = { Text("Title") },
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions.Default.copy(
                        capitalization = KeyboardCapitalization.Sentences
                    )
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it.capitalizeSentences() },
                    label = { Text("Description") },
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions.Default.copy(
                        capitalization = KeyboardCapitalization.Sentences
                    )
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        label = { Text("Address") },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        keyboardOptions = KeyboardOptions.Default.copy(
                            capitalization = KeyboardCapitalization.Sentences
                        )
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    IconButton(onClick = { openAddressInMaps(context, address) }) {
                        Icon(
                            imageVector = Icons.Filled.Map,
                            contentDescription = "Open in Maps"
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { showPicker = true }) { Text("Date") }
                    previewDate?.let { Text(it, modifier = Modifier.padding(start = 8.dp)) }
                }
                // Only while the date shown is the one guessed: weekdays to repeat on replace it.
                dateNote?.takeIf { previewDate == selectedDate }?.let { note ->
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
                        onClick = { repeatOption = "Every" },
                        colors = optionButtonColors(selected = repeatOption == "Every")
                    ) { Text("Every") }
                    Button(
                        onClick = { repeatOption = "Every other" },
                        colors = optionButtonColors(selected = repeatOption == "Every other")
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
                                checked = dayChecks[i],
                                onCheckedChange = { dayChecks[i] = it }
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
                                notificationTime = Pair(selectedHour, selectedMinute)
                            },
                            hour,
                            minute,
                            true
                        ).also { it.show() }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = notificationTime?.let { (hour, minute) ->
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
                        dateNote = null
                        selectedDate = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            java.time.Instant.ofEpochMilli(millis)
                                .atZone(java.time.ZoneOffset.UTC)
                                .toLocalDate()
                                .toString()
                        } else {
                            val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
                            fmt.format(java.util.Date(millis))
                        }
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

/** Which weekdays are checked, Sunday first, for the new-event form and the event dialog. */
@Composable
internal fun rememberDayChecks(): SnapshotStateList<Boolean> = rememberSaveable(
    saver = listSaver(save = { it.toList() }, restore = { it.toMutableStateList() }),
) { List(7) { false }.toMutableStateList() }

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

package com.example.multi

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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.example.multi.ui.drafts.DraftsViewModel
import com.example.multi.ui.drafts.KeepDraft
import com.example.multi.ui.events.EventForm
import com.example.multi.ui.events.eventBox
import com.example.multi.util.capitalizeSentences
import com.example.multi.util.openAddressInMaps
import com.example.multi.ui.components.optionButtonColors

/**
 * Dialog used for editing existing events without notification support. What
 * the person changes is kept by [drafts] until it's saved, cancelled or the
 * event is deleted (#757): Back or a tap outside closes the dialog, and it
 * opens again with those changes, on top of the event as it is then.
 *
 * @param onSave gets the event as it was when the dialog opened, and its title, description, date and address now.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventDialog(
    initial: Event,
    drafts: DraftsViewModel,
    onDismiss: () -> Unit,
    onSave: (Event, String, String, String?, String?) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    // Sync can change the event while the dialog is open, and then only what the person changed is saved.
    val opened = remember { initial }
    val box = eventBox(initial.id)
    val saved = remember { EventForm.of(initial).fields() }
    var form by rememberSaveable { mutableStateOf(EventForm.of(drafts.opening(box, saved))) }
    KeepDraft(drafts, box, saved) { form.fields() }
    var showPicker by rememberSaveable { mutableStateOf(false) }
    val pickerState = rememberDatePickerState()
    val context = LocalContext.current

    AlertDialog(
        onDismissRequest = {
            drafts.closed(box)
            onDismiss()
        },
        confirmButton = {
            Button(
                onClick = {
                    drafts.done(box)
                    onSave(opened, form.title, form.description, form.shownDate, form.address.ifBlank { null })
                },
                enabled = form.title.isNotBlank(),
            ) { Text("Save") }
        },
        dismissButton = {
            Row {
                onDelete?.let { del ->
                    TextButton(
                        onClick = {
                            drafts.done(box)
                            del()
                        }
                    ) { Text("Delete") }
                }
                TextButton(
                    onClick = {
                        drafts.done(box)
                        onDismiss()
                    }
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
            }
        }
    )

    if (showPicker) {
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    showPicker = false
                    pickerState.selectedDateMillis?.let { millis -> form = form.copy(date = pickedDate(millis)) }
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

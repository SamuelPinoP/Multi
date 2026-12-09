package com.example.multi.ui.tasks

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.TaskPriority
import com.example.multi.TaskStatus
import com.example.multi.ui.components.PropertyChip
import com.example.multi.ui.theme.MultiTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * DESIGN.md's editor sheet for a task: its title and description, the due
 * date, priority and status chips, then Discard and the primary button,
 * "Create task" or "Save".
 *
 * The sheet holds what is typed and hands every change to [onChange], so the
 * ViewModel always has the draft to save or keep. Closing it with ×, Back, a
 * swipe down or a tap outside calls [onClose]; [onSave], [onDiscard] and
 * [onMoveToTrash] run once the sheet has slid away.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TaskEditorSheet(
    draft: TaskDraft,
    today: LocalDate,
    onChange: (TaskDraft) -> Unit,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onClose: () -> Unit,
    onMoveToTrash: () -> Unit,
) {
    val colors = MultiTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    fun hideThen(action: () -> Unit) {
        scope.launch { sheetState.hide() }.invokeOnCompletion { action() }
    }

    // What the sheet shows: the draft it opened with, then every change typed or picked in it.
    var current by remember(draft.taskId) { mutableStateOf(draft) }
    var title by remember(draft.taskId) { mutableStateOf(TextFieldValue(draft.title, TextRange(draft.title.length))) }
    var description by remember(draft.taskId) { mutableStateOf(TextFieldValue(draft.description)) }
    fun change(next: TaskDraft) {
        current = next
        onChange(next)
    }

    val titleFocus = remember { FocusRequester() }
    if (draft.isNew && draft.title.isEmpty()) {
        LaunchedEffect(Unit) {
            // Once the sheet is on screen, so the keyboard comes up with it.
            delay(OPEN_DELAY_MS)
            runCatching { titleFocus.requestFocus() }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = colors.raised,
        contentColor = colors.ink,
        tonalElevation = 0.dp,
        scrimColor = colors.scrim,
        dragHandle = {
            Box(
                Modifier
                    .padding(top = 8.dp, bottom = 2.dp)
                    .size(width = 40.dp, height = 4.dp)
                    .background(colors.line, RoundedCornerShape(2.dp))
            )
        },
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(start = 16.dp, end = 4.dp),
            ) {
                Text(
                    text = if (current.isNew) "New task" else "Edit task",
                    style = MultiTheme.typography.cardTitle.copy(fontSize = 16.sp, fontWeight = FontWeight(650)),
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
                if (!current.isNew) {
                    IconButton(onClick = { hideThen(onMoveToTrash) }) {
                        Icon(Icons.Outlined.Delete, contentDescription = "Move to the trash", tint = colors.muted)
                    }
                }
                IconButton(onClick = { hideThen(onClose) }) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = colors.muted)
                }
            }

            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
            ) {
                PlainTextField(
                    value = title,
                    onValueChange = { typed ->
                        // A title is one line, even when it wraps or is pasted with line breaks.
                        title = typed.copy(text = typed.text.replace(LINE_BREAK, ' '))
                        change(current.copy(title = title.text))
                    },
                    placeholder = "Task title",
                    label = "Title",
                    textStyle = MultiTheme.typography.itemTitle,
                    imeAction = ImeAction.Next,
                    modifier = Modifier.focusRequester(titleFocus),
                )
                PlainTextField(
                    value = description,
                    onValueChange = {
                        description = it
                        change(current.copy(description = it.text))
                    },
                    placeholder = "Add a description",
                    label = "Description",
                    textStyle = MultiTheme.typography.body,
                    textColor = colors.muted,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 14.dp),
                ) {
                    DueDateChip(current.dueDate, today) { change(current.copy(dueDate = it)) }
                    PriorityChip(current.priority) { change(current.copy(priority = it)) }
                    StatusChip(current.status) { change(current.copy(status = it)) }
                }
            }

            HorizontalDivider(color = colors.line)
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                OutlinedButton(
                    onClick = { hideThen(onDiscard) },
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, colors.line),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = colors.surface, contentColor = colors.ink),
                ) { Text("Discard") }
                Button(
                    onClick = { hideThen(onSave) },
                    enabled = current.canSave,
                    shape = MaterialTheme.shapes.small,
                ) { Text(if (current.isNew) "Create task" else "Save") }
            }
        }
    }
}

/** A text field without a box, as the sheet shows a task's title and description. */
@Composable
private fun PlainTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    placeholder: String,
    label: String,
    textStyle: TextStyle,
    modifier: Modifier = Modifier,
    textColor: Color = MultiTheme.colors.ink,
    imeAction: ImeAction = ImeAction.Default,
) {
    val colors = MultiTheme.colors
    TextField(
        value = value,
        onValueChange = onValueChange,
        textStyle = textStyle.copy(color = textColor),
        placeholder = { Text(placeholder, style = textStyle, color = colors.muted) },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = imeAction),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            disabledContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            cursorColor = colors.accent,
        ),
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = label },
    )
}

/** The due date chip: a tap opens a calendar, which can also clear the date. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DueDateChip(due: LocalDate?, today: LocalDate, onPick: (LocalDate?) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    PropertyChip(
        icon = Icons.Outlined.CalendarToday,
        text = due?.let { dueChipLabel(it, today) } ?: "Due date",
        contentDescription = "Due date: " +
            (due?.let { DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.getDefault()).format(it) } ?: "none"),
        set = due != null,
        onClick = { picking = true },
    )
    if (picking) {
        // The date picker counts days in UTC.
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = (due ?: today).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    picking = false
                    pickerState.selectedDateMillis?.let { millis ->
                        onPick(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate())
                    }
                }) { Text("OK") }
            },
            dismissButton = {
                Row {
                    if (due != null) {
                        TextButton(onClick = {
                            picking = false
                            onPick(null)
                        }) { Text("No date") }
                    }
                    TextButton(onClick = { picking = false }) { Text("Cancel") }
                }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }
}

/** The priority chip: a tap lists the priorities, as AI Multi orders them. */
@Composable
private fun PriorityChip(priority: TaskPriority, onPick: (TaskPriority) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        PropertyChip(
            icon = Icons.Outlined.Flag,
            text = if (priority == TaskPriority.NONE) "Priority" else priority.label,
            contentDescription = "Priority: ${priority.label}",
            set = priority != TaskPriority.NONE,
            tone = priority.tone,
            onClick = { open = true },
        )
        ChoiceMenu(
            expanded = open,
            options = PRIORITY_MENU_ORDER,
            selected = priority,
            label = { it.label },
            onDismiss = { open = false },
            onPick = {
                open = false
                onPick(it)
            },
        )
    }
}

/** The status chip: a tap lists To do, In progress and Done. */
@Composable
private fun StatusChip(status: TaskStatus, onPick: (TaskStatus) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        PropertyChip(
            icon = Icons.Outlined.RadioButtonChecked,
            text = status.label,
            contentDescription = "Status: ${status.label}",
            onClick = { open = true },
        )
        ChoiceMenu(
            expanded = open,
            options = TaskStatus.entries,
            selected = status,
            label = { it.label },
            onDismiss = { open = false },
            onPick = {
                open = false
                onPick(it)
            },
        )
    }
}

@Composable
private fun <T> ChoiceMenu(
    expanded: Boolean,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onDismiss: () -> Unit,
    onPick: (T) -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        options.forEach { option ->
            DropdownMenuItem(
                text = { Text(label(option)) },
                onClick = { onPick(option) },
                trailingIcon = if (option == selected) {
                    { Icon(Icons.Default.Check, contentDescription = "Selected", tint = MultiTheme.colors.accent) }
                } else {
                    null
                },
            )
        }
    }
}

/** How long the sheet takes to come up before the title asks for the keyboard. */
private const val OPEN_DELAY_MS = 300L

private const val LINE_BREAK = '\n'

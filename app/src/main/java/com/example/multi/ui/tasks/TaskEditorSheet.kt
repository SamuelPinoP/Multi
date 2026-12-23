package com.example.multi.ui.tasks

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.Sell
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
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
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
import com.example.multi.Label
import com.example.multi.Project
import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.TaskStatus
import com.example.multi.ui.components.PropertyChip
import com.example.multi.ui.components.labelColor
import com.example.multi.ui.components.rememberTyped
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.voice.Dictation
import com.example.multi.ui.voice.DictationResults
import com.example.multi.ui.voice.ListeningPanel
import com.example.multi.ui.voice.MicrophoneButton
import com.example.multi.ui.voice.withDictation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * DESIGN.md's editor sheet for a task: its title and description, the due
 * date, priority, status, project and labels chips, and who it's assigned to
 * in a project that others are in, then Discard and the primary button, "Create
 * task" or "Save". The project and labels chips open their pickers, which
 * create projects and labels through [organizer].
 *
 * A task that's saved has its subtasks under the chips, out of [family]: what is
 * done to them there is saved at once. A subtask's sheet says which task it's
 * part of instead, and has no project of its own. Both have their files there
 * too, with [attachments].
 *
 * The sheet holds what is typed and hands every change to [onChange], so the
 * ViewModel always has the draft to save or keep. Closing it with ×, Back, a
 * swipe down or a tap outside calls [onClose]; [onSave], [onDiscard] and
 * [onMoveToTrash] run once the sheet has slid away.
 *
 * With [dictation], the header has the microphone button: what is said goes
 * in at the cursor of the field last typed in, or, before any was, the title
 * while it's empty and the end of the description after. Closing the sheet
 * stops listening.
 *
 * @param saved the task being edited as it's saved, or null for a new one.
 * @param snackbars what was done to a subtask shows here, above the footer.
 * @param attachments draws the files on the saved task (#865).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TaskEditorSheet(
    draft: TaskDraft,
    today: LocalDate,
    labels: List<Label>,
    projects: List<Project>,
    organizer: TaskOrganizer,
    onChange: (TaskDraft) -> Unit,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onClose: () -> Unit,
    onMoveToTrash: () -> Unit,
    dictation: Dictation? = null,
    saved: Task? = null,
    family: TaskFamily = TaskFamily(emptyList(), emptyList()),
    subtaskActions: SubtaskActions? = null,
    snackbars: SnackbarHostState? = null,
    attachments: @Composable (Task) -> Unit = {},
) {
    val colors = MultiTheme.colors

    // What the sheet shows: the draft it opened with, then every change typed or picked in it.
    var current by remember(draft.taskId) { mutableStateOf(draft) }
    var title by remember(draft.taskId) { mutableStateOf(TextFieldValue(draft.title, TextRange(draft.title.length))) }
    var description by remember(draft.taskId) {
        mutableStateOf(TextFieldValue(draft.description, TextRange(draft.description.length)))
    }
    var newSubtask by rememberTyped(current.newSubtask)
    fun change(next: TaskDraft) {
        current = next
        onChange(next)
    }
    fun addSubtask() {
        val subtask = current.newSubtask.trim()
        if (subtask.isEmpty()) return
        change(current.copy(newSubtask = ""))
        subtaskActions?.addSubtask(subtask) { if (current.newSubtask.isEmpty()) change(current.copy(newSubtask = subtask)) }
    }

    var dictationTarget by remember(draft.taskId) {
        mutableStateOf(if (draft.title.isEmpty()) TaskField.TITLE else TaskField.DESCRIPTION)
    }
    if (dictation != null) {
        DictationResults(dictation) { spoken ->
            when (dictationTarget) {
                TaskField.TITLE -> {
                    title = title.withDictation(spoken.replace(LINE_BREAK, ' '))
                    change(current.copy(title = title.text))
                }
                TaskField.DESCRIPTION -> {
                    description = description.withDictation(spoken)
                    change(current.copy(description = description.text))
                }
                TaskField.SUBTASK -> {
                    newSubtask = newSubtask.withDictation(spoken.replace(LINE_BREAK, ' '))
                    change(current.copy(newSubtask = newSubtask.text))
                }
            }
        }
        DisposableEffect(dictation) { onDispose { dictation.cancel() } }
    }

    val titleFocus = remember { FocusRequester() }
    if (draft.isNew && draft.title.isEmpty()) {
        LaunchedEffect(Unit) {
            // Once the sheet is on screen, so the keyboard comes up with it.
            delay(OPEN_DELAY_MS)
            runCatching { titleFocus.requestFocus() }
        }
    }

    EditorSheet(
        title = if (current.isNew) "New task" else if (current.isSubtask) "Edit subtask" else "Edit task",
        saveText = if (current.isNew) "Create task" else "Save",
        canSave = current.canSave,
        onSave = onSave,
        onDiscard = onDiscard,
        onClose = onClose,
        onMoveToTrash = if (current.isNew) null else onMoveToTrash,
        headerActions = { if (dictation != null) MicrophoneButton(dictation) },
        aboveFooter = {
            if (snackbars != null) SnackbarHost(snackbars)
            if (dictation != null) ListeningPanel(dictation, Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
        },
    ) { hideThen ->
        val parent = saved?.let(family::parentOf)
        if (parent != null && subtaskActions != null) ParentLine(parent, onOpen = { hideThen { subtaskActions.openParent() } })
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
            modifier = Modifier
                .focusRequester(titleFocus)
                .onFocusChanged { if (it.isFocused) dictationTarget = TaskField.TITLE },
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
            modifier = Modifier.onFocusChanged { if (it.isFocused) dictationTarget = TaskField.DESCRIPTION },
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 14.dp),
        ) {
            DueDateChip(current.dueDate, today) { change(current.copy(dueDate = it, dateNote = null)) }
            PriorityChip(current.priority) { change(current.copy(priority = it)) }
            StatusChip(current.status) { change(current.copy(status = it)) }
            ProjectChips(
                draft = current,
                labels = labels,
                projects = projects,
                organizer = organizer,
                onChange = { change(it) },
            )
        }
        current.dateNote?.let { note ->
            Text(
                text = note,
                style = MultiTheme.typography.secondary,
                color = colors.warning,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
            )
        }
        if (saved != null) attachments(saved)
        if (saved != null && subtaskActions != null && !current.isSubtask) {
            SubtasksSection(
                subtasks = family.subtasksOf(saved.uuid),
                today = today,
                labels = labels,
                assigneeOf = { family.assigneeOf(it) },
                typed = newSubtask,
                onType = { typed ->
                    val text = typed.text.replace(LINE_BREAK, ' ')
                    // The keyboard can send what was just added once more, before the field shows that it's empty (#845).
                    val changed = text != newSubtask.text
                    newSubtask = typed.copy(text = text)
                    if (changed) change(current.copy(newSubtask = text))
                },
                onAdd = { addSubtask() },
                onFocus = { dictationTarget = TaskField.SUBTASK },
                onToggle = { subtaskActions.toggleSubtask(it) },
                onOpen = { subtask -> hideThen { subtaskActions.openSubtask(subtask) } },
            )
        }
    }
}

/**
 * DESIGN.md's editor sheet, a task's or a project's: a `raised` sheet with
 * rounded top corners and a drag handle, its [title], any [headerActions],
 * Move to the trash when there is [onMoveToTrash], and ×; then the scrolling
 * [content] and what goes [aboveFooter]; then Discard and the primary button,
 * [saveText], enabled when it [canSave].
 *
 * Closing it with ×, Back, a swipe down or a tap outside calls [onClose];
 * [onSave], [onDiscard] and [onMoveToTrash] run once the sheet has slid away,
 * as does what [content] hands to the function it's given, such as opening
 * another page.
 *
 * @param footerNote what the footer says beside the buttons, such as that closing keeps the draft.
 */
@Composable
internal fun EditorSheet(
    title: String,
    saveText: String,
    canSave: Boolean,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onClose: () -> Unit,
    onMoveToTrash: (() -> Unit)? = null,
    headerActions: @Composable RowScope.() -> Unit = {},
    aboveFooter: @Composable ColumnScope.() -> Unit = {},
    footerNote: String? = null,
    content: @Composable ColumnScope.(hideThen: (action: () -> Unit) -> Unit) -> Unit,
) {
    val colors = MultiTheme.colors
    SheetFrame(
        title = title,
        onClose = onClose,
        headerActions = { hideThen ->
            headerActions()
            if (onMoveToTrash != null) {
                IconButton(onClick = { hideThen(onMoveToTrash) }) {
                    Icon(Icons.Outlined.Delete, contentDescription = "Move to the trash", tint = colors.muted)
                }
            }
        },
        aboveFooter = aboveFooter,
        footerNote = footerNote,
        buttons = { hideThen ->
            OutlinedButton(
                onClick = { hideThen(onDiscard) },
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, colors.line),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = colors.surface, contentColor = colors.ink),
            ) { Text("Discard") }
            Button(
                onClick = { hideThen(onSave) },
                enabled = canSave,
                shape = MaterialTheme.shapes.small,
            ) { Text(saveText) }
        },
        content = content,
    )
}

/**
 * What DESIGN.md's sheets share: a `raised` sheet with rounded top corners and
 * a drag handle, its [title], any [headerActions] and ×; then the scrolling
 * [content] and what goes [aboveFooter]; then, under a hairline, the
 * [footerNote] and the [buttons].
 *
 * Closing it with ×, Back, a swipe down or a tap outside calls [onClose]. What
 * a part hands to the function it's given runs once the sheet has slid away.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SheetFrame(
    title: String,
    onClose: () -> Unit,
    headerActions: @Composable RowScope.(hideThen: (action: () -> Unit) -> Unit) -> Unit = {},
    aboveFooter: @Composable ColumnScope.() -> Unit = {},
    footerNote: String? = null,
    buttons: @Composable (hideThen: (action: () -> Unit) -> Unit) -> Unit,
    content: @Composable ColumnScope.(hideThen: (action: () -> Unit) -> Unit) -> Unit,
) {
    val colors = MultiTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    // A second tap while the sheet slides away must do nothing: it would reach the sheet that comes up next, a task's
    // after its subtask's, and delete that one too.
    var leaving by remember { mutableStateOf(false) }
    fun leave(action: () -> Unit) {
        if (leaving) return
        leaving = true
        action()
    }
    fun hideThen(action: () -> Unit) = leave {
        scope.launch { sheetState.hide() }.invokeOnCompletion { action() }
    }

    ModalBottomSheet(
        onDismissRequest = { leave(onClose) },
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = colors.raised,
        contentColor = colors.ink,
        tonalElevation = 0.dp,
        scrimColor = colors.scrim,
        dragHandle = { SheetDragHandle() },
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
                    text = title,
                    style = MultiTheme.typography.cardTitle.copy(fontSize = 16.sp, fontWeight = FontWeight(650)),
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
                headerActions { action -> hideThen(action) }
                IconButton(onClick = { hideThen(onClose) }) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = colors.muted)
                }
            }

            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            ) { content { action -> hideThen(action) } }
            aboveFooter()

            HorizontalDivider(color = colors.line)
            // With a big font, the note goes on a line of its own, and then so does each button.
            val arrangement = Arrangement.spacedBy(10.dp, Alignment.End)
            FlowRow(
                horizontalArrangement = arrangement,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                if (footerNote != null) {
                    Text(
                        text = footerNote,
                        style = MultiTheme.typography.small,
                        color = colors.muted,
                        modifier = Modifier
                            .weight(1f)
                            .align(Alignment.CenterVertically),
                    )
                }
                FlowRow(horizontalArrangement = arrangement, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    buttons { action -> hideThen(action) }
                }
            }
        }
    }
}

/** The handle at the top of a sheet, which a swipe down closes it by. */
@Composable
internal fun SheetDragHandle() {
    Box(
        Modifier
            .padding(top = 8.dp, bottom = 2.dp)
            .size(width = 40.dp, height = 4.dp)
            .background(MultiTheme.colors.line, RoundedCornerShape(2.dp))
    )
}

/** A text field without a box, as a sheet shows a task's title and description, or a project's name. */
@Composable
internal fun PlainTextField(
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

/**
 * The due date chip: a tap opens a calendar, which can also clear the date.
 * It says [unsetText] while there is no date, and TalkBack calls it [name].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DueDateChip(
    due: LocalDate?,
    today: LocalDate,
    unsetText: String = "Due date",
    name: String = "Due date",
    onPick: (LocalDate?) -> Unit,
) {
    var picking by remember { mutableStateOf(false) }
    PropertyChip(
        icon = Icons.Outlined.CalendarToday,
        text = due?.let { dueChipLabel(it, today) } ?: unsetText,
        contentDescription = "$name: " +
            (due?.let { DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.getDefault()).format(it) } ?: "none"),
        set = due != null,
        onClick = { picking = true },
    )
    if (picking) DueDateDialog(due, today, onPick = onPick, onDismiss = { picking = false })
}

/**
 * A calendar to pick a due date on, open at [due] or else [today]. While
 * there is a date, No date clears it. It closes itself with [onDismiss].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DueDateDialog(due: LocalDate?, today: LocalDate, onPick: (LocalDate?) -> Unit, onDismiss: () -> Unit) {
    // The date picker counts days in UTC.
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = (due ?: today).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                pickerState.selectedDateMillis?.let { millis ->
                    onPick(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate())
                }
            }) { Text("OK") }
        },
        dismissButton = {
            Row {
                if (due != null) {
                    TextButton(onClick = {
                        onDismiss()
                        onPick(null)
                    }) { Text("No date") }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    ) {
        DatePicker(state = pickerState)
    }
}

/** The priority chip: a tap lists the priorities, as AI Multi orders them. It says [unsetText] while there is none. */
@Composable
internal fun PriorityChip(priority: TaskPriority, unsetText: String = "Priority", onPick: (TaskPriority) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        PropertyChip(
            icon = Icons.Outlined.Flag,
            text = if (priority == TaskPriority.NONE) unsetText else priority.label,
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

/** The task's text fields, for where spoken words go. */
private enum class TaskField { TITLE, DESCRIPTION, SUBTASK }

/** Which of the project, label and assignee pickers is open. */
private enum class Picker { PROJECT, LABELS, EDIT_LABELS, ASSIGNEE }

/**
 * The project and labels chips and their pickers, and who the task is assigned
 * to when its project has members. Moving the task to another project keeps
 * only that project's labels, as on AI Multi (see [TaskDraft.inProject]), and
 * the labels it offers are its scope's. A subtask is in its task's project, so
 * it has no chip for it.
 */
@Composable
private fun ProjectChips(
    draft: TaskDraft,
    labels: List<Label>,
    projects: List<Project>,
    organizer: TaskOrganizer,
    onChange: (TaskDraft) -> Unit,
) {
    var picker by rememberSaveable { mutableStateOf<Picker?>(null) }
    val project = draft.projectUuid?.let { uuid -> projects.find { it.uuid == uuid } }
    val scopeLabels = labels.filter { it.projectUuid == draft.projectUuid }
    val chosen = labels.filter { it.uuid in draft.labelUuids }

    val members = project?.members.orEmpty()
    val assignee = members.find { it.id == draft.assigneeId }

    if (!draft.isSubtask) {
        PropertyChip(
            icon = Icons.Outlined.Folder,
            text = project?.name ?: "Project",
            contentDescription = "Project: " + (project?.name ?: "none"),
            set = project != null,
            iconTint = project?.let { labelColor(it.color) },
            onClick = { picker = Picker.PROJECT },
        )
    }
    if (members.isNotEmpty()) {
        PropertyChip(
            icon = Icons.Outlined.Person,
            text = assignee?.name ?: "Assignee",
            contentDescription = "Assignee: " + (assignee?.name ?: "none"),
            set = assignee != null,
            onClick = { picker = Picker.ASSIGNEE },
        )
    }
    PropertyChip(
        icon = Icons.Outlined.Sell,
        text = when (chosen.size) {
            0 -> "Labels"
            1 -> chosen.single().name
            else -> "${chosen.first().name} +${chosen.size - 1}"
        },
        contentDescription = "Labels: " + (spokenList(chosen.map { it.name }) ?: "none"),
        set = chosen.isNotEmpty(),
        onClick = { picker = Picker.LABELS },
    )

    when (picker) {
        Picker.PROJECT -> ProjectPickerDialog(
            projects = projects,
            selected = draft.projectUuid,
            onPick = {
                picker = null
                onChange(draft.inProject(it, labels))
            },
            onCreate = organizer::createProject,
            onDismiss = { picker = null },
        )
        Picker.LABELS -> LabelPickerDialog(
            scopeProject = project,
            labels = scopeLabels,
            selected = draft.labelUuids,
            onChange = { onChange(draft.copy(labelUuids = it)) },
            onCreate = { name -> organizer.createLabel(name, draft.projectUuid) },
            onEditLabels = { picker = Picker.EDIT_LABELS },
            onDismiss = { picker = null },
        )
        Picker.EDIT_LABELS -> LabelManagerDialog(
            scopeProject = project,
            labels = scopeLabels,
            organizer = organizer,
            onDismiss = { picker = Picker.LABELS },
        )
        Picker.ASSIGNEE -> if (project != null) {
            AssigneePickerDialog(
                project = project,
                selected = assignee?.id,
                onPick = {
                    picker = null
                    onChange(draft.copy(assigneeId = it))
                },
                onDismiss = { picker = null },
            )
        }
        null -> Unit
    }
}

/** A menu of [options], with a check by [selected]. */
@Composable
internal fun <T> ChoiceMenu(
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
internal const val OPEN_DELAY_MS = 300L

internal const val LINE_BREAK = '\n'

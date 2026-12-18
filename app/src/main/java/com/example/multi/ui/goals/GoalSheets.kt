package com.example.multi.ui.goals

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.multi.ui.components.optionColors
import com.example.multi.ui.tasks.EditorSheet
import com.example.multi.ui.tasks.LINE_BREAK
import com.example.multi.ui.tasks.OPEN_DELAY_MS
import com.example.multi.ui.tasks.PlainTextField
import com.example.multi.ui.theme.MultiTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The goal or mindset sheet over Weekly Goals, while [viewModel] has one open.
 * Discard offers Undo in [snackbars]. [onSave] and [onDelete] get the sheet
 * that's done, once it has slid away.
 */
@Composable
fun GoalEditorHost(
    viewModel: GoalEditorViewModel,
    snackbars: SnackbarHostState,
    onSave: (GoalsSheet) -> Unit,
    onDelete: (GoalsSheet) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    state.discarded?.let { discarded ->
        LaunchedEffect(discarded) {
            viewModel.consumeDiscarded()
            // Shown apart from this effect, which ends with what it just consumed.
            scope.launch {
                snackbars.currentSnackbarData?.dismiss()
                val result = snackbars.showSnackbar("Draft discarded", "Undo", duration = SnackbarDuration.Short)
                if (result == SnackbarResult.ActionPerformed) viewModel.undoDiscard(discarded)
            }
        }
    }
    val sheet = state.sheet ?: return
    // A sheet that comes back, as after Undo, slides in as a new one.
    key(sheet.opening) {
        val onDone = GoalsSheetActions(
            onSave = { viewModel.finish()?.let(onSave) },
            onDiscard = viewModel::discard,
            onClose = viewModel::close,
            onDelete = { viewModel.finish()?.let(onDelete) },
        )
        when (sheet) {
            is GoalSheet -> GoalEditorSheet(sheet, onChange = { viewModel.change(it) }, onDone)
            is MindsetSheet -> MindsetEditorSheet(sheet, onChange = { viewModel.change(it) }, onDone)
        }
    }
}

/** The ways out of a sheet. */
private class GoalsSheetActions(
    val onSave: () -> Unit,
    val onDiscard: () -> Unit,
    val onClose: () -> Unit,
    val onDelete: () -> Unit,
)

/**
 * DESIGN.md's goal sheet (#763), which creates and edits goals: the name, why
 * it matters, and how many days a week it's for.
 *
 * The sheet holds what is typed and hands every change to [onChange], so the
 * ViewModel always has the draft to save or keep.
 */
@Composable
private fun GoalEditorSheet(sheet: GoalSheet, onChange: (GoalSheet) -> Unit, actions: GoalsSheetActions) {
    // What the sheet shows: the draft it opened with, then every change typed or picked in it.
    var current by remember { mutableStateOf(sheet) }
    var name by remember { mutableStateOf(atEnd(sheet.form.name)) }
    var description by remember { mutableStateOf(atEnd(sheet.form.description)) }
    fun change(form: GoalForm) {
        current = current.copy(form = form)
        onChange(current)
    }
    val nameFocus = focusWhenOpen(sheet.isNew && sheet.form.name.isEmpty())

    GoalsEditorSheet(
        sheet = current,
        title = if (sheet.isNew) "New goal" else "Edit goal",
        saveText = if (sheet.isNew) "Create goal" else "Save",
        deleteText = "Delete goal",
        deleteTitle = "Delete “${sheet.start.name}”?",
        deleteDetail = "This can’t be undone. The days you did it stay in the goals calendar, and past weeks keep how it went.",
        actions = actions,
    ) {
        PlainTextField(
            value = name,
            onValueChange = { typed ->
                // A name is one line, even when it wraps or is pasted with line breaks.
                name = typed.copy(text = typed.text.replace(LINE_BREAK, ' '))
                change(current.form.copy(name = name.text))
            },
            placeholder = "Goal name",
            label = "Name",
            textStyle = MultiTheme.typography.itemTitle,
            imeAction = ImeAction.Next,
            modifier = Modifier.focusRequester(nameFocus),
        )
        PlainTextField(
            value = description,
            onValueChange = {
                description = it
                change(current.form.copy(description = it.text))
            },
            placeholder = "Add purpose to this goal",
            label = "Description",
            textStyle = MultiTheme.typography.body,
            textColor = MultiTheme.colors.muted,
        )
        FrequencyPicker(current.form.frequency) { change(current.form.copy(frequency = it)) }
    }
}

/** How many days a week: what it is, "3 times a week", over a 40 dp circle for each of 1 to 7, `accent` when chosen. */
@Composable
private fun FrequencyPicker(days: Int, onPick: (Int) -> Unit) {
    val colors = MultiTheme.colors
    HorizontalDivider(color = colors.line)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp),
    ) {
        Icon(Icons.Outlined.Repeat, contentDescription = null, tint = colors.muted, modifier = Modifier.size(20.dp))
        Text(frequencyText(days), style = MultiTheme.typography.body)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, bottom = 14.dp)
            .selectableGroup(),
    ) {
        GoalForm.FREQUENCIES.forEach { choice ->
            val isChosen = choice == days
            val (container, content) = optionColors(isChosen, colors)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(CircleShape)
                    .selectable(selected = isChosen, role = Role.RadioButton) { onPick(choice) },
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .background(container, CircleShape)
                        .clearAndSetSemantics { contentDescription = frequencyText(choice) },
                ) {
                    Text("$choice", style = MultiTheme.typography.body.copy(fontWeight = FontWeight(600)), color = content)
                }
            }
        }
    }
}

/** DESIGN.md's mindset sheet (#763): a few words to keep in mind this week. */
@Composable
private fun MindsetEditorSheet(sheet: MindsetSheet, onChange: (MindsetSheet) -> Unit, actions: GoalsSheetActions) {
    var current by remember { mutableStateOf(sheet) }
    var text by remember { mutableStateOf(atEnd(sheet.text)) }
    val textFocus = focusWhenOpen(sheet.isNew && sheet.text.isEmpty())

    GoalsEditorSheet(
        sheet = current,
        title = if (sheet.isNew) "New mindset" else "Edit mindset",
        saveText = "Save",
        deleteText = "Delete mindset",
        deleteTitle = "Delete this mindset?",
        deleteDetail = "This can’t be undone.",
        actions = actions,
    ) {
        PlainTextField(
            value = text,
            onValueChange = {
                text = it
                current = current.copy(text = it.text)
                onChange(current)
            },
            placeholder = "e.g., Loving Jesus",
            label = "Mindset",
            textStyle = MultiTheme.typography.itemTitle,
            modifier = Modifier
                .focusRequester(textFocus)
                .padding(bottom = 8.dp),
        )
    }
}

/** What both sheets share: the editor sheet, which keeps what was typed, with a way to delete what it edits. */
@Composable
private fun GoalsEditorSheet(
    sheet: GoalsSheet,
    title: String,
    saveText: String,
    deleteText: String,
    deleteTitle: String,
    deleteDetail: String,
    actions: GoalsSheetActions,
    content: @Composable ColumnScope.() -> Unit,
) {
    var deleting by rememberSaveable { mutableStateOf(false) }
    EditorSheet(
        title = title,
        saveText = saveText,
        canSave = sheet.canSave,
        onSave = actions.onSave,
        onDiscard = actions.onDiscard,
        onClose = actions.onClose,
        headerActions = {
            if (!sheet.isNew) {
                IconButton(onClick = { deleting = true }) {
                    Icon(Icons.Outlined.Delete, contentDescription = deleteText, tint = MultiTheme.colors.muted)
                }
            }
        },
        footerNote = "Closing keeps your draft.",
    ) { hideThen ->
        content()
        if (deleting) {
            DeleteForeverDialog(
                title = deleteTitle,
                detail = deleteDetail,
                confirmText = deleteText,
                onConfirm = { hideThen(actions.onDelete) },
                onDismiss = { deleting = false },
            )
        }
    }
}

/**
 * Asks before something is deleted that the trash doesn't keep: a goal, a
 * mindset or a past week. It closes itself with [onDismiss].
 */
@Composable
internal fun DeleteForeverDialog(
    title: String,
    detail: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MultiTheme.colors.raised,
        title = { Text(title) },
        text = { Text(detail) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onConfirm()
                },
                colors = ButtonDefaults.textButtonColors(contentColor = MultiTheme.colors.danger),
            ) { Text(confirmText) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** [text] with the cursor at its end, where the person goes on typing. */
private fun atEnd(text: String) = TextFieldValue(text, TextRange(text.length))

/** Puts the cursor in the field with the [FocusRequester] it returns if it [should], once the sheet is on screen. */
@Composable
private fun focusWhenOpen(should: Boolean): FocusRequester {
    val focus = remember { FocusRequester() }
    if (should) {
        LaunchedEffect(Unit) {
            // So the keyboard comes up with the sheet.
            delay(OPEN_DELAY_MS)
            runCatching { focus.requestFocus() }
        }
    }
    return focus
}

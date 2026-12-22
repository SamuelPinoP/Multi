package com.example.multi.ui.tasks

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.SubdirectoryArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.multi.Label
import com.example.multi.Task
import com.example.multi.ui.theme.MultiTheme
import java.time.LocalDate

/** What a task's sheet does with its subtasks. [TasksViewModel] does it; previews and tests pass a stand-in. */
interface SubtaskActions {
    /** Adds a subtask called [title] to the open task at once. [onFailure] runs when it couldn't be saved. */
    fun addSubtask(title: String, onFailure: () -> Unit)
    fun toggleSubtask(subtask: Task)
    fun openSubtask(subtask: Task)
    fun openParent()
}

/**
 * The subtasks in their task's sheet (#855): how many are done, a row for each
 * to check off or open, and a field for the next one, which Done on the
 * keyboard and Add both add, ready for another.
 *
 * @param typed what is in that field, which [onType] changes.
 * @param labels every label in use.
 */
@Composable
internal fun SubtasksSection(
    subtasks: List<Task>,
    today: LocalDate,
    labels: List<Label>,
    assigneeOf: (Task) -> String?,
    typed: TextFieldValue,
    onType: (TextFieldValue) -> Unit,
    onAdd: () -> Unit,
    onFocus: () -> Unit,
    onToggle: (Task) -> Unit,
    onOpen: (Task) -> Unit,
) {
    val colors = MultiTheme.colors
    val progress = SubtaskProgress.of(subtasks)
    Column(Modifier.padding(bottom = 8.dp)) {
        HorizontalDivider(color = colors.line)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp)
                .semantics(mergeDescendants = true) { heading() },
        ) {
            Text(
                text = "SUBTASKS",
                style = MultiTheme.typography.label,
                color = colors.muted,
                modifier = Modifier.semantics { contentDescription = "Subtasks" },
            )
            if (progress != null) {
                Text(
                    text = progress.short,
                    style = MultiTheme.typography.numbers,
                    color = colors.muted,
                    modifier = Modifier.semantics { contentDescription = progress.spoken },
                )
            }
        }
        subtasks.forEach { subtask ->
            TaskRow(
                task = subtask,
                today = today,
                project = null,
                labels = labels.filter { it.uuid in subtask.labelUuids },
                onOpen = { onOpen(subtask) },
                onToggleDone = { onToggle(subtask) },
                assignee = assigneeOf(subtask),
            )
            HorizontalDivider(color = colors.line, modifier = Modifier.padding(start = TaskRowTextStart))
        }
        NewSubtaskField(typed, onType, onAdd, onFocus, count = subtasks.size)
    }
}

/** @param count how many subtasks are above it: it stays in view while it's typed in and they push it down. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NewSubtaskField(
    typed: TextFieldValue,
    onType: (TextFieldValue) -> Unit,
    onAdd: () -> Unit,
    onFocus: () -> Unit,
    count: Int,
) {
    val colors = MultiTheme.colors
    val textStyle = MultiTheme.typography.rowTitle.copy(color = colors.ink)
    val view = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(count) { if (focused) view.bringIntoView() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(view)
            .heightIn(min = 56.dp)
            .padding(start = 2.dp, end = 4.dp),
    ) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Add, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
        }
        BasicTextField(
            value = typed,
            onValueChange = onType,
            singleLine = true,
            textStyle = textStyle,
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            // The keyboard stays for the next one, and goes when there's nothing to add.
            keyboardActions = KeyboardActions(onDone = { if (typed.text.isBlank()) defaultKeyboardAction(ImeAction.Done) else onAdd() }),
            decorationBox = { field ->
                Box(Modifier.padding(vertical = 14.dp)) {
                    if (typed.text.isEmpty()) {
                        // TalkBack would read it after the field's name, which already says it.
                        Text(NEW_SUBTASK, style = textStyle, color = colors.muted, modifier = Modifier.clearAndSetSemantics {})
                    }
                    field()
                }
            },
            modifier = Modifier
                .weight(1f)
                .onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) onFocus()
                }
                .semantics { contentDescription = NEW_SUBTASK },
        )
        if (typed.text.isNotBlank()) TextButton(onClick = onAdd) { Text("Add") }
    }
}

/** At the top of a subtask's sheet, the task it's part of. A tap opens that one's sheet. */
@Composable
internal fun ParentLine(parent: Task, onOpen: () -> Unit) {
    val colors = MultiTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onOpen)
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp),
    ) {
        Icon(Icons.Outlined.SubdirectoryArrowRight, contentDescription = null, tint = colors.accent, modifier = Modifier.size(17.dp))
        Text(
            text = "Subtask of ${parent.title}",
            style = MultiTheme.typography.secondary,
            color = colors.accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal const val NEW_SUBTASK = "Add a subtask"

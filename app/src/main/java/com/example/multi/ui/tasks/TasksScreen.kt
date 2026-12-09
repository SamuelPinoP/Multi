package com.example.multi.ui.tasks

import android.content.res.Configuration
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material.ripple.rememberRipple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.TaskStatus
import com.example.multi.ui.components.EmptyState
import com.example.multi.ui.components.MultiCard
import com.example.multi.ui.components.Pill
import com.example.multi.ui.components.PillTone
import com.example.multi.ui.components.SegmentedControl
import com.example.multi.ui.theme.MultiMotion
import com.example.multi.ui.theme.MultiTheme
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Where a task row's text starts: past the check ring's 48 dp target. Dividers start here too. */
private val TextStart = 50.dp

/**
 * The task list: a summary, All, Active and Done, the open tasks in their
 * groups, and the done ones folded at the bottom; the New task button; the
 * sheet of the task being written; and the snackbar that offers Undo.
 */
@Composable
fun TasksScreen(
    state: TasksUiState,
    onNewTask: () -> Unit,
    onOpenTask: (Task) -> Unit,
    onToggleDone: (Task) -> Unit,
    onDraftChange: (TaskDraft) -> Unit,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onCloseEditor: () -> Unit,
    onMoveToTrash: () -> Unit,
    onUndo: (TasksMessage) -> Unit,
    onMessageShown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var filter by rememberSaveable { mutableStateOf(TaskFilter.ALL) }
    var doneExpanded by rememberSaveable { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    state.message?.let { message ->
        LaunchedEffect(message) {
            onMessageShown()
            // Shown apart from this effect, so the next message doesn't cut its Undo short.
            scope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                val result = when (message) {
                    is TasksMessage.Completed ->
                        snackbarHostState.showSnackbar("Task done", "Undo", duration = SnackbarDuration.Short)
                    is TasksMessage.MovedToTrash ->
                        snackbarHostState.showSnackbar("Task moved to the trash", "Undo", duration = SnackbarDuration.Long)
                    is TasksMessage.DraftDiscarded ->
                        snackbarHostState.showSnackbar("Draft discarded", "Undo", duration = SnackbarDuration.Short)
                    is TasksMessage.Error -> snackbarHostState.showSnackbar(message.text)
                }
                if (result == SnackbarResult.ActionPerformed) onUndo(message)
            }
        }
    }

    Box(modifier.fillMaxSize()) {
        if (state.isEmpty) {
            EmptyState(
                icon = Icons.Outlined.TaskAlt,
                title = "No tasks yet",
                subtitle = "Add what you need to do, with a due date and a priority. Everything stays on this phone.",
                actionLabel = "New task",
                onAction = onNewTask,
                modifier = Modifier.align(Alignment.Center),
            )
        } else if (!state.isLoading) {
            TaskList(
                state = state,
                filter = filter,
                onFilter = { filter = it },
                doneExpanded = doneExpanded || filter == TaskFilter.DONE,
                onToggleDoneSection = { doneExpanded = !doneExpanded },
                onOpenTask = onOpenTask,
                onToggleDone = onToggleDone,
            )
        }

        Column(
            horizontalAlignment = Alignment.End,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            SnackbarHost(snackbarHostState)
            if (!state.isEmpty && !state.isLoading) {
                ExtendedFloatingActionButton(
                    onClick = onNewTask,
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text("New task") },
                    shape = MaterialTheme.shapes.small,
                    containerColor = MultiTheme.colors.accent,
                    contentColor = MultiTheme.colors.accentInk,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }

    state.editor?.let { draft ->
        TaskEditorSheet(
            draft = draft,
            today = state.today,
            onChange = onDraftChange,
            onSave = onSave,
            onDiscard = onDiscard,
            onClose = onCloseEditor,
            onMoveToTrash = onMoveToTrash,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TaskList(
    state: TasksUiState,
    filter: TaskFilter,
    onFilter: (TaskFilter) -> Unit,
    doneExpanded: Boolean,
    onToggleDoneSection: () -> Unit,
    onOpenTask: (Task) -> Unit,
    onToggleDone: (Task) -> Unit,
) {
    val colors = MultiTheme.colors
    val sections = state.sections.filteredBy(filter)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        // Ends with room for the New task button, so it never covers the last row.
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = MultiTheme.spacing.fabClearance),
    ) {
        item(key = "summary") {
            Text(
                text = summary(state.openCount, state.overdueCount),
                style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp),
                color = colors.muted,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        item(key = "filter") {
            SegmentedControl(
                options = TaskFilter.entries,
                selected = filter,
                onSelect = onFilter,
                label = { it.label },
                modifier = Modifier.padding(top = 14.dp, bottom = 4.dp),
            )
        }
        if (sections.isEmpty()) {
            item(key = "empty") {
                if (filter == TaskFilter.DONE) {
                    EmptyState(
                        icon = Icons.Outlined.TaskAlt,
                        title = "Nothing done yet",
                        subtitle = "Tasks you check off show here.",
                    )
                } else {
                    EmptyState(
                        icon = Icons.Outlined.TaskAlt,
                        title = "Nothing left to do",
                        subtitle = "Every task is done.",
                    )
                }
            }
        }
        sections.forEach { section ->
            val foldable = section.kind == TaskSectionKind.DONE && filter == TaskFilter.ALL
            item(key = "header-${section.kind}") {
                TaskSectionHeader(
                    section = section,
                    foldable = foldable,
                    expanded = doneExpanded,
                    onToggle = onToggleDoneSection,
                    modifier = Modifier.animateItemPlacement(),
                )
            }
            if (!foldable || doneExpanded) {
                item(key = "card-${section.kind}") {
                    MultiCard(
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier
                            .animateItemPlacement()
                            .animateContentSize(tween(MultiMotion.DurationMedium, easing = MultiMotion.EasingEmphasized)),
                    ) {
                        Column {
                            section.tasks.forEachIndexed { index, task ->
                                if (index > 0) HorizontalDivider(color = colors.line, modifier = Modifier.padding(start = TextStart))
                                TaskRow(
                                    task = task,
                                    today = state.today,
                                    onOpen = { onOpenTask(task) },
                                    onToggleDone = { onToggleDone(task) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** "6 open · 1 overdue", as AI Multi sums up the list. */
internal fun summary(openCount: Int, overdueCount: Int): String = when {
    openCount == 0 -> "No open tasks"
    overdueCount == 0 -> "$openCount open"
    else -> "$openCount open · $overdueCount overdue"
}

/** A group's label, such as OVERDUE 1, in capitals. Done folds and unfolds with a tap. */
@Composable
private fun TaskSectionHeader(
    section: TaskSection,
    foldable: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MultiTheme.colors
    val color = if (section.kind == TaskSectionKind.OVERDUE) colors.danger else colors.muted
    val count = section.tasks.size
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(top = 10.dp)
            .then(
                if (foldable) {
                    Modifier
                        .clip(MaterialTheme.shapes.small)
                        .clickable(role = Role.Button, onClickLabel = if (expanded) "Fold" else "Show", onClick = onToggle)
                        .semantics { stateDescription = if (expanded) "Shown" else "Folded" }
                } else {
                    Modifier
                }
            )
            .semantics(mergeDescendants = true) {
                heading()
                contentDescription = "${section.kind.title}, $count ${if (count == 1) "task" else "tasks"}"
            }
            .padding(start = 4.dp),
    ) {
        if (foldable) {
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandMore else Icons.Default.ChevronRight,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            text = section.kind.title.uppercase(),
            style = MultiTheme.typography.label,
            color = color,
            modifier = Modifier.padding(start = if (foldable) 4.dp else 0.dp, end = 8.dp),
        )
        Text(text = count.toString(), style = MultiTheme.typography.numbers, color = color)
    }
}

/**
 * DESIGN.md's list row: the check ring, the title, then the due date in the
 * color of what it means and whether the task is in progress, and the
 * priority on the right. TalkBack reads the title, due date, priority and
 * status; the ring says "Mark done", and a tap anywhere else opens the task.
 */
@Composable
fun TaskRow(
    task: Task,
    today: LocalDate,
    onOpen: () -> Unit,
    onToggleDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MultiTheme.colors
    val due = rowDueLabel(task, today)
    val overdue = due?.tone == DueTone.OVERDUE
    val description = taskDescription(task, today)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClickLabel = "Edit", onClick = onOpen)
            .padding(start = 2.dp, end = 14.dp),
    ) {
        CheckRing(done = task.isDone, overdue = overdue, onToggle = onToggleDone)
        Column(
            verticalArrangement = Arrangement.spacedBy(1.dp),
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 9.dp)
                .clearAndSetSemantics { contentDescription = description },
        ) {
            Text(
                text = task.title,
                style = MultiTheme.typography.rowTitle,
                color = if (task.isDone) colors.muted else colors.ink,
                textDecoration = if (task.isDone) TextDecoration.LineThrough else null,
            )
            if (due != null || task.status == TaskStatus.IN_PROGRESS) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (due != null) {
                        Text(
                            text = due.text,
                            style = MultiTheme.typography.secondary.copy(
                                fontWeight = if (due.tone == DueTone.LATER) FontWeight.Normal else FontWeight(550),
                            ),
                            color = due.tone.color(),
                        )
                    }
                    if (task.status == TaskStatus.IN_PROGRESS) {
                        Text(
                            text = TaskStatus.IN_PROGRESS.label,
                            style = MultiTheme.typography.secondary.copy(fontWeight = FontWeight(550)),
                            color = colors.accent,
                        )
                    }
                }
            }
        }
        if (task.priority != TaskPriority.NONE) {
            Box(Modifier.padding(start = 8.dp).clearAndSetSemantics {}) {
                Pill(text = task.priority.label, tone = if (task.isDone) PillTone.Neutral else task.priority.tone)
            }
        }
    }
}

/** The color a due date takes for what it means: late, today, soon, or later. */
@Composable
private fun DueTone.color(): Color {
    val colors = MultiTheme.colors
    return when (this) {
        DueTone.OVERDUE -> colors.danger
        DueTone.TODAY -> colors.success
        DueTone.SOON -> colors.warning
        DueTone.LATER -> colors.muted
    }
}

/** Urgent and High stand out in red and Medium in amber, as DESIGN.md colors them; Low stays quiet. */
internal val TaskPriority.tone: PillTone
    get() = when (this) {
        TaskPriority.URGENT, TaskPriority.HIGH -> PillTone.Danger
        TaskPriority.MEDIUM -> PillTone.Warning
        TaskPriority.LOW, TaskPriority.NONE -> PillTone.Neutral
    }

/**
 * The 22 dp check ring in its 48 dp target: `muted`, or `danger` when the task
 * is overdue, and filled with `success` once it is done.
 */
@Composable
private fun CheckRing(done: Boolean, overdue: Boolean, onToggle: () -> Unit) {
    val colors = MultiTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .toggleable(
                value = done,
                interactionSource = remember { MutableInteractionSource() },
                indication = rememberRipple(bounded = false, radius = 20.dp),
                role = Role.Checkbox,
                onValueChange = { onToggle() },
            )
            .semantics { contentDescription = "Mark done" },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .then(
                    if (done) {
                        Modifier.background(colors.success)
                    } else {
                        Modifier.border(1.75.dp, if (overdue) colors.danger else colors.muted, CircleShape)
                    }
                ),
        ) {
            if (done) Icon(Icons.Default.Check, contentDescription = null, tint = colors.successInk, modifier = Modifier.size(15.dp))
        }
    }
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7, heightDp = 640)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, heightDp = 640, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun TasksScreenPreview() {
    val today = LocalDate.of(2026, 12, 7)
    val tasks = listOf(
        Task(1, "Pay the electricity bill", priority = TaskPriority.HIGH, dueDate = today.minusDays(1)),
        Task(2, "Call the bank about the card", priority = TaskPriority.MEDIUM, dueDate = today, status = TaskStatus.IN_PROGRESS),
        Task(3, "Return the library books", dueDate = today),
        Task(4, "Renew the car insurance", priority = TaskPriority.MEDIUM, dueDate = today.plusDays(4)),
        Task(5, "Plan Lisa's birthday dinner", dueDate = today.plusDays(12)),
        Task(6, "Buy groceries", status = TaskStatus.DONE, completedAt = 1),
    )
    MultiTheme {
        TasksScreen(
            state = TasksUiState(sections = taskSections(tasks, today), today = today, isLoading = false),
            onNewTask = {}, onOpenTask = {}, onToggleDone = {}, onDraftChange = {}, onSave = {}, onDiscard = {},
            onCloseEditor = {}, onMoveToTrash = {}, onUndo = {}, onMessageShown = {},
        )
    }
}

package com.example.multi.ui.tasks

import android.content.res.Configuration
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.FilterAltOff
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material.ripple.createRippleModifierNode
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.Label
import com.example.multi.LabelColor
import com.example.multi.Project
import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.TaskStatus
import com.example.multi.ui.components.ColorDot
import com.example.multi.ui.components.EmptyState
import com.example.multi.ui.components.LabelChip
import com.example.multi.ui.components.MultiCard
import com.example.multi.ui.components.Pill
import com.example.multi.ui.components.PillTone
import com.example.multi.ui.components.SegmentedControl
import com.example.multi.ui.theme.MultiMotion
import com.example.multi.ui.theme.MultiTheme
import java.time.LocalDate

/** Where a task row's text starts: past the check ring's 48 dp target. Dividers start here too. */
internal val TaskRowTextStart = 50.dp

/** Which of the list's filter dialogs is open. */
private enum class FilterDialog { PROJECTS, LABELS }

/**
 * The task list: a summary, All, Active and Done, the Project and Labels
 * filters, the open tasks in their groups, and the done ones folded at the
 * bottom. A task tapped opens in the task sheet, which the app's shell shows
 * over every screen ([TaskSheetHost]), as it does New task from the + (#758).
 *
 * With a [stat], it lists only the tasks that number on Home counts (#760),
 * all of them, whatever the filters show, so the list matches the number.
 *
 * @param isOneProject whether [state] has the tasks of one project only (#901), whose name the page has: the Project and
 *   Labels filters are for the list with all of them.
 */
@Composable
fun TasksScreen(
    state: TasksUiState,
    onNewTask: () -> Unit,
    onOpenTask: (Task) -> Unit,
    onToggleDone: (Task) -> Unit,
    onProjectFilter: (Set<String?>) -> Unit,
    onLabelFilter: (Set<String>) -> Unit,
    onClearFilters: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    stat: TaskStat? = null,
    isOneProject: Boolean = false,
) {
    var filter by rememberSaveable { mutableStateOf(TaskFilter.ALL) }
    var filterDialog by rememberSaveable { mutableStateOf<FilterDialog?>(null) }
    var doneExpanded by rememberSaveable { mutableStateOf(false) }

    Box(modifier.fillMaxSize()) {
        if (state.isEmpty) {
            EmptyState(
                icon = Icons.Outlined.TaskAlt,
                title = "No tasks yet",
                subtitle = "Add what you need to do, with a due date and a priority.",
                actionLabel = "New task",
                onAction = onNewTask,
                modifier = Modifier.align(Alignment.Center),
            )
        } else if (!state.isLoading) {
            TaskList(
                state = state,
                listState = listState,
                stat = stat,
                isOneProject = isOneProject,
                filter = filter,
                onFilter = { filter = it },
                onOpenFilter = { filterDialog = it },
                onClearFilters = onClearFilters,
                doneExpanded = doneExpanded || filter == TaskFilter.DONE,
                onToggleDoneSection = { doneExpanded = !doneExpanded },
                onOpenTask = onOpenTask,
                onToggleDone = onToggleDone,
            )
        }
    }

    when (filterDialog) {
        FilterDialog.PROJECTS -> ProjectFilterDialog(
            projects = state.projects,
            selected = state.filter.projects,
            onChange = onProjectFilter,
            onDismiss = { filterDialog = null },
        )
        FilterDialog.LABELS -> LabelFilterDialog(
            labels = state.labels,
            projects = state.projects,
            selected = state.filter.labels,
            onChange = onLabelFilter,
            onDismiss = { filterDialog = null },
        )
        null -> Unit
    }
}

@Composable
private fun TaskList(
    state: TasksUiState,
    listState: LazyListState,
    stat: TaskStat?,
    isOneProject: Boolean,
    filter: TaskFilter,
    onFilter: (TaskFilter) -> Unit,
    onOpenFilter: (FilterDialog) -> Unit,
    onClearFilters: () -> Unit,
    doneExpanded: Boolean,
    onToggleDoneSection: () -> Unit,
    onOpenTask: (Task) -> Unit,
    onToggleDone: (Task) -> Unit,
) {
    val colors = MultiTheme.colors
    val sections = if (stat == null) state.sections.filteredBy(filter) else statSections(state.tasks, state.today, state.zone, stat)
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = MultiTheme.spacing.xl),
    ) {
        if (stat == null) {
            listTop(state, filter, onFilter)
            if (!isOneProject) filterButtons(state, onOpenFilter)
        }
        if (sections.isEmpty()) {
            item(key = "empty") {
                if (stat != null) {
                    EmptyState(icon = Icons.Outlined.TaskAlt, title = stat.emptyTitle, subtitle = stat.emptySubtitle)
                } else if (state.sections.isEmpty() && state.filter.isActive) {
                    EmptyState(
                        icon = Icons.Outlined.FilterAltOff,
                        title = "No tasks match",
                        subtitle = "No task is in the projects or has the labels you chose.",
                        actionLabel = "Clear filters",
                        actionIcon = Icons.Outlined.FilterAltOff,
                        onAction = onClearFilters,
                    )
                } else if (filter == TaskFilter.DONE) {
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
            val foldable = stat == null && section.kind == TaskSectionKind.DONE && filter == TaskFilter.ALL
            item(key = "header-${section.kind}") {
                TaskSectionHeader(
                    section = section,
                    foldable = foldable,
                    expanded = doneExpanded,
                    onToggle = onToggleDoneSection,
                    modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
                )
            }
            if (!foldable || doneExpanded) {
                item(key = "card-${section.kind}") {
                    MultiCard(
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier
                            .animateItem(fadeInSpec = null, fadeOutSpec = null)
                            .animateContentSize(tween(MultiMotion.DurationMedium, easing = MultiMotion.EasingEmphasized)),
                    ) {
                        Column {
                            section.tasks.forEachIndexed { index, task ->
                                if (index > 0) HorizontalDivider(color = colors.line, modifier = Modifier.padding(start = TaskRowTextStart))
                                TaskRow(
                                    task = task,
                                    today = state.today,
                                    project = task.projectUuid?.takeIf { !isOneProject }?.let(state.projectsByUuid::get),
                                    labels = state.labelsOf(task),
                                    onOpen = { onOpenTask(task) },
                                    onToggleDone = { onToggleDone(task) },
                                    parent = state.family.parentOf(task)?.title,
                                    progress = state.family.progressOf(task),
                                    assignee = state.family.assigneeOf(task),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The list's top: its summary, and All, Active and Done. */
private fun LazyListScope.listTop(state: TasksUiState, filter: TaskFilter, onFilter: (TaskFilter) -> Unit) {
    item(key = "summary") {
        Text(
            text = summary(state.openCount, state.overdueCount),
            style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp),
            color = MultiTheme.colors.muted,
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
}

/** The Project and Labels filters, once there's something to filter by. */
private fun LazyListScope.filterButtons(state: TasksUiState, onOpenFilter: (FilterDialog) -> Unit) {
    val byProject = state.projects.isNotEmpty() || state.filter.projects.isNotEmpty()
    val byLabel = state.labels.isNotEmpty() || state.filter.labels.isNotEmpty()
    if (byProject || byLabel) {
        item(key = "filters") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (byProject) {
                    FilterButton(
                        icon = Icons.Outlined.Folder,
                        text = projectFilterText(state.filter.projects, state.projectsByUuid),
                        description = "Filter by project",
                        active = state.filter.projects.isNotEmpty(),
                        onClick = { onOpenFilter(FilterDialog.PROJECTS) },
                    )
                }
                if (byLabel) {
                    FilterButton(
                        icon = Icons.Outlined.Sell,
                        text = labelFilterText(state.filter.labels),
                        description = "Filter by label",
                        active = state.filter.labels.isNotEmpty(),
                        onClick = { onOpenFilter(FilterDialog.LABELS) },
                    )
                }
            }
        }
    }
}

/** What a number's list says when it has no task. */
private val TaskStat.emptyTitle: String
    get() = when (this) {
        TaskStat.DUE_TODAY -> "Nothing due today"
        TaskStat.OVERDUE -> "Nothing overdue"
        TaskStat.DONE_THIS_WEEK -> "Nothing done this week"
    }

private val TaskStat.emptySubtitle: String
    get() = when (this) {
        TaskStat.DUE_TODAY -> "Tasks due today show here."
        TaskStat.OVERDUE -> "Tasks past their due date show here."
        TaskStat.DONE_THIS_WEEK -> "Tasks you check off show here for $STAT_DAYS days."
    }

/**
 * One of the list's filters, as AI Multi's Filter buttons look: `line` and
 * `surface` while it shows every task, and `accent` on `accent-soft` once it
 * filters, with what it shows: "Labels: 2". TalkBack reads what it filters,
 * the [description], first: "Filter by label: Labels: 2".
 */
@Composable
private fun FilterButton(icon: ImageVector, text: String, description: String, active: Boolean, onClick: () -> Unit) {
    val colors = MultiTheme.colors
    val shape = MaterialTheme.shapes.small
    val content = if (active) colors.accent else colors.ink
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(shape)
            .border(1.dp, if (active) colors.accent else colors.line, shape)
            .background(if (active) colors.accentSoft else colors.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 36.dp)
            .padding(horizontal = 12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(17.dp))
        Text(
            text = text,
            style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight(550)),
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { contentDescription = "$description: $text" },
        )
        Icon(Icons.Default.ExpandMore, contentDescription = null, tint = content, modifier = Modifier.size(16.dp))
    }
}

/** "6 open · 1 overdue", as AI Multi sums up the list. */
internal fun summary(openCount: Int, overdueCount: Int): String = when {
    openCount == 0 -> "No open tasks"
    overdueCount == 0 -> "$openCount open"
    else -> "$openCount open · $overdueCount overdue"
}

/** A group's label, such as OVERDUE 1, in capitals. Done folds and unfolds with a tap. TalkBack reads "Overdue, 1 task". */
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
            .semantics(mergeDescendants = true) { heading() }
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
            modifier = Modifier
                .padding(start = if (foldable) 4.dp else 0.dp, end = 8.dp)
                .semantics { contentDescription = section.kind.title },
        )
        Text(
            text = count.toString(),
            style = MultiTheme.typography.numbers,
            color = color,
            modifier = Modifier.semantics { contentDescription = if (count == 1) "1 task" else "$count tasks" },
        )
    }
}

/**
 * DESIGN.md's list row: the check ring, the title, then its details (see
 * [TaskDetails]), then up to two of its [labels] and how many more, and the
 * priority on the right. TalkBack reads them all, as [taskDescription] words
 * them; the ring says "Mark done", and a tap anywhere else opens the task.
 *
 * @param parent the title of the task it's a subtask of, when it doesn't show inside that one.
 * @param progress how many of its subtasks are done, when it has any.
 * @param assignee the name of the person it's assigned to.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskRow(
    task: Task,
    today: LocalDate,
    project: Project?,
    labels: List<Label>,
    onOpen: () -> Unit,
    onToggleDone: () -> Unit,
    modifier: Modifier = Modifier,
    parent: String? = null,
    progress: SubtaskProgress? = null,
    assignee: String? = null,
) {
    val colors = MultiTheme.colors
    val due = rowDueLabel(task, today)
    val overdue = due?.tone == DueTone.OVERDUE
    val description = taskDescription(
        task, today, project = project?.name, labels = labels.map { it.name }, parent = parent, progress = progress, assignee = assignee,
    )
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
            if (parent != null) {
                Text(
                    text = "Subtask of $parent",
                    style = MultiTheme.typography.secondary,
                    color = colors.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TaskDetails(task, due, project, progress, assignee)
            if (labels.isNotEmpty()) {
                // Two at most, then how many more, as AI Multi's rows show them.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(top = 3.dp),
                ) {
                    labels.take(ROW_LABELS_MAX).forEach { LabelChip(it) }
                    if (labels.size > ROW_LABELS_MAX) {
                        Text(
                            text = "+${labels.size - ROW_LABELS_MAX}",
                            style = MultiTheme.typography.small.copy(fontWeight = FontWeight(550)),
                            color = colors.muted,
                            modifier = Modifier.align(Alignment.CenterVertically),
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

/**
 * The line under a task's title: its [due] date in the color of what it means,
 * whether it's in progress, how many of its subtasks are done, its [project],
 * and the person it's assigned to. There's none when the task has none of
 * these.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TaskDetails(
    task: Task,
    due: DueLabel?,
    project: Project?,
    progress: SubtaskProgress? = null,
    assignee: String? = null,
) {
    if (due == null && task.status != TaskStatus.IN_PROGRESS && project == null && progress == null && assignee == null) return
    val colors = MultiTheme.colors
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
        if (progress != null) Detail(progress.short) { DetailIcon(Icons.Outlined.Checklist) }
        if (project != null) Detail(project.name) { ColorDot(project.color) }
        if (assignee != null) Detail(assignee) { DetailIcon(Icons.Outlined.Person) }
    }
}

/** One of a task's details in `muted`, after its [mark]. */
@Composable
private fun Detail(text: String, mark: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        mark()
        Text(
            text = text,
            style = MultiTheme.typography.secondary,
            color = MultiTheme.colors.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DetailIcon(icon: ImageVector) {
    Icon(icon, contentDescription = null, tint = MultiTheme.colors.muted, modifier = Modifier.size(15.dp))
}

/** How many labels a row shows before "+1". */
private const val ROW_LABELS_MAX = 2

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
 * The check ring, [size] wide in its 48 dp target: `muted`, or `danger` when
 * the task is overdue, and filled with `success` once it is done.
 */
@Composable
internal fun CheckRing(done: Boolean, overdue: Boolean, onToggle: () -> Unit, size: Dp = 22.dp) {
    val colors = MultiTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .toggleable(
                value = done,
                interactionSource = remember { MutableInteractionSource() },
                indication = IconButtonRipple(LocalContentColor.current),
                role = Role.Checkbox,
                onValueChange = { onToggle() },
            )
            .semantics { contentDescription = "Mark done" },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(size)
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

/**
 * The round ripple of Material3 1.2's icon buttons. Compose 1.7 made `rememberRipple()` an error, and Material3 1.2
 * has no `ripple()` yet (#819): once Material3 is 1.3 or newer, `ripple(bounded = false, radius = 20.dp)` replaces it.
 */
private data class IconButtonRipple(private val color: Color) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        createRippleModifierNode(interactionSource, bounded = false, radius = 20.dp, color = { color }) {
            // Material3 1.2's state layer opacities, which its own ripple used.
            RippleAlpha(draggedAlpha = 0.16f, focusedAlpha = 0.12f, hoveredAlpha = 0.08f, pressedAlpha = 0.12f)
        }
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7, heightDp = 640)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, heightDp = 640, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun TasksScreenPreview() {
    val today = LocalDate.of(2026, 12, 7)
    val home = Project("home", "Home", LabelColor.BLUE.value)
    val labels = listOf(Label("bills", "Bills", LabelColor.RED.value), Label("errands", "Errands", LabelColor.GREEN.value))
    val tasks = listOf(
        Task(1, "Pay the electricity bill", priority = TaskPriority.HIGH, dueDate = today.minusDays(1), labelUuids = setOf("bills")),
        Task(2, "Call the bank about the card", priority = TaskPriority.MEDIUM, dueDate = today, status = TaskStatus.IN_PROGRESS),
        Task(3, "Return the library books", dueDate = today, labelUuids = setOf("errands")),
        Task(4, "Fix the kitchen tap", priority = TaskPriority.MEDIUM, dueDate = today.plusDays(4), projectUuid = "home"),
        Task(5, "Plan Lisa's birthday dinner", dueDate = today.plusDays(12)),
        Task(6, "Buy groceries", status = TaskStatus.DONE, completedAt = 1, labelUuids = setOf("errands")),
    )
    MultiTheme {
        TasksScreen(
            state = TasksUiState(
                sections = taskSections(tasks, today), today = today, isLoading = false, tasks = tasks,
                labels = labels, projects = listOf(home),
            ),
            onNewTask = {}, onOpenTask = {}, onToggleDone = {}, onProjectFilter = {}, onLabelFilter = {},
            onClearFilters = {},
        )
    }
}

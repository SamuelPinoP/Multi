package com.example.multi.ui.home

import android.content.res.Configuration
import android.text.format.DateFormat
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.example.multi.Event
import com.example.multi.Label
import com.example.multi.LabelColor
import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.ui.components.EmptyState
import com.example.multi.ui.components.MultiCard
import com.example.multi.ui.components.Pill
import com.example.multi.ui.components.PillTone
import com.example.multi.ui.components.rememberTyped
import com.example.multi.ui.tasks.ChoiceMenu
import com.example.multi.ui.tasks.DueDateDialog
import com.example.multi.ui.tasks.PRIORITY_MENU_ORDER
import com.example.multi.ui.tasks.TaskRow
import com.example.multi.ui.tasks.TaskRowTextStart
import com.example.multi.ui.tasks.TaskStat
import com.example.multi.ui.tasks.dueChipLabel
import com.example.multi.ui.tasks.label
import com.example.multi.ui.tasks.tone
import com.example.multi.ui.theme.MultiMotion
import com.example.multi.ui.theme.MultiTheme
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What the person can do on Home. */
class HomeActions(
    val onType: (String) -> Boolean,
    val onAdd: () -> Boolean,
    val onPickDate: (LocalDate?) -> Unit,
    val onPickPriority: (TaskPriority) -> Unit,
    val onOpenStat: (TaskStat) -> Unit,
    val onOpenTasks: () -> Unit,
    val onOpenTask: (Task) -> Unit,
    val onToggleDone: (Task) -> Unit,
    val onOpenGoals: () -> Unit,
    val onOpenEvent: (Event) -> Unit,
)

/**
 * Home (#760), as DESIGN.md draws it: the day, a greeting and what is due;
 * the next event today and the one after it (#826); the tasks due today,
 * overdue and done this week; the quick add line; the Focus list; and this
 * week's goals. A new person is welcomed instead of the numbers and the lists.
 */
@Composable
fun HomeScreen(
    state: HomeUiState,
    quickAddText: String,
    actions: HomeActions,
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState(),
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = MultiTheme.spacing.xl),
    ) {
        Header(state)
        state.next?.let { NextEventsCard(it, actions.onOpenEvent) }
        if (!state.isLoading && !state.isNew) StatsCard(state, actions.onOpenStat)
        QuickAddCard(quickAddText, state.quickAdd, state.today, actions)
        if (state.isNew) {
            EmptyState(
                icon = Icons.Outlined.WbSunny,
                title = "Welcome to AI Multi",
                subtitle = "Add your first task above, or set a goal for the week.",
                actionLabel = "Set a weekly goal",
                actionIcon = Icons.Outlined.Flag,
                onAction = actions.onOpenGoals,
            )
        } else if (!state.isLoading) {
            FocusCard(state, actions)
            GoalsCard(state.goals, actions.onOpenGoals)
        }
    }
}

/** "Monday, December 7", the greeting, and what is due: "3 tasks due today and 1 overdue." */
@Composable
private fun Header(state: HomeUiState) {
    val colors = MultiTheme.colors
    Column {
        Text(
            text = DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.getDefault()).format(state.today),
            style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp),
            color = colors.muted,
        )
        Text(
            text = state.greeting,
            style = MultiTheme.typography.greeting,
            color = colors.ink,
            modifier = Modifier
                .padding(top = 2.dp)
                .semantics { heading() },
        )
        if (!state.isLoading && !state.isNew) {
            val summary = taskSummary(state.dueToday, state.overdue)
            Text(
                text = buildAnnotatedString {
                    append(summary.before)
                    withStyle(SpanStyle(color = colors.danger, fontWeight = FontWeight(600))) { append(summary.overdue) }
                    append(summary.after)
                },
                style = MultiTheme.typography.body.copy(fontSize = 15.5.sp, lineHeight = 22.sp),
                color = colors.muted,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

/**
 * The next event today, with the time until it starts, and the one after it, side by side (#826). With only one event
 * left, it has the whole card. A tap opens the event.
 */
@Composable
private fun NextEventsCard(next: NextEvents, onOpen: (Event) -> Unit) {
    MultiCard(contentPadding = PaddingValues(0.dp)) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            NextEvent(
                event = next.event,
                label = nextEventLabel(next.minutes),
                spokenLabel = "Next, in ${spokenDuration(next.minutes)}",
                hasDot = true,
                onOpen = onOpen,
            )
            next.later?.let { later ->
                VerticalDivider(color = MultiTheme.colors.line)
                NextEvent(event = later, label = "Later today", spokenLabel = "Later today", hasDot = false, onOpen = onOpen)
            }
        }
    }
}

@Composable
private fun RowScope.NextEvent(event: Event, label: String, spokenLabel: String, hasDot: Boolean, onOpen: (Event) -> Unit) {
    val colors = MultiTheme.colors
    val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .clickable(role = Role.Button, onClickLabel = "Open") { onOpen(event) }
            .clearAndSetSemantics {
                contentDescription = nextEventDescription(spokenLabel, event, is24Hour)
                role = Role.Button
                onClick(label = "Open") {
                    onOpen(event)
                    true
                }
            }
            .padding(start = 14.dp, end = 14.dp, top = 13.dp, bottom = 14.dp),
    ) {
        Text(
            text = buildAnnotatedString {
                if (hasDot) appendInlineContent(DOT)
                append(label.uppercase())
            },
            inlineContent = mapOf(
                // As wide as the dot and the room after it, in sp, so it stays in the middle of the line in any font size.
                DOT to InlineTextContent(Placeholder(13.sp, 7.sp, PlaceholderVerticalAlign.TextCenter)) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .aspectRatio(1f)
                            .background(colors.accent, CircleShape),
                    )
                },
            ),
            style = MultiTheme.typography.label,
            color = colors.muted,
        )
        Text(
            text = event.title,
            style = MultiTheme.typography.cardTitle.copy(fontSize = 16.sp, letterSpacing = (-0.01).em),
            color = colors.ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 5.dp),
        )
        Text(
            text = nextEventDetails(event, is24Hour),
            style = MultiTheme.typography.secondary.copy(fontSize = 13.5.sp, lineHeight = 19.sp),
            color = colors.muted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/** The dot before "Next", among the text's inline content. */
private const val DOT = "•"

/** Due today, Overdue and Done this week, with a bar for each day of the week. A tap lists their tasks. */
@Composable
private fun StatsCard(state: HomeUiState, onOpen: (TaskStat) -> Unit) {
    val colors = MultiTheme.colors
    MultiCard(contentPadding = PaddingValues(0.dp)) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Stat(TaskStat.DUE_TODAY, "${TaskStat.DUE_TODAY.title}: ${state.dueToday}", onOpen) {
                StatNumber(state.dueToday, colors.ink)
            }
            VerticalDivider(color = colors.line)
            Stat(TaskStat.OVERDUE, "${TaskStat.OVERDUE.title}: ${state.overdue}", onOpen) {
                StatNumber(state.overdue, if (state.overdue > 0) colors.danger else colors.ink)
            }
            VerticalDivider(color = colors.line)
            Stat(TaskStat.DONE_THIS_WEEK, doneThisWeekDescription(state.doneByDay, state.today), onOpen) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    StatNumber(state.doneThisWeek, colors.ink)
                    WeekBars(state.doneByDay, state.today, Modifier.padding(bottom = 7.dp))
                }
            }
        }
    }
}

@Composable
private fun RowScope.Stat(stat: TaskStat, description: String, onOpen: (TaskStat) -> Unit, number: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .clickable(role = Role.Button, onClickLabel = "List them") { onOpen(stat) }
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick(label = "List them") {
                    onOpen(stat)
                    true
                }
            }
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(
            text = stat.title,
            style = MultiTheme.typography.secondary,
            color = MultiTheme.colors.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(Modifier.padding(top = 2.dp)) { number() }
    }
}

@Composable
private fun StatNumber(value: Int, color: Color) {
    Text(text = value.toString(), style = MultiTheme.typography.stat, color = color)
}

/** A bar for each day from Sunday to Saturday, as tall as the tasks done that day; today's in `accent`. */
@Composable
private fun WeekBars(doneByDay: List<Int>, today: LocalDate, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    val todayIndex = today.dayOfWeek.value % 7
    Row(
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        modifier = modifier.height(BarsHeight),
    ) {
        doneByDay.forEachIndexed { day, done ->
            Box(
                Modifier
                    .width(6.dp)
                    .height(if (done == 0) 3.dp else (4f + done * 3.5f).dp.coerceAtMost(BarsHeight))
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (day == todayIndex) colors.accent else colors.line),
            )
        }
    }
}

private val BarsHeight = 18.dp

/**
 * The quick add line: Enter adds the task it reads, with a day said in it,
 * such as "Call the bank tomorrow". The calendar and the flag pick the day
 * and the priority, which then show under the line.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickAddCard(text: String, quickAdd: QuickAddUiState, today: LocalDate, actions: HomeActions) {
    val colors = MultiTheme.colors
    var value by rememberTyped(text)
    var pickingDate by remember { mutableStateOf(false) }
    var pickingPriority by remember { mutableStateOf(false) }
    val textStyle = MultiTheme.typography.rowTitle.copy(color = colors.ink)
    val dateName = quickAdd.dueDate?.let { DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.getDefault()).format(it) } ?: "none"

    MultiCard(contentPadding = PaddingValues(0.dp)) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .padding(start = 14.dp, end = 6.dp),
            ) {
                Icon(Icons.Default.Add, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
                BasicTextField(
                    value = value,
                    onValueChange = { typed ->
                        // The keyboard can send what was just added once more: the ViewModel says no to it (#818).
                        if (typed.text == value.text || actions.onType(typed.text)) value = typed
                    },
                    singleLine = true,
                    textStyle = textStyle,
                    cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (actions.onAdd()) value = TextFieldValue("") }),
                    decorationBox = { field ->
                        Box(Modifier.padding(vertical = 12.dp)) {
                            if (value.text.isEmpty()) {
                                // TalkBack would read it after the field's name, which already says it.
                                Text(QUICK_ADD_PLACEHOLDER, style = textStyle, color = colors.muted, modifier = Modifier.clearAndSetSemantics {})
                            }
                            field()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp)
                        .semantics { contentDescription = QUICK_ADD_LABEL },
                )
                IconButton(
                    onClick = { pickingDate = true },
                    modifier = Modifier.semantics { contentDescription = "Due date for the new task: $dateName" },
                ) {
                    Icon(
                        Icons.Outlined.CalendarToday,
                        contentDescription = null,
                        tint = if (quickAdd.dueDate != null) colors.accent else colors.muted,
                        modifier = Modifier.size(19.dp),
                    )
                }
                Box {
                    IconButton(
                        onClick = { pickingPriority = true },
                        modifier = Modifier.semantics { contentDescription = "Priority for the new task: ${quickAdd.priority.label}" },
                    ) {
                        Icon(
                            Icons.Outlined.Flag,
                            contentDescription = null,
                            tint = if (quickAdd.priority != TaskPriority.NONE) colors.accent else colors.muted,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    ChoiceMenu(
                        expanded = pickingPriority,
                        options = PRIORITY_MENU_ORDER,
                        selected = quickAdd.priority,
                        label = { it.label },
                        onDismiss = { pickingPriority = false },
                        onPick = {
                            pickingPriority = false
                            actions.onPickPriority(it)
                        },
                    )
                }
            }
            if (quickAdd.dueDate != null || quickAdd.priority != TaskPriority.NONE || quickAdd.dateNote != null) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(start = 46.dp, end = 14.dp, bottom = 12.dp),
                ) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        quickAdd.dueDate?.let { due ->
                            Pill(dueChipLabel(due, today), icon = Icons.Outlined.CalendarToday, tone = PillTone.Accent)
                        }
                        if (quickAdd.priority != TaskPriority.NONE) {
                            Pill(quickAdd.priority.label, icon = Icons.Outlined.Flag, tone = quickAdd.priority.tone)
                        }
                    }
                    quickAdd.dateNote?.let { note ->
                        Text(note, style = MultiTheme.typography.small, color = colors.warning)
                    }
                }
            }
        }
    }
    if (pickingDate) {
        DueDateDialog(quickAdd.dueDate, today, onPick = actions.onPickDate, onDismiss = { pickingDate = false })
    }
}

/** The open tasks overdue and due today, most urgent first, to check off in place. */
@Composable
private fun FocusCard(state: HomeUiState, actions: HomeActions) {
    val colors = MultiTheme.colors
    MultiCard(
        title = "Focus",
        actionLabel = "All tasks",
        onAction = actions.onOpenTasks,
        contentPadding = PaddingValues(0.dp),
        modifier = Modifier.animateContentSize(tween(MultiMotion.DurationMedium, easing = MultiMotion.EasingEmphasized)),
    ) {
        Column {
            if (state.focus.isEmpty()) {
                Text(
                    text = "All clear. Nice work.",
                    style = MultiTheme.typography.body,
                    color = colors.muted,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                )
            }
            state.focus.forEachIndexed { index, task ->
                if (index > 0) HorizontalDivider(color = colors.line, modifier = Modifier.padding(start = TaskRowTextStart))
                TaskRow(
                    task = task,
                    today = state.today,
                    project = state.projectOf(task),
                    labels = state.labelsOf(task),
                    onOpen = { actions.onOpenTask(task) },
                    onToggleDone = { actions.onToggleDone(task) },
                    parent = state.family.parentOf(task)?.title,
                    progress = state.family.progressOf(task),
                    assignee = state.family.assigneeOf(task),
                )
            }
            if (state.focusMore > 0) {
                HorizontalDivider(color = colors.line, modifier = Modifier.padding(start = TaskRowTextStart))
                Text(
                    text = "${state.focusMore} more in Tasks",
                    style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight(550)),
                    color = colors.accent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(role = Role.Button, onClick = actions.onOpenTasks)
                        .padding(start = TaskRowTextStart, end = 14.dp, top = 14.dp, bottom = 14.dp),
                )
            }
        }
    }
}

/** This week's goals: the days done out of the days planned, as pips and "1/3". A tap opens Weekly Goals. */
@Composable
private fun GoalsCard(goals: List<GoalProgress>, onOpenGoals: () -> Unit) {
    val colors = MultiTheme.colors
    MultiCard(
        title = "This week",
        actionLabel = "Weekly Goals",
        onAction = onOpenGoals,
        contentPadding = PaddingValues(bottom = 8.dp),
    ) {
        Column {
            if (goals.isEmpty()) {
                Text(
                    text = "No weekly goals yet.",
                    style = MultiTheme.typography.body,
                    color = colors.muted,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                )
            }
            goals.forEach { goal ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(role = Role.Button, onClickLabel = "Open Weekly Goals", onClick = onOpenGoals)
                        .clearAndSetSemantics {
                            contentDescription = goal.description
                            role = Role.Button
                            onClick(label = "Open Weekly Goals") {
                                onOpenGoals()
                                true
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = goal.name,
                        style = MultiTheme.typography.body,
                        color = colors.ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Pips(goal.done, goal.target)
                    Text(
                        text = "${goal.done}/${goal.target}",
                        style = MultiTheme.typography.numbers.copy(fontSize = 13.sp, lineHeight = 18.sp),
                        color = colors.muted,
                    )
                }
            }
        }
    }
}

/** A square for each day planned, filled for each day done. */
@Composable
private fun Pips(done: Int, target: Int) {
    val colors = MultiTheme.colors
    val shape = RoundedCornerShape(3.dp)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(target) { day ->
            val on = day < done
            Box(
                Modifier
                    .size(10.dp)
                    .clip(shape)
                    .background(if (on) colors.accent else colors.sunken)
                    .then(if (on) Modifier else Modifier.border(1.dp, colors.line, shape)),
            )
        }
    }
}

/** What the quick add line says while it's empty. */
const val QUICK_ADD_PLACEHOLDER = "Add a task"

/** What TalkBack calls the quick add line: not "Add a task", which is the AI bar's name. */
const val QUICK_ADD_LABEL = "Quick add a task"

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7, heightDp = 900)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, heightDp = 900, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun HomeScreenPreview() {
    val today = LocalDate.of(2026, 12, 7)
    val labels = listOf(Label("bills", "Bills", LabelColor.RED.value), Label("errands", "Errands", LabelColor.GREEN.value))
    val focus = listOf(
        Task(1, "Pay the electricity bill", priority = TaskPriority.HIGH, dueDate = today.minusDays(1), labelUuids = setOf("bills")),
        Task(2, "Call the bank about the card", priority = TaskPriority.MEDIUM, dueDate = today),
        Task(3, "Return the library books", dueDate = today, labelUuids = setOf("errands")),
        Task(4, "Buy groceries", dueDate = today),
    )
    val standup = Event(1, "Team standup", "", "Every Monday", startTime = LocalTime.of(10, 30))
    val dentist = Event(2, "Dentist", "", "2026-12-07", "2 Elm St", startTime = LocalTime.of(16, 30))
    MultiTheme {
        HomeScreen(
            state = HomeUiState(
                today = today,
                greeting = "Good morning",
                isLoading = false,
                next = NextEvents(standup, minutes = 15, later = dentist),
                dueToday = 3,
                overdue = 1,
                doneByDay = listOf(2, 4, 0, 0, 0, 0, 0),
                focus = focus,
                labels = labels,
                goals = listOf(GoalProgress(1, "Run 3× a week", 1, 3), GoalProgress(2, "Read 20 pages", 2, 7)),
            ),
            quickAddText = "",
            actions = HomeActions({ true }, { true }, {}, {}, {}, {}, {}, {}, {}, {}),
        )
    }
}

@Preview(name = "Welcome", showBackground = true, backgroundColor = 0xFFF6F8F7, heightDp = 640)
@Composable
private fun HomeWelcomePreview() {
    MultiTheme {
        HomeScreen(
            state = HomeUiState(today = LocalDate.of(2026, 12, 7), greeting = "Good morning", isLoading = false, isNew = true),
            quickAddText = "",
            actions = HomeActions({ true }, { true }, {}, {}, {}, {}, {}, {}, {}, {}),
        )
    }
}

package com.example.multi.ui.home

import android.content.res.Configuration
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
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
import androidx.compose.ui.unit.sp
import com.example.multi.Event
import com.example.multi.Label
import com.example.multi.LabelColor
import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.ui.account.OnlyOnThisPhone
import com.example.multi.ui.components.AccentLink
import com.example.multi.ui.components.Loading
import com.example.multi.ui.components.MultiCard
import com.example.multi.ui.components.PageError
import com.example.multi.ui.components.Pill
import com.example.multi.ui.components.PillTone
import com.example.multi.ui.components.SkeletonCards
import com.example.multi.ui.components.SkeletonNumbers
import com.example.multi.ui.components.fieldRing
import com.example.multi.ui.components.rememberTyped
import com.example.multi.ui.planner.PlannerSuggestion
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
import com.example.multi.util.formatDate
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
    val onOpenCalendar: () -> Unit,
    /** The button of Suggested next: starts a task, and opens anything else. */
    val onSuggested: (PlannerSuggestion) -> Unit,
    val onSignIn: () -> Unit,
    /** Puts away the card that says that the person's work is only on this phone. */
    val onNotNow: () -> Unit,
    val onRetry: () -> Unit,
)

/**
 * Home (#760), as DESIGN.md draws it: the day and what is due (#898); that the
 * work is only on this phone, to someone who isn't signed in (#902); what to do
 * now, the next event today and what the planner suggests (#904); the tasks
 * due today, overdue and done this week; the quick add line; the Focus list; and
 * this week's goals.
 */
@Composable
fun HomeScreen(
    state: HomeUiState,
    quickAddText: String,
    actions: HomeActions,
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState(),
) {
    if (state.loadFailed) return PageError(actions.onRetry, modifier)
    val quickAddFocus = remember { FocusRequester() }
    Column(
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = MultiTheme.spacing.xl),
    ) {
        Day(state)
        if (state.isOnlyHere) OnlyOnThisPhone(onSignIn = actions.onSignIn, onNotNow = actions.onNotNow)
        if (!state.isLoading) NowAndNextCard(state.band, state.today, actions, onAddTask = { quickAddFocus.requestFocus() })
        if (state.isLoading) Loading("Loading your numbers") { SkeletonNumbers(it) } else StatsCard(state, actions.onOpenStat)
        QuickAddCard(quickAddText, state.quickAdd, state.today, actions, quickAddFocus)
        if (state.isLoading) {
            Loading("Loading your tasks and goals") { SkeletonCards(it) }
        } else {
            FocusCard(state, actions, onAddTask = { quickAddFocus.requestFocus() })
            GoalsCard(state.goals, actions.onOpenGoals)
        }
    }
}

/**
 * The day, which is the page's heading, over what is due: "Monday, Dec 7" and "3 tasks due today and 1 overdue." (#898).
 * Until the tasks are read the second line is empty, but there, so the day stays where it is.
 */
@Composable
private fun Day(state: HomeUiState) {
    val colors = MultiTheme.colors
    Column(verticalArrangement = Arrangement.Center, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(
            text = formatDate(state.today, state.today, "EEEE, MMM d"),
            style = MultiTheme.typography.day,
            color = colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        val summary = if (state.isLoading) TaskSummary("") else taskSummary(state.dueToday, state.overdue)
        Text(
            text = buildAnnotatedString {
                append(summary.before)
                withStyle(SpanStyle(color = colors.danger, fontWeight = FontWeight(600))) { append(summary.overdue) }
                append(summary.after)
            },
            style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp),
            color = colors.muted,
        )
    }
}

/**
 * Due today, Overdue and Done this week, each over its bars for the last seven
 * days, as on AI Multi (#903). A tap lists their tasks. The bars are under the
 * number and not beside it, where two digits leave them no room on a small phone.
 */
@Composable
private fun StatsCard(state: HomeUiState, onOpen: (TaskStat) -> Unit) {
    val colors = MultiTheme.colors
    // The web's border takes room of its own, and MultiCard's is drawn over the content.
    MultiCard(contentPadding = PaddingValues(1.dp)) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Stat(TaskStat.DUE_TODAY, state.dueToday, state.dueByDay, state.today, onOpen)
            VerticalDivider(color = colors.line)
            Stat(TaskStat.OVERDUE, state.overdue, state.overdueByDay, state.today, onOpen, if (state.overdue > 0) colors.danger else colors.ink)
            VerticalDivider(color = colors.line)
            Stat(TaskStat.DONE_THIS_WEEK, state.doneThisWeek, state.doneByDay, state.today, onOpen)
        }
    }
}

@Composable
private fun RowScope.Stat(
    stat: TaskStat,
    value: Int,
    byDay: List<Int>,
    today: LocalDate,
    onOpen: (TaskStat) -> Unit,
    color: Color = MultiTheme.colors.ink,
) {
    val description = statDescription(stat, value, byDay, today)
    Column(
        // The numbers stay in line when large text puts one label on more lines than the others.
        verticalArrangement = Arrangement.SpaceBetween,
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
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(text = stat.title, style = MultiTheme.typography.tabLabel, color = MultiTheme.colors.muted)
        Column {
            Text(
                text = value.toString(),
                style = MultiTheme.typography.cardTitle.copy(fontSize = 20.sp, lineHeight = 28.sp),
                color = color,
            )
            DayBars(byDay, Modifier.padding(top = 6.dp))
        }
    }
}

/** A bar for each of the last seven days, as tall as its count next to the busiest day's; today's, the last, in `accent`. */
@Composable
private fun DayBars(byDay: List<Int>, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    Row(
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier.height(BarsHeight),
    ) {
        barHeights(byDay).forEachIndexed { day, height ->
            Box(
                Modifier
                    .width(5.dp)
                    .height((BarsHeight * height).coerceAtLeast(2.dp))
                    .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                    .background(if (day == byDay.lastIndex) colors.accent else colors.muted.copy(alpha = 0.75f)),
            )
        }
    }
}

private val BarsHeight = 20.dp

/**
 * The quick add line: Enter adds the task it reads, with a day said in it,
 * such as "Call the bank tomorrow". The calendar and the flag pick the day
 * and the priority, which then show under the line.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickAddCard(text: String, quickAdd: QuickAddUiState, today: LocalDate, actions: HomeActions, focus: FocusRequester) {
    val colors = MultiTheme.colors
    var value by rememberTyped(text)
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    var pickingPriority by remember { mutableStateOf(false) }
    var isFocused by remember { mutableStateOf(false) }
    val textStyle = MultiTheme.typography.rowTitle.copy(color = colors.ink)
    val dateName = quickAdd.dueDate?.let { DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.getDefault()).format(it) } ?: "none"

    MultiCard(
        modifier = Modifier.fieldRing(isFocused, colors.accentSoft, width = 4.dp, corners = 16.dp),
        line = if (isFocused) colors.accent else colors.line,
        contentPadding = PaddingValues(0.dp),
    ) {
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
                        .focusRequester(focus)
                        .onFocusChanged { isFocused = it.isFocused }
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

/** The most pressing of the open tasks, to check off in place. Without an open one, as on AI Multi, the way to add it. */
@Composable
private fun FocusCard(state: HomeUiState, actions: HomeActions, onAddTask: () -> Unit) {
    val colors = MultiTheme.colors
    MultiCard(
        title = "Focus",
        actionLabel = "All tasks".takeIf { state.focus.isNotEmpty() },
        onAction = actions.onOpenTasks,
        contentPadding = PaddingValues(0.dp),
        modifier = Modifier.animateContentSize(tween(MultiMotion.DurationMedium, easing = MultiMotion.EasingEmphasized)),
    ) {
        Column {
            if (state.focus.isEmpty()) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(start = 17.dp, end = 17.dp, top = 8.dp, bottom = 25.dp),
                ) {
                    Text(
                        text = "Nothing to focus on yet.",
                        style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp),
                        color = colors.muted,
                    )
                    AccentLink("Add your first task", onAddTask)
                }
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
                isLoading = false,
                band = NowAndNext(
                    task = focus.first(),
                    next = NextEvent(standup, minutes = 15, later = dentist),
                    hasEvents = true,
                    suggestion = PlannerSuggestion.OfTask(focus[1], "Due today; schedule it before flexible work."),
                ),
                dueToday = 3,
                dueByDay = listOf(1, 0, 2, 1, 0, 1, 3),
                overdue = 1,
                overdueByDay = listOf(0, 0, 0, 1, 2, 1, 1),
                doneThisWeek = 6,
                doneByDay = listOf(0, 1, 0, 2, 0, 1, 2),
                focus = focus,
                labels = labels,
                goals = listOf(GoalProgress(1, "Run 3× a week", 1, 3), GoalProgress(2, "Read 20 pages", 2, 7)),
            ),
            quickAddText = "",
            actions = HomeActions({ true }, { true }, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}),
        )
    }
}

@Preview(name = "Empty", showBackground = true, backgroundColor = 0xFFF6F8F7, heightDp = 640)
@Composable
private fun EmptyHomePreview() {
    MultiTheme {
        HomeScreen(
            state = HomeUiState(today = LocalDate.of(2026, 12, 7), isLoading = false, isOnlyHere = true),
            quickAddText = "",
            actions = HomeActions({ true }, { true }, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}),
        )
    }
}

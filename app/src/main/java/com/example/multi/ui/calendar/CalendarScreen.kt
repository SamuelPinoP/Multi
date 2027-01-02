package com.example.multi.ui.calendar

import android.content.res.Configuration
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.Event
import com.example.multi.Task
import com.example.multi.dailyCompletion
import com.example.multi.startOfWeek
import com.example.multi.ui.components.CouldNotLoad
import com.example.multi.ui.components.EmptyCard
import com.example.multi.ui.components.LinkRow
import com.example.multi.ui.components.LoadingCards
import com.example.multi.ui.components.MultiCard
import com.example.multi.ui.components.QuietButton
import com.example.multi.ui.components.rememberTakesLong
import com.example.multi.ui.goals.GoalDone
import com.example.multi.ui.goals.GoalsCalendarUiState
import com.example.multi.ui.goals.completionsByDate
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.util.formatDate
import java.time.LocalDate
import java.time.LocalTime

/** What the person can do on the calendar. Each does nothing by default, for previews. */
@Immutable
class CalendarActions(
    val onShowView: (CalendarView) -> Unit = {},
    val onSelectDay: (LocalDate) -> Unit = {},
    val onNewEvent: () -> Unit = {},
    val onOpenEvent: (Event) -> Unit = {},
    val onOpenTask: (Task) -> Unit = {},
    val onToggleDone: (Task) -> Unit = {},
    val onShowLaterDays: () -> Unit = {},
    /** Opens Weekly Goals, with this goal open when there is one. */
    val onOpenGoals: (goalId: Long?) -> Unit = {},
    val onRetry: () -> Unit = {},
)

/**
 * The Calendar tab's page (#761), as DESIGN.md draws it: the title with
 * "+ Event" and the week's events, the three views, then the view in front.
 * Agenda has the week and what's coming from the day selected on; Month has
 * the month and the day selected; Goals has the month and the goals done on
 * that day.
 *
 * @param range the days the calendar goes to.
 * @param goals the goals done each day, while the Goals view shows.
 * @param showsTitle whether the page says "Calendar" itself: one opened over another page has it in its top bar.
 */
@Composable
fun CalendarScreen(
    state: CalendarUiState,
    range: ClosedRange<LocalDate>,
    actions: CalendarActions,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    goals: GoalsCalendarUiState = GoalsCalendarUiState(),
    showsTitle: Boolean = true,
) {
    val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    val pages = rememberCalendarPages(state.view, range, state.selected, state.firstDayOfWeek)
    LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 24.dp), modifier = modifier.fillMaxSize()) {
        item(key = "header") {
            Column {
                Header(if (state.isLoading && rememberTakesLong()) "Loading..." else state.summary, showsTitle, onNewEvent = actions.onNewEvent)
                Views(selected = state.view, onSelect = actions.onShowView)
            }
        }
        item(key = "calendar") {
            Column {
                PagedCalendar(
                    pages = pages,
                    selected = state.selected,
                    today = state.today,
                    marks = { day -> if (state.view == CalendarView.GOALS) goalMarks(day, state, goals) else dayMarks(day, state) },
                    onSelect = actions.onSelectDay,
                )
                HorizontalDivider(color = MultiTheme.colors.line)
            }
        }
        if (state.isLoading) {
            item(key = "loading") { LoadingCards("Loading events", count = 4, height = 48.dp, gap = 8.dp, Modifier.padding(16.dp)) }
            return@LazyColumn
        }
        when (state.view) {
            CalendarView.AGENDA -> if (state.loadFailed) withoutEvents(state.agenda.days, state, is24Hour, actions) else agenda(state, is24Hour, actions)
            CalendarView.MONTH -> {
                val day = AgendaDay(state.selected, state.days.on(state.selected))
                if (state.loadFailed) withoutEvents(listOf(day), state, is24Hour, actions) else day(day, state, is24Hour, actions)
            }
            CalendarView.GOALS -> goalsDone(state, goals, actions)
        }
    }
}

private fun dayMarks(day: LocalDate, state: CalendarUiState): DayMarks {
    val items = state.days.on(day)
    return DayMarks(
        description = dayDescription(day, state.today, events = items.events.size, tasks = items.tasks.size),
        dots = dayDots(items.events.size, items.tasks.size),
    )
}

private fun goalMarks(day: LocalDate, state: CalendarUiState, goals: GoalsCalendarUiState): DayMarks {
    val done = goals.completionsOn(day).size
    return DayMarks(description = dayDescription(day, state.today, goalsDone = done), goals = done.coerceAtMost(MOST_DOTS))
}

/** "Calendar" and "+ Event", then the line on this week's events. Without the title, they share a line. */
@Composable
private fun Header(summary: String, showsTitle: Boolean, onNewEvent: () -> Unit) {
    val colors = MultiTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        if (showsTitle) {
            Text(
                text = "Calendar",
                style = MultiTheme.typography.pageTitle,
                color = colors.ink,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
        } else {
            Summary(summary, Modifier.weight(1f))
        }
        QuietButton(onClick = onNewEvent, height = 36.dp, corners = 12.dp) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Text(
                text = "Event",
                style = MultiTheme.typography.body.copy(fontSize = 13.5.sp, fontWeight = FontWeight(600)),
                modifier = Modifier.padding(start = 6.dp),
            )
        }
    }
    if (showsTitle) Summary(summary, Modifier.padding(horizontal = 16.dp))
}

@Composable
private fun Summary(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp),
        color = MultiTheme.colors.muted,
        modifier = modifier,
    )
}

/** Agenda, Month and Goals, over a line: the one in front is bold over an `accent` one. TalkBack reads them as tabs. */
@Composable
private fun Views(selected: CalendarView, onSelect: (CalendarView) -> Unit) {
    val colors = MultiTheme.colors
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .padding(start = 16.dp, end = 16.dp, top = 4.dp)
            .fillMaxWidth()
            .drawBehind {
                val line = 1.dp.toPx()
                drawRect(colors.line, topLeft = Offset(0f, size.height - line), size = Size(size.width, line))
            }
            .selectableGroup(),
    ) {
        CalendarView.entries.forEach { view ->
            val isSelected = view == selected
            Box(
                contentAlignment = Alignment.BottomCenter,
                modifier = Modifier
                    .selectable(selected = isSelected, role = Role.Tab, onClick = { onSelect(view) })
                    .heightIn(min = 48.dp)
                    .drawBehind {
                        if (!isSelected) return@drawBehind
                        val line = 2.dp.toPx()
                        drawRect(colors.accent, topLeft = Offset(0f, size.height - line), size = Size(size.width, line))
                    }
                    .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 10.dp),
            ) {
                Text(
                    text = view.label,
                    style = MultiTheme.typography.body.copy(
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight(if (isSelected) 600 else 400),
                    ),
                    color = if (isSelected) colors.ink else colors.muted,
                )
            }
        }
    }
}

/** The day selected, then the next ones with something on them, then the events without a date. */
private fun LazyListScope.agenda(state: CalendarUiState, is24Hour: Boolean, actions: CalendarActions) {
    val undated = state.days.undated
    val isEmpty = state.agenda.days.all { it.items.isEmpty }
    if (isEmpty && !state.days.hasEvents) {
        item(key = "empty") {
            EmptyCard(
                title = "No events yet.",
                text = "Add classes, meetings and deadlines; repeating ones show every time they happen.",
                action = "Add your first event",
                onAction = actions.onNewEvent,
                modifier = Modifier.padding(16.dp),
            )
        }
        return
    }
    state.agenda.days.forEach { day(it, state, is24Hour, actions) }
    if (state.agenda.hasLater) {
        item(key = "later") {
            TextButton(onClick = actions.onShowLaterDays, modifier = Modifier.padding(start = 4.dp, top = 8.dp)) {
                Text("Show later days")
            }
        }
    } else if (isEmpty) {
        item(key = "nothing-coming") { QuietLine("Nothing coming up after it") }
    }
    if (undated.isNotEmpty()) {
        item(key = "undated") { DayHeader("No date", isToday = false) }
        events(undated, key = "undated", state, is24Hour, actions)
    }
}

/** The events couldn't be read: that, and the tasks of those of [days] that have any. */
private fun LazyListScope.withoutEvents(days: List<AgendaDay>, state: CalendarUiState, is24Hour: Boolean, actions: CalendarActions) {
    item(key = "failed") {
        CouldNotLoad("Could not load events.", actions.onRetry, Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp))
    }
    days.filterNot { it.items.isEmpty }.forEach { day(it, state, is24Hour, actions) }
}

/** One day's title and what's on it: its events, then its tasks. */
private fun LazyListScope.day(day: AgendaDay, state: CalendarUiState, is24Hour: Boolean, actions: CalendarActions) {
    val date = day.date
    item(key = "$date") { DayHeader(dayTitle(date, state.today), isToday = date == state.today) }
    if (day.items.isEmpty) {
        item(key = "$date-nothing") { QuietLine("Nothing planned") }
        return
    }
    events(day.items.events, key = "$date", state, is24Hour, actions)
    itemsIndexed(day.items.tasks, key = { _, task -> "$date-task-${task.id}" }) { index, task ->
        TaskOnDayRow(
            task = task,
            today = state.today,
            showsDue = index == 0,
            onOpen = { actions.onOpenTask(task) },
            onToggleDone = { actions.onToggleDone(task) },
        )
    }
}

private fun LazyListScope.events(
    events: List<Event>,
    key: String,
    state: CalendarUiState,
    is24Hour: Boolean,
    actions: CalendarActions,
) = items(events, key = { "$key-event-${it.id}" }) { event ->
    EventRow(
        event = event,
        hasNote = event.id in state.noteTitles,
        is24Hour = is24Hour,
        onOpen = { actions.onOpenEvent(event) },
    )
}

/** The goals done on the day selected, and the way to Weekly Goals. */
private fun LazyListScope.goalsDone(state: CalendarUiState, goals: GoalsCalendarUiState, actions: CalendarActions) {
    if (goals.isLoading) return
    val day = state.selected
    val done = goals.goalsDoneOn(day)
    item(key = "goals-header") {
        DayHeader("Goals done on " + formatDate(day, state.today, "EEEE, MMM d"), isToday = false)
    }
    item(key = "goals") {
        if (done.isEmpty()) {
            QuietLine("No goals done on this day")
        } else {
            MultiCard(contentPadding = PaddingValues(0.dp), modifier = Modifier.padding(horizontal = 16.dp)) {
                Column {
                    done.forEachIndexed { index, goal ->
                        if (index > 0) HorizontalDivider(color = MultiTheme.colors.line)
                        GoalDoneRow(
                            goal = goal,
                            isThisWeek = startOfWeek(day) == startOfWeek(state.today),
                            onOpen = { actions.onOpenGoals(goal.goalId) },
                        )
                    }
                }
            }
        }
    }
    item(key = "goals-link") {
        MultiCard(contentPadding = PaddingValues(0.dp), modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
            LinkRow(
                icon = Icons.Outlined.Flag,
                title = "Weekly Goals",
                detail = "This week's goals, and new ones",
                onClick = { actions.onOpenGoals(null) },
            )
        }
    }
}

/** A goal done on the day selected: a check on `success`, its name, and how many days it has that week. */
@Composable
private fun GoalDoneRow(goal: GoalDone, isThisWeek: Boolean, onOpen: () -> Unit) {
    val colors = MultiTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClickLabel = "Open Weekly Goals", onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(22.dp)
                .background(colors.success, CircleShape),
        ) {
            Icon(Icons.Default.Check, contentDescription = null, tint = colors.successInk, modifier = Modifier.size(14.dp))
        }
        Column {
            Text(goal.name, style = MultiTheme.typography.rowTitle, color = colors.ink)
            Text(goal.weekText(isThisWeek), style = MultiTheme.typography.secondary, color = colors.muted)
        }
    }
}

/** What a day says when nothing is on it. */
@Composable
private fun QuietLine(text: String) {
    Text(
        text = text,
        style = MultiTheme.typography.body,
        color = MultiTheme.colors.muted,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

private val PREVIEW_DAY = LocalDate.of(2026, 12, 7)

private fun previewState(view: CalendarView): CalendarUiState {
    val events = listOf(
        Event(1, "Team standup", "", "Every Monday", startTime = LocalTime.of(10, 30)).apply { setNotificationTime(10, 15) },
        Event(2, "Dentist", "", "2026-12-07", "2 Elm St", startTime = LocalTime.of(16, 30)).apply { setNotificationTime(16, 0) },
        Event(3, "Yoga class", "", "2026-12-08", "Riverside Studio", startTime = LocalTime.of(18, 30)),
        Event(4, "Book club", "", "Every other Thursday"),
    )
    val tasks = listOf(
        Task(1, "Call the bank about the card", dueDate = PREVIEW_DAY),
        Task(2, "Return the library books", dueDate = PREVIEW_DAY),
    )
    val days = CalendarDays(events, tasks)
    return CalendarUiState(
        view = view,
        today = PREVIEW_DAY,
        isLoading = false,
        days = days,
        agenda = days.agenda(PREVIEW_DAY, count = 3, until = PREVIEW_DAY.plusMonths(1)),
        noteTitles = mapOf(2L to "Dentist questions"),
        summary = eventsSummary(today = 2, thisWeek = 5),
    )
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7, heightDp = 800)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, heightDp = 800, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AgendaPreview() {
    MultiTheme { CalendarScreen(previewState(CalendarView.AGENDA), calendarRange(PREVIEW_DAY), CalendarActions()) }
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7, heightDp = 800)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, heightDp = 800, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun MonthPreview() {
    MultiTheme { CalendarScreen(previewState(CalendarView.MONTH), calendarRange(PREVIEW_DAY), CalendarActions()) }
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7, heightDp = 800)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, heightDp = 800, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun GoalsPreview() {
    val done = listOf(dailyCompletion(1, "Run 3× a week", PREVIEW_DAY), dailyCompletion(2, "Read 20 pages every day", PREVIEW_DAY))
    MultiTheme {
        CalendarScreen(
            state = previewState(CalendarView.GOALS),
            range = calendarRange(PREVIEW_DAY),
            actions = CalendarActions(),
            goals = GoalsCalendarUiState(completionsByDate(done), targets = mapOf(1L to 3, 2L to 7), isLoading = false),
        )
    }
}

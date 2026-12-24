package com.example.multi.ui.calendar

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.example.multi.Event
import com.example.multi.Task
import com.example.multi.TaskStatus
import com.example.multi.ui.tasks.CheckRing
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.util.EventDate
import com.example.multi.util.formatTime
import java.time.LocalDate
import java.time.LocalTime

/** The title over a day's rows, such as "Today · Monday, Dec 7", which is in `accent`. */
@Composable
internal fun DayHeader(text: String, isToday: Boolean, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    Text(
        text = text,
        style = MultiTheme.typography.secondary.copy(fontWeight = FontWeight(650), letterSpacing = 0.02.em),
        color = if (isToday) colors.accent else colors.muted,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp)
            .semantics { heading() },
    )
}

/**
 * DESIGN.md's event row: when the event starts on the left, or "All day", then
 * a card with an `accent` bar, the title, and what the event has of a reminder,
 * a repeat, an address and a note. A tap opens the event. TalkBack reads it all
 * as one.
 */
@Composable
internal fun EventRow(
    event: Event,
    hasNote: Boolean,
    is24Hour: Boolean,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MultiTheme.colors
    val date = EventDate.of(event.date)
    AgendaRow(
        label = event.startTime?.let { formatTime(it, is24Hour) } ?: if (date == null) "" else "All day",
        barColor = colors.accent,
        modifier = modifier,
        cardModifier = Modifier
            .clickable(onClickLabel = "Edit", onClick = onOpen)
            .semantics { contentDescription = eventDescription(event, hasNote, is24Hour) }
            .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 9.dp),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
            modifier = Modifier.clearAndSetSemantics {},
        ) {
            Text(event.title, style = MultiTheme.typography.cardTitle.copy(lineHeight = 21.sp), color = colors.ink)
            EventDetails(
                listOfNotNull(
                    event.reminderTime?.let { Icons.Outlined.Notifications to formatTime(it, is24Hour) },
                    repeatText(event)?.let { Icons.Outlined.Repeat to it },
                    // Words that are no date, as an old version could save: they show as they are.
                    event.date?.takeIf { date == null && it.isNotBlank() }?.let { Icons.Outlined.CalendarToday to it },
                    event.address?.takeIf { it.isNotBlank() }?.let { Icons.Outlined.Place to it },
                    (Icons.Outlined.Description to "Note").takeIf { hasNote },
                ),
            )
        }
    }
}

/** An event's [details] in `muted`, each with its icon and "·" between them. It's one text, so it wraps like one. */
@Composable
private fun EventDetails(details: List<Pair<ImageVector, String>>) {
    if (details.isEmpty()) return
    val color = MultiTheme.colors.muted
    val icon = Placeholder(14.sp, 14.sp, PlaceholderVerticalAlign.TextCenter)
    Text(
        text = buildAnnotatedString {
            details.forEachIndexed { index, (_, text) ->
                // A line can break after a "·", but not before it, or between an icon and its text.
                if (index > 0) append("$NO_BREAK_SPACE$NO_BREAK_SPACE·  ")
                appendInlineContent(id = "$index")
                append(NO_BREAK_SPACE)
                append(text)
            }
        },
        inlineContent = details.withIndex().associate { (index, detail) ->
            "$index" to InlineTextContent(icon) { Icon(detail.first, contentDescription = null, tint = color) }
        },
        style = MultiTheme.typography.secondary,
        color = color,
    )
}

/**
 * A task on its due day, quieter than an event: its card has a `line` bar, the
 * check ring, the title and "Task". "Due" is beside the day's first one, as
 * [showsDue] says. A tap opens it in the task sheet, and the ring checks it off.
 */
@Composable
internal fun TaskOnDayRow(
    task: Task,
    today: LocalDate,
    showsDue: Boolean,
    onOpen: () -> Unit,
    onToggleDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MultiTheme.colors
    AgendaRow(
        label = if (showsDue) "Due" else "",
        barColor = colors.line,
        modifier = modifier,
        cardModifier = Modifier
            .clickable(onClickLabel = "Edit", onClick = onOpen)
            .padding(end = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CheckRing(
                done = task.isDone,
                overdue = !task.isDone && task.dueDate?.let { it < today } == true,
                onToggle = onToggleDone,
                size = 20.dp,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 8.dp)
                    .clearAndSetSemantics { contentDescription = taskOnDayDescription(task) },
            ) {
                Text(
                    text = task.title,
                    style = MultiTheme.typography.body.copy(lineHeight = 21.sp, fontWeight = FontWeight(450)),
                    color = if (task.isDone) colors.muted else colors.ink,
                    textDecoration = if (task.isDone) TextDecoration.LineThrough else null,
                    modifier = Modifier.weight(1f),
                )
                Text("Task", style = MultiTheme.typography.small, color = colors.muted)
            }
        }
    }
}

/** What a day's rows share: the [label] in a column on the left, and a card with a bar of [barColor] on its left edge. */
@Composable
private fun AgendaRow(
    label: String,
    barColor: Color,
    modifier: Modifier = Modifier,
    cardModifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = MultiTheme.colors
    val shape = MaterialTheme.shapes.small
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        // TalkBack says it with the event or the task.
        Text(
            text = label,
            style = MultiTheme.typography.numbers,
            color = colors.muted,
            textAlign = TextAlign.End,
            modifier = Modifier
                .width(62.dp)
                .padding(top = 10.dp)
                .clearAndSetSemantics {},
        )
        Box(
            propagateMinConstraints = true,
            modifier = Modifier
                .weight(1f)
                .clip(shape)
                .drawWithContent {
                    drawContent()
                    val bar = Size(BAR_WIDTH.toPx(), size.height)
                    val left = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width - bar.width
                    drawRect(barColor, topLeft = Offset(left, 0f), size = bar)
                }
                .background(colors.surface)
                .border(1.dp, colors.line, shape)
                .padding(start = BAR_WIDTH)
                .heightIn(min = 48.dp)
                .then(cardModifier),
        ) { content() }
    }
}

private val BAR_WIDTH = 4.dp

private const val NO_BREAK_SPACE = '\u00A0'

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun DayRowsPreview() {
    val today = LocalDate.of(2026, 12, 7)
    val bookClub = Event(3, "Book club", "", "Every other Monday")
    val standup = Event(1, "Team standup", "", "Every Monday", startTime = LocalTime.of(10, 30)).apply { setNotificationTime(10, 15) }
    val dentist = Event(2, "Dentist", "", "2026-12-07", "2 Elm St", startTime = LocalTime.of(16, 30)).apply { setNotificationTime(16, 0) }
    MultiTheme {
        Column {
            DayHeader(dayTitle(today, today), isToday = true)
            EventRow(bookClub, hasNote = false, is24Hour = false, onOpen = {})
            EventRow(standup, hasNote = false, is24Hour = false, onOpen = {})
            EventRow(dentist, hasNote = true, is24Hour = false, onOpen = {})
            TaskOnDayRow(Task(1, "Call the bank", dueDate = today), today, showsDue = true, onOpen = {}, onToggleDone = {})
            TaskOnDayRow(
                Task(2, "Buy groceries", status = TaskStatus.DONE, dueDate = today),
                today,
                showsDue = false,
                onOpen = {},
                onToggleDone = {},
            )
        }
    }
}

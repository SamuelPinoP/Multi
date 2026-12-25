package com.example.multi.ui.home

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.example.multi.Event
import com.example.multi.R
import com.example.multi.Task
import com.example.multi.TaskStatus
import com.example.multi.ui.components.MultiCard
import com.example.multi.ui.planner.PlannerSuggestion
import com.example.multi.ui.tasks.DueTone
import com.example.multi.ui.theme.MultiTheme
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Home's "Now and next" band (#904), as on AI Multi: what to do now and the
 * next event today, side by side, over what the planner suggests. With no event
 * today and no open task it is one line, whose link is [onAddTask].
 */
@Composable
internal fun NowAndNextCard(band: NowAndNext, today: LocalDate, actions: HomeActions, onAddTask: () -> Unit) {
    if (band.isEmpty) return NothingPlannedCard(onAddTask)
    val colors = MultiTheme.colors
    // The web's border takes room of its own, and MultiCard's is drawn over the content.
    MultiCard(contentPadding = PaddingValues(1.dp)) {
        Column {
            Row(Modifier.height(IntrinsicSize.Min)) {
                Now(band, today, actions)
                VerticalDivider(color = colors.line)
                Next(band, actions)
            }
            HorizontalDivider(color = colors.line)
            SuggestedNext(band.suggestion, actions.onSuggested)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NothingPlannedCard(onAddTask: () -> Unit) {
    val style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp)
    MultiCard(contentPadding = PaddingValues(horizontal = 17.dp, vertical = 13.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("No events today and no open tasks.", style = style, color = MultiTheme.colors.muted)
            Text(
                text = "Add a task",
                style = style.copy(fontWeight = FontWeight(500)),
                color = MultiTheme.colors.accent,
                modifier = Modifier.clickable(role = Role.Button, onClickLabel = "Type it on the quick add line", onClick = onAddTask),
            )
        }
    }
}

/** The event that is on, with how much of it is over, or else the first task of Focus. */
@Composable
private fun RowScope.Now(band: NowAndNext, today: LocalDate, actions: HomeActions) {
    val is24Hour = is24Hour()
    val half = Modifier
        .weight(1f)
        .fillMaxHeight()
    val current = band.current
    val task = band.task
    when {
        current != null -> Part(
            label = "Now",
            hasDot = true,
            modifier = half.opens(underWayDescription(current, is24Hour)) { actions.onOpenEvent(current.event) },
        ) {
            Title(current.event.title)
            Detail(underWayDetails(current, is24Hour))
            Progress(current.progress)
        }
        task != null -> Part(
            label = "Now",
            modifier = half.opens(topTaskDescription(task, today)) { actions.onOpenTask(task) },
        ) {
            Title(task.title)
            Detail(topTaskDetails(task, today))
        }
        else -> Part(
            label = "Now",
            modifier = half.clearAndSetSemantics {
                contentDescription = "Now, free right now, no open tasks"
                heading()
            },
        ) {
            Title("Free right now")
            Detail("No open tasks")
        }
    }
}

/** "Top of your list · Today", where a late task's date stands out. */
@Composable
private fun topTaskDetails(task: Task, today: LocalDate): AnnotatedString {
    val late = SpanStyle(color = MultiTheme.colors.danger, fontWeight = FontWeight(600))
    return buildAnnotatedString {
        append("Top of your list")
        val due = task.dueDate?.let { topTaskDue(it, today) } ?: return@buildAnnotatedString
        append(" · ")
        if (due.tone == DueTone.OVERDUE) withStyle(late) { append(due.text) } else append(due.text)
    }
}

/** The next event today, and under it the one after it; or a link to the calendar once none is left. */
@Composable
private fun RowScope.Next(band: NowAndNext, actions: HomeActions) {
    val is24Hour = is24Hour()
    val next = band.next
    val later = next?.later
    Column(
        Modifier
            .weight(1f)
            .fillMaxHeight(),
    ) {
        when {
            next == null -> {
                val none = if (band.hasEvents) "No more events today" else "No events today"
                Part(
                    label = "Next",
                    modifier = Modifier
                        .weight(1f)
                        .opens("Next, ${none.lowercase()}", label = "Open calendar", onOpen = actions.onOpenCalendar),
                ) {
                    Title(none)
                    Text(
                        text = "Open calendar",
                        style = detailStyle().copy(fontWeight = FontWeight(500)),
                        color = MultiTheme.colors.accent,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            else -> Part(
                label = "Next",
                bottom = if (later == null) PartPadding else 0.dp,
                modifier = (if (later == null) Modifier.weight(1f) else Modifier)
                    .opens(nextDescription(next, is24Hour)) { actions.onOpenEvent(next.event) },
            ) {
                Title(next.event.title)
                Detail(nextDetails(next, is24Hour))
            }
        }
        if (later != null) Then(later, later.startsAt(is24Hour), actions.onOpenEvent, Modifier.weight(1f))
    }
}

/**
 * "Then Dentist, 3:00 PM": the event after the next one. A long title is cut, never the time. Where the time leaves the
 * title too little room to be read, as with large text, the time goes under it.
 */
@Composable
private fun Then(event: Event, time: String, onOpen: (Event) -> Unit, modifier: Modifier = Modifier) {
    val style = detailStyle()
    val color = MultiTheme.colors.muted
    Layout(
        content = {
            Text("Then ${event.title},", style = style, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(time, style = style, color = color, maxLines = 1, softWrap = false)
        },
        modifier = modifier
            .fillMaxWidth()
            .opens("Then ${event.title}, $time", isHeading = false) { onOpen(event) }
            .padding(start = PartPadding, end = PartPadding, top = 2.dp, bottom = PartPadding),
    ) { (title, time), constraints ->
        val width = constraints.maxWidth
        // In pixels first: Android makes large sizes in sp grow less with the phone's text size than small ones.
        val textSize = style.fontSize.toPx()
        val space = (textSize / 4).roundToInt()
        val room = width - space - time.maxIntrinsicWidth(Constraints.Infinity)
        val isOneLine = room >= minOf(title.maxIntrinsicWidth(Constraints.Infinity).toFloat(), textSize * READABLE_TITLE)
        val drawnTime = time.measure(Constraints(maxWidth = width))
        val drawnTitle = title.measure(if (isOneLine) Constraints(maxWidth = room, maxHeight = drawnTime.height) else Constraints(maxWidth = width))
        val height = if (isOneLine) drawnTime.height else drawnTitle.height + drawnTime.height
        layout(width, height.coerceAtLeast(constraints.minHeight)) {
            drawnTitle.placeRelative(0, 0)
            if (isOneLine) drawnTime.placeRelative(drawnTitle.width + space, 0) else drawnTime.placeRelative(0, drawnTitle.height)
        }
    }
}

/** The planner's suggestion, why, and the button that starts or opens it. */
@Composable
private fun SuggestedNext(suggestion: PlannerSuggestion?, onSuggested: (PlannerSuggestion) -> Unit) {
    val colors = MultiTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .background(colors.accentSoft)
            .padding(PartPadding),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.semantics(mergeDescendants = true) { heading() },
        ) {
            Icon(painterResource(R.drawable.ic_compass), contentDescription = null, tint = colors.accent, modifier = Modifier.size(14.dp))
            Label("Suggested next", colors.accent)
        }
        Title(suggestion?.title ?: "Nothing else lined up")
        if (suggestion != null) {
            Detail(suggestion.reason, maxLines = 2)
            val label = when {
                suggestion !is PlannerSuggestion.OfTask -> "Open"
                suggestion.task.status == TaskStatus.IN_PROGRESS -> "Continue"
                else -> "Start"
            }
            Text(
                text = label,
                style = detailStyle().copy(fontWeight = FontWeight(600)),
                color = colors.accentInk,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .clip(MaterialTheme.shapes.extraSmall)
                    .background(colors.accent)
                    .opens("$label ${suggestion.title}", label = null, isHeading = false) { onSuggested(suggestion) }
                    // The web's is as tall as the outlined "See the full plan" beside it, which comes with #935.
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
    }
}

/** One of the band's parts: its [label], after a dot while an event is on, over its [content]. */
@Composable
private fun Part(
    label: String,
    modifier: Modifier = Modifier,
    hasDot: Boolean = false,
    bottom: Dp = PartPadding,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MultiTheme.colors
    Column(
        modifier
            .fillMaxWidth()
            .padding(start = PartPadding, end = PartPadding, top = PartPadding, bottom = bottom),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (hasDot) {
                Box(
                    Modifier
                        .size(6.dp)
                        .background(colors.danger, CircleShape),
                )
            }
            Label(label, colors.muted)
        }
        content()
    }
}

/**
 * A tap here is [onOpen], and TalkBack says only [description]. Each part of the band is a heading, as on AI Multi, so
 * TalkBack can go from one to the next.
 */
private fun Modifier.opens(
    description: String,
    label: String? = "Open",
    isHeading: Boolean = true,
    onOpen: () -> Unit,
): Modifier = clickable(role = Role.Button, onClickLabel = label, onClick = onOpen)
    .clearAndSetSemantics {
        contentDescription = description
        role = Role.Button
        if (isHeading) heading()
        onClick(label) {
            onOpen()
            true
        }
    }

@Composable
private fun Label(text: String, color: Color) = Text(
    text = text.uppercase(),
    style = MultiTheme.typography.label.copy(fontWeight = FontWeight(600), letterSpacing = 0.025.em),
    color = color,
)

@Composable
private fun Title(text: String) = Text(
    text = text,
    style = MultiTheme.typography.cardTitle.copy(fontSize = 14.sp, lineHeight = 20.sp),
    color = MultiTheme.colors.ink,
    maxLines = 2,
    overflow = TextOverflow.Ellipsis,
    modifier = Modifier.padding(top = 4.dp),
)

@Composable
private fun Detail(text: String, maxLines: Int = Int.MAX_VALUE) = Detail(AnnotatedString(text), maxLines)

@Composable
private fun Detail(text: AnnotatedString, maxLines: Int = Int.MAX_VALUE) = Text(
    text = text,
    style = detailStyle(),
    color = MultiTheme.colors.muted,
    maxLines = maxLines,
    overflow = TextOverflow.Ellipsis,
    modifier = Modifier.padding(top = 2.dp),
)

/** 12.5 / 16⅔ on the web. A line here is as tall as whole pixels, rounded up, and this comes closest on most phones. */
@Composable
private fun detailStyle(): TextStyle = MultiTheme.typography.small.copy(lineHeight = 16.5.sp)

/** How much of an event is over: [progress] of the line. TalkBack hears the time left instead. */
@Composable
private fun Progress(progress: Float) {
    val colors = MultiTheme.colors
    Box(
        Modifier
            .padding(top = 8.dp)
            .fillMaxWidth()
            .height(6.dp)
            .clip(CircleShape)
            .background(colors.accentSoft),
    ) {
        Box(
            Modifier
                .fillMaxWidth(progress)
                .fillMaxHeight()
                .background(colors.accent, CircleShape),
        )
    }
}

@Composable
private fun is24Hour(): Boolean = DateFormat.is24HourFormat(LocalContext.current)

private val PartPadding = 12.dp

/** The room "Then Dentist," needs, in times the text's size. With less, a title is cut too short to be read. */
private const val READABLE_TITLE = 6.5f

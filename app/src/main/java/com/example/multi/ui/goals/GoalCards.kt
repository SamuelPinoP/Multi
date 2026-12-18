package com.example.multi.ui.goals

import android.content.res.Configuration
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.example.multi.DayButtonsRow
import com.example.multi.WeeklyGoal
import com.example.multi.WeeklyGoalRecord
import com.example.multi.completedDays
import com.example.multi.startOfWeek
import com.example.multi.ui.components.MultiCard
import com.example.multi.ui.theme.MultiMotion
import com.example.multi.ui.theme.MultiTheme
import java.time.LocalDate

/**
 * DESIGN.md's goal card (#763): the goal's name with the days done this week,
 * "1 of 3", why it matters, and a chip for each day. A tap opens the goal, the
 * check marks today done, and a tap on a day marks that one.
 */
@Composable
internal fun GoalCard(
    card: WeeklyGoalsCard.GoalCard,
    today: LocalDate,
    onOpen: () -> Unit,
    onCheckToday: () -> Unit,
    onMarkDay: (dayIndex: Int, done: Boolean) -> Unit,
    onToggleDescription: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val goal = card.goal
    GoalCardFrame(
        name = goal.header,
        done = goal.completedDays,
        target = goal.frequency,
        why = card.description,
        isWhyOpen = card.descriptionExpanded,
        onToggleWhy = onToggleDescription,
        button = if (card.canCheckToday) {
            { CheckTodayButton(onCheckToday) }
        } else {
            null
        },
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClickLabel = "Edit", onClick = onOpen),
    ) {
        DayButtonsRow(goal.dayStates, weekStart = startOfWeek(today), today = today, onMark = onMarkDay)
    }
}

/**
 * How a goal did in a past week: its card, where only the button to delete it
 * does something. TalkBack reads the rest of it as one, with each day.
 */
@Composable
internal fun PastGoalCard(record: WeeklyGoalRecord, weekStart: LocalDate, today: LocalDate, onDelete: () -> Unit, modifier: Modifier = Modifier) {
    GoalCardFrame(
        name = record.header,
        done = record.completed,
        target = record.frequency,
        button = {
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Outlined.Delete,
                    contentDescription = "Delete",
                    tint = MultiTheme.colors.muted,
                    modifier = Modifier.size(20.dp),
                )
            }
        },
        modifier = modifier.semantics(mergeDescendants = true) {},
    ) {
        DayButtonsRow(record.dayStates, weekStart = weekStart, today = today)
    }
}

/** What a goal's card has this week and in past ones. @param button the 48 dp button in its top corner. */
@Composable
private fun GoalCardFrame(
    name: String,
    done: Int,
    target: Int,
    button: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
    why: String = "",
    isWhyOpen: Boolean = false,
    onToggleWhy: () -> Unit = {},
    days: @Composable () -> Unit,
) {
    MultiCard(contentPadding = PaddingValues(0.dp), modifier = modifier) {
        Box {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 16.dp)) {
                Column(Modifier.padding(end = if (button == null) 0.dp else 42.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = name,
                            style = MultiTheme.typography.cardTitle.copy(fontSize = 16.5.sp, letterSpacing = (-0.01).em),
                            modifier = Modifier
                                .weight(1f)
                                .alignByBaseline(),
                        )
                        DaysDone(done, target, Modifier.alignByBaseline())
                    }
                    if (why.isNotBlank()) Why(why, isWhyOpen, onToggleWhy, Modifier.padding(top = 2.dp))
                }
                Box(Modifier.padding(top = 12.dp)) { days() }
            }
            if (button != null) {
                // Level with the name, and in line with the card's right side.
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 1.dp, end = 8.dp),
                ) { button() }
            }
        }
    }
}

/** "1 of 3", with the days done in `success` once they reach the target. */
@Composable
private fun DaysDone(done: Int, target: Int, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = if (done < target) colors.ink else colors.success, fontWeight = FontWeight(600))) {
                append("$done")
            }
            withStyle(SpanStyle(fontSize = 12.sp)) { append(" of $target") }
        },
        style = MultiTheme.typography.numbers.copy(fontSize = 14.sp, lineHeight = 20.sp),
        color = colors.muted,
        modifier = modifier.clearAndSetSemantics { contentDescription = daysDoneDescription(done, target) },
    )
}

/** Why the goal matters. When it's longer than a line, a tap shows all of it, or only its start. */
@Composable
private fun Why(text: String, isOpen: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val color = MultiTheme.colors.muted
    var isLong by remember(text) { mutableStateOf(false) }
    Row(
        modifier = modifier
            .then(
                if (isLong) {
                    Modifier
                        .clip(MaterialTheme.shapes.extraSmall)
                        .clickable(
                            onClickLabel = if (isOpen) "Show less" else "Show all of it",
                            role = Role.Button,
                            onClick = onToggle,
                        )
                } else {
                    Modifier
                },
            )
            .animateContentSize(tween(MultiMotion.DurationFast)),
    ) {
        Text(
            text = text,
            style = MultiTheme.typography.secondary.copy(fontSize = 13.5.sp, lineHeight = 19.sp),
            color = color,
            maxLines = if (isOpen) Int.MAX_VALUE else 1,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { isLong = it.lineCount > 1 || it.hasVisualOverflow },
            modifier = Modifier.weight(1f, fill = false),
        )
        if (isLong) {
            Icon(
                imageVector = if (isOpen) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null,
                tint = color,
                modifier = Modifier
                    .padding(start = 2.dp)
                    .size(18.dp),
            )
        }
    }
}

/** Marks today done: a `success` check on a 32 dp `success-soft` circle, in its 48 dp target. */
@Composable
private fun CheckTodayButton(onClick: () -> Unit) {
    val colors = MultiTheme.colors
    IconButton(onClick = onClick) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(32.dp)
                .background(colors.successSoft, CircleShape),
        ) {
            Icon(
                Icons.Default.Check,
                contentDescription = "Mark today done",
                tint = colors.success,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/**
 * DESIGN.md's mindset card: a quote mark, MINDSET and what it says, on
 * `sunken`. A tap hides what it says or shows it again, and the pencil opens
 * it in its sheet.
 */
@Composable
internal fun MindsetCard(mindset: Mindset, onToggle: () -> Unit, onEdit: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    val shape = MaterialTheme.shapes.medium
    Surface(
        color = colors.sunken,
        contentColor = colors.ink,
        shape = shape,
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClickLabel = if (mindset.expanded) "Hide" else "Show", onClick = onToggle),
    ) {
        Box {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Icon(Icons.Outlined.FormatQuote, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.animateContentSize(tween(MultiMotion.DurationFast)),
                ) {
                    Text(
                        text = "MINDSET",
                        style = MultiTheme.typography.label,
                        color = colors.muted,
                        modifier = Modifier.semantics { contentDescription = "Mindset" },
                    )
                    if (mindset.expanded) {
                        Text(
                            text = mindset.text,
                            style = MultiTheme.typography.body.copy(fontSize = 15.5.sp, fontWeight = FontWeight(550)),
                        )
                    } else {
                        Text(
                            text = "Tap to view",
                            style = MultiTheme.typography.body.copy(fontSize = 14.sp),
                            color = colors.muted,
                        )
                    }
                }
            }
            IconButton(onClick = onEdit, modifier = Modifier.align(Alignment.TopEnd)) {
                Icon(
                    Icons.Outlined.Edit,
                    contentDescription = "Edit mindset",
                    tint = colors.muted,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/** DESIGN.md's made-up week for the previews, as the mockups show it on Monday, December 7, 2026. */
internal fun sampleCards(): List<WeeklyGoalsCard> {
    fun goal(id: Long, name: String, why: String, target: Int, days: String) = WeeklyGoalsCard.GoalCard(
        goal = WeeklyGoal(id, header = name, frequency = target, remaining = target, lastCheckedDate = null, weekNumber = 50, dayStates = days),
        description = why,
        descriptionExpanded = false,
        canCheckToday = days[1] == '-',
    )
    return listOf(
        WeeklyGoalsCard.MindsetCard(Mindset(1, "Small steps every day. Done beats perfect.", expanded = true)),
        goal(1, "Run 3× a week", "For energy, and to sleep better.", target = 3, days = "C------"),
        goal(2, "Read 20 pages every day", "Two books before the new year.", target = 7, days = "CC-----"),
        goal(3, "Meditate 5× a week", "Ten minutes before work.", target = 5, days = "M------"),
        goal(4, "Gym 2× a week", "Strength for the ski trip.", target = 2, days = "-------"),
    )
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun GoalCardsPreview() {
    val today = LocalDate.of(2026, 12, 7)
    val goals = sampleCards().filterIsInstance<WeeklyGoalsCard.GoalCard>()
    val long = "For energy, to sleep better, and to be in shape for the ski trip in February with everyone."
    MultiTheme {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(16.dp)) {
            MindsetCard(Mindset(1, "Small steps every day. Done beats perfect.", expanded = true), onToggle = {}, onEdit = {})
            MindsetCard(Mindset(2, "Small steps every day.", expanded = false), onToggle = {}, onEdit = {})
            listOf(goals[0], goals[1], goals[0].copy(description = long), goals[0].copy(description = long, descriptionExpanded = true))
                .forEach { GoalCard(it, today, onOpen = {}, onCheckToday = {}, onMarkDay = { _, _ -> }, onToggleDescription = {}) }
            PastGoalCard(
                record = WeeklyGoalRecord(1, "Gym 2× a week", completed = 3, frequency = 2, weekStart = "2026-11-29", weekEnd = "2026-12-05", dayStates = "MC-C-C-"),
                weekStart = LocalDate.of(2026, 11, 29),
                today = today,
                onDelete = {},
            )
        }
    }
}

package com.example.multi

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.ui.goals.dayDescription
import com.example.multi.ui.theme.MultiColors
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.util.formatDate
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * DESIGN.md's day chips: a circle for each day of a goal's week, from Sunday
 * to Saturday, with today's in a ring. With [onMark], a tap on a day asks
 * whether it's done or missed; without it, as in past weeks, they only show.
 *
 * @param states a letter for each day, as goals keep them: 'C' when it's done and 'M' when it was missed.
 * @param weekStart the Sunday the week starts on.
 * @param onMark marks day `dayIndex` of the week (0 is Sunday) done or missed.
 */
@Composable
fun DayButtonsRow(
    states: String,
    weekStart: LocalDate,
    today: LocalDate,
    modifier: Modifier = Modifier,
    onMark: ((dayIndex: Int, done: Boolean) -> Unit)? = null,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // On a narrow phone, the chips are as big as the room there is, with today's ring between them.
        val size = minOf(CHIP_SIZE, (maxWidth - RING_SPACE * (states.length - 1)) / states.length)
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            states.forEachIndexed { index, state ->
                DayChip(
                    day = weekStart.plusDays(index.toLong()),
                    state = state,
                    today = today,
                    size = size,
                    onMark = onMark?.let { mark -> { done -> mark(index, done) } },
                )
            }
        }
    }
}

/** One day: its letter on a circle. Today's ring goes around the circle once that's filled. */
@Composable
private fun DayChip(
    day: LocalDate,
    state: Char,
    today: LocalDate,
    size: Dp,
    onMark: ((done: Boolean) -> Unit)?,
) {
    val colors = MultiTheme.colors
    val isToday = day == today
    val isMarked = state == DAY_DONE || state == DAY_MISSED
    val (container, content) = dayChipColors(state, colors, isToday)
    var choosing by remember { mutableStateOf(false) }
    Box {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(size)
                .then(if (isToday && isMarked) Modifier.ringAround(colors.accent) else Modifier)
                .clip(CircleShape)
                .background(container)
                .then(if (isToday && !isMarked) Modifier.border(RING_WIDTH, colors.accent, CircleShape) else Modifier)
                .then(
                    if (onMark == null) {
                        Modifier
                    } else {
                        Modifier.clickable(onClickLabel = "Mark it done or missed", role = Role.Button) { choosing = true }
                    },
                )
                .semantics { contentDescription = dayDescription(day, state, today) },
        ) {
            Text(
                text = day.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                style = MultiTheme.typography.body.copy(fontSize = 13.5.sp, fontWeight = FontWeight(650)),
                color = content,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
        if (onMark != null) {
            DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                Text(
                    text = formatDate(day, today, "EEEE, MMM d"),
                    style = MultiTheme.typography.small,
                    color = colors.muted,
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 6.dp),
                )
                DropdownMenuItem(
                    text = { Text("Done") },
                    leadingIcon = { Icon(Icons.Default.Check, contentDescription = null, tint = colors.success) },
                    onClick = {
                        choosing = false
                        onMark(true)
                    },
                )
                DropdownMenuItem(
                    text = { Text("Missed") },
                    leadingIcon = { Icon(Icons.Default.Close, contentDescription = null, tint = colors.danger) },
                    onClick = {
                        choosing = false
                        onMark(false)
                    },
                )
            }
        }
    }
}

/** A ring around this circle, a little apart from it, in the room between the chips. */
private fun Modifier.ringAround(color: Color): Modifier = drawBehind {
    val width = RING_WIDTH.toPx()
    drawCircle(color, radius = size.minDimension / 2 + RING_SPACE.toPx() - width / 2, style = Stroke(width))
}

/**
 * DESIGN.md's day chip: `success` when the day is done ('C'), `danger-soft`
 * when it was missed ('M') and `sunken` for days still to come, with today's
 * on `surface` until it's marked. Returns the circle's color, then the
 * letter's, from DESIGN.md's contrast table.
 */
internal fun dayChipColors(state: Char, colors: MultiColors, isToday: Boolean = false): Pair<Color, Color> = when {
    state == DAY_DONE -> colors.success to colors.successInk
    state == DAY_MISSED -> colors.dangerSoft to colors.danger
    isToday -> colors.surface to colors.accent
    else -> colors.sunken to colors.muted
}

private const val DAY_DONE = 'C'
private const val DAY_MISSED = 'M'

private val CHIP_SIZE = 40.dp
private val RING_WIDTH = 2.dp

/** Today's ring and the gap between it and the circle in it. */
private val RING_SPACE = RING_WIDTH + 2.dp

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFFFFFFF)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF151D1B, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Narrow", showBackground = true, backgroundColor = 0xFFFFFFFF, widthDp = 290)
@Composable
private fun DayButtonsRowPreview() {
    val sunday = LocalDate.of(2026, 12, 6)
    MultiTheme {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(16.dp)) {
            listOf("C------", "CC-----", "MM-----").forEach { states ->
                DayButtonsRow(states, weekStart = sunday, today = sunday.plusDays(1), onMark = { _, _ -> })
            }
        }
    }
}

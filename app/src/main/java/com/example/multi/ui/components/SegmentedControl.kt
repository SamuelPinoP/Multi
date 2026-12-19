package com.example.multi.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.example.multi.ui.theme.MultiTheme
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * DESIGN.md's segmented control: a `sunken` track whose selected segment is
 * `surface` with bold `ink` text, the others `muted`. They are as wide as each
 * other, unless a big font makes a word wider than that (see [Segments]).
 * TalkBack reads each segment as a tab, and says which one is selected.
 */
@Composable
fun <T> SegmentedControl(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
) {
    val colors = MultiTheme.colors
    val segmentShape = RoundedCornerShape(8.dp)
    Segments(
        modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(colors.sunken)
            .padding(4.dp)
            .selectableGroup(),
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            val text = label(option)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .heightIn(min = 40.dp)
                    .clip(segmentShape)
                    .then(
                        if (isSelected) {
                            Modifier
                                .background(colors.surface)
                                .border(1.dp, colors.line, segmentShape)
                        } else {
                            Modifier
                        }
                    )
                    .selectable(selected = isSelected, role = Role.Tab, onClick = { onSelect(option) })
                    .padding(horizontal = 4.dp),
            ) {
                Text(
                    text = text,
                    style = MultiTheme.typography.body.copy(fontWeight = FontWeight(if (isSelected) 600 else 500)),
                    color = if (isSelected) colors.ink else colors.muted,
                    textAlign = TextAlign.Center,
                    // With a big font, it wraps between words, never inside one.
                    maxLines = text.trim().count { it == ' ' } + 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Lays the segments out side by side, each as wide as the others and as high
 * as the highest. When a word of one wouldn't fit, as "Events" between three
 * others with the biggest font, they share the width by what their words need
 * instead, so "All" makes room for it.
 */
@Composable
private fun Segments(modifier: Modifier, content: @Composable () -> Unit) = Layout(content, modifier) { segments, constraints ->
    val needed = segments.map { it.minIntrinsicWidth(Constraints.Infinity) }
    val width = if (constraints.hasBoundedWidth) constraints.maxWidth else needed.max() * needed.size
    val areEven = needed.all { it * needed.size <= width }
    val widths = shares(width, if (areEven) needed.map { 1 } else needed)
    val height = segments.zip(widths) { segment, share -> segment.minIntrinsicHeight(share) }.max()
        .coerceIn(constraints.minHeight, constraints.maxHeight)
    val placed = segments.zip(widths) { segment, share -> segment.measure(Constraints.fixed(share, height)) }
    layout(width, height) {
        placed.fold(0) { x, segment ->
            segment.placeRelative(x, 0)
            x + segment.width
        }
    }
}

/** [width] divided by [weights], in whole pixels that add up to it. */
private fun shares(width: Int, weights: List<Int>): List<Int> {
    val unit = width / weights.sum().toFloat()
    val rounded = weights.map { (it * unit).roundToInt() }
    var left = width - rounded.sum()
    return rounded.map { share -> share + left.sign.also { left -= it } }
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SegmentedControlPreview() {
    MultiTheme {
        SegmentedControl(
            options = listOf("All", "Active", "Done"),
            selected = "All",
            onSelect = {},
            label = { it },
            modifier = Modifier.padding(16.dp),
        )
    }
}

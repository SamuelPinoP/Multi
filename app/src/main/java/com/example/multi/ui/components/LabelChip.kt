package com.example.multi.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.Label
import com.example.multi.LabelColor
import com.example.multi.ui.theme.MultiTheme

/**
 * How a label's or project's color shows in this theme: its tone from
 * DESIGN.md's Label colors table, or `muted` for none or for a color from
 * outside the palette.
 */
@Composable
fun labelColor(value: String?): Color {
    val colors = MultiTheme.colors
    return LabelColor.of(value)?.let(colors.labelTones::get) ?: colors.muted
}

/** The colors of the projects that have none, as on AI Multi: `--project-1` to `--project-4` in its globals.css. */
private val ProjectColors = listOf(LabelColor.TEAL, LabelColor.AMBER, LabelColor.RED, LabelColor.SLATE)

private val HexColor = Regex("#[0-9a-fA-F]{6}")

/**
 * The color that the project [uuid] has in the menu, the same in light and
 * dark: its own [color] or, when it has none, one that goes by its ID, as
 * `projectColor` in AI Multi's project-color.ts does. The sum there over an ID
 * is also the hash code that Java gives it.
 */
internal fun projectColor(uuid: String, color: String?): Color {
    val shown = color?.takeIf(HexColor::matches) ?: ProjectColors[(uuid.hashCode().toUInt() % ProjectColors.size.toUInt()).toInt()].value
    return Color(0xFF000000 or shown.drop(1).toLong(16))
}

/**
 * A label's or project's color as a round dot. It sits on `surface` or
 * `raised`, where every tone meets 3:1, and always next to the name, so color
 * is never the only cue.
 */
@Composable
fun ColorDot(color: String?, modifier: Modifier = Modifier, size: Dp = 8.dp) {
    Box(modifier.size(size).background(labelColor(color), CircleShape))
}

/**
 * DESIGN.md's label chip, as AI Multi's: 24 dp tall with full corners, a
 * `line` border on `surface`, an 8 dp dot in the label's color and the name in
 * `ink`. It's 160 dp wide at most, or more with larger text, and a name that is
 * longer ends with "…".
 */
@Composable
fun LabelChip(label: Label, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .heightIn(min = 24.dp)
            .widthIn(max = with(LocalDensity.current) { 160.dp * (12.sp.toDp() / 12.dp) })
            .border(1.dp, colors.line, CircleShape)
            .background(colors.surface, CircleShape)
            .padding(horizontal = 11.dp),
    ) {
        ColorDot(label.color)
        Text(
            text = label.name,
            style = MultiTheme.typography.small.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight(500)),
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFFFFFFF)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF182221, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun LabelChipPreview() {
    MultiTheme {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LabelChip(Label("1", "Bills", LabelColor.RED.value))
            LabelChip(Label("2", "Errands", LabelColor.GREEN.value))
            LabelChip(Label("3", "Ideas", LabelColor.VIOLET.value))
        }
    }
}

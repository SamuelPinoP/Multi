package com.example.multi.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.ui.theme.MultiColors
import com.example.multi.ui.theme.MultiTheme

/* ============================================================================
 * MultiCard: DESIGN.md's card. `surface` with a `line` border and 16 dp
 * corners; borders, not shadows, set it apart from the page. An optional
 * header row has a title and a link on the right.
 * ========================================================================= */

@Composable
fun MultiCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    selected: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable () -> Unit,
) {
    val colors = MultiTheme.colors
    Surface(
        color = if (selected) colors.accentSoft else colors.surface,
        contentColor = colors.ink,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, if (selected) colors.accent else colors.line),
        modifier = modifier.fillMaxWidth(),
    ) {
        if (title == null) {
            Box(Modifier.padding(contentPadding)) { content() }
        } else {
            Column {
                CardHeader(title, actionLabel, onAction)
                // The header already leaves room above the content.
                val layoutDirection = LocalLayoutDirection.current
                Box(
                    Modifier.padding(
                        start = contentPadding.calculateStartPadding(layoutDirection),
                        end = contentPadding.calculateEndPadding(layoutDirection),
                        bottom = contentPadding.calculateBottomPadding(),
                    ),
                ) { content() }
            }
        }
    }
}

@Composable
private fun CardHeader(title: String, actionLabel: String?, onAction: (() -> Unit)?) {
    val colors = MultiTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(start = 16.dp, end = 6.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MultiTheme.typography.cardTitle,
            color = colors.ink,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        if (actionLabel != null && onAction != null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(MaterialTheme.shapes.small)
                    .clickable(role = Role.Button, onClick = onAction)
                    .padding(horizontal = 10.dp),
            ) {
                Text(
                    text = actionLabel,
                    style = MultiTheme.typography.body.copy(
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight(550),
                    ),
                    color = colors.accent,
                )
            }
        }
    }
}

/* ============================================================================
 * SectionHeader: a section label such as OVERDUE, in capitals and `muted`,
 * with an optional action on the right.
 * ========================================================================= */

@Composable
fun SectionHeader(
    text: String,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = MultiTheme.spacing.xs, vertical = MultiTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = text.uppercase(),
            style = MultiTheme.typography.label,
            color = MultiTheme.colors.muted,
            modifier = Modifier.semantics { heading() },
        )
        trailing?.invoke()
    }
}

/* ============================================================================
 * Pill: DESIGN.md's chip. 24 dp tall with 8 dp corners and 12 sp text. A
 * neutral chip has a `line` border; the other tones fill it with their soft
 * color. A chip with [onClick] has a 48 dp touch target.
 * ========================================================================= */

enum class PillTone {
    /** A plain fact, such as a date or a word count. */
    Neutral,

    /** A link to something, such as a note's linked event. */
    Accent,

    /** Something that needs attention soon, such as days left in the trash. */
    Warning,

    /** Something late or failed, such as an overdue date or a missed day. */
    Danger,
}

@Composable
fun Pill(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tone: PillTone = PillTone.Neutral,
    onClick: (() -> Unit)? = null,
) {
    val colors = MultiTheme.colors
    val (container, content) = when (tone) {
        PillTone.Neutral -> colors.surface to colors.muted
        PillTone.Accent -> colors.accentSoft to colors.accent
        PillTone.Warning -> colors.warningSoft to colors.warning
        PillTone.Danger -> colors.dangerSoft to colors.danger
    }
    val shape = MaterialTheme.shapes.extraSmall
    val target = if (onClick == null) {
        modifier
    } else {
        modifier
            .minimumInteractiveComponentSize()
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
    }
    Surface(
        color = container,
        contentColor = content,
        shape = shape,
        border = if (tone == PillTone.Neutral) BorderStroke(1.dp, colors.line) else null,
        modifier = target,
    ) {
        Row(
            modifier = Modifier
                .defaultMinSize(minHeight = 24.dp)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp))
            }
            Text(
                text = text,
                style = MultiTheme.typography.small.copy(
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight(550),
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/* ============================================================================
 * Avatar: a round monogram or icon badge.
 * ========================================================================= */

/**
 * Colors for one of a few buttons that pick an option, such as "Every" and
 * "Every other" or how often a goal repeats: `accent` when selected, like a
 * primary button, and `sunken` with `muted` text when not, like DESIGN.md's
 * unselected segments.
 */
@Composable
fun optionButtonColors(selected: Boolean): ButtonColors {
    val (container, content) = optionColors(selected, MultiTheme.colors)
    return ButtonDefaults.buttonColors(containerColor = container, contentColor = content)
}

/** [optionButtonColors] as a pair: the button's color, then its text's. */
internal fun optionColors(selected: Boolean, colors: MultiColors): Pair<Color, Color> =
    if (selected) colors.accent to colors.accentInk else colors.sunken to colors.muted

@Composable
fun MonogramAvatar(
    label: String,
    container: Color,
    onContainer: Color,
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp = 40.dp,
) {
    Surface(
        color = container,
        contentColor = onContainer,
        shape = CircleShape,
        modifier = modifier.size(size),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label.trim().take(1).uppercase().ifBlank { "•" },
                style = MaterialTheme.typography.titleMedium,
                color = onContainer,
            )
        }
    }
}

/* ============================================================================
 * StatValue: a big Geist Mono number with a caption under it.
 * ========================================================================= */

@Composable
fun StatValue(
    value: String,
    caption: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurface,
    alignment: Alignment.Horizontal = Alignment.CenterHorizontally,
) {
    Column(
        modifier = modifier.widthIn(min = 0.dp),
        horizontalAlignment = alignment,
    ) {
        Text(
            text = value,
            style = MultiTheme.typography.stat,
            color = color,
        )
        Text(
            text = caption,
            style = MaterialTheme.typography.labelMedium,
            color = color.copy(alpha = 0.82f),
        )
    }
}

@Composable
fun RowScope.Weighted(content: @Composable () -> Unit) {
    Box(Modifier.weight(1f)) { content() }
}

/* ============================================================================
 * Previews, in light and dark.
 * ========================================================================= */

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun MultiCardPreview() {
    MultiTheme {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            MultiCard(title = "Today's tasks", actionLabel = "See all", onAction = {}) {
                Text("Buy flowers for Lisa's birthday", style = MultiTheme.typography.rowTitle)
            }
            MultiCard {
                Text("A card without a header", style = MultiTheme.typography.body)
            }
            MultiCard(selected = true) {
                Text("A selected card", style = MultiTheme.typography.body)
            }
        }
    }
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PillPreview() {
    MultiTheme {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Dec 7", icon = Icons.Default.CalendarToday)
            Pill("Event", icon = Icons.Default.Link, tone = PillTone.Accent, onClick = {})
            Pill("3 days left", icon = Icons.Default.Schedule, tone = PillTone.Warning)
            Pill("Overdue", tone = PillTone.Danger)
        }
    }
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SectionHeaderPreview() {
    MultiTheme {
        Column(Modifier.padding(16.dp)) {
            SectionHeader("Overdue")
            SectionHeader("Mindset", trailing = {
                Text("Edit", color = MultiTheme.colors.accent, style = MultiTheme.typography.secondary)
            })
        }
    }
}

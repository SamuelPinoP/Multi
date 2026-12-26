package com.example.multi.ui.navigation

import android.graphics.BlurMaskFilter
import androidx.annotation.DrawableRes
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material.ripple.createRippleModifierNode
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.multi.R
import com.example.multi.ui.theme.MultiTheme
import kotlin.math.ceil

/** The icon that AI Multi's tab for the same page has. */
private val Section.tabIcon: Int
    @DrawableRes get() = when (this) {
        Section.HOME -> R.drawable.ic_house
        Section.TASKS -> R.drawable.ic_square_check_big
        Section.CALENDAR -> R.drawable.ic_calendar_days
        Section.PROJECTS -> R.drawable.ic_folder_kanban
        else -> error("$this isn't a tab")
    }

/**
 * The tabs at the bottom of every screen (#758): Home, Tasks, the +, Calendar
 * and Projects. Everything is the size it has in a phone's browser, where it's
 * `MobileTabs` in AI Multi's app-shell.tsx (#897): five equal slots on
 * `surface`, under a `line` hairline and 61 dp tall over Android's own bar. The
 * [current] section's tab is `accent` with a bold label; a section from the
 * menu lights none.
 *
 * TalkBack reads a tab's name, "Tab", where it is among the four, and whether
 * it's selected. The + isn't one of them: it's the "New task" button.
 */
@Composable
fun TabBar(
    current: Section,
    onOpen: (Section) -> Unit,
    onNewTask: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MultiTheme.colors
    Column(
        modifier
            .fillMaxWidth()
            .background(colors.surface)
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(bottom = 8.dp),
    ) {
        HorizontalDivider(thickness = 1.dp, color = colors.line)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp)
                .selectableGroup()
                .semantics { collectionInfo = CollectionInfo(rowCount = 1, columnCount = Section.tabs.size) },
        ) {
            Section.tabs.forEachIndexed { index, section ->
                if (index == Section.tabs.size / 2) NewTaskButton(onNewTask, Modifier.weight(1f))
                Tab(
                    section = section,
                    index = index,
                    selected = section == current,
                    onClick = { onOpen(section) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** What stays free between the hairline and the tabs. Each tab has it inside, so that it's tall enough to tap. */
private val SpaceAbove = 6.dp

@Composable
private fun Tab(section: Section, index: Int, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val colors = MultiTheme.colors
    val tint = if (selected) colors.accent else colors.muted
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier
            .selectable(
                selected = selected,
                interactionSource = null,
                indication = TabIndication(colors.ink),
                role = Role.Tab,
                onClick = onClick,
            )
            .semantics {
                collectionItemInfo = CollectionItemInfo(rowIndex = 0, rowSpan = 1, columnIndex = index, columnSpan = 1)
            }
            .padding(top = SpaceAbove)
            .padding(vertical = 4.dp),
    ) {
        Icon(painterResource(section.tabIcon), contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Text(
            text = section.label,
            style = MultiTheme.typography.tabLabel,
            fontWeight = if (selected) FontWeight.Bold else null,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * What a tab shows of a tap: nothing, as on the web, since its page is there at once (#959). A keyboard's focus and a
 * mouse over it still show, as strong as on Material3's own buttons.
 */
private data class TabIndication(private val color: Color) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        createRippleModifierNode(interactionSource, bounded = true, radius = Dp.Unspecified, color = { color }) {
            RippleAlpha(draggedAlpha = 0f, focusedAlpha = 0.12f, hoveredAlpha = 0.08f, pressedAlpha = 0f)
        }
}

/**
 * The +: a 44 dp `accent` square with 12 dp corners, which opens New task over
 * the screen in front. It takes taps 48 dp around its middle.
 */
@Composable
private fun NewTaskButton(onClick: () -> Unit, modifier: Modifier) {
    val colors = MultiTheme.colors
    val corners = 12.dp
    Box(contentAlignment = Alignment.Center, modifier = modifier.padding(top = SpaceAbove)) {
        FilledIconButton(
            onClick = onClick,
            shape = RoundedCornerShape(corners),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = colors.accent, contentColor = colors.accentInk),
            modifier = Modifier
                .smallShadow(corners) // Before the size: the button inside it is 48 dp, to be easy to tap.
                .size(44.dp),
        ) {
            Icon(painterResource(R.drawable.ic_plus), contentDescription = "New task", modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * The web's `shadow-sm`: two soft shadows, 1 dp down, in black at 10%. They're drawn into a picture first, which is
 * how every version of Android can blur.
 */
private fun Modifier.smallShadow(corners: Dp): Modifier = drawWithCache {
    val around = ceil(6.dp.toPx())
    val picture = ImageBitmap(ceil(size.width + 2 * around).toInt(), ceil(size.height + 2 * around).toInt())
    Canvas(picture).apply {
        translate(around, around)
        drawShadow(size, corners.toPx(), blur = 3.dp.toPx(), down = 1.dp.toPx(), inset = 0f)
        drawShadow(size, corners.toPx(), blur = 2.dp.toPx(), down = 1.dp.toPx(), inset = 1.dp.toPx())
    }
    onDrawBehind { drawImage(picture, Offset(-around, -around)) }
}

/** Draws one shadow of a shape of this [size] as CSS does: [inset] on each side, [down] and blurred by [blur], in pixels. */
private fun Canvas.drawShadow(size: Size, corners: Float, blur: Float, down: Float, inset: Float) {
    val paint = Paint().apply {
        color = Color.Black.copy(alpha = 0.1f)
        // CSS spreads a blur by half of it, and Android by 0.57735 of its radius and half a pixel.
        asFrameworkPaint().maskFilter = BlurMaskFilter((blur / 2 - 0.5f) / 0.57735f, BlurMaskFilter.Blur.NORMAL)
    }
    drawRoundRect(inset, inset + down, size.width - inset, size.height - inset + down, corners - inset, corners - inset, paint)
}

@Preview(showBackground = true, widthDp = 412)
@Composable
private fun TabBarPreview() {
    MultiTheme {
        Column {
            TabBar(current = Section.PROJECTS, onOpen = {}, onNewTask = {})
            TabBar(current = Section.NOTES, onOpen = {}, onNewTask = {})
        }
    }
}

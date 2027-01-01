package com.example.multi.ui.components

import android.content.res.Configuration
import android.graphics.Rect
import android.view.View
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.example.multi.R
import com.example.multi.ui.theme.MultiMotion
import com.example.multi.ui.theme.MultiTheme

// The app's menus, as AI Multi draws them (`ui/dropdown-menu.tsx`, #915). `DialogsTest` keeps Material's out of the app.

/**
 * What ⋯ and the like open: at least 192 dp wide on `raised`, with 12 dp corners. It's 6 dp under what it's beside in its
 * Box, or over it where there's no room, and both end at the side that [align] says. A tap beside it closes it.
 *
 * @param width how wide it is, or as wide as what's in it needs, up to 288 dp.
 */
@Composable
internal fun MultiMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    align: Alignment.Horizontal = Alignment.End,
    width: Dp? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!expanded) return
    MenuCard(
        onDismiss = onDismiss,
        align = align,
        corners = 12.dp,
        // The web's 4 dp, after the border.
        padding = 5.dp,
        gap = 6.dp,
        modifier = if (width != null) Modifier.width(width) else Modifier.widthIn(192.dp, 288.dp).width(IntrinsicSize.Max),
        content = content,
    )
}

/** The `hover` ground that a button stands on while its menu [isOpen], as on the web: this [size], in the button's middle. */
@Composable
internal fun Modifier.menuGround(isOpen: Boolean, size: DpSize = DpSize(48.dp, 48.dp), corners: Dp = 12.dp): Modifier {
    if (!isOpen) return this
    val color = MultiTheme.colors.hover
    return drawBehind {
        val ground = size.toSize()
        drawRoundRect(color, center - ground.center, ground, CornerRadius(corners.toPx()))
    }
}

/** What a tap on a row of a [MultiMenu] does: [text] says it, after its [icon], in `danger` when it deletes. [trailing] is at its end. */
@Composable
internal fun MenuItem(
    text: String,
    onClick: () -> Unit,
    @DrawableRes icon: Int? = null,
    deletes: Boolean = false,
    iconColor: Color = if (deletes) MultiTheme.colors.danger else MultiTheme.colors.muted,
    trailing: @Composable RowScope.() -> Unit = {},
) = MenuRow(MENU_ROW.clickable(role = Role.Button, onClick = onClick)) {
    if (icon != null) Icon(painterResource(icon), contentDescription = null, tint = iconColor, modifier = Modifier.size(16.dp))
    MenuText(text, if (deletes) MultiTheme.colors.danger else MultiTheme.colors.ink, Modifier.weight(1f))
    trailing()
}

/** One of a few things to choose from in a [MultiMenu], with a check at its end when it's the one [selected]. */
@Composable
internal fun MenuChoice(text: String, selected: Boolean, onClick: () -> Unit) =
    MenuRow(MENU_ROW.selectable(selected, role = Role.RadioButton, onClick = onClick)) {
        MenuText(text, MultiTheme.colors.ink, Modifier.weight(1f))
        if (selected) {
            Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = MultiTheme.colors.accent, modifier = Modifier.size(16.dp))
        }
    }

/** Something to read in a [MultiMenu], such as when a note was edited. */
@Composable
internal fun MenuLabel(text: String, color: Color = MultiTheme.colors.muted) = Text(
    text = text,
    style = MultiTheme.typography.small.copy(lineHeight = 16.67.sp),
    color = color,
    modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 10.dp, vertical = 6.dp),
)

/** A hairline from one edge of a [MultiMenu] to the other. */
@Composable
internal fun MenuSeparator() {
    val line = MultiTheme.colors.line
    Spacer(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .height(1.dp)
            .drawBehind {
                val past = 4.dp.toPx()
                drawRect(line, Offset(-past, 0f), size.copy(width = size.width + 2 * past))
            },
    )
}

/** A row as wide as the menu. A press shows with round corners. */
private val MENU_ROW = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))

@Composable
private fun MenuRow(modifier: Modifier, content: @Composable RowScope.() -> Unit) = Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    modifier = modifier.padding(horizontal = 10.dp, vertical = 8.dp),
    content = content,
)

@Composable
private fun MenuText(text: String, color: Color, modifier: Modifier) =
    Text(text, style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp), color = color, modifier = modifier)

/** The menu of a recording's ⋯, which AI Multi draws larger than its others (#905): 286 dp wide, with 18 dp corners. */
@Composable
internal fun RecordingMenu(expanded: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    if (!expanded) return
    // Its button is 4 dp taller than the web's, to be easy to hit.
    MenuCard(onDismiss, Alignment.End, corners = 18.dp, padding = 7.dp, gap = 4.dp, modifier = Modifier.width(286.dp), content = content)
}

/** What a tap on a row of a [RecordingMenu] does: [text] says it, after its [icon] and over a [detail]. */
@Composable
internal fun RecordingMenuItem(
    text: String,
    @DrawableRes icon: Int,
    onClick: () -> Unit,
    color: Color = MultiTheme.colors.ink,
    detail: String? = null,
) = Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    modifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(12.dp))
        .clickable(role = Role.Button, onClick = onClick)
        .heightIn(min = 46.dp)
        .padding(horizontal = 12.dp, vertical = 2.dp),
) {
    Icon(painterResource(icon), contentDescription = null, tint = color, modifier = Modifier.size(19.dp))
    Column(Modifier.weight(1f)) {
        Text(text, style = MultiTheme.typography.body.copy(fontWeight = FontWeight(500)), color = color)
        if (detail != null) {
            Text(detail, style = MultiTheme.typography.small.copy(lineHeight = 16.sp), color = MultiTheme.colors.muted)
        }
    }
}

/** The card of a menu, in a window of its own over the page. */
@Composable
private fun MenuCard(
    onDismiss: () -> Unit,
    align: Alignment.Horizontal,
    corners: Dp,
    padding: Dp,
    gap: Dp,
    modifier: Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val dismiss by rememberUpdatedState(onDismiss)
    val place = remember(view, density, align, gap) {
        with(density) { MenuPlace(view, align, gap.roundToPx(), around = RaisedShadowRoom.roundToPx()) }
    }
    // The shadow goes past the edges of the screen, and so does the window then.
    Popup(place, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true, clippingEnabled = false)) {
        Box(Modifier.popIn(MultiMotion.DurationFast)) {
            Spacer(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { dismiss() } })
            Column(
                modifier = Modifier
                    .padding(RaisedShadowRoom)
                    .then(modifier)
                    .heightIn(max = with(density) { view.visiblePart().height.toDp() })
                    .raisedCard(corners)
                    .verticalScroll(rememberScrollState())
                    .padding(padding),
                content = content,
            )
        }
    }
}

/** Puts a menu with room for its shadow [around] it beside what opens it, where the person can see all of it. */
private class MenuPlace(
    private val view: View,
    private val align: Alignment.Horizontal,
    private val gap: Int,
    private val around: Int,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset = menuPlace(
        opener = anchorBounds,
        menu = IntSize(popupContentSize.width - 2 * around, popupContentSize.height - 2 * around),
        seen = view.visiblePart(),
        gap = gap,
        atRight = (align == Alignment.End) == (layoutDirection == LayoutDirection.Ltr),
    ) - IntOffset(around, around)
}

/**
 * Where the top left of a [menu] goes that is [gap] under its [opener], or over it when it's too tall for that, in the part
 * of the window that is [seen]. They share their right edge when it's [atRight], and otherwise their left one.
 */
internal fun menuPlace(opener: IntRect, menu: IntSize, seen: IntRect, gap: Int, atRight: Boolean): IntOffset {
    val left = if (atRight) opener.right - menu.width else opener.left
    val under = opener.bottom + gap
    val over = opener.top - gap - menu.height
    val top = when {
        under + menu.height <= seen.bottom -> under
        over >= seen.top -> over
        else -> seen.bottom - menu.height
    }
    return IntOffset(
        x = left.coerceAtMost(seen.right - menu.width).coerceAtLeast(seen.left),
        y = top.coerceAtLeast(seen.top),
    )
}

/** The part of this view's window that is neither behind Android's bars nor behind the keyboard. */
private fun View.visiblePart(): IntRect {
    val seen = Rect().also(::getWindowVisibleDisplayFrame)
    val (left, top) = IntArray(2).also(rootView::getLocationOnScreen)
    return IntRect(seen.left - left, seen.top - top, seen.right - left, seen.bottom - top)
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7, widthDp = 300, heightDp = 260)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, widthDp = 300, heightDp = 260, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun MultiMenuPreview() {
    MultiTheme {
        Box(Modifier.size(48.dp)) {
            MultiMenu(expanded = true, onDismiss = {}, align = Alignment.Start) {
                MenuLabel("Edited yesterday · 12 words")
                MenuSeparator()
                MenuItem("Rename", onClick = {}, icon = R.drawable.ic_pencil)
                MenuChoice("Medium", selected = true, onClick = {})
                MenuItem("Delete note", onClick = {}, icon = R.drawable.ic_trash_2, deletes = true)
            }
        }
    }
}

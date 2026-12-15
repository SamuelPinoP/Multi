package com.example.multi.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.multi.ui.theme.MultiTheme

/** A tab's icons: filled while it's selected, outlined otherwise. */
private class TabIcons(val selected: ImageVector, val unselected: ImageVector)

private fun Section.tabIcons(): TabIcons = when (this) {
    Section.HOME -> TabIcons(Icons.Filled.Home, Icons.Outlined.Home)
    Section.TASKS -> TabIcons(Icons.Filled.CheckBox, Icons.Outlined.CheckBox)
    Section.CALENDAR -> TabIcons(Icons.Filled.CalendarMonth, Icons.Outlined.CalendarMonth)
    else -> TabIcons(Icons.Filled.Description, Icons.Outlined.Description)
}

/**
 * The tabs at the bottom of every screen (#758): Home, Tasks, the +, Calendar
 * and Notes, in five equal slots on `surface` under a `line` hairline. The
 * [current] section's tab is lit; a section from the menu lights none.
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
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
    ) {
        HorizontalDivider(thickness = 1.dp, color = colors.line)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(TabBarHeight)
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

/** The row of tabs, without the hairline and the navigation bar's gesture area. */
private val TabBarHeight = 56.dp

@Composable
private fun Tab(section: Section, index: Int, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val colors = MultiTheme.colors
    val tint = if (selected) colors.accent else colors.muted
    val icons = section.tabIcons()
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .fillMaxHeight()
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .semantics {
                collectionItemInfo = CollectionItemInfo(rowIndex = 0, rowSpan = 1, columnIndex = index, columnSpan = 1)
            },
    ) {
        Icon(
            imageVector = if (selected) icons.selected else icons.unselected,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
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

/** The +: a 48 dp `accent` square with 12 dp corners, which opens New task over the screen in front. */
@Composable
private fun NewTaskButton(onClick: () -> Unit, modifier: Modifier) {
    val colors = MultiTheme.colors
    Box(contentAlignment = Alignment.Center, modifier = modifier) {
        FilledIconButton(
            onClick = onClick,
            shape = RoundedCornerShape(12.dp),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = colors.accent, contentColor = colors.accentInk),
            modifier = Modifier.size(48.dp),
        ) {
            Icon(Icons.Default.Add, contentDescription = "New task", modifier = Modifier.size(24.dp))
        }
    }
}

package com.example.multi

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.ui.aibar.LocalAiBarSpace
import com.example.multi.ui.navigation.LocalPageChrome
import com.example.multi.ui.theme.MultiTheme

/**
 * A screen with the app's top bar, [actions] and, with [overflowItems], a ⋯ menu.
 *
 * The first screen of a section, such as the Notes tab's list, has ☰, which
 * opens the menu, Multi's mark and Search in its top bar, with [title] under
 * it, unless [showsTitle] is false. A screen opened from another one has Back
 * and [title] instead ([LocalPageChrome]), or only Back when [titleInBar] is
 * false, as the note editor, whose note's title is its heading. Search has
 * its [field] there, in place of the title.
 *
 * The page ends above the AI bar ([LocalAiBarSpace]), so the bar never
 * covers its last row, a field or a button at its bottom.
 */
@Composable
fun SegmentPage(
    title: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    overflowItems: (@Composable (onDismiss: () -> Unit) -> Unit)? = null,
    showsTitle: Boolean = true,
    titleInBar: Boolean = true,
    field: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val chrome = LocalPageChrome.current
    SegmentScreen(
        title = title,
        onBack = onBack,
        isTopLevel = chrome.isTopLevel,
        openMenu = chrome.openMenu,
        showsTitle = showsTitle,
        titleInBar = titleInBar,
        field = field,
        actions = {
            actions()
            if (chrome.isTopLevel) SearchAction(chrome.openSearch)
            if (overflowItems != null) OverflowAction(overflowItems)
        },
        content = content,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SegmentScreen(
    title: String,
    onBack: () -> Unit,
    isTopLevel: Boolean,
    openMenu: () -> Unit,
    showsTitle: Boolean,
    titleInBar: Boolean,
    field: (@Composable () -> Unit)?,
    actions: @Composable RowScope.() -> Unit,
    content: @Composable () -> Unit,
) {
    val colors = MultiTheme.colors
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (isTopLevel) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = colors.canvas,
                        scrolledContainerColor = colors.canvas,
                        titleContentColor = colors.ink,
                        navigationIconContentColor = colors.ink,
                        actionIconContentColor = colors.ink,
                    ),
                    title = { MultiMark() },
                    navigationIcon = {
                        IconButton(onClick = openMenu) {
                            Icon(Icons.Default.Menu, contentDescription = "Open the menu")
                        }
                    },
                    actions = actions,
                )
            } else if (field != null) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = colors.canvas,
                        scrolledContainerColor = colors.canvas,
                        navigationIconContentColor = colors.ink,
                    ),
                    title = field,
                    navigationIcon = { BackAction(onBack) },
                )
            } else {
                CenterAlignedTopAppBar(
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        scrolledContainerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                        navigationIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        actionIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    title = {
                        if (titleInBar) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleLarge,
                            )
                        }
                    },
                    navigationIcon = { BackAction(onBack) },
                    actions = actions,
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to MaterialTheme.colorScheme.background,
                        1f to MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                ),
        ) {
            if (isTopLevel && showsTitle) {
                Text(
                    text = title,
                    style = MultiTheme.typography.pageTitle,
                    color = colors.ink,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)
                        .semantics { heading() },
                )
            }
            // While the keyboard closes, the bar is already back behind it, and needs only the room that the keyboard
            // doesn't take. With more, the page's last rows would go blank until the keyboard has gone.
            val keyboard = innerPadding.calculateBottomPadding()
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(bottom = (LocalAiBarSpace.current - keyboard).coerceAtLeast(0.dp)),
            ) { content() }
        }
    }
}

/** Multi's mark: an "M" on a 26 dp teal square, then "Multi". TalkBack reads it once, as "Multi". */
@Composable
private fun MultiMark() {
    val colors = MultiTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.clearAndSetSemantics { contentDescription = "Multi" },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(26.dp)
                .background(colors.accent, RoundedCornerShape(8.dp)),
        ) {
            Text("M", color = colors.accentInk, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        Text("Multi", color = colors.ink, fontSize = 17.sp, fontWeight = FontWeight(650))
    }
}

@Composable
private fun BackAction(onBack: () -> Unit) {
    IconButton(onClick = onBack) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
    }
}

@Composable
private fun SearchAction(onOpen: () -> Unit) {
    IconButton(onClick = onOpen) {
        Icon(Icons.Default.Search, contentDescription = "Search")
    }
}

@Composable
private fun OverflowAction(items: @Composable (onDismiss: () -> Unit) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Default.MoreHoriz, contentDescription = "More options")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            items { expanded = false }
        }
    }
}

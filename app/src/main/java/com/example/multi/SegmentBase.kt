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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.multi.ui.account.ComingWorkLine
import com.example.multi.ui.aibar.LocalAiBarSpace
import com.example.multi.ui.components.MultiMenu
import com.example.multi.ui.components.menuGround
import com.example.multi.ui.navigation.LocalPageChrome
import com.example.multi.ui.navigation.TopBar
import com.example.multi.ui.theme.MultiTheme

/**
 * A screen with the app's top bar, [actions] and, with [overflowItems], a ⋯ menu.
 *
 * The first screen of a section, such as the notes list, has the [TopBar] with
 * ☰, Multi's mark, Search and who is signed in, with [title] under it, unless
 * [showsTitle] is false. A screen opened from another one has Back
 * and [title] instead ([LocalPageChrome]). With [titleAtStart], [title] is
 * right after Back, in a bar as tall as the [TopBar], as on the recording page,
 * and with [titleInBar] false that bar has only Back and [actions], as on the
 * note page, whose note's title is its heading. Search has its [field] in the
 * bar, in place of the title.
 *
 * The page ends above the AI bar ([LocalAiBarSpace]), so the bar never
 * covers its last row, a field or a button at its bottom.
 *
 * @param isLoading whether the page doesn't have what it shows yet, such as
 *   its list. When a tab or the menu opened it, the page before stays on the
 *   screen until it does (#959).
 */
@Composable
fun SegmentPage(
    title: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    overflowItems: (@Composable (onDismiss: () -> Unit) -> Unit)? = null,
    showsTitle: Boolean = true,
    titleInBar: Boolean = true,
    titleAtStart: Boolean = false,
    field: (@Composable () -> Unit)? = null,
    isLoading: Boolean = false,
    content: @Composable () -> Unit,
) {
    val chrome = LocalPageChrome.current
    SideEffect { if (!isLoading) chrome.isWhole() }
    SegmentScreen(
        title = title,
        onBack = onBack,
        showsTitle = showsTitle,
        titleInBar = titleInBar,
        titleAtStart = titleAtStart,
        field = field,
        actions = {
            actions()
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
    showsTitle: Boolean,
    titleInBar: Boolean,
    titleAtStart: Boolean,
    field: (@Composable () -> Unit)?,
    actions: @Composable RowScope.() -> Unit,
    content: @Composable () -> Unit,
) {
    val colors = MultiTheme.colors
    val chrome = LocalPageChrome.current
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                if (chrome.isTopLevel) {
                    TopBar(chrome, actions = actions)
                } else if (titleAtStart || !titleInBar) {
                    LowBar(title.takeIf { titleInBar }, onBack, actions)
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
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleLarge,
                                // A project's name can be longer than the bar.
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        navigationIcon = { BackAction(onBack) },
                        actions = actions,
                    )
                }
                // Under whatever bar the page has: the person may go to another one while their work is on its way (#908).
                chrome.comingWork?.let { ComingWorkLine(it.collectAsStateWithLifecycle().value, onAgain = chrome.getWork) }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .fillMaxSize(),
        ) {
            if (chrome.isTopLevel && showsTitle) {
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

/** Back, [title] at 16 sp right after it and [actions] at the end, 56 dp tall on `canvas`, as AI Multi has it on the web. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LowBar(title: String?, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit) {
    val colors = MultiTheme.colors
    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.canvas)
            .windowInsetsPadding(TopAppBarDefaults.windowInsets)
            .heightIn(min = 56.dp)
            .padding(horizontal = 4.dp),
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Icon(painterResource(R.drawable.ic_arrow_left), contentDescription = "Back", tint = colors.ink, modifier = Modifier.size(22.dp))
        }
        Box(Modifier.weight(1f)) {
            if (title != null) {
                Text(
                    text = title,
                    style = MultiTheme.typography.cardTitle.copy(fontSize = 16.sp),
                    color = colors.ink,
                    modifier = Modifier.semantics { heading() },
                )
            }
        }
        actions()
    }
}

@Composable
private fun BackAction(onBack: () -> Unit) {
    IconButton(onClick = onBack) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
    }
}

@Composable
private fun OverflowAction(items: @Composable (onDismiss: () -> Unit) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, modifier = Modifier.menuGround(expanded)) {
            Icon(Icons.Default.MoreHoriz, contentDescription = "More options")
        }
        MultiMenu(expanded = expanded, onDismiss = { expanded = false }) {
            items { expanded = false }
        }
    }
}

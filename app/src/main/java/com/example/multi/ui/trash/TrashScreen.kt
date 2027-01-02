package com.example.multi.ui.trash

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.Task
import com.example.multi.TrashedEvent
import com.example.multi.TrashedNote
import com.example.multi.TrashedTask
import com.example.multi.ui.components.CouldNotLoad
import com.example.multi.ui.components.DeleteForeverDialog
import com.example.multi.ui.components.Loading
import com.example.multi.ui.components.MultiCard
import com.example.multi.ui.components.PageError
import com.example.multi.ui.components.QuietButton
import com.example.multi.ui.components.SegmentedControl
import com.example.multi.ui.navigation.ScrollsToTopOnReselect
import com.example.multi.ui.theme.MultiTheme

/** What the person can do in the Trash. */
class TrashActions(
    val onOpenNote: (id: Long) -> Unit,
    val onRestore: (TrashItem) -> Unit,
    val onDeleteForever: (TrashItem) -> Unit,
    /** Deletes everything of one kind forever, or everything there is when it's null. */
    val onEmpty: (TrashKind?) -> Unit,
    val onRetry: () -> Unit,
    val onOpenMaps: (address: String) -> Unit,
)

/**
 * The Trash (#764), as DESIGN.md draws it: the deleted notes, events and tasks
 * in one list, the last one deleted first, each with its kind, the days it has
 * left and Restore. A tap opens one to read it, where it can be deleted
 * forever too: a note on its page, an event or a task in a sheet.
 *
 * The filter also says what the button at the top deletes: everything, or only
 * the kind that shows, so nothing goes that isn't on the list.
 *
 * @param now the time the days left are counted from.
 * @param startKind the only kind that shows at first, or null for all of them.
 * @param showsTitle whether the title is on the page. A page opened over another one has it in its top bar instead.
 */
@Composable
fun TrashScreen(
    state: TrashUiState,
    actions: TrashActions,
    now: Long,
    modifier: Modifier = Modifier,
    startKind: TrashKind? = null,
    showsTitle: Boolean = true,
) {
    var kind by rememberSaveable { mutableStateOf(startKind) }
    var openKey by rememberSaveable { mutableStateOf<String?>(null) }
    var emptying by rememberSaveable { mutableStateOf(false) }
    val items = remember(state.items, kind) { state.items.ofKind(kind) }
    val open = state.items.firstOrNull { it.key == openKey }
    val listState = rememberLazyListState()
    ScrollsToTopOnReselect(listState)
    LaunchedEffect(state, items) {
        // What was open, or asked about, can go without the person, as when sync restores it.
        if (!state.isLoading && open == null) openKey = null
        if (!state.isLoading && items.isEmpty()) emptying = false
    }

    if (state.loadFailed && state.items.isEmpty()) return PageError(actions.onRetry, modifier)
    // One list whatever there is to show, so the header stays as items load, come or go.
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(bottom = 16.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        item(key = "header") {
            Header(
                showsTitle = showsTitle,
                emptyText = if (kind == null) "Empty trash" else "Delete all",
                onEmpty = { emptying = true }.takeIf { items.isNotEmpty() },
            )
        }
        if (state.items.isNotEmpty()) {
            item(key = "filter") {
                SegmentedControl(
                    options = listOf(null) + TrashKind.entries,
                    selected = kind,
                    onSelect = { kind = it },
                    label = { it?.plural ?: "All" },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                )
            }
        }
        if (state.isLoading) {
            item(key = "loading") {
                Loading("Loading trash") { QuietLine("Loading trash...", Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) }
            }
        } else if (state.loadFailed) {
            // The rest shows under it.
            item(key = "failed") {
                CouldNotLoad("Could not load everything in the trash.", actions.onRetry, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp))
            }
        } else if (items.isEmpty()) {
            item(key = "empty") {
                val isAllEmpty = state.items.isEmpty() // Then there's no filter, whose room is over the card otherwise.
                Column(
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = if (isAllEmpty) 14.dp else 0.dp),
                ) {
                    // In the web's order.
                    listOf(TrashKind.NOTE, TrashKind.TASK, TrashKind.EVENT).filter { isAllEmpty || it == kind }.forEach { NoneDeleted(it) }
                }
            }
        }
        itemsIndexed(items, key = { _, item -> item.key }) { index, item ->
            Column(Modifier.background(MultiTheme.colors.surface)) {
                HorizontalDivider(
                    color = MultiTheme.colors.line,
                    modifier = Modifier.padding(start = if (index == 0) 0.dp else TextStart),
                )
                TrashRow(
                    item = item,
                    daysLeft = daysLeft(item.deleted, now),
                    onOpen = { if (item is DeletedNote) actions.onOpenNote(item.id) else openKey = item.key },
                    onRestore = { actions.onRestore(item) },
                )
                if (index == items.lastIndex) HorizontalDivider(color = MultiTheme.colors.line)
            }
        }
    }

    if (open != null) {
        TrashItemSheet(
            item = open,
            now = now,
            onRestore = { actions.onRestore(open) },
            onDeleteForever = { actions.onDeleteForever(open) },
            onOpenMaps = actions.onOpenMaps,
            onClose = { openKey = null },
        )
    }
    if (emptying && items.isNotEmpty()) {
        val shown = kind
        DeleteForeverDialog(
            title = if (shown == null) "Empty trash?" else "Delete ${items.counted()} forever?",
            detail = if (shown == null) {
                "It deletes ${items.counted()} forever. This can’t be undone."
            } else {
                "This can’t be undone. The rest of the trash stays."
            },
            confirmText = if (shown == null) "Empty trash" else "Delete forever",
            onConfirm = { actions.onEmpty(shown) },
            onDismiss = { emptying = false },
        )
    }
}

/** "Notes" over "No deleted notes.", as the web's Trash has it for each kind without any. */
@Composable
private fun NoneDeleted(kind: TrashKind) {
    MultiCard(contentPadding = PaddingValues(25.dp)) { // 24 dp from its border.
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                text = kind.plural,
                style = MultiTheme.typography.cardTitle.copy(fontSize = 24.sp, lineHeight = 32.sp),
                color = MultiTheme.colors.ink,
                modifier = Modifier.semantics { heading() },
            )
            QuietLine("No deleted ${kind.plural.lowercase()}.")
        }
    }
}

/** 16 / 24 in `muted`, as the web's Trash says that it loads, or has nothing. */
@Composable
private fun QuietLine(text: String, modifier: Modifier = Modifier) = Text(
    text = text,
    style = MultiTheme.typography.body.copy(fontSize = 16.sp, lineHeight = 24.sp),
    color = MultiTheme.colors.muted,
    modifier = modifier,
)

/**
 * "Trash" and, while there is something to delete, the button that does it;
 * then how long items stay, with the button beside it when the title is in the
 * top bar.
 */
@Composable
private fun Header(showsTitle: Boolean, emptyText: String, onEmpty: (() -> Unit)?) {
    val colors = MultiTheme.colors
    Column(Modifier.padding(start = 16.dp, end = 14.dp)) {
        if (showsTitle) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(
                    text = "Trash",
                    style = MultiTheme.typography.pageTitle,
                    color = colors.ink,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
                if (onEmpty != null) EmptyButton(emptyText, onEmpty)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Deleted items stay $TRASH_DAYS days, then they’re gone for good.",
                style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp),
                color = colors.muted,
                modifier = Modifier.weight(1f),
            )
            if (!showsTitle && onEmpty != null) EmptyButton(emptyText, onEmpty)
        }
    }
}

@Composable
private fun EmptyButton(text: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        shape = MaterialTheme.shapes.small,
        colors = ButtonDefaults.textButtonColors(contentColor = MultiTheme.colors.danger),
        contentPadding = PaddingValues(horizontal = 8.dp),
    ) {
        Text(text, style = MultiTheme.typography.body.copy(fontSize = 14.5.sp, fontWeight = FontWeight(600)))
    }
}

/**
 * A deleted item: its kind's icon in a `sunken` box, its title, its kind and
 * the days it has left, in `warning` once they are few, and Restore. A tap
 * opens it. TalkBack reads "Piano lessons, Event, 20 days left", and the
 * button as "Restore Piano lessons".
 */
@Composable
private fun TrashRow(item: TrashItem, daysLeft: Int, onOpen: () -> Unit, onRestore: () -> Unit) {
    val colors = MultiTheme.colors
    val days = daysLeftText(daysLeft)
    // With big text, Restore goes under the title, which would have too little room beside it.
    val isBigText = LocalDensity.current.fontScale >= BIG_TEXT
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClickLabel = "Open", role = Role.Button, onClick = onOpen)
            .padding(start = 16.dp, end = 14.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(36.dp)
                .background(colors.sunken, MaterialTheme.shapes.small),
        ) {
            Icon(item.kind.icon, contentDescription = null, tint = colors.muted, modifier = Modifier.size(18.dp))
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(1.dp),
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 9.dp),
        ) {
            Text(
                text = item.title,
                style = MultiTheme.typography.rowTitle,
                color = colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = buildAnnotatedString {
                    append("${item.kind.noun} · ")
                    if (daysLeft > LAST_DAYS) {
                        append(days)
                    } else {
                        withStyle(SpanStyle(color = colors.warning, fontWeight = FontWeight(550))) { append(days) }
                    }
                },
                style = MultiTheme.typography.secondary,
                color = colors.muted,
                modifier = Modifier.semantics { contentDescription = "${item.kind.noun}, $days" },
            )
            if (isBigText) RestoreButton(item.title, onRestore, Modifier.padding(top = 6.dp))
        }
        if (!isBigText) RestoreButton(item.title, onRestore)
    }
}

/** "Restore", which TalkBack reads with the item's [title]: "Restore Piano lessons". */
@Composable
private fun RestoreButton(title: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    QuietButton(onClick = onClick, modifier = modifier, height = 36.dp, corners = 12.dp) {
        Icon(Icons.Outlined.Replay, contentDescription = null, modifier = Modifier.size(15.dp))
        Text(
            text = "Restore",
            style = MultiTheme.typography.body.copy(fontSize = 13.5.sp, fontWeight = FontWeight(600)),
            // On the button itself, this would take its click away.
            modifier = Modifier
                .padding(start = 6.dp)
                .clearAndSetSemantics { contentDescription = "Restore $title" },
        )
    }
}

/** The font scale from which a row's button goes under its text. */
private const val BIG_TEXT = 1.5f

/** The icon the menu has for this kind. */
internal val TrashKind.icon: ImageVector
    get() = when (this) {
        TrashKind.NOTE -> Icons.Outlined.Description
        TrashKind.EVENT -> Icons.Outlined.CalendarMonth
        TrashKind.TASK -> Icons.Outlined.CheckBox
    }

/** Where a row's text starts, after its icon, and where the line between rows starts. */
private val TextStart = 64.dp

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7, heightDp = 480)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, uiMode = Configuration.UI_MODE_NIGHT_YES, heightDp = 480)
@Composable
private fun TrashScreenPreview() {
    val day = 24 * 60 * 60 * 1000L
    val now = 40 * day
    MultiTheme {
        TrashScreen(
            state = TrashUiState(
                items = trashItems(
                    notes = listOf(
                        TrashedNote(id = 1, header = "Old packing list", content = "", created = 0, deleted = 39 * day),
                        TrashedNote(id = 2, header = "Summer recipes", content = "", created = 0, deleted = 13 * day),
                    ),
                    events = listOf(TrashedEvent(id = 1, title = "Piano lessons", description = "", date = null, deleted = 30 * day)),
                    tasks = listOf(TrashedTask(Task(id = 1, title = "Book the hotel"), deleted = 36 * day)),
                ),
                isLoading = false,
            ),
            actions = TrashActions({}, {}, {}, {}, {}, {}),
            now = now,
        )
    }
}

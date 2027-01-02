package com.example.multi.ui.onlyhere

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.data.sync.ApartItem
import com.example.multi.ui.account.WorkKind
import com.example.multi.ui.components.DeleteForeverDialog
import com.example.multi.ui.components.EmptyCard
import com.example.multi.ui.components.LoadingCards
import com.example.multi.ui.components.PageError
import com.example.multi.ui.components.QuietButton
import com.example.multi.ui.notes.noteTitle
import com.example.multi.ui.theme.MultiTheme

/** What the person can do on the "Only on this phone" page. */
class OnlyHereActions(
    val onOpen: (ApartItem) -> Unit,
    val onClose: () -> Unit,
    /** Adds one item to the account, with what it needs there, or all of them when it's null. */
    val onAdd: (ApartItem?) -> Unit,
    val onDelete: (List<ApartItem>) -> Unit,
    val onOpenMaps: (address: String) -> Unit,
    /** Reads the list again, after it couldn't be. */
    val onRetry: () -> Unit,
)

/** Which items the person is asked about before they are deleted. */
private enum class Deleting { MINE, OF_ANOTHER_ACCOUNT }

/**
 * What is on this phone but not in the person's account (#908), such as what
 * they left out of it when they signed in: each item with its kind and Add,
 * and Add all and Delete all at the top. A tap opens one to read, where it can
 * be deleted too. What is of another account can only be read and deleted.
 */
@Composable
fun OnlyHereScreen(state: OnlyHereUiState, actions: OnlyHereActions, modifier: Modifier = Modifier) {
    if (state.loadFailed) return PageError(actions.onRetry, modifier)
    var deleting by rememberSaveable { mutableStateOf<Deleting?>(null) }
    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp), modifier = modifier.fillMaxSize()) {
        if (state.isLoading) {
            item(key = "loading") {
                LoadingCards("Loading what is only on this phone", count = 3, height = 80.dp, gap = 8.dp, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
        } else if (state.mine.isEmpty() && state.ofAnotherAccount.isEmpty()) {
            item(key = "empty") {
                EmptyCard(
                    title = "Nothing is only on this phone.",
                    text = "What you leave out of your account when you sign in waits here.",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
        }
        if (state.mine.isNotEmpty()) {
            item(key = "mine") {
                Header(
                    title = null,
                    text = "This isn’t in your account or in your lists, and its reminders are off. It stays safe here until you add it or delete it." +
                        if (state.canAdd) "" else " Sign in to add it.",
                    onAddAll = { actions.onAdd(null) }.takeIf { state.canAdd },
                    onDeleteAll = { deleting = Deleting.MINE },
                )
            }
            rows(state.mine, onOpen = actions.onOpen, onAdd = actions.onAdd.takeIf { state.canAdd })
        }
        if (state.ofAnotherAccount.isNotEmpty()) {
            item(key = "others") {
                Header(
                    title = "From another account",
                    text = "This is in the account that this phone was signed in to before. It’s back in your lists once you sign in to that one again.",
                    onAddAll = null,
                    onDeleteAll = { deleting = Deleting.OF_ANOTHER_ACCOUNT },
                    modifier = Modifier.padding(top = if (state.mine.isEmpty()) 0.dp else 20.dp),
                )
            }
            rows(state.ofAnotherAccount, onOpen = actions.onOpen, onAdd = null)
        }
    }

    state.open?.let { open ->
        OnlyHereSheet(
            open = open,
            canAdd = state.canAdd && !open.item.isOfAnotherAccount,
            onAdd = { actions.onAdd(open.item) },
            onDelete = { actions.onDelete(listOf(open.item)) },
            onOpenMaps = actions.onOpenMaps,
            onClose = actions.onClose,
        )
    }
    val asked = when (deleting) {
        Deleting.MINE -> state.mine
        Deleting.OF_ANOTHER_ACCOUNT -> state.ofAnotherAccount
        null -> emptyList()
    }
    if (asked.isNotEmpty()) {
        DeleteForeverDialog(
            title = if (asked.size == 1) "Delete 1 item from this phone?" else "Delete ${asked.size} items from this phone?",
            detail = whatIsLost(asked.size, ofAnotherAccount = deleting == Deleting.OF_ANOTHER_ACCOUNT),
            confirmText = "Delete",
            onConfirm = { actions.onDelete(asked) },
            onDismiss = { deleting = null },
        )
    }
}

/** What deleting [count] items from this phone means: they are only here, or another account has them too. */
internal fun whatIsLost(count: Int, ofAnotherAccount: Boolean): String = when {
    ofAnotherAccount -> "The other account keeps what it has. What changed only on this phone is lost."
    count == 1 -> "It’s nowhere else, so this can’t be undone."
    else -> "They’re nowhere else, so this can’t be undone."
}

/** What a list calls an item that is only on this phone. */
internal val ApartItem.name: String
    get() = when {
        kind == WorkKind.NOTE.key -> noteTitle(header = "", content = title, isAudio = false)
        else -> title.ifBlank { "Untitled ${WorkKind.of(kind).one.lowercase()}" }
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(title: String?, text: String, onAddAll: (() -> Unit)?, onDeleteAll: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    val button = MultiTheme.typography.body.copy(fontSize = 14.5.sp, fontWeight = FontWeight(600))
    Column(modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp)) {
        if (title != null) {
            Text(title, style = MultiTheme.typography.cardTitle, color = colors.ink, modifier = Modifier.padding(bottom = 2.dp).semantics { heading() })
        }
        Text(text, style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp), color = colors.muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            if (onAddAll != null) {
                Button(onClick = onAddAll, shape = MaterialTheme.shapes.small) { Text("Add all to my account", style = button) }
            }
            TextButton(
                onClick = onDeleteAll,
                shape = MaterialTheme.shapes.small,
                colors = ButtonDefaults.textButtonColors(contentColor = colors.danger),
                // On its own, its words start where the text above does.
                modifier = if (onAddAll == null) Modifier.offset(x = (-12).dp) else Modifier,
            ) { Text("Delete all", style = button) }
        }
    }
}

private fun LazyListScope.rows(items: List<ApartItem>, onOpen: (ApartItem) -> Unit, onAdd: ((ApartItem) -> Unit)?) {
    itemsIndexed(items, key = { _, item -> item.uuid }) { index, item ->
        Column(Modifier.background(MultiTheme.colors.surface)) {
            HorizontalDivider(color = MultiTheme.colors.line, modifier = Modifier.padding(start = if (index == 0) 0.dp else TextStart))
            ItemRow(item, onOpen = { onOpen(item) }, onAdd = onAdd?.let { { it(item) } })
            if (index == items.lastIndex) HorizontalDivider(color = MultiTheme.colors.line)
        }
    }
}

/** An item as the Trash has them: its kind's icon in a `sunken` box, its title, its kind, and Add. A tap opens it. */
@Composable
private fun ItemRow(item: ApartItem, onOpen: () -> Unit, onAdd: (() -> Unit)?) {
    val colors = MultiTheme.colors
    val kind = WorkKind.of(item.kind)
    // With big text, Add goes under the title, which would have too little room beside it.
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
            Icon(painterResource(kind.icon), contentDescription = null, tint = colors.muted, modifier = Modifier.size(18.dp))
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(1.dp),
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 9.dp),
        ) {
            Text(item.name, style = MultiTheme.typography.rowTitle, color = colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(kind.one, style = MultiTheme.typography.secondary, color = colors.muted)
            if (isBigText && onAdd != null) AddButton(item.name, onAdd, Modifier.padding(top = 6.dp))
        }
        if (!isBigText && onAdd != null) AddButton(item.name, onAdd)
    }
}

/** "Add", which TalkBack reads with the item's [title]: "Add Old packing list to my account". */
@Composable
private fun AddButton(title: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    QuietButton(onClick = onClick, modifier = modifier, height = 36.dp, corners = 12.dp) {
        Text(
            text = "Add",
            style = MultiTheme.typography.body.copy(fontSize = 13.5.sp, fontWeight = FontWeight(600)),
            // On the button itself, this would take its click away.
            modifier = Modifier.clearAndSetSemantics { contentDescription = "Add $title to my account" },
        )
    }
}

/** The font scale from which a row's button goes under its text. */
private const val BIG_TEXT = 1.5f

/** Where a row's text starts, after its icon, and where the line between rows starts. */
private val TextStart = 64.dp

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7, heightDp = 560)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, uiMode = Configuration.UI_MODE_NIGHT_YES, heightDp = 560)
@Composable
private fun OnlyHereScreenPreview() {
    MultiTheme {
        OnlyHereScreen(
            state = OnlyHereUiState(
                mine = listOf(
                    ApartItem("1", "task", "Call the plumber", 2),
                    ApartItem("2", "note", "Old packing list", 2),
                    ApartItem("3", "event", "Dentist", 2),
                ),
                ofAnotherAccount = listOf(ApartItem("4", "note", "Meeting notes", 3)),
                canAdd = true,
                isLoading = false,
            ),
            actions = OnlyHereActions({}, {}, {}, {}, {}, {}),
        )
    }
}

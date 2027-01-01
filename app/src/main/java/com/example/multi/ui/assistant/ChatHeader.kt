package com.example.multi.ui.assistant

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.example.multi.R
import com.example.multi.data.assistant.Chat
import com.example.multi.data.assistant.ChatSummary
import com.example.multi.ui.components.ButtonKind
import com.example.multi.ui.components.DeleteForeverDialog
import com.example.multi.ui.components.MenuItem
import com.example.multi.ui.components.MultiButton
import com.example.multi.ui.components.MultiMenu
import com.example.multi.ui.components.NameField
import com.example.multi.ui.components.TitledDialog
import com.example.multi.ui.components.menuGround
import com.example.multi.ui.tasks.LINE_BREAK
import com.example.multi.ui.tasks.PickerDialog
import com.example.multi.ui.theme.MultiTheme

/** What a chat is called until AI Multi has named it. */
internal const val NEW_CHAT = "New chat"

/**
 * The AI page's header: the person's chats, the open one's name, New chat, and
 * ⋯ to rename or delete it once AI Multi has it.
 */
@Composable
internal fun ChatHeader(
    chat: Chat,
    onOpenChats: () -> Unit,
    onNewChat: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
) {
    val colors = MultiTheme.colors
    var menuOpen by remember { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(horizontal = 4.dp),
        ) {
            IconButton(onClick = onOpenChats) {
                Icon(Icons.Outlined.History, contentDescription = "Chat history", tint = colors.muted)
            }
            Text(
                text = chat.title ?: NEW_CHAT,
                style = MultiTheme.typography.cardTitle,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp)
                    .semantics { heading() },
            )
            if (chat.turns.isNotEmpty()) NewChatButton(onNewChat)
            if (chat.id != null) {
                Box {
                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.menuGround(menuOpen, DpSize(44.dp, 44.dp), corners = 8.dp)) {
                        Icon(Icons.Default.MoreHoriz, contentDescription = "Chat options", tint = colors.muted)
                    }
                    MultiMenu(expanded = menuOpen, onDismiss = { menuOpen = false }) {
                        MenuItem(
                            text = "Rename",
                            icon = R.drawable.ic_pencil,
                            onClick = {
                                menuOpen = false
                                renaming = true
                            },
                        )
                        MenuItem(
                            text = "Delete chat",
                            icon = R.drawable.ic_trash_2,
                            deletes = true,
                            onClick = {
                                menuOpen = false
                                deleting = true
                            },
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = colors.line)
    }
    if (renaming) RenameDialog(chat.title.orEmpty(), onRename, onDismiss = { renaming = false })
    if (deleting) {
        DeleteForeverDialog(
            title = "Delete this chat?",
            detail = "“${chat.title ?: NEW_CHAT}” and its messages will be deleted for good. This can't be undone.",
            confirmText = "Delete chat",
            onConfirm = onDelete,
            onDismiss = { deleting = false },
        )
    }
}

@Composable
internal fun NewChatButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(Icons.Outlined.EditNote, contentDescription = NEW_CHAT, tint = MultiTheme.colors.muted)
    }
}

@Composable
private fun RenameDialog(title: String, onRename: (String) -> Unit, onDismiss: () -> Unit) {
    // All of it is selected, so what the person types takes its place.
    var name by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(title, TextRange(0, title.length))) }
    fun rename() {
        if (name.text.isBlank()) return
        onDismiss()
        onRename(name.text)
    }
    TitledDialog(
        title = "Rename chat",
        text = "The name shows in your list of chats.",
        onDismissRequest = onDismiss,
        buttons = {
            MultiButton("Save", onClick = { rename() }, kind = ButtonKind.PRIMARY, enabled = name.text.isNotBlank(), modifier = Modifier.fillMaxWidth())
            MultiButton("Cancel", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
        },
    ) {
        NameField(
            value = name,
            onValueChange = { typed ->
                val line = typed.text.replace(LINE_BREAK, ' ').take(AssistantViewModel.TITLE_LENGTH)
                name = if (line == typed.text) typed else typed.copy(text = line)
            },
            label = "Chat name",
            onDone = { rename() },
        )
    }
}

/** The person's chats, the latest first, as AI Multi keeps them. A tap opens one. */
@Composable
internal fun ChatsDialog(
    chats: ChatList,
    onOpen: (ChatSummary) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    PickerDialog(
        title = "Chat history",
        subtitle = "AI Multi keeps your last 20 chats.",
        onDismiss = onDismiss,
        buttons = {
            Spacer(Modifier.weight(1f))
            if (chats is ChatList.Failed) MultiButton("Try again", onClick = onRetry)
            MultiButton("Close", onClick = onDismiss)
        },
    ) {
        when (chats) {
            ChatList.Loading -> item { ListWords("Loading your chats…") }
            is ChatList.Failed -> item { ListWords(chats.why) }
            is ChatList.Loaded -> {
                if (chats.chats.isEmpty()) item { ListWords("Your chats will show here.") }
                items(chats.chats, key = { it.id }) { chat ->
                    ChatRow(chat, isOpening = chats.opening == chat.id, enabled = chats.opening == null, onOpen = { onOpen(chat) })
                }
            }
        }
    }
}

@Composable
private fun ChatRow(chat: ChatSummary, isOpening: Boolean, enabled: Boolean, onOpen: () -> Unit) {
    val colors = MultiTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onOpen)
            .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = chat.title,
                style = MultiTheme.typography.body,
                color = colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(dayText(chat.updatedAt), style = MultiTheme.typography.secondary, color = colors.muted)
        }
        if (isOpening) {
            CircularProgressIndicator(
                Modifier
                    .size(20.dp)
                    .semantics { contentDescription = "Opening" },
            )
        }
    }
}

@Composable
private fun ListWords(text: String) {
    Text(
        text = text,
        style = MultiTheme.typography.body,
        color = MultiTheme.colors.muted,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
    )
}

/** "Today", "Yesterday" or the day, as the phone writes it. */
private fun dayText(time: Long): String =
    DateUtils.getRelativeTimeSpanString(time, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS, DateUtils.FORMAT_ABBREV_MONTH)
        .toString()

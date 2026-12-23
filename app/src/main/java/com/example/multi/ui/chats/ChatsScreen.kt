package com.example.multi.ui.chats

import android.content.res.Configuration
import android.text.format.DateFormat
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.multi.LabelColor
import com.example.multi.data.chats.ChatAvailability
import com.example.multi.data.chats.ChatProblem
import com.example.multi.data.chats.LastMessage
import com.example.multi.data.chats.ProjectChat
import com.example.multi.ui.components.ColorDot
import com.example.multi.ui.components.EmptyState
import com.example.multi.ui.components.MultiCard
import com.example.multi.ui.components.UnreadBadge
import com.example.multi.ui.theme.MultiTheme
import java.time.ZonedDateTime

/**
 * The Chats page (#858): the chats of the person's projects, the latest first,
 * each with its last message, when that was sent, and how many are new.
 * Without a connection it shows the ones from last time, and says so.
 */
@Composable
internal fun ChatsScreen(
    state: ChatsUiState,
    onOpen: (ProjectChat) -> Unit,
    onRetry: () -> Unit,
    onSignIn: () -> Unit,
    onOpenProjects: () -> Unit,
    listState: LazyListState = rememberLazyListState(),
) {
    val chats = state.chats
    when {
        state.availability != ChatAvailability.ON -> NoChats(state.availability, onSignIn)
        // The phone looks what it has.
        chats == null -> Unit
        chats.isNotEmpty() -> ChatList(chats, state.problem, onOpen, onRetry, listState)
        state.isLoading -> Loading("Loading your chats")
        state.problem != null -> Centered {
            EmptyState(Icons.Outlined.CloudOff, "Couldn’t load your chats", Modifier, state.problem.words(), "Try again", Icons.Default.Refresh, onRetry)
        }
        else -> Centered {
            EmptyState(
                icon = Icons.Outlined.Forum,
                title = "No chats yet",
                subtitle = "Each project on AI Multi has a team chat. Create a project to start one.",
                actionLabel = "Go to Projects",
                actionIcon = Icons.Outlined.Folder,
                onAction = onOpenProjects,
            )
        }
    }
}

/** What a page of chats shows on a phone that has none: signed out, or connected to an AI Multi without them. */
@Composable
internal fun NoChats(availability: ChatAvailability, onSignIn: () -> Unit) {
    when (availability) {
        ChatAvailability.NOT_CONNECTED -> Centered {
            EmptyState(
                icon = Icons.Outlined.Forum,
                title = "Sign in to AI Multi",
                subtitle = "Each of your projects there has a chat with everyone in it.",
                actionLabel = "Sign in",
                actionIcon = Icons.AutoMirrored.Filled.Login,
                onAction = onSignIn,
            )
        }
        ChatAvailability.MISSING -> Centered {
            EmptyState(Icons.Outlined.Forum, "No chats here yet", subtitle = "This AI Multi doesn’t have project chats for the app.")
        }
        // Known in a moment.
        ChatAvailability.UNKNOWN, ChatAvailability.ON -> Unit
    }
}

/** In the middle of the page. It scrolls, since large letters need more room than a small phone has. */
@Composable
internal fun Centered(content: @Composable () -> Unit) {
    Column(
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) { content() }
}

@Composable
internal fun Loading(what: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = MultiTheme.colors.accent, modifier = Modifier.semantics { contentDescription = what })
    }
}

/** Says that what's on the page isn't up to date, and offers another try. */
@Composable
internal fun NotUpToDate(problem: ChatProblem, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier.fillMaxWidth()) {
        Text(
            text = if (problem == ChatProblem.Unreachable) "Can’t reach AI Multi. There may be newer messages." else problem.words(),
            style = MultiTheme.typography.secondary,
            color = MultiTheme.colors.muted,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onRetry) { Text("Try again") }
    }
}

@Composable
private fun ChatList(
    chats: List<ProjectChat>,
    problem: ChatProblem?,
    onOpen: (ProjectChat) -> Unit,
    onRetry: () -> Unit,
    listState: LazyListState,
) {
    val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    // The time that the rows' "Yesterday" goes by, new with each change in them.
    val now = remember(chats) { ZonedDateTime.now() }
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (problem != null) {
            item(key = "problem") { NotUpToDate(problem, onRetry, Modifier.padding(start = 4.dp, bottom = 4.dp)) }
        }
        item(key = "chats") {
            MultiCard(contentPadding = PaddingValues(0.dp)) {
                Column {
                    chats.forEachIndexed { index, chat ->
                        if (index > 0) HorizontalDivider(color = MultiTheme.colors.line, modifier = Modifier.padding(start = TextStart))
                        ChatRow(chat, time = chat.last?.let { shortTime(it.at, now, is24Hour) }, onOpen = { onOpen(chat) })
                    }
                }
            }
        }
    }
}

/** A chat: its project's color and name, when its last message was sent, that message, and how many are new. */
@Composable
private fun ChatRow(chat: ProjectChat, time: String?, onOpen: () -> Unit) {
    val colors = MultiTheme.colors
    val hasNews = chat.unread > 0
    val weight = if (hasNews) FontWeight.SemiBold else null
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(onClickLabel = "Open the chat", onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Box(Modifier.width(TextStart - 16.dp)) { ColorDot(chat.color, size = 12.dp) }
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = chat.title,
                    style = MultiTheme.typography.rowTitle,
                    fontWeight = weight,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .alignByBaseline(),
                )
                if (time != null) {
                    Text(
                        text = time,
                        style = MultiTheme.typography.small,
                        color = if (hasNews) colors.accent else colors.muted,
                        modifier = Modifier.alignByBaseline(),
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = chat.last.preview(),
                    style = MultiTheme.typography.secondary,
                    fontWeight = weight,
                    color = if (hasNews) colors.ink else colors.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { if (hasNews) contentDescription = "${chat.last.preview()}, ${chat.unread} new" },
                )
                UnreadBadge(chat.unread)
            }
        }
    }
}

/** Where a row's name starts, after its color dot, and where the line between rows starts. */
private val TextStart = 42.dp

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7, heightDp = 420)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, heightDp = 420, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ChatsScreenPreview() {
    val now = System.currentTimeMillis()
    MultiTheme {
        ChatsScreen(
            state = ChatsUiState(
                availability = ChatAvailability.ON,
                chats = listOf(
                    ProjectChat(
                        "a", "Website redesign", LabelColor.BLUE.value, unread = 3,
                        last = LastMessage("Ana Ruiz", isMine = false, "The homepage copy is ready for a look", files = 0, at = now),
                    ),
                    ProjectChat(
                        "b", "Trip to Lisbon", LabelColor.AMBER.value,
                        last = LastMessage("Sam", isMine = true, "", files = 2, at = now - 90_000_000),
                    ),
                    ProjectChat("c", "Garden", LabelColor.GREEN.value),
                ),
                isLoading = false,
                problem = ChatProblem.Unreachable,
            ),
            onOpen = {}, onRetry = {}, onSignIn = {}, onOpenProjects = {},
        )
    }
}

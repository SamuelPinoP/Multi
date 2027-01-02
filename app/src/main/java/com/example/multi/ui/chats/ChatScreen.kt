package com.example.multi.ui.chats

import android.content.res.Configuration
import android.text.format.DateFormat
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.multi.data.attachments.Attachment
import com.example.multi.data.attachments.FileState
import com.example.multi.data.chats.ChatAvailability
import com.example.multi.data.chats.ChatFile
import com.example.multi.data.chats.ChatFileStates
import com.example.multi.data.chats.ChatMessage
import com.example.multi.data.chats.ChatProblem
import com.example.multi.data.chats.ChatsState
import com.example.multi.data.chats.MessageState
import com.example.multi.data.chats.ProjectChat
import com.example.multi.ui.aibar.Composer
import com.example.multi.ui.attachments.AddFilesButton
import com.example.multi.ui.attachments.AttachmentViewer
import com.example.multi.ui.attachments.FilePickers
import com.example.multi.ui.components.DeleteForeverDialog
import com.example.multi.ui.components.EmptyState
import com.example.multi.ui.theme.MultiTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/** What the person can do on a chat's page. */
internal class ChatActions(
    val onType: (String) -> Unit,
    val onSend: () -> Unit,
    val onCancelEdit: () -> Unit,
    val onRetry: () -> Unit,
    val onLoadOlder: () -> Unit,
    val onCopy: (ChatMessage) -> Unit,
    val onEdit: (ChatMessage) -> Unit,
    val onDelete: (ChatMessage) -> Unit,
    val onSendAgain: (ChatMessage) -> Unit,
    val onSignIn: () -> Unit,
    /** Android's pickers, whose files go in the box. */
    val pickers: FilePickers,
    val onRemoveFile: (Attachment) -> Unit,
    /** Gets a file of a message. Returns whether it's here then. */
    val onGetFile: suspend (ChatFile) -> Boolean,
    /** Opens a file that's here in another app. */
    val onOpenFile: (Attachment) -> Unit,
    /** A photo or a video that's here has come over the whole screen. */
    val onViewFile: (Attachment) -> Unit,
)

/**
 * A project's chat (#858): its messages, the newest at the bottom, and a box
 * of its own above the tabs, so the AI bar doesn't show here.
 *
 * @param box what's typed in it: a new message, or the new text of one that is there.
 * @param aboveBox the shell's messages, which show above the box here.
 */
@Composable
internal fun ChatScreen(state: ChatUiState, box: ChatBox, actions: ChatActions, aboveBox: @Composable () -> Unit) {
    val messages = state.messages
    if (state.chats.availability != ChatAvailability.ON) return NoChats(state.chats.availability, actions.onSignIn)
    if (state.isGone) {
        return Centered {
            EmptyState(Icons.Outlined.Forum, "You can’t open this chat any more", subtitle = ChatProblem.Gone.words())
        }
    }
    // The ID of the message that the question is about.
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    val files = fileActions(state.files, messages.orEmpty(), actions)
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            when {
                // The phone looks what it has.
                messages == null -> Unit
                messages.isNotEmpty() -> Messages(state, messages, actions, files, onDelete = { deleting = it.id })
                state.problem != null -> Centered {
                    EmptyState(
                        icon = Icons.Outlined.CloudOff,
                        title = "Couldn’t open this chat",
                        subtitle = state.problem.words(),
                        actionLabel = "Try again",
                        actionIcon = Icons.Default.Refresh,
                        onAction = actions.onRetry,
                    )
                }
                state.chat?.isOnPhone != true -> Loading("Loading the messages")
                else -> Centered {
                    EmptyState(
                        icon = Icons.Outlined.Forum,
                        title = "Start the project conversation",
                        subtitle = "Post a kickoff update, decision, blocker, or handoff.",
                    )
                }
            }
        }
        aboveBox()
        if (state.problem != null && !messages.isNullOrEmpty()) {
            NotUpToDate(state.problem, actions.onRetry, Modifier.padding(start = 18.dp, end = 8.dp))
        }
        if (state.chats.canWrite) {
            MessageBox(box, actions)
        } else {
            Text(
                text = "This app may only see your work on AI Multi. To write here, log out, then sign in again.",
                style = MultiTheme.typography.secondary,
                color = MultiTheme.colors.muted,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }
    }
    messages?.find { it.id == deleting }?.let { message ->
        DeleteForeverDialog(
            title = "Delete message?",
            detail = "This removes your message and hides its attachments from the project chat. This cannot be undone.",
            confirmText = "Delete message",
            onConfirm = { actions.onDelete(message) },
            onDismiss = { deleting = null },
        )
    }
}

/**
 * What a tap on a file does: a photo or a video opens over the whole screen,
 * beside the others of its message, and any other file in an app that shows
 * it. One that isn't on this phone comes first, and opens once it's here.
 */
@Composable
private fun fileActions(states: ChatFileStates, messages: List<ChatMessage>, actions: ChatActions): FileActions {
    // Which one was tapped, by its place in its message: a file that the person sends gets another ID on AI Multi.
    var tappedIn by rememberSaveable { mutableStateOf<String?>(null) }
    var tappedAt by rememberSaveable { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    val files = messages.find { it.id == tappedIn }?.files.orEmpty().map(states::of)
    val tapped = files.getOrNull(tappedAt)
    if (tapped?.state is FileState.Here) {
        LaunchedEffect(tapped.uuid) {
            if (tapped.opensHere) {
                actions.onViewFile(tapped)
            } else {
                tappedIn = null
                actions.onOpenFile(tapped)
            }
        }
        if (tapped.opensHere) {
            val shown = files.filter { it.opensHere && it.state is FileState.Here }
            AttachmentViewer(shown, opened = tapped.uuid, onClose = { tappedIn = null })
        }
    }
    return FileActions(
        states = states,
        onGet = actions.onGetFile,
        onTap = { messageId, index ->
            tappedIn = messageId
            tappedAt = index
            messages.find { it.id == messageId }?.files?.getOrNull(index)?.let { file ->
                scope.launch {
                    val isHere = actions.onGetFile(file)
                    if (!isHere && tappedIn == messageId && tappedAt == index) tappedIn = null
                }
            }
        },
    )
}

/** Whether it opens over the chat, and not in another app. */
private val Attachment.opensHere: Boolean get() = isPhoto || isVideo

/** The box to write in, and over it, its files, or that it has a message that's there already. */
@Composable
private fun MessageBox(box: ChatBox, actions: ChatActions) {
    val colors = MultiTheme.colors
    val edit = box.edit
    if (edit != null) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 18.dp, end = 8.dp)) {
            Icon(Icons.Outlined.Edit, contentDescription = null, tint = colors.accent, modifier = Modifier.size(16.dp))
            Text(
                text = "Editing your message",
                style = MultiTheme.typography.secondary,
                color = colors.accent,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 8.dp),
            )
            IconButton(onClick = actions.onCancelEdit) {
                Icon(Icons.Default.Close, contentDescription = "Stop editing", tint = colors.muted, modifier = Modifier.size(20.dp))
            }
        }
    } else if (box.files.isNotEmpty()) {
        BoxFiles(box.files, actions.onRemoveFile, Modifier.padding(top = 4.dp, bottom = 8.dp))
    }
    // A box of its own for each message, so that it takes the focus.
    key(edit?.messageId) {
        Composer(
            text = box.text,
            label = if (edit == null) "Message" else "Your message",
            placeholder = "Write a message",
            enabled = edit?.isSaving != true,
            canSend = box.canSend,
            focusesOnOpen = edit != null,
            onType = actions.onType,
            onSend = actions.onSend,
            breaksLines = true,
            sendLabel = if (edit == null) "Send" else "Save",
            start = if (edit == null) ({ AddFilesButton(actions.pickers) }) else null,
        )
    }
    Spacer(Modifier.height(10.dp))
}

/**
 * The messages, from the bottom up. The newest ones stay in view as they come,
 * unless the person has scrolled up to read. Older ones load as they get near
 * the top.
 */
@Composable
private fun Messages(
    state: ChatUiState,
    messages: List<ChatMessage>,
    actions: ChatActions,
    files: FileActions,
    onDelete: (ChatMessage) -> Unit,
) {
    val context = LocalContext.current
    val is24Hour = DateFormat.is24HourFormat(context)
    val zone = remember { ZoneId.systemDefault() }
    val rows = remember(messages, state.news, zone) { chatRows(messages, state.news, zone).asReversed() }
    val today = remember(messages) { LocalDate.now(zone) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val newest = messages.last()

    // Whether the person was at the end when they last scrolled, so before a new message moved it.
    var followsEnd by remember { mutableStateOf(listState.firstVisibleItemIndex == 0) }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { if (!it) followsEnd = listState.firstVisibleItemIndex == 0 }
    }
    LaunchedEffect(newest.id) { if (followsEnd || newest.state == MessageState.SENDING) listState.animateScrollToItem(0) }
    var seenUpTo by remember { mutableLongStateOf(newest.createdAt) }
    LaunchedEffect(newest.id, followsEnd) { if (followsEnd) seenUpTo = newest.createdAt }

    val hasOlder = state.chat?.hasOlder == true
    LoadsOlder(listState, messages.first().id, isOn = hasOlder && !state.isLoadingOlder && state.olderProblem == null, actions.onLoadOlder)
    SayNews(newest)

    val messageActions = MessageActions(actions.onCopy, actions.onEdit, onDelete, actions.onSendAgain)
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            reverseLayout = true,
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(rows, key = { it.key }, contentType = { it::class }) { row ->
                when (row) {
                    is ChatRow.Day -> DayLine(dayText(row.date, today))
                    ChatRow.News -> NewsLine()
                    is ChatRow.Message -> MessageBubble(
                        row, timeText(row.message.createdAt, zone, is24Hour), state.chats.canWrite, messageActions, files,
                        isOnline = state.problem == null,
                    )
                }
            }
            if (hasOlder) item(key = "older") { Older(state.olderProblem, actions.onLoadOlder) }
        }
        val isFarUp by remember { derivedStateOf { listState.firstVisibleItemIndex > 1 } }
        if (isFarUp) {
            JumpToEnd(
                unseen = messages.count { !it.isMine && it.createdAt > seenUpTo },
                onClick = { scope.launch { listState.animateScrollToItem(0) } },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp),
            )
        }
    }
}

/** Asks for older messages when the person gets near the [oldest] one that the phone has. */
@Composable
private fun LoadsOlder(listState: LazyListState, oldest: String, isOn: Boolean, onLoad: () -> Unit) {
    LaunchedEffect(listState, oldest, isOn) {
        if (!isOn) return@LaunchedEffect
        snapshotFlow {
            val layout = listState.layoutInfo
            (layout.visibleItemsInfo.lastOrNull()?.index ?: 0) >= layout.totalItemsCount - ROWS_AHEAD
        }.first { it }
        onLoad()
    }
}

/** The top of the chat while AI Multi has older messages: they're on their way, or didn't come. */
@Composable
private fun Older(problem: ChatProblem?, onRetry: () -> Unit) {
    if (problem != null) {
        NotUpToDate(problem, onRetry, Modifier.padding(horizontal = 6.dp))
    } else {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
        ) {
            CircularProgressIndicator(
                color = MultiTheme.colors.accent,
                strokeWidth = 2.dp,
                modifier = Modifier
                    .size(22.dp)
                    .semantics { contentDescription = "Loading older messages" },
            )
        }
    }
}

@Composable
private fun DayLine(text: String) {
    Text(
        text = text,
        style = MultiTheme.typography.small.copy(fontWeight = FontWeight(550)),
        color = MultiTheme.colors.muted,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp, bottom = 4.dp)
            .semantics { heading() },
    )
}

@Composable
private fun NewsLine() {
    val colors = MultiTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 14.dp, bottom = 2.dp),
    ) {
        HorizontalDivider(Modifier.weight(1f), color = colors.accent.copy(alpha = 0.45f))
        Text(
            text = "New messages",
            style = MultiTheme.typography.small.copy(fontWeight = FontWeight(600)),
            color = colors.accent,
            modifier = Modifier.semantics { heading() },
        )
        HorizontalDivider(Modifier.weight(1f), color = colors.accent.copy(alpha = 0.45f))
    }
}

/** Goes back to the newest message, and says how many came while the person read older ones. */
@Composable
private fun JumpToEnd(unseen: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = colors.raised,
        contentColor = colors.ink,
        shadowElevation = 3.dp,
        modifier = modifier
            .border(1.dp, colors.line, CircleShape)
            .semantics { contentDescription = if (unseen == 0) "Go to the newest message" else "Go to the newest message, $unseen new" },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .padding(horizontal = 14.dp),
        ) {
            if (unseen > 0) Text("$unseen new", style = MultiTheme.typography.secondary, color = colors.accent)
            Icon(Icons.Default.ArrowDownward, contentDescription = null, modifier = Modifier.size(20.dp))
        }
    }
}

/** Has TalkBack say a message that comes in while the chat is open, and why one of the person's didn't go. */
@Composable
private fun SayNews(newest: ChatMessage) {
    val view = LocalView.current
    val news = when {
        newest.state == MessageState.REFUSED -> newest.problem.orEmpty()
        newest.isMine -> ""
        else -> "${newest.author}: ${newest.text.ifEmpty { filesText(newest.files.size) }}"
    }
    var said by remember { mutableStateOf(newest.id + news) }
    LaunchedEffect(newest.id, news) {
        if (newest.id + news != said && news.isNotEmpty()) view.announceForAccessibility(news)
        said = newest.id + news
    }
}

/** How many rows before the top the older messages are asked for, so that they're there in time. */
private const val ROWS_AHEAD = 8

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7, heightDp = 640)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, heightDp = 640, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ChatScreenPreview() {
    val now = System.currentTimeMillis()
    fun message(id: Int, author: String, text: String, isMine: Boolean = false) =
        ChatMessage("$id", author, author, isMine, text, createdAt = now - 600_000 + id * 60_000)
    val messages = listOf(
        message(1, "Ana Ruiz", "The homepage copy is ready for a look."),
        message(2, "Ana Ruiz", "").copy(files = listOf(ChatFile("f", "home.png", "image/png", 1), ChatFile("g", "copy.pdf", "application/pdf", 1))),
        message(3, "Sam", "Thanks! I’ll read it tonight.", isMine = true).copy(isEdited = true),
        message(4, "Leo Park", "Can we launch on Friday?"),
        message(5, "Sam", "Let me check with Ana first.", isMine = true).copy(state = MessageState.WAITING),
    )
    MultiTheme {
        ChatScreen(
            state = ChatUiState(
                chats = ChatsState(ChatAvailability.ON, canWrite = true),
                chat = ProjectChat("a", "Website redesign", null, isOnPhone = true),
                messages = messages,
                isLoading = false,
                news = messages[3].createdAt..messages[3].createdAt,
            ),
            box = ChatBox("On it"),
            actions = ChatActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, FilePickers({}, {}), {}, { false }, {}, {}),
            aboveBox = {},
        )
    }
}

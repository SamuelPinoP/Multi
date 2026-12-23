package com.example.multi.ui.chats

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.data.chats.ChatMessage
import com.example.multi.data.chats.MessageState
import com.example.multi.ui.theme.MultiTheme

/** What the person can do with a message. */
internal class MessageActions(
    val onCopy: (ChatMessage) -> Unit,
    val onEdit: (ChatMessage) -> Unit,
    /** Asks first whether it should go. */
    val onDelete: (ChatMessage) -> Unit,
    val onSendAgain: (ChatMessage) -> Unit,
)

/** One of the choices for a message, in its menu and among TalkBack's actions. */
private class Choice(val label: String, val icon: ImageVector, val onPick: () -> Unit)

/**
 * A message: the person's own on the right, and the others' on the left, under
 * the name of who wrote them. Holding it opens its menu, whose choices
 * TalkBack has as actions.
 *
 * @param time when it was sent, such as "4:05 PM".
 * @param canWrite whether the person can change their own messages.
 * @param isOnline whether AI Multi answers.
 */
@Composable
internal fun MessageBubble(
    row: ChatRow.Message,
    time: String,
    canWrite: Boolean,
    actions: MessageActions,
    files: FileActions,
    isOnline: Boolean = true,
) {
    val message = row.message
    val side = if (message.isMine) Alignment.End else Alignment.Start
    val choices = buildList {
        if (message.text.isNotEmpty()) add(Choice("Copy text", Icons.Outlined.ContentCopy) { actions.onCopy(message) })
        if (message.isMine && canWrite) {
            add(Choice("Edit", Icons.Outlined.Edit) { actions.onEdit(message) })
            add(Choice("Delete", Icons.Outlined.Delete) { actions.onDelete(message) })
        }
    }
    Column(
        horizontalAlignment = side,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = if (row.isFirst) 10.dp else 3.dp),
    ) {
        if (row.isFirst && !message.isMine) {
            Text(
                text = message.author,
                style = MultiTheme.typography.small.copy(fontWeight = FontWeight(600)),
                color = MultiTheme.colors.muted,
                // The message says it to TalkBack.
                modifier = Modifier
                    .padding(start = 14.dp, end = 14.dp, bottom = 3.dp)
                    .clearAndSetSemantics {},
            )
        }
        Column(
            horizontalAlignment = side,
            modifier = Modifier
                .fillMaxWidth(WIDEST)
                .wrapContentWidth(side),
        ) {
            Box {
                var isMenuOpen by remember { mutableStateOf(false) }
                val onHold = { isMenuOpen = choices.isNotEmpty() }
                Bubble(message, message.spoken(time), time, choices, onHold) {
                    if (message.files.isNotEmpty()) {
                        val margin = Modifier.padding(start = 5.dp, top = 5.dp, end = 5.dp)
                        MessageFiles(message.id, message.files, files, isOnline, onHold, margin)
                    }
                }
                DropdownMenu(expanded = isMenuOpen, onDismissRequest = { isMenuOpen = false }) {
                    choices.forEach { choice ->
                        DropdownMenuItem(
                            text = { Text(choice.label) },
                            leadingIcon = { Icon(choice.icon, contentDescription = null) },
                            onClick = {
                                isMenuOpen = false
                                choice.onPick()
                            },
                        )
                    }
                }
            }
            Progress(message, actions)
        }
    }
}

/** @param files the message's, under its text, which is no wider than they are. */
@Composable
private fun Bubble(
    message: ChatMessage,
    spoken: String,
    time: String,
    choices: List<Choice>,
    onHold: () -> Unit,
    files: @Composable () -> Unit,
) {
    val colors = MultiTheme.colors
    val haptics = LocalHapticFeedback.current
    val look = if (message.isMine) {
        Modifier.background(colors.accentSoft, OwnShape)
    } else {
        Modifier
            .background(colors.surface, OthersShape)
            .border(1.dp, colors.line, OthersShape)
    }
    val hasFiles = message.files.isNotEmpty()
    Column(
        modifier = Modifier
            .widthIn(max = if (hasFiles) FILES_WIDTH + 10.dp else Dp.Unspecified)
            .then(look)
            .pointerInput(onHold) {
                detectTapGestures(
                    onLongPress = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onHold()
                    },
                )
            }
            .semantics { isTraversalGroup = true },
    ) {
        val text: @Composable () -> Unit = {
            Text(message.text, style = MultiTheme.typography.body.copy(lineHeight = 21.sp), color = colors.ink)
        }
        val sentAt = if (message.isEdited) "Edited · $time" else time
        // TalkBack says all of it at once, and then one file after the other.
        when {
            !hasFiles -> Spoken(spoken, choices, Modifier.padding(horizontal = 14.dp, vertical = 9.dp)) {
                text()
                SentAt(sentAt, Modifier.align(Alignment.End))
            }
            message.text.isEmpty() -> {
                files()
                Spoken(spoken, choices, Modifier.align(Alignment.End).padding(start = 14.dp, top = 5.dp, end = 14.dp, bottom = 9.dp)) {
                    SentAt(sentAt)
                }
            }
            else -> {
                Spoken(spoken, choices, Modifier.padding(start = 14.dp, top = 9.dp, end = 14.dp, bottom = 4.dp)) { text() }
                files()
                SentAt(
                    sentAt,
                    Modifier.align(Alignment.End).padding(start = 14.dp, top = 3.dp, end = 14.dp, bottom = 9.dp).clearAndSetSemantics {},
                )
            }
        }
    }
}

/** Texts of a message that TalkBack says [spoken] for, which it would read a second time otherwise. */
@Composable
private fun Spoken(spoken: String, choices: List<Choice>, modifier: Modifier = Modifier, texts: @Composable ColumnScope.() -> Unit) {
    Box(
        Modifier
            .semantics(mergeDescendants = true) {
                traversalIndex = -1f
                contentDescription = spoken
                customActions = choices.map { choice ->
                    CustomAccessibilityAction(choice.label) {
                        choice.onPick()
                        true
                    }
                }
            }
            .then(modifier),
    ) {
        Column(Modifier.clearAndSetSemantics {}, content = texts)
    }
}

@Composable
private fun SentAt(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MultiTheme.typography.small.copy(fontSize = 11.5.sp, lineHeight = 15.sp),
        color = MultiTheme.colors.muted,
        textAlign = TextAlign.End,
        modifier = modifier.padding(top = 2.dp),
    )
}

/** How far a message is that isn't on AI Multi yet, and what the person can do about one that it doesn't take. */
@Composable
private fun Progress(message: ChatMessage, actions: MessageActions) {
    val colors = MultiTheme.colors
    when (message.state) {
        MessageState.SENDING -> ProgressText("Sending…")
        MessageState.WAITING -> ProgressText("Waiting to be sent")
        MessageState.REFUSED -> {
            Text(
                text = message.problem.orEmpty(),
                style = MultiTheme.typography.secondary,
                color = colors.danger,
                textAlign = TextAlign.End,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 3.dp),
            )
            Row {
                TextButton(onClick = { actions.onSendAgain(message) }) { Text("Try again") }
                TextButton(onClick = { actions.onDelete(message) }) { Text("Delete") }
            }
        }
        MessageState.SENT, MessageState.DELETED -> Unit
    }
}

@Composable
private fun ProgressText(text: String) {
    Text(
        text = text,
        style = MultiTheme.typography.small,
        color = MultiTheme.colors.muted,
        modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 3.dp),
    )
}

/** How much of the page a message takes at most, so that its side says whose it is. */
private const val WIDEST = 0.82f

private val OwnShape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomEnd = 6.dp, bottomStart = 18.dp)
private val OthersShape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomEnd = 18.dp, bottomStart = 6.dp)

package com.example.multi.ui.chats

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
 */
@Composable
internal fun MessageBubble(row: ChatRow.Message, time: String, canWrite: Boolean, actions: MessageActions) {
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
                Bubble(message, message.spoken(time), time, choices, onHold = { isMenuOpen = choices.isNotEmpty() })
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

@Composable
private fun Bubble(message: ChatMessage, spoken: String, time: String, choices: List<Choice>, onHold: () -> Unit) {
    val colors = MultiTheme.colors
    val haptics = LocalHapticFeedback.current
    val look = if (message.isMine) {
        Modifier.background(colors.accentSoft, OwnShape)
    } else {
        Modifier
            .background(colors.surface, OthersShape)
            .border(1.dp, colors.line, OthersShape)
    }
    Box(
        modifier = Modifier
            .then(look)
            .pointerInput(onHold) {
                detectTapGestures(
                    onLongPress = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onHold()
                    },
                )
            }
            .semantics(mergeDescendants = true) {
                contentDescription = spoken
                customActions = choices.map { choice ->
                    CustomAccessibilityAction(choice.label) {
                        choice.onPick()
                        true
                    }
                }
            }
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        // The description stands for these texts, which TalkBack would read a second time otherwise.
        Column(Modifier.clearAndSetSemantics {}) {
            if (message.text.isNotEmpty()) {
                Text(message.text, style = MultiTheme.typography.body.copy(lineHeight = 21.sp), color = colors.ink)
            }
            if (message.files.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(top = if (message.text.isEmpty()) 0.dp else 4.dp),
                ) {
                    Icon(Icons.Default.AttachFile, contentDescription = null, tint = colors.muted, modifier = Modifier.size(16.dp))
                    Text(filesText(message.files.size), style = MultiTheme.typography.body.copy(lineHeight = 21.sp), color = colors.ink)
                }
            }
            Text(
                text = if (message.isEdited) "Edited · $time" else time,
                style = MultiTheme.typography.small.copy(fontSize = 11.5.sp, lineHeight = 15.sp),
                color = colors.muted,
                textAlign = TextAlign.End,
                modifier = Modifier
                    .align(Alignment.End)
                    .padding(top = 2.dp),
            )
        }
    }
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

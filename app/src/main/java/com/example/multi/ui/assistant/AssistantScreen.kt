package com.example.multi.ui.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.multi.data.assistant.Availability
import com.example.multi.ui.account.NeedsAccount
import com.example.multi.ui.aibar.AiBarMicrophone
import com.example.multi.ui.aibar.AiBarUiState
import com.example.multi.ui.aibar.AiBarWords
import com.example.multi.ui.aibar.Composer
import com.example.multi.ui.components.EmptyCard
import com.example.multi.ui.components.MultiButton
import com.example.multi.ui.theme.MultiTheme

/**
 * The AI page (#766): the chat with AI Multi's assistant, with its own box
 * above the tabs, so the AI bar doesn't show here. Without a connection, or
 * with an AI Multi that has no assistant for the app, it says so.
 *
 * @param bar the text, which is the AI bar's too, and what the phone made of it by itself.
 * @param phoneCard that, on its card.
 * @param microphone the AI bar's (#899), which the box here has too while it's empty.
 * @param aboveBox the shell's messages, which show above the box here.
 */
@Composable
internal fun AssistantScreen(
    bar: AiBarUiState,
    chat: AssistantUiState,
    actions: ChatActions,
    onType: (String) -> Unit,
    onSend: () -> Unit,
    onAddOnPhone: () -> Unit,
    onOpenChats: () -> Unit,
    onNewChat: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    onSignIn: () -> Unit,
    phoneCard: (@Composable () -> Unit)?,
    microphone: AiBarMicrophone?,
    aboveBox: @Composable () -> Unit,
) {
    when (chat.assistant.availability) {
        // Known in a moment.
        Availability.UNKNOWN -> Unit
        Availability.NOT_CONNECTED -> NoAssistant(aboveBox) {
            NeedsAccount(
                icon = Icons.Outlined.AutoAwesome,
                what = "AI Multi’s assistant answers questions about your work, and creates tasks, events and notes once you confirm them.",
                onSignIn = onSignIn,
            )
        }
        Availability.MISSING -> NoAssistant(aboveBox) {
            EmptyCard(
                title = "No assistant yet.",
                text = "This AI Multi doesn’t have an assistant for the app. On the other pages, the AI bar still adds tasks, events and notes.",
                modifier = Modifier.padding(16.dp),
            )
        }
        Availability.ON -> Column(Modifier.fillMaxSize()) {
            ChatHeader(chat.assistant.chat, onOpenChats, onNewChat, onRename, onDelete)
            ChatBody(bar, chat, actions, focusesBox = false, onType, onSend, onAddOnPhone, phoneCard, microphone, aboveBox)
        }
    }
}

/**
 * The chat with its box under it, as the AI page and the open AI bar show it.
 *
 * @param focusesBox whether the box comes up ready to type, with the keyboard.
 * @param phoneCard the card of what the phone made of the text by itself, or null.
 * @param microphone the box's while it's empty (#899), or null on a phone that can't turn speech into text.
 */
@Composable
internal fun ColumnScope.ChatBody(
    bar: AiBarUiState,
    chat: AssistantUiState,
    actions: ChatActions,
    focusesBox: Boolean,
    onType: (String) -> Unit,
    onSend: () -> Unit,
    onAddOnPhone: () -> Unit,
    phoneCard: (@Composable () -> Unit)?,
    microphone: AiBarMicrophone?,
    aboveBox: @Composable () -> Unit = {},
) {
    val assistant = chat.assistant
    val isFree = bar.item == null && !assistant.isAnswering
    if (assistant.chat.turns.isEmpty() && assistant.problem == null && phoneCard == null) {
        ChatIntro(onSuggest = onType, Modifier.weight(1f))
    } else {
        ChatThread(chat, bar.today, actions, Modifier.weight(1f), phoneCard)
    }
    aboveBox()
    if (isFree && bar.canSend) {
        MultiButton(
            text = "Add it on this phone instead",
            onClick = onAddOnPhone,
            modifier = Modifier
                .align(Alignment.End)
                .padding(horizontal = 16.dp, vertical = 7.dp),
            isSmall = true,
        )
    }
    Composer(
        // While it's being answered, the question is in the chat.
        text = if (isFree) bar.text else "",
        label = AiBarWords.ASSISTANT.label,
        placeholder = AiBarWords.ASSISTANT.placeholder,
        enabled = isFree,
        canSend = isFree && bar.canSend,
        focusesOnOpen = focusesBox,
        onType = onType,
        onSend = onSend,
        microphone = microphone,
    )
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 18.dp, end = 18.dp, top = 7.dp, bottom = 10.dp),
    ) {
        val style = MultiTheme.typography.small
        val color = MultiTheme.colors.muted
        Text("Nothing changes until you confirm", style = style, color = color, modifier = Modifier.weight(1f))
        Text("${assistant.left(bar.today)} left today", style = style, color = color, modifier = Modifier.padding(start = 12.dp))
    }
}

/** Why there's no chat, in the middle of the page. */
@Composable
private fun NoAssistant(below: @Composable () -> Unit, why: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        // It scrolls, since large letters need more room than a small phone has.
        Column(
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) { why() }
        below()
    }
}

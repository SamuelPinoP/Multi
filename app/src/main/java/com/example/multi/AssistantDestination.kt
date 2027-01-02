package com.example.multi

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.multi.data.assistant.Availability
import com.example.multi.ui.aibar.AiBarItem
import com.example.multi.ui.aibar.AiBarMicrophone
import com.example.multi.ui.aibar.AiBarViewModel
import com.example.multi.ui.aibar.PhoneCard
import com.example.multi.ui.aibar.PhoneCardActions
import com.example.multi.ui.assistant.AssistantScreen
import com.example.multi.ui.assistant.AssistantViewModel
import com.example.multi.ui.assistant.ChatsDialog
import com.example.multi.ui.assistant.rememberChatActions
import com.example.multi.ui.components.FloatingMessages
import com.example.multi.ui.components.Message
import com.example.multi.ui.components.MessageKind
import com.example.multi.ui.components.Messages
import com.example.multi.ui.components.collectTyped
import com.example.multi.ui.navigation.LocalPageChrome
import com.example.multi.ui.navigation.Navigator

/**
 * The AI page (#766), in the menu: the chat with AI Multi's assistant, and the
 * person's past chats. It shows what the AI bar does: the same text, from
 * [bar], and the same chat, from [chat].
 *
 * @param onEdit opens the editor of what the phone made of the text by itself, filled in.
 * @param messages the shell's, which the page shows above its box.
 */
@Composable
fun AssistantDestination(
    navigator: Navigator,
    bar: AiBarViewModel,
    chat: AssistantViewModel,
    microphone: AiBarMicrophone?,
    onEdit: (AiBarItem) -> Unit,
    messages: Messages,
) {
    val barState by bar.uiState.collectTyped()
    val chatState by chat.uiState.collectAsStateWithLifecycle()
    chatState.message?.let { message ->
        LaunchedEffect(message) {
            chat.consumeMessage()
            messages.say(Message(message, kind = MessageKind.ERROR))
        }
    }
    SegmentPage(
        title = "AI",
        onBack = navigator::back,
        showsTitle = false,
        isLoading = chatState.assistant.availability == Availability.UNKNOWN,
    ) {
        AssistantScreen(
            bar = barState,
            chat = chatState,
            actions = rememberChatActions(bar, chat),
            microphone = microphone,
            onType = bar::typeOnPage,
            onSend = { bar.send() },
            onAddOnPhone = bar::addOnPhone,
            onOpenChats = chat::openChats,
            onNewChat = chat::startNewChat,
            onRename = chat::rename,
            onDelete = chat::delete,
            onSignIn = LocalPageChrome.current.openAccount,
            phoneCard = barState.item?.let { item ->
                {
                    PhoneCard(
                        state = barState,
                        item = item,
                        actions = PhoneCardActions(
                            onPickDate = bar::pickDate,
                            onPickPriority = bar::pickPriority,
                            onEdit = { bar.edit()?.let(onEdit) },
                            onSave = bar::save,
                        ),
                    )
                }
            },
            aboveBox = { FloatingMessages(messages) },
        )
    }
    chatState.chats?.let { chats ->
        ChatsDialog(chats, onOpen = chat::open, onRetry = chat::openChats, onDismiss = chat::closeChats)
    }
}

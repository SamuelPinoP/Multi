package com.example.multi.ui.aibar

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.multi.ui.assistant.AssistantViewModel
import com.example.multi.ui.assistant.rememberChatActions
import com.example.multi.ui.components.collectTyped
import com.example.multi.util.requestExactAlarmPermission
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * The AI bar's sheet, over whatever screen is in front, while the bar is
 * open and not hidden (#759). Also shows in [snackbarHostState] what was
 * saved, and that the bar was hidden, with Undo.
 *
 * @param chat the chat with AI Multi's assistant (#766), which the bar shows when there is one.
 * @param microphone the bar's (#899), or null on a phone that can't turn speech into text.
 * @param place where the bar rests, which ⋯ changes through [onPlace].
 * @param onEdit opens the editor of what Edit hands over, filled in.
 * @param onOpenPage opens the AI page, with the same chat.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiBarSheetHost(
    viewModel: AiBarViewModel,
    chat: AssistantViewModel,
    microphone: AiBarMicrophone?,
    place: AiBarPlace,
    snackbarHostState: SnackbarHostState,
    onPlace: (AiBarPlace) -> Unit,
    onEdit: (AiBarItem) -> Unit,
    onOpenPage: () -> Unit,
) {
    val state by viewModel.uiState.collectTyped()
    val chatState by chat.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // The sheet's own, since it covers the page's: what went wrong while saving or listening shows over it.
    val sheetSnackbars = remember { SnackbarHostState() }

    state.message?.let { message ->
        LaunchedEffect(message) {
            viewModel.consumeMessage()
            when (message) {
                AiBarMessage.AlarmPermissionNeeded -> context.requestExactAlarmPermission()
                // Shown apart from this effect, so the next message doesn't cut it short.
                is AiBarMessage.Error -> scope.launch {
                    val snackbars = if (state.isOpen) sheetSnackbars else snackbarHostState
                    snackbars.currentSnackbarData?.dismiss()
                    snackbars.showSnackbar(message.text)
                }
                is AiBarMessage.Saved -> scope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(message.target.noun().replaceFirstChar { it.uppercase() } + " saved")
                }
            }
        }
    }

    // A hidden bar is closed, so that bringing it back doesn't open it over the page.
    LaunchedEffect(place) { if (place == AiBarPlace.HIDDEN) viewModel.close() }
    val shows = state.isOpen && place != AiBarPlace.HIDDEN
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // Still drawn while it slides away.
    if (shows || sheetState.isVisible) {
        AiBarSheet(
            state = state,
            chat = chatState,
            chatActions = rememberChatActions(viewModel, chat),
            sheetState = sheetState,
            snackbarHostState = sheetSnackbars,
            microphone = microphone,
            canMinimize = place == AiBarPlace.BAR,
            onType = viewModel::type,
            onSend = { viewModel.send() },
            onAddOnPhone = viewModel::addOnPhone,
            card = PhoneCardActions(
                onPickDate = viewModel::pickDate,
                onPickPriority = viewModel::pickPriority,
                onEdit = {
                    // The sheet slides away before the editor comes up, rather than under it. On the main thread, where the
                    // editor opens, as a test's clock can go on elsewhere.
                    scope.launch(Dispatchers.Main) { sheetState.hide() }.invokeOnCompletion { viewModel.edit()?.let(onEdit) }
                },
                onSave = viewModel::save,
            ),
            onNewChat = chat::startNewChat,
            onOpenPage = {
                viewModel.close()
                onOpenPage()
            },
            onMinimize = {
                onPlace(AiBarPlace.BUTTON)
                viewModel.close()
            },
            onHide = {
                val before = place
                onPlace(AiBarPlace.HIDDEN)
                viewModel.close()
                scope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    val result = snackbarHostState.showSnackbar("AI bar hidden", "Undo", duration = SnackbarDuration.Short)
                    if (result == SnackbarResult.ActionPerformed) onPlace(before)
                }
            },
            onClose = viewModel::close,
        )
        // Slides in when the bar opens, and away when it closes, whatever closed it.
        LaunchedEffect(shows) { if (shows) sheetState.show() else sheetState.hide() }
    }
}

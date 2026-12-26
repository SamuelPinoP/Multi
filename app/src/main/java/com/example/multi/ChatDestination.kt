package com.example.multi

import android.os.Build
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.multi.data.chats.ChatAvailability
import com.example.multi.data.chats.MAX_MESSAGE_FILES
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.attachments.open
import com.example.multi.ui.attachments.rememberFilePickers
import com.example.multi.ui.chats.ChatActions
import com.example.multi.ui.chats.ChatScreen
import com.example.multi.ui.chats.ChatViewModel
import com.example.multi.ui.chats.title
import com.example.multi.ui.components.collectTyped
import com.example.multi.ui.navigation.LocalPageChrome
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.Screen

/**
 * A project's chat (#858), opened from Chats, Projects or a notification.
 * While it's on the screen, its new messages come by themselves.
 *
 * @param snackbars the shell's, which the page shows above its box.
 * @param say tells the person what didn't work, in one of them.
 */
@Composable
fun ChatDestination(screen: Screen.Chat, navigator: Navigator, snackbars: SnackbarHostState, say: (String) -> Unit) {
    val context = LocalContext.current
    val viewModel: ChatViewModel = viewModel(
        factory = ChatViewModel.factory(
            screen.projectId, ServiceLocator.provideProjectChats(context), ServiceLocator.provideDraftStore(context),
        ),
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val box by viewModel.box.collectTyped()
    LifecycleStartEffect(viewModel) {
        viewModel.show()
        onStopOrDispose { viewModel.hide() }
    }
    uiState.message?.let { message ->
        LaunchedEffect(message) {
            viewModel.consumeMessage()
            say(message)
        }
    }
    if (uiState.chats.availability == ChatAvailability.ON) AskForNotifications()
    val clipboard = LocalClipboardManager.current
    val pickers = rememberFilePickers(most = MAX_MESSAGE_FILES) { viewModel.addFiles(it) }
    SegmentPage(title = uiState.chat?.title.orEmpty(), onBack = navigator::back, isLoading = !uiState.isWhole) {
        ChatScreen(
            state = uiState,
            box = box,
            actions = ChatActions(
                onType = viewModel::type,
                onSend = viewModel::send,
                onCancelEdit = viewModel::cancelEdit,
                onRetry = viewModel::retry,
                onLoadOlder = viewModel::loadOlder,
                onCopy = { message ->
                    clipboard.setText(AnnotatedString(message.text))
                    // From Android 13 on, Android shows what was copied.
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) say("Copied")
                },
                onEdit = viewModel::edit,
                onDelete = viewModel::delete,
                onSendAgain = viewModel::sendAgain,
                onSignIn = LocalPageChrome.current.openAccount,
                pickers = pickers,
                onRemoveFile = viewModel::removeFile,
                onGetFile = viewModel::getFile,
                onOpenFile = { file ->
                    viewModel.onFileOpened(file)
                    if (!context.open(file)) say("No app on this phone can open “${file.name}”.")
                },
                onViewFile = viewModel::onFileOpened,
            ),
            snackbar = { SnackbarHost(snackbars) },
        )
    }
}

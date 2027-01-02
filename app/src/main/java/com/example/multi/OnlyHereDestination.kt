package com.example.multi

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.multi.ui.components.Messages
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.ShellViewModel
import com.example.multi.ui.onlyhere.OnlyHereActions
import com.example.multi.ui.onlyhere.OnlyHereScreen
import com.example.multi.ui.onlyhere.OnlyHereViewModel
import com.example.multi.util.openAddressInMaps

/**
 * What is only on this phone (#908), opened from Settings and the AI Multi
 * page. It only renders: the list and deleting go through
 * [OnlyHereViewModel], adding through the [shell], and the shell's [messages]
 * tell the person what was done.
 */
@Composable
fun OnlyHereDestination(navigator: Navigator, shell: ShellViewModel, messages: Messages) {
    val context = LocalContext.current
    val factory = remember { OnlyHereViewModel.factory(context) } ?: return
    val viewModel: OnlyHereViewModel = viewModel(factory = factory)
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    state.message?.let { message ->
        LaunchedEffect(message) {
            viewModel.consumeMessage()
            messages.say(message)
        }
    }
    val actions = remember(viewModel, shell) {
        OnlyHereActions(
            onOpen = { viewModel.open(it) },
            onClose = { viewModel.close() },
            onAdd = { shell.addWork(it?.uuid) },
            onDelete = { viewModel.delete(it) },
            onOpenMaps = { openAddressInMaps(context, it) },
            onRetry = { viewModel.retry() },
        )
    }
    SegmentPage(title = "Only on this phone", onBack = navigator::back, isLoading = state.isLoading) {
        OnlyHereScreen(state = state, actions = actions)
    }
}

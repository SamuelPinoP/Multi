package com.example.multi

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.navigation.LocalPageChrome
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.trash.TrashActions
import com.example.multi.ui.trash.TrashScreen
import com.example.multi.ui.trash.TrashViewModel
import com.example.multi.ui.trash.text
import com.example.multi.util.openAddressInMaps

/**
 * The Trash (#764), in the menu, and over the notes list from its ⋯ with only
 * the notes at first ([Screen.Trash.kind]). It only renders: the list and
 * every change go through [TrashViewModel], and [say] tells the person what
 * was done, in the shell's snackbar.
 */
@Composable
fun TrashDestination(screen: Screen.Trash, navigator: Navigator, say: (String) -> Unit) {
    val context = LocalContext.current
    val viewModel: TrashViewModel = viewModel(
        factory = TrashViewModel.factory(
            ServiceLocator.provideNotesRepository(context),
            ServiceLocator.provideEventsRepository(context),
            ServiceLocator.provideTasksRepository(context),
            ServiceLocator.provideEventReminders(context),
        ),
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    state.message?.let { message ->
        LaunchedEffect(message) {
            viewModel.consumeMessage()
            say(message.text)
        }
    }

    // Now, for the days left: read again as the list changes and when the page is back in front.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { now = System.currentTimeMillis() }
    LaunchedEffect(state.items) { now = System.currentTimeMillis() }

    val actions = remember(viewModel, navigator) {
        TrashActions(
            onOpenNote = { navigator.open(Screen.TrashedNote(it)) },
            onRestore = { viewModel.restore(it) },
            onDeleteForever = { viewModel.deleteForever(it) },
            onEmpty = { viewModel.empty(it) },
            onOpenMaps = { openAddressInMaps(context, it) },
        )
    }
    SegmentPage(title = "Trash", onBack = navigator::back, showsTitle = false, isLoading = state.isLoading) {
        TrashScreen(
            state = state,
            actions = actions,
            now = now,
            startKind = screen.kind,
            showsTitle = LocalPageChrome.current.isTopLevel,
        )
    }
}

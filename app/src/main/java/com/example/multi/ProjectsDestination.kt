package com.example.multi

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.ScrollsToTopOnReselect
import com.example.multi.ui.projects.ProjectsScreen
import com.example.multi.ui.projects.ProjectsViewModel

/**
 * The projects and their sheet, the Projects tab (#897). It only renders: the
 * state and every change go through [ProjectsViewModel].
 */
@Composable
fun ProjectsDestination(navigator: Navigator) {
    val context = LocalContext.current
    val viewModel: ProjectsViewModel = viewModel(
        factory = ProjectsViewModel.factory(
            repository = ServiceLocator.provideTasksRepository(context),
            drafts = ServiceLocator.provideDraftStore(context),
            chats = ServiceLocator.provideProjectChats(context),
        ),
    )
    // The sheet that was open when the app closed.
    LaunchedEffect(Unit) { viewModel.reopen() }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    ScrollsToTopOnReselect(listState)
    SegmentPage(title = "Projects", onBack = navigator::back, isLoading = uiState.isLoading) {
        ProjectsScreen(
            state = uiState,
            onNewProject = viewModel::newProject,
            onOpenProject = viewModel::openProject,
            onOpenChat = { navigator.open(Screen.Chat(it.uuid)) },
            onDraftChange = viewModel::updateDraft,
            onSave = viewModel::saveEditor,
            onDiscard = viewModel::discardEditor,
            onCloseEditor = viewModel::closeEditor,
            onUndo = viewModel::undo,
            onMessageShown = viewModel::consumeMessage,
            listState = listState,
        )
    }
}

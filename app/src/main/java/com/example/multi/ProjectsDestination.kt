package com.example.multi

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.projects.ProjectsScreen
import com.example.multi.ui.projects.ProjectsViewModel

/**
 * The projects and their sheet, opened from the task list's top bar until the
 * menu (#758) lists them. It only renders: the state and every change go
 * through [ProjectsViewModel].
 */
@Composable
fun ProjectsDestination(navigator: Navigator) {
    val context = LocalContext.current
    val viewModel: ProjectsViewModel = viewModel(
        factory = ProjectsViewModel.factory(ServiceLocator.provideTasksRepository(context)),
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    SegmentPage(title = "Projects", onBack = navigator::back) {
        ProjectsScreen(
            state = uiState,
            onNewProject = viewModel::newProject,
            onOpenProject = viewModel::openProject,
            onDraftChange = viewModel::updateDraft,
            onSave = viewModel::saveEditor,
            onDiscard = viewModel::discardEditor,
            onCloseEditor = viewModel::closeEditor,
            onUndo = viewModel::undo,
            onMessageShown = viewModel::consumeMessage,
        )
    }
}

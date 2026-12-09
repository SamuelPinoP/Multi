package com.example.multi

import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.projects.ProjectsScreen
import com.example.multi.ui.projects.ProjectsViewModel

/**
 * The projects and their sheet, opened from the task list's top bar until the
 * menu (#758) lists them. It only renders: the state and every change go
 * through [ProjectsViewModel].
 */
class ProjectsActivity : SegmentActivity("Projects") {

    private val viewModel: ProjectsViewModel by viewModels {
        ProjectsViewModel.factory(ServiceLocator.provideTasksRepository(this))
    }

    @Composable
    override fun SegmentContent() {
        val uiState by viewModel.uiState.collectAsStateWithLifecycle()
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

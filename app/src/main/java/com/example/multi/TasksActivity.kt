package com.example.multi

import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.tasks.TasksScreen
import com.example.multi.ui.tasks.TasksViewModel

/**
 * The task list and its sheet, opened from the home screen's Tasks button
 * until the tabs (#758) give Tasks its own tab. It only renders: the state and
 * every change go through [TasksViewModel].
 */
class TasksActivity : SegmentActivity("Tasks") {

    private val viewModel: TasksViewModel by viewModels {
        TasksViewModel.factory(ServiceLocator.provideTasksRepository(this))
    }

    @Composable
    override fun SegmentContent() {
        val uiState by viewModel.uiState.collectAsStateWithLifecycle()
        TasksScreen(
            state = uiState,
            onNewTask = viewModel::newTask,
            onOpenTask = viewModel::openTask,
            onToggleDone = viewModel::toggleDone,
            onDraftChange = viewModel::updateDraft,
            onSave = viewModel::saveEditor,
            onDiscard = viewModel::discardEditor,
            onCloseEditor = viewModel::closeEditor,
            onMoveToTrash = viewModel::moveToTrash,
            onUndo = viewModel::undo,
            onMessageShown = viewModel::consumeMessage,
        )
    }
}

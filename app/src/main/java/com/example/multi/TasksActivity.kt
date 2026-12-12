package com.example.multi

import android.content.Intent
import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.tasks.TasksScreen
import com.example.multi.ui.tasks.TasksViewModel
import com.example.multi.ui.voice.DictationViewModel
import com.example.multi.ui.voice.removeVoiceExtras
import com.example.multi.ui.voice.voiceTaskDraft

/**
 * The task list and its sheet, opened from the home screen's Tasks button
 * until the tabs (#758) give Tasks its own tab. It only renders: the state and
 * every change go through [TasksViewModel], and speech to text in the sheet
 * through [DictationViewModel]. Its top bar opens the projects, until the menu
 * (#758) does. Opened from a spoken request, it starts with that task's sheet
 * filled in (#738).
 */
class TasksActivity : SegmentActivity("Tasks") {

    private val viewModel: TasksViewModel by viewModels {
        TasksViewModel.factory(ServiceLocator.provideTasksRepository(this))
    }

    private val dictation: DictationViewModel by viewModels {
        DictationViewModel.factory(ServiceLocator.provideSpeechToText(this))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Once: after that, the ViewModel keeps the sheet.
        if (savedInstanceState == null) intent.voiceTaskDraft()?.let { viewModel.newTask(it) }
        intent.removeVoiceExtras()
    }

    @Composable
    override fun SegmentContent() {
        val uiState by viewModel.uiState.collectAsStateWithLifecycle()
        TasksScreen(
            state = uiState,
            organizer = viewModel,
            onNewTask = viewModel::newTask,
            onOpenTask = viewModel::openTask,
            onToggleDone = viewModel::toggleDone,
            onProjectFilter = viewModel::setProjectFilter,
            onLabelFilter = viewModel::setLabelFilter,
            onClearFilters = viewModel::clearFilters,
            onDraftChange = viewModel::updateDraft,
            onSave = viewModel::saveEditor,
            onDiscard = viewModel::discardEditor,
            onCloseEditor = viewModel::closeEditor,
            onMoveToTrash = viewModel::moveToTrash,
            onUndo = viewModel::undo,
            onMessageShown = viewModel::consumeMessage,
            dictation = dictation.takeIf { it.available },
        )
    }

    override fun onStop() {
        super.onStop()
        // What was said before leaving goes in when the sheet is back.
        dictation.stop()
    }

    @Composable
    override fun SegmentActions() {
        IconButton(onClick = { startActivity(Intent(this, ProjectsActivity::class.java)) }) {
            Icon(Icons.Outlined.Folder, contentDescription = "Projects")
        }
    }
}

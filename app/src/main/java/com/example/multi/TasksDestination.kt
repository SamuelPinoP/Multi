package com.example.multi

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.navigation.LeaveEffect
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.tasks.TasksScreen
import com.example.multi.ui.tasks.TasksViewModel
import com.example.multi.ui.voice.DictationViewModel

/**
 * The task list and its sheet, opened from the home screen's Tasks button
 * until the tabs (#758) give Tasks its own tab. It only renders: the state and
 * every change go through [TasksViewModel], and speech to text in the sheet
 * through [DictationViewModel]. Its top bar opens the projects, until the menu
 * (#758) does. Opened from a spoken request, it starts with that task's sheet
 * filled in (#738).
 */
@Composable
fun TasksDestination(screen: Screen.Tasks, navigator: Navigator) {
    val context = LocalContext.current
    val viewModel: TasksViewModel = viewModel(
        factory = TasksViewModel.factory(ServiceLocator.provideTasksRepository(context)),
    )
    val dictation: DictationViewModel = viewModel(
        factory = DictationViewModel.factory(ServiceLocator.provideSpeechToText(context)),
    )
    // Once: after that, the ViewModel keeps the sheet.
    var newTaskOpened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!newTaskOpened) screen.newTask?.let { viewModel.newTask(it) }
        newTaskOpened = true
    }
    // What was said before leaving goes in when the sheet is back.
    LeaveEffect { dictation.stop() }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    SegmentPage(
        title = "Tasks",
        onBack = navigator::back,
        actions = {
            IconButton(onClick = { navigator.open(Screen.Projects) }) {
                Icon(Icons.Outlined.Folder, contentDescription = "Projects")
            }
        },
    ) {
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
}

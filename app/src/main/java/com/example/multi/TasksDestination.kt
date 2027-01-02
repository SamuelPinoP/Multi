package com.example.multi

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.ScrollsToTopOnReselect
import com.example.multi.ui.tasks.TaskSheetHost
import com.example.multi.ui.tasks.TasksScreen
import com.example.multi.ui.tasks.TasksViewModel

/**
 * The Tasks tab's list (#758). It only renders: the state and every change go
 * through [viewModel], the app's one [TasksViewModel], whose sheet the shell
 * shows over every screen ([TaskSheetHost]). A [Screen.Tasks] with a new task,
 * such as one understood from a spoken request, opens that task's sheet filled
 * in (#738). One with a stat lists only the tasks that number on Home counts,
 * under its name (#760), and one with a project only that project's (#901).
 */
@Composable
fun TasksDestination(screen: Screen.Tasks, navigator: Navigator, viewModel: TasksViewModel) {
    // Once: after that, the ViewModel keeps the sheet.
    var newTaskOpened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!newTaskOpened) screen.newTask?.let { viewModel.newTask(it) }
        newTaskOpened = true
    }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    ScrollsToTopOnReselect(listState)
    val projectUuid = screen.projectUuid
    // Deleted on the web, or left there: its page closes, as a note's does.
    val isGone = projectUuid != null && !uiState.isLoading && projectUuid !in uiState.projectsByUuid
    LaunchedEffect(isGone) { if (isGone) navigator.back() }
    val title = when {
        screen.stat != null -> screen.stat.title
        projectUuid != null -> uiState.projectsByUuid[projectUuid]?.name.orEmpty()
        else -> "Tasks"
    }
    SegmentPage(title = title, onBack = navigator::back, isLoading = uiState.isLoading) {
        TasksScreen(
            state = if (projectUuid == null) uiState else remember(uiState, projectUuid) { uiState.ofProject(projectUuid) },
            onNewTask = { if (projectUuid == null) viewModel.newTask() else viewModel.newTaskIn(projectUuid) },
            onOpenTask = viewModel::openTask,
            onToggleDone = viewModel::toggleDone,
            onProjectFilter = viewModel::setProjectFilter,
            onLabelFilter = viewModel::setLabelFilter,
            onClearFilters = viewModel::clearFilters,
            onRetry = viewModel::retry,
            listState = listState,
            stat = screen.stat,
            isOneProject = projectUuid != null,
        )
    }
}

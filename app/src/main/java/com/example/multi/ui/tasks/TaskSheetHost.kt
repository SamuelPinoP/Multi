package com.example.multi.ui.tasks

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.multi.ui.voice.Dictation
import kotlinx.coroutines.launch

/**
 * The task sheet, over whatever screen is in front: the + opens New task on
 * every tab (#758), and the task list opens the task tapped. Also shows in
 * [snackbarHostState] what was done to a task, with Undo: over the sheet while
 * one is open, such as a task's after one of its subtasks was deleted, and
 * where the screen shows it otherwise.
 *
 * @param dictation the sheet's microphone, on phones that can turn speech into text.
 */
@Composable
fun TaskSheetHost(
    viewModel: TasksViewModel,
    snackbarHostState: SnackbarHostState,
    dictation: Dictation? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    state.message?.let { message ->
        LaunchedEffect(message) {
            viewModel.consumeMessage()
            // Shown apart from this effect, so the next message doesn't cut its Undo short.
            scope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                val result = when (message) {
                    is TasksMessage.Completed ->
                        snackbarHostState.showSnackbar("Task done", "Undo", duration = SnackbarDuration.Short)
                    is TasksMessage.MovedToTrash ->
                        snackbarHostState.showSnackbar("Task moved to the trash", "Undo", duration = SnackbarDuration.Long)
                    is TasksMessage.DraftDiscarded ->
                        snackbarHostState.showSnackbar("Draft discarded", "Undo", duration = SnackbarDuration.Short)
                    is TasksMessage.Error -> snackbarHostState.showSnackbar(message.text)
                }
                if (result == SnackbarResult.ActionPerformed) viewModel.undo(message)
            }
        }
    }

    state.editor?.let { draft ->
        // A subtask's sheet is another one, which comes up once its task's has slid away.
        key(draft.taskId) {
            TaskEditorSheet(
                draft = draft,
                today = state.today,
                labels = state.labels,
                projects = state.projects,
                organizer = viewModel,
                onChange = viewModel::updateDraft,
                onSave = viewModel::saveEditor,
                onDiscard = viewModel::discardEditor,
                onClose = viewModel::closeEditor,
                onMoveToTrash = viewModel::moveToTrash,
                dictation = dictation,
                saved = state.editedTask,
                family = state.family,
                subtaskActions = viewModel,
                snackbars = snackbarHostState,
            )
        }
    }
}

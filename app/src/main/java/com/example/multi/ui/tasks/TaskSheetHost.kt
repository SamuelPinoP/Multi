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
import com.example.multi.data.attachments.FilesOf
import com.example.multi.ui.attachments.AttachmentsSection
import com.example.multi.ui.attachments.AttachmentsViewModel
import com.example.multi.ui.voice.Dictation
import kotlinx.coroutines.launch

/**
 * The task sheet, over whatever screen is in front: the + opens New task on
 * every tab (#758), and the task list opens the task tapped. Also shows in
 * [snackbarHostState] what was done to a task, with Undo, and what became of
 * its files: over the sheet while one is open, such as a task's after one of
 * its subtasks was deleted, and where the screen shows it otherwise.
 *
 * @param files the files on the task in the sheet (#865).
 * @param dictation the sheet's microphone, on phones that can turn speech into text.
 */
@Composable
fun TaskSheetHost(
    viewModel: TasksViewModel,
    snackbarHostState: SnackbarHostState,
    files: AttachmentsViewModel,
    dictation: Dictation? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val filesState by files.uiState.collectAsStateWithLifecycle()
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

    filesState.message?.let { message ->
        LaunchedEffect(message) {
            files.consumeMessage()
            scope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Long)
            }
        }
    }

    state.sheet?.let { sheet ->
        // Each time one opens, it's another sheet: a subtask's comes up once its task's has slid away.
        key(sheet.opening) {
            TaskEditorSheet(
                draft = sheet.draft,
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
                attachments = { task -> AttachmentsSection(FilesOf.task(task.uuid), files) },
            )
        }
    }
}

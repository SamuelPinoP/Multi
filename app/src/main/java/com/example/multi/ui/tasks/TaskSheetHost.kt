package com.example.multi.ui.tasks

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.multi.data.attachments.FilesOf
import com.example.multi.ui.attachments.AttachmentsSection
import com.example.multi.ui.attachments.AttachmentsViewModel
import com.example.multi.ui.components.DraftDiscarded
import com.example.multi.ui.components.Message
import com.example.multi.ui.components.MessageKind
import com.example.multi.ui.components.Messages
import com.example.multi.ui.components.movedToTrash
import com.example.multi.ui.voice.Dictation

/**
 * The task sheet, over whatever screen is in front: the + opens New task on
 * every tab (#758), and the task list opens the task tapped. Also says in
 * [messages] what was done to a task, with Undo, and what became of its files:
 * over the sheet while one is open, such as a task's after one of its subtasks
 * was deleted, and where the screen shows them otherwise.
 *
 * @param files the files on the task in the sheet (#865).
 * @param dictation the sheet's microphone, on phones that can turn speech into text.
 */
@Composable
fun TaskSheetHost(
    viewModel: TasksViewModel,
    messages: Messages,
    files: AttachmentsViewModel,
    dictation: Dictation? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val filesState by files.uiState.collectAsStateWithLifecycle()

    state.message?.let { message ->
        LaunchedEffect(message) {
            viewModel.consumeMessage()
            val said = when (message) {
                is TasksMessage.Completed -> Message("Task completed", message.task.title, action = "Undo")
                is TasksMessage.MovedToTrash -> movedToTrash(message.task.title)
                is TasksMessage.DraftDiscarded -> DraftDiscarded
                is TasksMessage.Error -> Message(message.text, kind = MessageKind.ERROR)
            }
            messages.say(said) { viewModel.undo(message) }
        }
    }

    filesState.message?.let { message ->
        LaunchedEffect(message) {
            files.consumeMessage()
            messages.say(message)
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
                messages = messages,
                attachments = { task -> AttachmentsSection(FilesOf.task(task.uuid), files) },
            )
        }
    }
}

package com.example.multi

import android.content.Intent
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.components.GradientDangerButton
import com.example.multi.ui.components.PrettyConfirmDialog
import com.example.multi.ui.notes.NoteTrashMessage
import com.example.multi.ui.notes.NoteTrashViewModel
import com.example.multi.util.toDateString
import kotlinx.coroutines.launch

/** Activity showing deleted notes. */
class TrashbinActivity : SegmentActivity("Trash") {
    private val viewModel: NoteTrashViewModel by viewModels {
        NoteTrashViewModel.factory(ServiceLocator.provideNotesRepository(this))
    }

    @Composable
    override fun SegmentContent() {
        val context = LocalContext.current
        val uiState by viewModel.uiState.collectAsStateWithLifecycle()
        val notes = uiState.notes
        val scope = rememberCoroutineScope()
        val snackbarHostState = remember { SnackbarHostState() }
        var showConfirm by remember { mutableStateOf(false) }

        uiState.message?.let { message ->
            LaunchedEffect(message) {
                viewModel.consumeMessage()
                // The screen's scope, not this effect's, so a newer message queues behind this one.
                scope.launch { snackbarHostState.showSnackbar(message.text()) }
            }
        }

        // Read theme color OUTSIDE remember; use it as a key.
        val primaryTint = MaterialTheme.colorScheme.primary
        val brandGradient = remember(primaryTint) {
            Brush.horizontalGradient(
                listOf(
                    lerp(primaryTint, Color.White, 0.12f),
                    lerp(primaryTint, Color.Black, 0.18f)
                )
            )
        }
        val brandBorder = Brush.horizontalGradient(
            listOf(Color.White.copy(alpha = 0.35f), Color.White.copy(alpha = 0.18f))
        )

        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                GradientDangerButton(
                    text = "Clear trash",
                    enabled = notes.isNotEmpty(),
                    gradient = brandGradient,
                    borderBrush = brandBorder,
                    onClick = { showConfirm = true },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(12.dp))

                TrashList(
                    items = notes,
                    deletedTime = { it.deleted },
                    cardModifier = {
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                val intent = Intent(context, NoteEditorActivity::class.java)
                                intent.putExtra(EXTRA_NOTE_HEADER, it.header)
                                intent.putExtra(EXTRA_NOTE_CONTENT, it.content)
                                intent.putExtra(EXTRA_NOTE_CREATED, it.created)
                                intent.putExtra(EXTRA_NOTE_DELETED, it.deleted)
                                intent.putExtra(EXTRA_NOTE_READ_ONLY, true)
                                intent.putExtra(EXTRA_NOTE_AUDIO_FILE, it.audioFile)
                                context.startActivity(intent)
                            }
                    },
                    onRestore = viewModel::restore,
                    onDelete = viewModel::deleteForever,
                ) { note ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                val initial = (note.header.ifBlank { note.content }
                                    .trim().firstOrNull() ?: 'N').toString()
                                Text(
                                    text = initial,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            val previewLines = mutableListOf<String>()
                            val headerLine = note.header.trim()
                            if (headerLine.isNotEmpty()) previewLines.add(headerLine)
                            previewLines.addAll(
                                note.content.lines()
                                    .map { it.trim() }
                                    .filter { it.isNotEmpty() }
                            )
                            val previewText = previewLines.take(2).joinToString("\n")
                            Text(
                                previewText,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 2
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                "Created: ${note.created.toDateString()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 64.dp)
            )

            PrettyConfirmDialog(
                visible = showConfirm,
                title = "Clear trash?",
                itemName = "note",
                count = notes.size,
                onCancel = { showConfirm = false },
                onConfirm = {
                    showConfirm = false
                    viewModel.emptyTrash()
                }
            )
        }
    }
}

private fun NoteTrashMessage.text(): String = when (this) {
    NoteTrashMessage.Restored -> "Note restored."
    NoteTrashMessage.DeletedForever -> "Deleted forever."
    NoteTrashMessage.Emptied -> "Trash cleared."
    is NoteTrashMessage.Error -> text
}


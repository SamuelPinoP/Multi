package com.example.multi.ui.onlyhere

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.multi.ui.account.WorkKind
import com.example.multi.ui.components.DeleteForeverDialog
import com.example.multi.ui.notes.noteTitle
import com.example.multi.ui.tasks.SheetFrame
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.trash.DetailRow
import com.example.multi.ui.trash.EventDetails
import com.example.multi.ui.trash.TaskDetails
import java.time.LocalDate

/**
 * An item that is only on this phone to read, in a sheet over the list, as the
 * Trash has them; then Delete, which asks first, and Add to my account. Either
 * one runs once the sheet has slid away.
 */
@Composable
internal fun OnlyHereSheet(
    open: OpenItem,
    canAdd: Boolean,
    onAdd: () -> Unit,
    onDelete: () -> Unit,
    onOpenMaps: (address: String) -> Unit,
    onClose: () -> Unit,
) {
    val colors = MultiTheme.colors
    val noun = WorkKind.of(open.item.kind).one.lowercase()
    var deleting by rememberSaveable { mutableStateOf(false) }
    SheetFrame(
        title = if (open.item.isOfAnotherAccount) "From another account" else "Only on this phone",
        onClose = onClose,
        buttons = { hideThen ->
            OutlinedButton(
                onClick = { deleting = true },
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, colors.line),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = colors.surface, contentColor = colors.danger),
            ) { Text("Delete") }
            if (canAdd) {
                Button(
                    onClick = {
                        hideThen {
                            onClose()
                            onAdd()
                        }
                    },
                    shape = MaterialTheme.shapes.small,
                ) { Text("Add to my account") }
            }
        },
    ) { hideThen ->
        Details(open, onOpenMaps)
        if (deleting) {
            DeleteForeverDialog(
                title = "Delete this $noun from this phone?",
                detail = whatIsLost(count = 1, ofAnotherAccount = open.item.isOfAnotherAccount),
                confirmText = "Delete",
                onConfirm = {
                    hideThen {
                        onClose()
                        onDelete()
                    }
                },
                onDismiss = { deleting = false },
            )
        }
    }
}

@Composable
private fun Details(open: OpenItem, onOpenMaps: (address: String) -> Unit) {
    val colors = MultiTheme.colors
    val (note, event, task, project, labels) = open.details
    val title = note?.let { noteTitle(it.header, it.content, isAudio = it.audioFile != null) } ?: open.item.name
    // The first line of a note without a title is its title already.
    val text = note?.content?.takeUnless { it.trim() == title } ?: event?.description ?: task?.description
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
        Text(title, style = MultiTheme.typography.itemTitle, color = colors.ink)
        Text(WorkKind.of(open.item.kind).one, style = MultiTheme.typography.secondary, color = colors.muted)
        if (!text.isNullOrBlank()) Text(text, style = MultiTheme.typography.body, color = colors.ink)
    }
    val today = LocalDate.now()
    if (note?.audioFile != null) DetailRow(Icons.Outlined.Mic, "A recording")
    if (event != null) EventDetails(event.date, event.startTime, event.address, today, onOpenMaps)
    if (task != null) TaskDetails(task, project, labels, today)
}

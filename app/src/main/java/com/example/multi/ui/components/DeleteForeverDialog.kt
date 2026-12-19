package com.example.multi.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.example.multi.ui.theme.MultiTheme

/**
 * Asks before something is deleted that can't come back: what is in the trash,
 * or a goal, a mindset or a past week, which the trash doesn't keep. It closes
 * itself with [onDismiss].
 */
@Composable
internal fun DeleteForeverDialog(
    title: String,
    detail: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MultiTheme.colors.raised,
        title = { Text(title) },
        text = { Text(detail) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onConfirm()
                },
                colors = ButtonDefaults.textButtonColors(contentColor = MultiTheme.colors.danger),
            ) { Text(confirmText) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

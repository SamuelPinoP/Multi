package com.example.multi.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.multi.R

/**
 * Asks before something is deleted that can't come back, as AI Multi's `ConfirmDialog` does: what is in the trash,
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
    cancelText: String = "Cancel",
) = QuestionDialog(icon = R.drawable.ic_trash_2, title = title, text = detail, onDismissRequest = onDismiss) {
    MultiButton(
        text = confirmText,
        onClick = {
            onDismiss()
            onConfirm()
        },
        kind = ButtonKind.DELETE,
        icon = R.drawable.ic_trash_2,
        modifier = Modifier.fillMaxWidth(),
    )
    MultiButton(cancelText, onClick = onDismiss, modifier = Modifier.fillMaxWidth())
}

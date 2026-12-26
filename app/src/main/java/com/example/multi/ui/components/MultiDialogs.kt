package com.example.multi.ui.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.ui.window.Dialog
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.theme.ShadedDialog
import com.example.multi.ui.theme.rememberOpenWindow

// The app's dialogs, which blur and shade what is behind them as AI Multi's do (#972). `DialogsTest` keeps the others,
// which dim it Android's way, out of the rest of the app.

/** A question or a message, on `raised`. */
@Composable
internal fun MultiAlertDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
    icon: @Composable (() -> Unit)? = null,
) {
    val window = rememberOpenWindow(isOpen = true)
    AlertDialog(
        onDismissRequest = onDismissRequest,
        containerColor = MultiTheme.colors.raised,
        icon = icon,
        title = title,
        text = text,
        confirmButton = {
            ShadedDialog(window)
            confirmButton()
        },
        dismissButton = dismissButton,
    )
}

/** What Material's date picker goes in. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MultiDatePickerDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val window = rememberOpenWindow(isOpen = true)
    DatePickerDialog(onDismissRequest = onDismissRequest, confirmButton = confirmButton, dismissButton = dismissButton) {
        ShadedDialog(window)
        content()
    }
}

/** A dialog that draws all of itself. */
@Composable
internal fun MultiDialog(onDismissRequest: () -> Unit, content: @Composable () -> Unit) {
    val window = rememberOpenWindow(isOpen = true)
    Dialog(onDismissRequest = onDismissRequest) {
        ShadedDialog(window)
        content()
    }
}

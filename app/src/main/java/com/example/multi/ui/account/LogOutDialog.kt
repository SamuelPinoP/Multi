package com.example.multi.ui.account

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.multi.data.sync.LostWork
import com.example.multi.ui.components.MultiAlertDialog
import com.example.multi.ui.theme.MultiTheme

/**
 * Asks before the phone logs out with work that AI Multi doesn't have (#909),
 * which would be gone for good. It's over whatever is in front by then, the
 * account sheet too. Closing it changes nothing, as the main button does.
 */
@Composable
fun LogOutDialog(lost: LostWork, onStay: () -> Unit, onLogOut: () -> Unit) {
    MultiAlertDialog(
        onDismissRequest = onStay,
        title = { Text(lost.title()) },
        text = { Text(lost.explanation(), Modifier.verticalScroll(rememberScrollState())) },
        // Both here, as Material's own place for the second one is too low once its words take two lines, with large text.
        confirmButton = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onStay, shape = MaterialTheme.shapes.small) { Text("Stay logged in") }
                TextButton(
                    onClick = onLogOut,
                    shape = MaterialTheme.shapes.small,
                    colors = ButtonDefaults.textButtonColors(contentColor = MultiTheme.colors.danger),
                ) { Text(if (lost.total == 1) "Log out and lose it" else "Log out and lose them", textAlign = TextAlign.End) }
            }
        },
        dismissButton = {},
    )
}

private val LostWork.total: Int get() = changes + recordings + reminders + files.size + unsureFiles.size

/** How many changes AI Multi doesn't have, or that something else is only here. */
internal fun LostWork.title(): String = when (changes) {
    0 -> "Some of your work is only on this phone"
    1 -> "1 change isn't on AI Multi yet"
    else -> "$changes changes aren't on AI Multi yet"
}

internal fun LostWork.explanation(): String {
    val onlyHere = listOfNotNull(counted(recordings, "recording"), counted(reminders, "reminder")) + files.named()
    return listOfNotNull(
        "Logging out takes your AI Multi work off this phone. It comes back when you log in again, but what is only here is lost for good.",
        if (onlyHere.isEmpty()) null else "Only this phone has ${onlyHere.listed()}.",
        if (unsureFiles.isEmpty()) null else "AI Multi can't say now whether another device has ${unsureFiles.named().listed()}.",
    ).joinToString("\n\n")
}

private fun counted(count: Int, noun: String): String? = when (count) {
    0 -> null
    1 -> "1 $noun"
    else -> "$count ${noun}s"
}

/** The first of these names, as in “a.jpg”, “b.pdf”, “c.zip” and "2 more files". */
private fun List<String>.named(): List<String> = take(NAMES_SHOWN).map { "“$it”" } + listOfNotNull(
    when (val more = size - NAMES_SHOWN) {
        in Int.MIN_VALUE..0 -> null
        1 -> "1 more file"
        else -> "$more more files"
    }
)

/** As in "a, b and c". */
private fun List<String>.listed(): String = if (size == 1) single() else dropLast(1).joinToString() + " and " + last()

private const val NAMES_SHOWN = 3

@Preview(name = "Light")
@Preview(name = "Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Narrow, with large text", widthDp = 320, fontScale = 2f)
@Composable
private fun LogOutDialogPreview() {
    MultiTheme { LogOutDialog(LostWork(changes = 3, recordings = 2, files = listOf("plan.pdf")), onStay = {}, onLogOut = {}) }
}

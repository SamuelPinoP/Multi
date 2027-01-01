package com.example.multi.ui.account

import android.content.res.Configuration
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.example.multi.R
import com.example.multi.data.sync.LostWork
import com.example.multi.ui.components.ButtonKind
import com.example.multi.ui.components.MultiButton
import com.example.multi.ui.components.QuestionDialog
import com.example.multi.ui.theme.MultiTheme

/**
 * Asks before the phone logs out with work that AI Multi doesn't have (#909),
 * which would be gone for good. It's over whatever is in front by then, the
 * account sheet too. Closing it changes nothing, as the main button does.
 */
@Composable
fun LogOutDialog(lost: LostWork, onStay: () -> Unit, onLogOut: () -> Unit) {
    QuestionDialog(icon = R.drawable.ic_triangle_alert, title = lost.title(), text = lost.explanation(), onDismissRequest = onStay) {
        MultiButton("Stay logged in", onClick = onStay, kind = ButtonKind.PRIMARY, modifier = Modifier.fillMaxWidth())
        MultiButton(
            text = if (lost.total == 1) "Log out and lose it" else "Log out and lose them",
            onClick = onLogOut,
            kind = ButtonKind.DANGER,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private val LostWork.total: Int get() = changes + reminders + files.size + unsureFiles.size

/** How many changes AI Multi doesn't have, or that something else is only here. */
internal fun LostWork.title(): String = when (changes) {
    0 -> "Some of your work is only on this phone"
    1 -> "1 change isn't on AI Multi yet"
    else -> "$changes changes aren't on AI Multi yet"
}

internal fun LostWork.explanation(): String {
    val onlyHere = listOfNotNull(counted(reminders, "reminder")) + files.named()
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
    MultiTheme { LogOutDialog(LostWork(changes = 3, reminders = 2, files = listOf("Voice note.m4a", "plan.pdf")), onStay = {}, onLogOut = {}) }
}

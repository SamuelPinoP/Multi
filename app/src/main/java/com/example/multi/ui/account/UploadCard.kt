package com.example.multi.ui.account

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.multi.data.sync.FirstUpload
import com.example.multi.data.sync.ItemCounts
import com.example.multi.ui.components.MultiCard
import com.example.multi.ui.theme.MultiTheme

/**
 * What was on the phone before the person signed in (#743): asks before it goes
 * to AI Multi, then shows how far the upload is and how it ended.
 *
 * @param isSyncing whether a sync is under way, which an upload is a part of.
 * @param hasRefused whether AI Multi can't have some of it. The page lists what that is in a card of its own.
 */
@Composable
internal fun UploadCard(upload: FirstUpload, isSyncing: Boolean, hasRefused: Boolean, onUpload: () -> Unit) {
    val title = when (upload) {
        is FirstUpload.Offered -> "Upload what was on this phone?"
        is FirstUpload.Started -> if (isSyncing) "Uploading to AI Multi" else "The upload isn't finished"
        FirstUpload.Done -> "Uploaded to AI Multi"
    }
    MultiCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = title,
                style = MultiTheme.typography.cardTitle,
                modifier = Modifier.semantics {
                    heading()
                    liveRegion = LiveRegionMode.Polite
                },
            )
            when (upload) {
                is FirstUpload.Offered -> {
                    val them = if (upload.items.total == 1) "it" else "them"
                    Text(
                        "${upload.items.leftOutInWords()} Upload $them to have $them on AI Multi too. What's there already stays as it is.",
                        style = MultiTheme.typography.body,
                    )
                    upload.items.trashInWords()?.let { Hint(it) }
                    WideButton("Upload", onUpload)
                }
                is FirstUpload.Started -> if (isSyncing) {
                    UploadProgress(done = upload.total - upload.left.total, total = upload.total)
                } else {
                    val (arent, theyre) = if (upload.left.total == 1) "isn't" to "It's" else "aren't" to "They're"
                    Text(
                        "${upload.left.inWords()} $arent on AI Multi yet. $theyre safe on this phone, and the app goes on when you open it again.",
                        style = MultiTheme.typography.body,
                    )
                    WideButton("Try again", onUpload)
                }
                FirstUpload.Done -> Text(
                    "What was on this phone before you signed in is on AI Multi now" +
                        if (hasRefused) ", except what's under “Only on this phone”." else ".",
                    style = MultiTheme.typography.body,
                )
            }
        }
    }
}

@Composable
private fun UploadProgress(done: Int, total: Int) {
    val colors = MultiTheme.colors
    val modifier = Modifier.fillMaxWidth()
    // It fills up in big steps, so until the first one it only moves.
    if (done == 0) {
        LinearProgressIndicator(modifier, color = colors.accent, trackColor = colors.sunken)
    } else {
        LinearProgressIndicator(progress = { done.toFloat() / total }, modifier = modifier, color = colors.accent, trackColor = colors.sunken)
    }
    Text("$done of $total done", style = MultiTheme.typography.body)
    Hint("You can leave this page. If the app closes, the upload goes on when you open it again.")
}

/** "212 notes, 40 events and 18 tasks", with the kinds that there are any of. */
internal fun ItemCounts.inWords(): String {
    val kinds = listOf(notes to "note", events to "event", tasks to "task", projects to "project", labels to "label")
        .filter { (count, _) -> count > 0 }
        .map { (count, name) -> if (count == 1) "1 $name" else "$count ${name}s" }
    return if (kinds.size < 2) kinds.joinToString() else "${kinds.dropLast(1).joinToString()} and ${kinds.last()}"
}

/** That they were on the phone before the person signed in, and that they're still only there. */
internal fun ItemCounts.leftOutInWords(): String =
    "${inWords()} from before you signed in ${if (total == 1) "is" else "are"} only on this phone."

/** How many of them are in the trash, and what becomes of those, or null when none is. */
internal fun ItemCounts.trashInWords(): String? = when {
    inTrash == 0 -> null
    total == 1 -> "It's in the trash, so it goes to AI Multi's trash."
    inTrash == 1 -> "1 of them is in the trash, so it goes to AI Multi's trash."
    else -> "$inTrash of them are in the trash, so they go to AI Multi's trash."
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun UploadCardPreview() {
    val items = ItemCounts(notes = 212, events = 40, tasks = 18, inTrash = 12)
    MultiTheme {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            UploadCard(FirstUpload.Offered(items), isSyncing = false, hasRefused = false, onUpload = {})
            UploadCard(FirstUpload.Started(ItemCounts(notes = 112, events = 40, tasks = 18), total = 270), isSyncing = true, hasRefused = false, onUpload = {})
            UploadCard(FirstUpload.Started(ItemCounts(events = 1), total = 270), isSyncing = false, hasRefused = false, onUpload = {})
            UploadCard(FirstUpload.Done, isSyncing = false, hasRefused = true, onUpload = {})
        }
    }
}

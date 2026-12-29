package com.example.multi.ui.account

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Smartphone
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
import com.example.multi.ui.components.LinkRow
import com.example.multi.ui.components.MultiCard
import com.example.multi.ui.theme.MultiTheme

/**
 * How far what the person adds to their account is (#743), such as what was on
 * the phone before they signed in, or that it isn't finished.
 *
 * @param isSyncing whether a sync is under way, which an upload is a part of.
 */
@Composable
internal fun UploadCard(upload: FirstUpload.Started, isSyncing: Boolean, onUpload: () -> Unit) {
    MultiCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = if (isSyncing) "Uploading to AI Multi" else "The upload isn't finished",
                style = MultiTheme.typography.cardTitle,
                modifier = Modifier.semantics {
                    heading()
                    liveRegion = LiveRegionMode.Polite
                },
            )
            if (isSyncing) {
                UploadProgress(done = upload.total - upload.left.total, total = upload.total)
            } else {
                val left = upload.left.inWords().ifEmpty { "What was in the trash" }
                val (arent, theyre) = if (upload.left.total <= 1) "isn't" to "It's" else "aren't" to "They're"
                Text(
                    "$left $arent on AI Multi yet. $theyre safe on this phone, and the app goes on when you open it again.",
                    style = MultiTheme.typography.body,
                )
                WideButton("Try again", onUpload)
            }
        }
    }
}

/** How many items are only on this phone (#908), with the way to the page where the person adds or deletes them. */
@Composable
internal fun OnlyHereCard(count: Int, onOpen: () -> Unit) {
    MultiCard(contentPadding = PaddingValues(0.dp)) {
        LinkRow(
            icon = Icons.Outlined.Smartphone,
            title = "Only on this phone ($count)",
            detail = "Not in your account. Add it or delete it",
            onClick = onOpen,
        )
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

/** What becomes of what is in the phone's trash, for someone who adds the rest to their account, or null when there is none. */
internal fun ItemCounts.trashInWords(): String? = when (inTrash) {
    0 -> null
    1 -> "What you add also takes along 1 item in this phone’s trash, to your account’s trash."
    else -> "What you add also takes along $inTrash items in this phone’s trash, to your account’s trash."
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun UploadCardPreview() {
    MultiTheme {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            UploadCard(FirstUpload.Started(ItemCounts(notes = 112, events = 40, tasks = 18), total = 270), isSyncing = true, onUpload = {})
            UploadCard(FirstUpload.Started(ItemCounts(events = 1), total = 270), isSyncing = false, onUpload = {})
            OnlyHereCard(count = 7, onOpen = {})
        }
    }
}

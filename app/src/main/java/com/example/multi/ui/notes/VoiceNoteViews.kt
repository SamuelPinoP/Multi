package com.example.multi.ui.notes

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.multi.R
import com.example.multi.data.RecordingWords
import com.example.multi.ui.components.DeleteForeverDialog
import com.example.multi.ui.navigation.LeaveEffect
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.util.showModernToast
import java.io.File

/** What a voice note's file is when it leaves the app. */
private const val SOUND_TYPE = "audio/mp4"

/**
 * A note's recording (#905): its player, with ⋯ to share, save or delete the
 * sound, and under it that its words are being written, or couldn't be.
 *
 * @param soundName what the sound is called outside the app, such as "Lisbon ideas".
 * @param hasText whether the note has any text.
 * @param onDelete deletes the sound and leaves the words, or null in the trash, where nothing changes.
 */
@Composable
internal fun VoiceNoteSound(
    player: NotePlayerViewModel,
    soundName: String,
    hasText: Boolean,
    onDelete: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val state by player.state.collectAsStateWithLifecycle()
    val words by player.words.collectAsStateWithLifecycle()
    val message by player.message.collectAsStateWithLifecycle()
    var deleting by rememberSaveable { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(SOUND_TYPE)) { uri ->
        val resolver = context.applicationContext.contentResolver
        if (uri != null) player.saveCopy { resolver.openOutputStream(uri) }
    }
    LeaveEffect { player.pause() }
    message?.let { text ->
        LaunchedEffect(text) {
            context.showModernToast(text)
            player.consumeMessage()
        }
    }
    Column(modifier) {
        val isHere = state != PlayerState.Missing
        AudioPlayerCard(
            state = state,
            onToggle = { player.toggle() },
            onSeek = { player.seekTo(it) },
            onSpeed = { player.changeSpeed() },
            more = if (!isHere && onDelete == null) {
                null
            } else {
                {
                    SoundMenu(
                        onShare = if (isHere) ({ context.shareSound(player.file, soundName) }) else null,
                        onSave = if (isHere) ({ save.launch("$soundName.m4a") }) else null,
                        onDelete = onDelete?.let { { deleting = true } },
                    )
                }
            },
        )
        when (words) {
            RecordingWords.WRITTEN -> Unit
            RecordingWords.WRITING -> WritingWords(showsLines = !hasText)
            RecordingWords.MISSING -> Text(
                text = if (hasText) "Some of its words couldn’t be written." else "Its words couldn’t be written.",
                style = MultiTheme.typography.secondary,
                color = MultiTheme.colors.muted,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
    if (deleting && onDelete != null) {
        DeleteForeverDialog(
            title = "Delete the sound?",
            detail = "The words stay in the note. This can’t be undone.",
            confirmText = "Delete the sound",
            onConfirm = onDelete,
            onDismiss = { deleting = false },
        )
    }
}

/** ⋯ beside the player, with what the phone can do with its sound: each only when there's something for it to do. */
@Composable
private fun SoundMenu(onShare: (() -> Unit)?, onSave: (() -> Unit)?, onDelete: (() -> Unit)?) {
    val colors = MultiTheme.colors
    val shape = RoundedCornerShape(18.dp)
    var expanded by remember { mutableStateOf(false) }
    fun choose(action: () -> Unit) {
        expanded = false
        action()
    }
    Box {
        IconButton(onClick = { expanded = true }, modifier = Modifier.width(40.dp)) {
            Icon(painterResource(R.drawable.ic_ellipsis), contentDescription = "More for the sound", tint = colors.muted, modifier = Modifier.size(20.dp))
        }
        MaterialTheme(
            colorScheme = MaterialTheme.colorScheme.copy(surface = colors.raised, surfaceContainer = colors.raised, surfaceTint = colors.raised),
            shapes = MaterialTheme.shapes.copy(extraSmall = shape),
        ) {
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier
                    .border(1.dp, colors.line, shape)
                    .width(286.dp)
                    .padding(horizontal = 6.dp),
            ) {
                if (onShare != null) SoundMenuItem("Share the sound", R.drawable.ic_share_2, onClick = { choose(onShare) })
                if (onSave != null) SoundMenuItem("Save the sound", R.drawable.ic_download, onClick = { choose(onSave) })
                if (onDelete != null) {
                    SoundMenuItem(
                        text = "Delete the sound",
                        icon = R.drawable.ic_trash_2,
                        color = colors.danger,
                        detail = "The words stay in the note",
                        onClick = { choose(onDelete) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SoundMenuItem(
    text: String,
    icon: Int,
    onClick: () -> Unit,
    color: Color = MultiTheme.colors.ink,
    detail: String? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = color, modifier = Modifier.size(19.dp))
        Column {
            Text(text, style = MultiTheme.typography.body.copy(fontWeight = FontWeight(500)), color = color)
            if (detail != null) {
                Text(detail, style = MultiTheme.typography.small.copy(lineHeight = 16.sp), color = MultiTheme.colors.muted)
            }
        }
    }
}

/** "Writing the words…" under a new voice note's player and, when there are none yet, [lines][showsLines] where they come. */
@Composable
private fun WritingWords(showsLines: Boolean) {
    val colors = MultiTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        modifier = Modifier
            .padding(top = 18.dp, bottom = if (showsLines) 14.dp else 0.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) {
        CircularProgressIndicator(
            color = colors.accent,
            trackColor = colors.accent.copy(alpha = 0.25f),
            strokeWidth = 2.dp,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = "Writing the words…",
            style = MultiTheme.typography.body.copy(fontSize = 14.5.sp, fontWeight = FontWeight(550)),
            color = colors.accent,
        )
    }
    if (showsLines) {
        Column(verticalArrangement = Arrangement.spacedBy(13.dp)) {
            LINES.forEach { width ->
                Box(
                    Modifier
                        .fillMaxWidth(width)
                        .height(13.dp)
                        .background(colors.sunken, RoundedCornerShape(7.dp)),
                )
            }
        }
    }
}

/** How wide the lines are that stand for the words to come. */
private val LINES = listOf(0.96f, 0.88f, 0.93f, 0.41f)

/** Adds a recording to a note (#905): "Voice note" in `accent` on `accentSoft`, 38 dp high in its 48 dp target. */
@Composable
internal fun VoiceNoteButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    val shape = RoundedCornerShape(19.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .background(colors.accentSoft, shape)
            .heightIn(min = 38.dp)
            .padding(start = 11.dp, end = 14.dp),
    ) {
        Icon(painterResource(R.drawable.ic_audio_lines), contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
        Text(
            text = "Voice note",
            style = MultiTheme.typography.cardTitle.copy(fontSize = 14.sp, lineHeight = 20.sp),
            color = colors.accent,
        )
    }
}

/** Shows the apps that [sound] can go to, where it's called [name]. */
private fun Context.shareSound(sound: File, name: String) {
    val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", sound, "$name.m4a")
    val send = Intent(Intent.ACTION_SEND)
        .setType(SOUND_TYPE)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // Lets Android's list of apps read the name too: without it, the list shows the file's own.
    send.clipData = ClipData.newRawUri(name, uri)
    startActivity(Intent.createChooser(send, "Share the sound"))
}

/**
 * What a recording is called outside the app: its note's [title], without what
 * a file's name can't have, or "Voice note".
 */
internal fun soundName(title: String): String =
    title.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]+"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim(' ', '.')
        .take(60)
        .trim(' ', '.')
        .ifEmpty { "Voice note" }

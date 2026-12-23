package com.example.multi.ui.chats

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.data.attachments.Attachment
import com.example.multi.data.attachments.FileState
import com.example.multi.data.attachments.formatFileSize
import com.example.multi.data.chats.ChatFile
import com.example.multi.data.chats.ChatFileStates
import com.example.multi.ui.attachments.PictureTile
import com.example.multi.ui.attachments.ProgressRing
import com.example.multi.ui.attachments.TILE_SIZE
import com.example.multi.ui.attachments.Tap
import com.example.multi.ui.attachments.about
import com.example.multi.ui.attachments.icon
import com.example.multi.ui.attachments.news
import com.example.multi.ui.attachments.rememberTilePicture
import com.example.multi.ui.attachments.spoken
import com.example.multi.ui.attachments.tappable
import com.example.multi.ui.theme.MultiTheme

/** What the files of the messages look like, and what they do. */
internal class FileActions(
    val states: ChatFileStates,
    /** A file is needed here. Returns whether it is, once that's clear. */
    val onGet: suspend (ChatFile) -> Boolean,
    /** The person tapped the file at an index of the message's. */
    val onTap: (messageId: String, index: Int) -> Unit,
)

private val GAP = 4.dp

/** How wide the files of a message are: two pictures beside each other, or a single one. */
internal val FILES_WIDTH = TILE_SIZE * 2 + GAP

private val BOX_FILE_WIDTH = 208.dp

/** One size for a photo in the box and in its message, so that it shows at once there. */
private val PICTURE_SIDE = FILES_WIDTH * 4 / 3

/**
 * The files of a message (#859): photos and videos as pictures, then the
 * others with their name and size. A photo comes to the phone as it comes on
 * the screen, and anything else once the person taps it.
 *
 * @param isOnline whether AI Multi answers, as far as the phone knows. When it does again, the photos that didn't come do.
 */
@Composable
internal fun MessageFiles(
    messageId: String,
    files: List<ChatFile>,
    actions: FileActions,
    isOnline: Boolean,
    onHold: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shown = files.map(actions.states::of)
    val pictures = shown.indices.filter { shown[it].isPhoto || shown[it].isVideo }
    fun tap(index: Int) = Tap(if (shown[index].isVideo) "Play" else "Open", onHold) { actions.onTap(messageId, index) }
        .takeIf { shown[index].state !is FileState.Coming }
    Column(verticalArrangement = Arrangement.spacedBy(GAP), modifier = modifier.width(FILES_WIDTH)) {
        pictures.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(GAP)) {
                row.forEach { index ->
                    val file = shown[index]
                    if (file.isPhoto) LaunchedEffect(file.uuid, isOnline) { if (isOnline) actions.onGet(files[index]) }
                    PictureTile(
                        file = file,
                        tap = tap(index),
                        menu = null,
                        size = if (pictures.size == 1) FILES_WIDTH else TILE_SIZE,
                        pictureSide = PICTURE_SIDE,
                        note = if (file.isVideo && file.state !is FileState.Here) formatFileSize(file.size) else null,
                    )
                }
            }
        }
        (shown.indices - pictures.toSet()).forEach { index ->
            FileLine(shown[index], tap(index), Modifier.fillMaxWidth()) {
                if (shown[index].state is FileState.Missing) {
                    Icon(
                        imageVector = if (shown[index].problem == null) Icons.Outlined.CloudDownload else Icons.Outlined.CloudOff,
                        contentDescription = null,
                        tint = MultiTheme.colors.muted,
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .size(18.dp),
                    )
                }
            }
        }
    }
}

/** The files in a chat's box, over it, which go with the next message. Each has a × that takes it out. */
@Composable
internal fun BoxFiles(files: List<Attachment>, onRemove: (Attachment) -> Unit, modifier: Modifier = Modifier) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
    ) {
        files.forEach { file ->
            key(file.uuid) {
                FileLine(file, tap = null, Modifier.width(BOX_FILE_WIDTH), about = formatFileSize(file.size)) {
                    IconButton(onClick = { onRemove(file) }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Remove ${file.name}",
                            tint = MultiTheme.colors.muted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

/** A file on a line: what it looks like or how far it has come, its name, and what it is [about]. [end] comes after them. */
@Composable
private fun FileLine(
    file: Attachment,
    tap: Tap?,
    modifier: Modifier = Modifier,
    about: String = file.about(),
    end: @Composable () -> Unit,
) {
    val colors = MultiTheme.colors
    val shape = MaterialTheme.shapes.small
    // Its sign shows already that it's on its way, and [end] that it isn't here yet.
    val saysNews = file.problem != null || file.state is FileState.Adding || (file.state as? FileState.Missing)?.reason != null
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(shape)
            .background(colors.surface)
            .border(1.dp, colors.line, shape),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .weight(1f)
                .tappable(tap)
                .semantics { contentDescription = file.spoken() }
                .heightIn(min = 56.dp)
                .padding(start = 8.dp, top = 8.dp, end = 8.dp, bottom = 8.dp),
        ) {
            FileSign(file)
            Column(Modifier.clearAndSetSemantics {}) {
                Text(
                    text = file.name,
                    style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight(550)),
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = file.news().takeIf { saysNews } ?: about,
                    style = MultiTheme.typography.small,
                    color = if (file.problem != null) colors.danger else colors.muted,
                )
            }
        }
        end()
    }
}

/** A small picture of a photo or a video, a sign for any other file, or how far it has come. */
@Composable
private fun FileSign(file: Attachment) {
    val colors = MultiTheme.colors
    val picture by rememberTilePicture(file, maxSide = with(LocalDensity.current) { PICTURE_SIDE.roundToPx() })
    val shown = picture
    val state = file.state
    val progress = when (state) {
        is FileState.Adding -> state.progress
        is FileState.Coming -> state.progress
        is FileState.Here -> state.sending
        else -> null
    }
    val isMoving = state is FileState.Adding || state is FileState.Coming || progress != null
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(40.dp)
            .clip(MaterialTheme.shapes.extraSmall)
            .background(colors.sunken),
    ) {
        when {
            isMoving -> ProgressRing(progress)
            shown != null ->
                Image(shown, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else -> Icon(file.icon(), contentDescription = null, tint = colors.muted, modifier = Modifier.size(22.dp))
        }
    }
}

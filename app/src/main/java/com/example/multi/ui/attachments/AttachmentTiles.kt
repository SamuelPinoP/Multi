package com.example.multi.ui.attachments

import android.content.res.Configuration
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Slideshow
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.data.attachments.Attachment
import com.example.multi.data.attachments.FileState
import com.example.multi.data.attachments.MissingReason
import com.example.multi.ui.theme.MultiTheme

/** How high the files are, and how wide a photo is. */
internal val TILE_SIZE = 112.dp
private val CARD_WIDTH = 200.dp

/**
 * The files on a task or a note (#865), on one line that scrolls sideways:
 * photos and videos as pictures, other files with their name and size.
 *
 * A tap opens a file that's here, with [onOpen], and asks for one that isn't.
 * Each file has a ⋯ to remove it from this phone or to delete it, unless the
 * page [canEdit] nothing.
 *
 * @param margin the space before the first file and after the last one, which they scroll under.
 */
@Composable
internal fun FilesRow(
    files: List<Attachment>,
    actions: AttachmentActions,
    onOpen: (Attachment) -> Unit,
    canEdit: Boolean,
    margin: Dp,
    modifier: Modifier = Modifier,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = margin),
    ) {
        files.forEach { file ->
            key(file.uuid) {
                val tap = file.tap(actions, onOpen)
                val menu: (@Composable (Modifier) -> Unit)? = if (canEdit && file.hasMenu) {
                    { FileMenu(file, actions, it) }
                } else {
                    null
                }
                if (file.isPhoto || file.isVideo) PictureTile(file, tap, menu) else FileCard(file, tap, menu)
            }
        }
    }
}

/** What a tap on a file does, with its name for TalkBack, and what holding it does, if anything. */
internal class Tap(val label: String, val onHold: (() -> Unit)? = null, val action: () -> Unit)

/** What a tap on this file does now: nothing while it's on its way. */
private fun Attachment.tap(actions: AttachmentActions, onOpen: (Attachment) -> Unit): Tap? = when (state) {
    is FileState.Here -> Tap(if (isVideo) "Play" else "Open") { onOpen(this) }
    is FileState.Missing, FileState.Removed -> Tap("Get it") { actions.get(this) }
    is FileState.Adding, is FileState.Coming, FileState.Unknown -> null
}

/** A file that's still being copied to the app isn't one yet. */
private val Attachment.hasMenu: Boolean get() = state !is FileState.Adding

/** One stop for TalkBack with everything in it, also while a tap does nothing. */
@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.tappable(tap: Tap?): Modifier = when {
    tap == null -> semantics(mergeDescendants = true) {}
    tap.onHold == null -> clickable(onClickLabel = tap.label, role = Role.Button, onClick = tap.action)
    else -> combinedClickable(onClickLabel = tap.label, role = Role.Button, onLongClick = tap.onHold, onClick = tap.action)
}

/**
 * A photo or a video, as a square picture.
 *
 * @param pictureSide how long the picture's long side is. It fills the tile, so that's a good deal longer than the tile's.
 * @param note a few words on the picture, such as how big a video is that isn't here.
 */
@Composable
internal fun PictureTile(
    file: Attachment,
    tap: Tap?,
    menu: (@Composable (Modifier) -> Unit)?,
    size: Dp = TILE_SIZE,
    pictureSide: Dp = TILE_SIZE * 2,
    note: String? = null,
) {
    val colors = MultiTheme.colors
    val shape = MaterialTheme.shapes.small
    val picture by rememberTilePicture(file, maxSide = with(LocalDensity.current) { pictureSide.roundToPx() })
    Box(
        Modifier
            .size(size)
            .clip(shape)
            .background(colors.sunken)
            .border(1.dp, colors.line, shape),
    ) {
        val shown = picture
        if (shown != null) {
            Image(shown, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(
                imageVector = if (file.isVideo) Icons.Outlined.Videocam else Icons.Outlined.Image,
                contentDescription = null,
                tint = colors.muted,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(28.dp),
            )
        }
        Box(
            Modifier
                .matchParentSize()
                .tappable(tap)
                .semantics { contentDescription = file.spoken() },
        )
        StateMark(file, Modifier.align(Alignment.Center))
        if (file.problem != null) {
            RoundMark(24.dp, Modifier.align(Alignment.BottomStart).padding(8.dp)) {
                Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = colors.danger, modifier = Modifier.size(18.dp))
            }
        } else if (note != null) {
            Text(
                text = note,
                style = MultiTheme.typography.small,
                color = colors.ink,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .background(colors.raised, CircleShape)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
                    .clearAndSetSemantics {},
            )
        }
        SendingLine(file)
        menu?.invoke(Modifier.align(Alignment.TopEnd))
    }
}

/** Over a picture: that it's a video, how far it has come, or that it isn't here. */
@Composable
private fun StateMark(file: Attachment, modifier: Modifier = Modifier) {
    val state = file.state
    if (state is FileState.Unknown || (state is FileState.Here && !file.isVideo)) return
    RoundMark(40.dp, modifier) {
        when (state) {
            is FileState.Adding -> ProgressRing(state.progress)
            is FileState.Coming -> ProgressRing(state.progress)
            else -> {
                val icon = if (state is FileState.Here) Icons.Filled.PlayArrow else state.missingIcon()
                Icon(icon, contentDescription = null, tint = MultiTheme.colors.ink, modifier = Modifier.size(24.dp))
            }
        }
    }
}

private fun FileState.missingIcon(): ImageVector = when ((this as? FileState.Missing)?.reason) {
    MissingReason.Waiting -> Icons.Outlined.HourglassEmpty
    MissingReason.Gone -> Icons.Outlined.CloudOff
    else -> Icons.Outlined.CloudDownload
}

/** What's on it shows on any picture. */
@Composable
private fun RoundMark(size: Dp, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .background(MultiTheme.colors.raised, CircleShape),
        content = content,
    )
}

/** TalkBack hears how it goes from the file's own words. */
@Composable
internal fun ProgressRing(progress: Float?, size: Dp = 24.dp) {
    val colors = MultiTheme.colors
    val modifier = Modifier
        .size(size)
        .clearAndSetSemantics {}
    if (progress == null) {
        CircularProgressIndicator(modifier, color = colors.accent, trackColor = colors.sunken, strokeWidth = 3.dp)
    } else {
        CircularProgressIndicator({ progress }, modifier, color = colors.accent, trackColor = colors.sunken, strokeWidth = 3.dp)
    }
}

/** Along the bottom of a file that's on its way to other devices, how much of it has gone. */
@Composable
private fun BoxScope.SendingLine(file: Attachment) {
    val sent = (file.state as? FileState.Here)?.sending ?: return
    val colors = MultiTheme.colors
    LinearProgressIndicator(
        progress = { sent },
        color = colors.accent,
        trackColor = colors.sunken,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .clearAndSetSemantics {},
    )
}

/** Any other file: what it's called, what it is and how big, or what's going on with it. */
@Composable
private fun FileCard(file: Attachment, tap: Tap?, menu: (@Composable (Modifier) -> Unit)?) {
    val colors = MultiTheme.colors
    val shape = MaterialTheme.shapes.small
    val state = file.state
    val news = file.news()
    Box(
        Modifier
            .width(CARD_WIDTH)
            .clip(shape)
            .background(colors.surface)
            .border(1.dp, colors.line, shape),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(min = TILE_SIZE)
                .tappable(tap)
                .padding(12.dp),
        ) {
            when (state) {
                is FileState.Adding -> ProgressRing(state.progress)
                is FileState.Coming -> ProgressRing(state.progress)
                else -> Icon(
                    imageVector = if (state is FileState.Missing || state is FileState.Removed) state.missingIcon() else file.icon(),
                    contentDescription = null,
                    tint = if (file.problem != null) colors.danger else colors.muted,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(Modifier.weight(1f, fill = false).padding(top = 10.dp))
            Text(
                text = file.name,
                style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight(550)),
                color = colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = news ?: file.about(),
                style = MultiTheme.typography.small,
                color = if (file.problem != null) colors.danger else colors.muted,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        SendingLine(file)
        menu?.invoke(Modifier.align(Alignment.TopEnd))
    }
}

internal fun Attachment.icon(): ImageVector = when (name.substringAfterLast('.').lowercase()) {
    "pdf" -> Icons.Outlined.PictureAsPdf
    "xls", "xlsx", "csv" -> Icons.Outlined.TableChart
    "ppt", "pptx" -> Icons.Outlined.Slideshow
    "zip" -> Icons.Outlined.FolderZip
    "doc", "docx", "txt", "json" -> Icons.AutoMirrored.Outlined.Article
    else -> Icons.AutoMirrored.Outlined.InsertDriveFile
}

/** A file's ⋯, with what's wrong with it, if anything, and what else the person can do with it. */
@Composable
private fun FileMenu(file: Attachment, actions: AttachmentActions, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    var open by remember { mutableStateOf(false) }
    fun choose(action: (Attachment) -> Unit) {
        open = false
        action(file)
    }
    Box(modifier) {
        IconButton(onClick = { open = true }) {
            RoundMark(28.dp) {
                Icon(
                    imageVector = Icons.Default.MoreHoriz,
                    contentDescription = "More actions for ${file.name}",
                    tint = colors.ink,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val isHere = file.state is FileState.Here
            if (file.problem != null) {
                MenuNote(file.problem, colors.danger)
                // One that AI Multi has only wasn't deleted, and Delete tries that again.
                DropdownMenuItem(
                    text = { Text(if (file.isShared) "Hide this message" else "Try again") },
                    onClick = { choose(actions::clearProblem) },
                )
            } else if ((file.state as? FileState.Here)?.waitsForRoom == true) {
                MenuNote(WAITS_FOR_ROOM, colors.muted)
            }
            // Without AI Multi, the copy here is the only one there is: that's Delete.
            if (isHere && file.isShared) {
                DropdownMenuItem(text = { Text("Remove from this phone") }, onClick = { choose(actions::removeFromPhone) })
            }
            DropdownMenuItem(
                text = { Text("Delete") },
                colors = MenuDefaults.itemColors(textColor = colors.danger),
                onClick = { choose(actions::askToDelete) },
            )
        }
    }
}

/** Something to read at the top of a menu. */
@Composable
private fun MenuNote(text: String, color: Color) {
    Text(
        text = text,
        style = MultiTheme.typography.secondary,
        color = color,
        modifier = Modifier
            .width(260.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFFFFFFF, widthDp = 900)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF202B2A, widthDp = 900, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun FilesRowPreview() {
    val actions = object : AttachmentActions {
        override fun get(file: Attachment) = Unit
        override fun removeFromPhone(file: Attachment) = Unit
        override fun askToDelete(file: Attachment) = Unit
        override fun clearProblem(file: Attachment) = Unit
    }
    val files = listOf(
        Attachment("1", "roses.jpg", "image/jpeg", 2_400_000, FileState.Here(sending = 0.4f)),
        Attachment("2", "garden.mp4", "video/mp4", 48_000_000, FileState.Missing(MissingReason.OnWifi)),
        Attachment("3", "Rent contract.pdf", "application/pdf", 640_000, FileState.Here()),
        Attachment("4", "Guests.xlsx", "application/vnd.ms-excel", 18_000, FileState.Missing(MissingReason.Waiting)),
    )
    MultiTheme {
        FilesRow(files, actions, onOpen = {}, canEdit = true, margin = 16.dp, modifier = Modifier.padding(vertical = 16.dp))
    }
}

package com.example.multi.ui.attachments

import android.view.View
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.multi.data.attachments.Attachment
import com.example.multi.ui.components.FullScreen
import com.example.multi.ui.notes.AudioPlayerCard
import com.example.multi.ui.notes.Played
import com.example.multi.ui.notes.PlayerState
import com.example.multi.ui.theme.MultiTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The longest side of a photo here, in pixels: enough to zoom in on, and no phone runs out of memory for it. */
private const val LARGE_SIDE = 3_072

/** How often a video that plays says where it is, in milliseconds. */
private const val POSITION_EVERY_MS = 200L

/**
 * The photos and videos on a task or a note, one at a time over the whole
 * screen (#865): [opened] first, and the ones beside it with a swipe. Two
 * fingers or a double tap zoom in on a photo. Videos play here, and [opened]
 * starts by itself.
 *
 * It's dark in both themes: that shows a photo best.
 *
 * @param files the photos and videos that are on this phone. When the last one goes, this closes.
 */
@Composable
internal fun AttachmentViewer(files: List<Attachment>, opened: String, onClose: () -> Unit) {
    android.util.Log.i("P816", "viewer files=" + files.size)
    if (files.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    FullScreen(onClose) {
        MultiTheme(darkTheme = true) {
            val pager = rememberPagerState(initialPage = files.indexOfFirst { it.uuid == opened }.coerceAtLeast(0)) { files.size }
            var zoomed by remember { mutableStateOf(false) }
            var hasMoved by rememberSaveable { mutableStateOf(false) }
            val page = pager.currentPage.coerceAtMost(files.lastIndex)
            LaunchedEffect(page) { if (files[page].uuid != opened) hasMoved = true }
            Column(
                Modifier
                    .fillMaxSize()
                    .background(MultiTheme.colors.canvas),
            ) {
                ViewerBar(files[page].name, position = if (files.size > 1) "${page + 1} of ${files.size}" else null, onClose)
                HorizontalPager(
                    state = pager,
                    key = { files[it].uuid },
                    // While a photo is zoomed in, a finger moves it.
                    userScrollEnabled = !zoomed,
                    modifier = Modifier.weight(1f),
                ) { index ->
                    val file = files[index]
                    val isInFront = index == pager.settledPage
                    if (file.isVideo) {
                        VideoPage(file, isInFront, startsAlone = file.uuid == opened && !hasMoved)
                    } else {
                        PhotoPage(file, isInFront, onZoom = { zoomed = it })
                    }
                }
            }
        }
    }
}

/** × and the [name] of the file in front, with its [position] among the others. */
@Composable
private fun ViewerBar(name: String, position: String?, onClose: () -> Unit) {
    val colors = MultiTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .heightIn(min = 56.dp)
            .padding(start = 4.dp, end = 16.dp),
    ) {
        IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Close", tint = colors.ink) }
        // TalkBack says which one comes in front.
        Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
            Text(
                text = name,
                style = MultiTheme.typography.body,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (position != null) Text(position, style = MultiTheme.typography.small, color = colors.muted)
        }
    }
}

@Composable
private fun PhotoPage(file: Attachment, isInFront: Boolean, onZoom: (Boolean) -> Unit) {
    val picture by rememberLargePicture(file, LARGE_SIDE)
    val zoom = remember { Zoom() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(isInFront, zoom.isZoomed) { if (isInFront) onZoom(zoom.isZoomed) else zoom.reset() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { zoom.page = it.toSize() }
            .pointerInput(zoom) { detectTapGestures(onDoubleTap = { scope.launch { zoom.toggle(around = it) } }) }
            .pointerInput(zoom) { detectZoom(zoom) }
            .semantics {
                contentDescription = file.about()
                customActions = listOf(
                    CustomAccessibilityAction(if (zoom.isZoomed) "Zoom out" else "Zoom in") {
                        scope.launch { zoom.toggle() }
                        true
                    },
                )
            },
    ) {
        when (val shown = picture) {
            LargePicture.Reading -> Unit
            LargePicture.Unreadable ->
                Text("This photo can't be shown.", style = MultiTheme.typography.body, color = MultiTheme.colors.muted)
            is LargePicture.Shown -> {
                SideEffect { zoom.photo = Size(shown.image.width.toFloat(), shown.image.height.toFloat()) }
                Image(
                    bitmap = shown.image,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = zoom.scale
                            scaleY = zoom.scale
                            translationX = zoom.offset.x
                            translationY = zoom.offset.y
                        },
                )
            }
        }
    }
}

/**
 * A video with the player that recordings have. It stops where it is when another file comes in front or the person leaves
 * the app, and at its end it goes back to the start.
 */
@Composable
private fun VideoPage(file: Attachment, isInFront: Boolean, startsAlone: Boolean) {
    val picture by rememberLargePicture(file, LARGE_SIDE)
    var video by remember { mutableStateOf<VideoView?>(null) }
    var playing by remember { mutableStateOf(startsAlone) }
    var position by rememberSaveable { mutableLongStateOf(0L) }
    // Null until Android has opened the video.
    var length by remember { mutableStateOf<Long?>(null) }
    var unplayable by remember { mutableStateOf(false) }

    LaunchedEffect(isInFront) { if (!isInFront) playing = false }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        playing = false
        // Nothing is drawn any more, and the effect below may only run once the person is back.
        video?.pause()
    }
    LaunchedEffect(video, length, playing) {
        val player = video
        if (player == null || length == null) return@LaunchedEffect
        if (!playing) return@LaunchedEffect player.pause()
        player.start()
        while (true) {
            position = player.currentPosition.toLong()
            delay(POSITION_EVERY_MS)
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            factory = { context ->
                VideoView(context).apply {
                    // The player says it all.
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    // Also when the person comes back to the app: Android closes the video when they leave.
                    setOnPreparedListener {
                        // At its very start, nothing would show until it plays.
                        seekTo(position.toInt().coerceAtLeast(1))
                        length = it.duration.toLong()
                    }
                    setOnCompletionListener {
                        playing = false
                        position = 0
                        seekTo(1)
                    }
                    setOnErrorListener { _, _, _ ->
                        unplayable = true
                        true
                    }
                    setVideoPath(checkNotNull(file.file).path)
                    video = this
                }
            },
            onRelease = { it.stopPlayback() },
            modifier = Modifier.fillMaxSize(),
        )
        // What the video starts with, until it's open.
        (picture as? LargePicture.Shown)?.takeIf { length == null || unplayable }?.let {
            Image(it.image, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
        AudioPlayerCard(
            state = if (unplayable) {
                PlayerState.Unplayable
            } else {
                length?.let { PlayerState.Ready(duration = it, position = position, playing = playing) } ?: PlayerState.Loading
            },
            onToggle = { playing = !playing },
            onSeek = {
                position = it
                video?.seekTo(it.toInt())
            },
            plays = Played.VIDEO,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(12.dp),
        )
    }
}

package com.example.multi.ui.attachments

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChanged
import com.example.multi.ui.theme.MultiMotion
import kotlin.math.max
import kotlin.math.min

/** How far in two fingers can zoom, and how far a double tap does. */
private const val MAX_ZOOM = 5f
private const val TAP_ZOOM = 2.5f

/** A photo this little bigger is the whole one, for what counting with fractions leaves over. */
private const val ZOOMED_FROM = 1.01f

/** How far a photo in the viewer (#865) is zoomed in, and which part of it shows. */
@Stable
internal class Zoom {

    /** How many times as big the photo is as when the whole of it shows. */
    var scale by mutableFloatStateOf(1f)
        private set

    /** How far the photo's middle is from the page's, in pixels. */
    var offset by mutableStateOf(Offset.Zero)
        private set

    val isZoomed: Boolean by derivedStateOf { scale > ZOOMED_FROM }

    /** The size of the page, and of the photo itself, in pixels. */
    var page = Size.Zero
    var photo = Size.Zero

    /** Makes the photo [by] times as big, with what's at the point [around] on the page staying there, and moves it by [move]. */
    fun change(around: Offset, move: Offset = Offset.Zero, by: Float = 1f) {
        val next = (scale * by).coerceIn(1f, MAX_ZOOM)
        val point = around - page.center
        offset = (point - (point - offset) * (next / scale) + move).inside(next)
        scale = next
    }

    /** Zooms in on the point [around], or in the middle, and back out when the photo is zoomed in. */
    suspend fun toggle(around: Offset = page.center) {
        animate(scale, if (isZoomed) 1f else TAP_ZOOM, animationSpec = tween(MultiMotion.DurationMedium)) { value, _ ->
            change(around, by = value / scale)
        }
    }

    /** Shows the whole photo. */
    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }

    /** This offset, no further than where the edge of the photo, [scale] times as big, is at the edge of the page. */
    private fun Offset.inside(scale: Float): Offset {
        val whole = if (photo.isEmpty()) Size.Zero else photo * min(page.width / photo.width, page.height / photo.height)
        val room = Offset(max(0f, whole.width * scale - page.width) / 2, max(0f, whole.height * scale - page.height) / 2)
        return Offset(x.coerceIn(-room.x, room.x), y.coerceIn(-room.y, room.y))
    }
}

/** Two fingers zoom, and one moves a photo that's zoomed in. One finger on a whole photo is for the pages beside it. */
internal suspend fun PointerInputScope.detectZoom(zoom: Zoom) = awaitEachGesture {
    var moved = Offset.Zero
    awaitFirstDown(requireUnconsumed = false)
    do {
        val event = awaitPointerEvent()
        val fingers = event.changes.count { it.pressed }
        val move = event.calculatePan()
        moved += move
        // A finger always trembles a little, also in a double tap.
        if (fingers > 1 || (zoom.isZoomed && moved.getDistance() > viewConfiguration.touchSlop)) {
            zoom.change(around = event.calculateCentroid(useCurrent = false), move = move, by = event.calculateZoom())
            event.changes.forEach { if (it.positionChanged()) it.consume() }
        }
    } while (event.changes.any { it.pressed })
}

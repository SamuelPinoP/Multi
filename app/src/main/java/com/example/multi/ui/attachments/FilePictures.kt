package com.example.multi.ui.attachments

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.example.multi.data.attachments.Attachment
import com.example.multi.data.attachments.pictureOf
import com.example.multi.util.offMainThread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import java.util.Base64

/** Reads a few pictures at a time, so that a page with twenty photos doesn't take all of the phone's memory and power. */
@OptIn(ExperimentalCoroutinesApi::class)
private val reading = Dispatchers.IO.limitedParallelism(2)

/** The pictures on the tiles, by their files' paths, so that a page has them at once when it opens again. */
private val tiles = object : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 8 / 1024).toInt()) {
    /** In KB. */
    override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4 / 1024
}

/**
 * The picture for a photo's or a video's tile: first the small one that stands in for it, then, once it's read, the file's
 * own with no side longer than [maxSide] pixels. Null while there's none, and for a file that can't be shown.
 */
@Composable
internal fun rememberTilePicture(file: Attachment, maxSide: Int): State<ImageBitmap?> {
    val path = file.file?.path
    return produceState(initialValue = path?.let(tiles::get), path, file.preview) {
        if (path != null && tiles[path] != null) {
            value = tiles[path]
            return@produceState
        }
        if (value == null) value = offMainThread(reading) { file.preview?.let(::smallPicture) }
        val own = offMainThread(reading) { file.file?.let { pictureOf(it, file.type, maxSide) } }?.asImageBitmap() ?: return@produceState
        tiles.put(checkNotNull(path), own)
        value = own
    }
}

/** A photo or a video's picture in the viewer. */
internal sealed interface LargePicture {
    data object Reading : LargePicture

    /** Android can't show it. */
    data object Unreadable : LargePicture

    class Shown(val image: ImageBitmap) : LargePicture
}

/** The photo or the video in [file] with no side longer than [maxSide] pixels. It isn't kept as the tiles are: it's big. */
@Composable
internal fun rememberLargePicture(file: Attachment, maxSide: Int): State<LargePicture> {
    val path = file.file?.path
    // The tile's, until the large one is read.
    return produceState(initialValue = path?.let(tiles::get)?.let(LargePicture::Shown) ?: LargePicture.Reading, path) {
        val picture = offMainThread(reading) { file.file?.let { pictureOf(it, file.type, maxSide) } }
        value = picture?.let { LargePicture.Shown(it.asImageBitmap()) } ?: LargePicture.Unreadable
    }
}

private fun smallPicture(preview: String): ImageBitmap? = try {
    val bytes = Base64.getDecoder().decode(preview)
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
} catch (e: IllegalArgumentException) {
    null
}

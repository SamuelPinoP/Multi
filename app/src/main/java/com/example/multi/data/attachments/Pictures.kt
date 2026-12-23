package com.example.multi.data.attachments

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
// The one from androidx would be a new dependency, only for Android 8.
//noinspection ExifInterface
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.graphics.createBitmap
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.roundToInt

private const val TAG = "Pictures"

/** The frame that stands for a video, in microseconds from its start: the very first one is often black. */
private const val FRAME_TIME_US = 100_000L

/**
 * The photo in [file], or a frame of the video, as the person sees it, with no side longer than [maxSide] pixels. Null when
 * Android can't show it. It takes a moment, so not on the main thread.
 */
internal fun pictureOf(file: File, type: String, maxSide: Int): Bitmap? = try {
    when {
        isVideo(type) -> frame(file, maxSide)
        !isPhoto(type) -> null
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> photo(file, maxSide)
        else -> photoOnAndroid8(file, maxSide)
    }
} catch (e: IOException) {
    notShown(e)
} catch (e: RuntimeException) {
    // Android's readers of photos and videos also throw these for a broken file.
    notShown(e)
}

private fun notShown(e: Exception): Bitmap? {
    Log.w(TAG, "An attached file can't be shown: ${e.javaClass.name}")
    return null
}

/** Android's own decoder turns the photo as it was taken, too. It reads the photo from memory, as Robolectric's can't from a file: it has at most 10 MB. */
@RequiresApi(Build.VERSION_CODES.P)
private fun photo(file: File, maxSide: Int): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(file.readBytes()))) { decoder, info, _ ->
        // One that the app can draw on another, as for a preview.
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val scale = maxSide / max(info.size.width, info.size.height).toFloat()
        if (scale < 1) decoder.setTargetSize(info.size.width.scaled(scale), info.size.height.scaled(scale))
    }

private fun photoOnAndroid8(file: File, maxSide: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    val longest = max(bounds.outWidth, bounds.outHeight)
    val options = BitmapFactory.Options().apply { inSampleSize = max(1, Integer.highestOneBit(longest / maxSide)) }
    val photo = BitmapFactory.decodeFile(file.path, options) ?: return null
    val degrees = when (ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0)) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }
    return photo.scaledTo(maxSide, degrees)
}

private fun frame(file: File, maxSide: Int): Bitmap? {
    val video = MediaMetadataRetriever()
    try {
        video.setDataSource(file.path)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            video.getScaledFrameAtTime(FRAME_TIME_US, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, maxSide, maxSide)
        } else {
            video.getFrameAtTime(FRAME_TIME_US)?.scaledTo(maxSide)
        }
    } finally {
        video.release()
    }
}

/** This picture with no side longer than [maxSide], turned by [degrees]. */
private fun Bitmap.scaledTo(maxSide: Int, degrees: Float = 0f): Bitmap {
    val scale = minOf(1f, maxSide / max(width, height).toFloat())
    if (scale == 1f && degrees == 0f) return this
    val matrix = Matrix().apply {
        postScale(scale, scale)
        postRotate(degrees)
    }
    return Bitmap.createBitmap(this, 0, 0, width, height, matrix, true)
}

private fun Int.scaled(scale: Float): Int = max(1, (this * scale).roundToInt())

/** Makes the small pictures that stand in for photos and videos on the devices that don't have the files yet (#865). */
interface Previews {

    /** A picture of the photo or the video in [file], as a JPEG, or null for any other file and for one that can't be shown. */
    fun of(file: File, type: String): ByteArray?
}

/** [Previews] as AI Multi makes them: as big as fits in the few bytes that it takes. */
class SmallPreviews : Previews {

    override fun of(file: File, type: String): ByteArray? {
        val picture = pictureOf(file, type, maxSide = SIDES.first()) ?: return null
        return SIDES.asSequence().map { side -> picture.scaledTo(side).toJpeg() }.firstOrNull { it.size <= MAX_BYTES }
    }

    private fun Bitmap.toJpeg(): ByteArray {
        // A JPEG has no see-through parts: they would be black.
        val onWhite = createBitmap(width, height)
        Canvas(onWhite).apply {
            drawColor(Color.WHITE)
            drawBitmap(this@toJpeg, 0f, 0f, null)
        }
        return ByteArrayOutputStream().also { onWhite.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }.toByteArray()
    }

    companion object {
        const val TYPE = "image/jpeg"

        /** The most bytes that AI Multi takes for a preview. */
        const val MAX_BYTES = 8 * 1024

        private val SIDES = intArrayOf(240, 160, 96)
        private const val QUALITY = 60
    }
}

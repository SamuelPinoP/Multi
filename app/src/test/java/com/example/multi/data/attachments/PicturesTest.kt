package com.example.multi.data.attachments

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.random.Random

/** The small pictures that stand in for photos (#865), made with Android's own graphics. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PicturesTest {

    @get:Rule
    val temporary = TemporaryFolder()

    private fun Bitmap.save(format: Bitmap.CompressFormat): File =
        temporary.newFile().also { file -> file.outputStream().use { compress(format, 95, it) } }

    private fun ByteArray.toBitmap(): Bitmap = BitmapFactory.decodeByteArray(this, 0, size)

    @Test
    fun aPhotosPreview_isSmall_inItsOwnShape() {
        val photo = Bitmap.createBitmap(1_200, 800, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }.save(Bitmap.CompressFormat.JPEG)

        val preview = checkNotNull(SmallPreviews().of(photo, "image/jpeg"))

        val picture = preview.toBitmap()
        assertEquals(240 to 160, picture.width to picture.height)
        assertTrue("${Integer.toHexString(picture.getPixel(120, 80))} isn't red", Color.red(picture.getPixel(120, 80)) > 240)
        assertEquals("A JPEG", listOf(0xff, 0xd8), preview.take(2).map { it.toInt() and 0xff })
    }

    @Test
    fun aPhotoWithManyDetails_stillFitsInAFewBytes() {
        val noisy = Bitmap.createBitmap(1_000, 1_000, Bitmap.Config.ARGB_8888)
        val random = Random(1)
        val pixels = IntArray(1_000 * 1_000) { random.nextInt() or (0xff shl 24) }
        noisy.setPixels(pixels, 0, 1_000, 0, 0, 1_000, 1_000)

        val preview = checkNotNull(SmallPreviews().of(noisy.save(Bitmap.CompressFormat.PNG), "image/png"))

        assertTrue("${preview.size} bytes", preview.size <= SmallPreviews.MAX_BYTES)
        assertTrue(preview.toBitmap().width >= 96)
    }

    @Test
    fun whatIsSeeThrough_isWhite() {
        val seeThrough = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        Canvas(seeThrough).drawCircle(50f, 50f, 20f, Paint().apply { color = Color.BLUE })

        val picture = checkNotNull(SmallPreviews().of(seeThrough.save(Bitmap.CompressFormat.PNG), "image/png")).toBitmap()

        assertEquals("One that's small already keeps its size", 100, picture.width)
        assertTrue(Color.red(picture.getPixel(5, 5)) > 240)
        assertTrue(Color.red(picture.getPixel(50, 50)) < 60)
    }

    @Test
    fun aBrokenPhoto_andAnyOtherFile_haveNone() {
        val broken = temporary.newFile().apply { writeText("Not a photo") }
        assertNull(SmallPreviews().of(broken, "image/jpeg"))
        assertNull(SmallPreviews().of(broken, "application/pdf"))
        assertNull(pictureOf(File(temporary.root, "gone"), "image/jpeg", 100))
    }
}

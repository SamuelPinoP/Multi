package com.example.multi.ui.theme

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** Each weight of the app's fonts is drawn as heavy as it says, whichever font was loaded before it (#905). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FontWeightsTest {

    // One that has loaded no font yet: the app's own keeps every font it loaded.
    private val fonts = createFontFamilyResolver(ApplicationProvider.getApplicationContext(), Dispatchers.Unconfined)

    /** How much ink a time takes in [family] at [weight]. */
    private fun ink(family: FontFamily, weight: Int): Long {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.typeface = fonts.resolve(family, FontWeight(weight)).value as Typeface
        paint.textSize = 100f
        paint.color = Color.BLACK
        val picture = Bitmap.createBitmap(300, 120, Bitmap.Config.ARGB_8888)
        Canvas(picture).drawText("0:24", 10f, 100f, paint)
        val pixels = IntArray(picture.width * picture.height)
        picture.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
        return pixels.sumOf { Color.alpha(it).toLong() }
    }

    @Test
    fun geistMono_isAsHeavyAsItSays_rightAfterGeistInTheSameWeight() = assertHeavier(GeistMono, after = Geist)

    @Test
    fun geist_isAsHeavyAsItSays_rightAfterGeistMonoInTheSameWeight() = assertHeavier(Geist, after = GeistMono)

    private fun assertHeavier(family: FontFamily, after: FontFamily) {
        val regular = ink(family, 400)
        listOf(500, 600, 700).forEach { weight ->
            ink(after, weight)
            val heavier = ink(family, weight)
            assertTrue("$weight takes $heavier, and 400 takes $regular", heavier > regular * (1 + (weight - 400) / 2000f))
        }
    }
}

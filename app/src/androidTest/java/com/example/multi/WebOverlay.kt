package com.example.multi

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.roundToInt

/** The whole screen as a person sees it: the page, what is open over it, and Android's own bars. */
internal fun screenshot(): Bitmap =
    checkNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()).copy(Bitmap.Config.ARGB_8888, false)

/**
 * The screen once it shows something in [part], and nothing on it has changed for a moment: what Compose has drawn is on the
 * screen a little later.
 */
internal fun ComposeTestRule.stillScreenshot(part: Rect): Bitmap {
    waitForIdle()
    var picture = screenshot()
    var since = SystemClock.uptimeMillis()
    val end = since + SHOWN_MS
    while (SystemClock.uptimeMillis() - since < STILL_MS || picture.pixels(part).distinct().size == 1) {
        check(SystemClock.uptimeMillis() < end) { "The screen still changes, or shows nothing in $part" }
        SystemClock.sleep(50)
        val next = screenshot()
        if (!next.sameAs(picture)) {
            picture = next
            since = SystemClock.uptimeMillis()
        }
    }
    return picture
}

/**
 * Waits until [part] of the screen, in pixels, is what AI Multi's web would make of it with one more sheet, dialog or menu
 * open than [before] (#972). The web puts the same overlay behind each of them (`DialogOverlay` in its `dialog.tsx`):
 * `bg-zinc-950/45 backdrop-blur-[2px]`, and `bg-black/60` in dark. It blurs all that's behind it, then shades it.
 *
 * @param isBlurred false where Android doesn't blur: that leaves the shade alone.
 */
internal fun ComposeTestRule.assertOneMoreOverlay(before: Bitmap, part: Rect, isDark: Boolean = false, isBlurred: Boolean = true) {
    // CSS's blur(2px) is a Gaussian blur with a standard deviation of 2 dp.
    val behind = if (isBlurred) before.blurred(part, 2 * density.density) else before.channels(part)
    assertColors(part, behind.shaded(isDark), SAME_COLOR)
}

/**
 * Waits until [part] of the screen is what it was [before] under 55% of that shade, as while the AI bar listens (#899). That
 * is laid over the page as it is, without drawing it again, so a color may only be rounded the other way.
 */
internal fun ComposeTestRule.assertDarkerWhileListening(before: Bitmap, part: Rect, isDark: Boolean) =
    assertColors(part, before.channels(part).shaded(isDark, strength = 0.55f), ROUNDED)

/** Waits until the channels of [part] are the [expected] ones, or as far from them as is [allowed]. */
private fun ComposeTestRule.assertColors(part: Rect, expected: List<FloatArray>, allowed: Int) {
    val end = SystemClock.uptimeMillis() + SHOWN_MS
    var furthest: Int
    do {
        waitForIdle()
        furthest = expected.zip(screenshot().channels(part), ::furthestApart).max()
    } while (furthest > allowed && SystemClock.uptimeMillis() < end)
    assertTrue("In $part, a color is $furthest of 255 away from what it should be", furthest <= allowed)
}

/**
 * Whether [part] has the same colors here and in the [other] picture. Where it [isBlurred] in both, a few may be rounded the
 * other way: without a graphics card, as on CI's emulator, a blur that's drawn once more isn't the same to the last digit.
 */
internal fun Bitmap.sameIn(part: Rect, other: Bitmap, isBlurred: Boolean = false): Boolean =
    channels(part).zip(other.channels(part), ::furthestApart).max() <= if (isBlurred) ROUNDED else 0

/** Runs [block] with Android's "Reduce blur effects" on. It's the same setting as the older developer option "Allow window-level blurs". */
internal fun withReduceBlurEffects(block: () -> Unit) {
    shell("settings put global disable_window_blurs 1")
    try {
        block()
    } finally {
        shell("settings delete global disable_window_blurs")
    }
}

private fun shell(command: String) {
    val output = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
    ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes() } // The command is done once its output ends.
}

private fun Bitmap.pixels(part: Rect) =
    IntArray(part.width() * part.height()).also { getPixels(it, 0, part.width(), part.left, part.top, part.width(), part.height()) }

/** The red, the green and the blue of each pixel in [part]. */
private fun Bitmap.channels(part: Rect): List<FloatArray> {
    val pixels = pixels(part)
    return listOf(16, 8, 0).map { shift -> FloatArray(pixels.size) { (pixels[it] shr shift and 0xff).toFloat() } }
}

/** The channels of [part] once the picture has a Gaussian blur with this [deviation], in pixels: along the rows, then the columns. */
private fun Bitmap.blurred(part: Rect, deviation: Float): List<FloatArray> {
    val reach = ceil(3 * deviation).toInt()
    val weights = FloatArray(2 * reach + 1) { exp(-(it - reach) * (it - reach) / (2 * deviation * deviation)) }
    val sum = weights.sum()
    val around = Rect(part.left - reach, part.top - reach, part.right + reach, part.bottom + reach)
    check(Rect(0, 0, width, height).contains(around)) { "$part is too close to the edge of the screen" }
    val (columns, rows) = part.width() to part.height()
    return channels(around).map { channel ->
        val across = FloatArray(columns * around.height()) { at ->
            val first = at / columns * around.width() + at % columns
            var total = 0f
            for (i in weights.indices) total += weights[i] * channel[first + i]
            total / sum
        }
        FloatArray(columns * rows) { at ->
            var total = 0f
            for (i in weights.indices) total += weights[i] * across[at + i * columns]
            total / sum
        }
    }
}

/** The channels under the web's shade: `zinc-950` of its teal palette (`globals.css`), or black in dark. */
private fun List<FloatArray>.shaded(isDark: Boolean, strength: Float = 1f): List<FloatArray> {
    val color = if (isDark) listOf(0, 0, 0) else listOf(0x0e, 0x14, 0x13)
    val opacity = strength * if (isDark) 0.60f else 0.45f
    return zip(color) { channel, shade -> FloatArray(channel.size) { channel[it] * (1 - opacity) + shade * opacity } }
}

private fun furthestApart(a: FloatArray, b: FloatArray): Int = a.indices.maxOf { abs(a[it] - b[it]) }.roundToInt()

private const val SHOWN_MS = 10_000L
private const val STILL_MS = 500L

/** A phone's blur is a little off from the exact one, and its colors are whole numbers. */
private const val SAME_COLOR = 6

/** A blur drawn twice was 1 apart at most on CI's kind of emulator. One more leaves room for others. */
private const val ROUNDED = 2

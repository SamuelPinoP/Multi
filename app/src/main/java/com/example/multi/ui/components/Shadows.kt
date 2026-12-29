package com.example.multi.ui.components

import android.graphics.BlurMaskFilter
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.theme.blurRadius
import kotlin.math.ceil

/** A soft shadow as CSS has it: [down] and [blur]red, and [inset] from each side of what it's under. */
private class SoftShadow(val color: Color, val down: Dp, val blur: Dp, val inset: Dp = 0.dp)

/** The web's `shadow-sm`. */
private val Small = listOf(
    SoftShadow(Color.Black.copy(alpha = 0.1f), down = 1.dp, blur = 3.dp),
    SoftShadow(Color.Black.copy(alpha = 0.1f), down = 1.dp, blur = 2.dp, inset = 1.dp),
)

/** The web's `shadow-card`, for what rests on the page. */
private val Card = listOf(
    SoftShadow(Color(0xFF101A19).copy(alpha = 0.05f), down = 1.dp, blur = 2.dp),
    SoftShadow(Color(0xFF101A19).copy(alpha = 0.04f), down = 1.dp, blur = 3.dp),
)

/** The web's `shadow-raised`, for what floats over the page. */
private val Raised = listOf(
    SoftShadow(Color(0xFF101A19).copy(alpha = 0.08f), down = 4.dp, blur = 12.dp, inset = 2.dp),
    SoftShadow(Color(0xFF101A19).copy(alpha = 0.24f), down = 20.dp, blur = 40.dp, inset = 16.dp),
)
private val RaisedInDark = listOf(SoftShadow(Color.Black.copy(alpha = 0.65f), down = 16.dp, blur = 40.dp, inset = 12.dp))

/** The web's small shadow, under something with these [corners]. */
internal fun Modifier.smallShadow(corners: Dp): Modifier = shadow(Small, corners)

/** The web's shadow under a card with these [corners]. In dark there's none: only a line of light that hardly shows. */
@Composable
internal fun Modifier.cardShadow(corners: Dp): Modifier =
    if (MultiTheme.colors.canvas.luminance() < 0.5f) this else shadow(Card, corners)

private fun Modifier.shadow(shadows: List<SoftShadow>, corners: Dp): Modifier = drawWithCache {
    val around = ceil(6.dp.toPx())
    val picture = draw(shadows, corners, from = Offset(-around, -around), to = Offset(size.width + around, size.height + around))
    onDrawBehind { drawImage(picture, Offset(-around, -around)) }
}

/** The shadow that the menu throws on the page at its right. The rest of it falls off the screen. */
@Composable
internal fun Modifier.menuShadow(): Modifier {
    val isDark = MultiTheme.colors.canvas.luminance() < 0.5f
    return drawWithCache {
        val end = Offset(size.width, 0f)
        val picture = draw(if (isDark) RaisedInDark else Raised, corners = 0.dp, from = end, to = Offset(end.x + 40.dp.toPx(), size.height))
        onDrawBehind { drawImage(picture, end) }
    }
}

/** Draws the part [from] one corner [to] another in a picture, which is how every version of Android can blur. */
private fun CacheDrawScope.draw(shadows: List<SoftShadow>, corners: Dp, from: Offset, to: Offset): ImageBitmap {
    val picture = ImageBitmap(ceil(to.x - from.x).toInt(), ceil(to.y - from.y).toInt())
    val canvas = Canvas(picture).apply { translate(-from.x, -from.y) }
    shadows.forEach { shadow ->
        val inset = shadow.inset.toPx()
        val down = shadow.down.toPx()
        val radius = (corners.toPx() - inset).coerceAtLeast(0f)
        val paint = Paint().apply {
            color = shadow.color
            // CSS spreads a shadow's blur by half of it.
            asFrameworkPaint().maskFilter = BlurMaskFilter(blurRadius(shadow.blur.toPx() / 2), BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawRoundRect(inset, inset + down, size.width - inset, size.height - inset + down, radius, radius, paint)
    }
    return picture
}

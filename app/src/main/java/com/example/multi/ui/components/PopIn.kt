package com.example.multi.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.multi.ui.theme.MultiTheme

// What AI Multi's dialogs and menus share (#915): how they come in, and the card that they are.

/**
 * The web's `ui-pop-in`: what opens comes in from 97% of its size and from nothing, in [millis] milliseconds. It leaves at once.
 * While it isn't all there, nothing shows past the edges of what this is on, so that has room for the card's shadow.
 */
@Composable
internal fun Modifier.popIn(millis: Int): Modifier {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(millis, easing = EaseOut)) }
    return graphicsLayer {
        alpha = shown.value
        scaleX = 0.97f + 0.03f * shown.value
        scaleY = scaleX
    }
}

/**
 * The card of a dialog or a menu: `raised`, with a `line` border and the web's `shadow-raised`, which in dark has a line of
 * light along the top. A tap on it does nothing by itself, and doesn't get to what is under it.
 */
@Composable
internal fun Modifier.raisedCard(corners: Dp): Modifier {
    val colors = MultiTheme.colors
    val shape = RoundedCornerShape(corners)
    return raisedShadow(corners)
        .clip(shape)
        .background(colors.raised)
        .border(1.dp, colors.line, shape)
        .then(if (colors.canvas.luminance() < 0.5f) Modifier.lightOnTop(corners) else Modifier)
        .pointerInput(Unit) {}
}

/** CSS's `inset 0 1px 0 0` in white at 6%, just inside the border. */
private fun Modifier.lightOnTop(corners: Dp): Modifier = drawWithCache {
    val edge = 1.dp.toPx()
    val inside = Path().apply { addRoundRect(RoundRect(size.toRect().deflate(edge), CornerRadius(corners.toPx() - edge))) }
    val below = Path().apply { addPath(inside, Offset(0f, edge)) }
    val light = Path.combine(PathOperation.Difference, inside, below)
    onDrawBehind { drawPath(light, Color.White.copy(alpha = 0.06f)) }
}

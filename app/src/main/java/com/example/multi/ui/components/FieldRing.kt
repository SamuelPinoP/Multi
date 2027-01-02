package com.example.multi.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp

/**
 * The web's ring around a field while the person types in it (Tailwind's `ring`, #1017): [width] of [color], right outside of
 * the field's edge. It takes no room. What the field is drawn on after this must cover the middle.
 */
internal fun Modifier.fieldRing(isFocused: Boolean, color: Color, width: Dp, corners: Dp): Modifier = drawBehind {
    if (!isFocused) return@drawBehind
    val ring = width.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(-ring, -ring),
        size = Size(size.width + 2 * ring, size.height + 2 * ring),
        cornerRadius = CornerRadius(corners.toPx() + ring),
    )
}

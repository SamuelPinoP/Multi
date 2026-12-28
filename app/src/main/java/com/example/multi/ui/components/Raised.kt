package com.example.multi.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * What is picked among others, such as a theme or the page in front in the
 * menu: on a [ground] of its own with 8 dp corners, and a hairline around it,
 * outside of it, as a shadow is on the web.
 */
internal fun Modifier.raised(ground: Color, line: Color): Modifier = drawBehind {
    val edge = 1.dp.toPx()
    drawRoundRect(line, Offset(-edge, -edge), Size(size.width + 2 * edge, size.height + 2 * edge), CornerRadius(8.dp.toPx() + edge))
    drawRoundRect(ground, cornerRadius = CornerRadius(8.dp.toPx()))
}

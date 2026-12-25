package com.example.multi.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.LayoutModifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt

/**
 * Draws a text of one line smaller when it gets less room than it needs, so
 * that it stays whole on one line instead of being cut off or going on below.
 * It says that it can do with none, so that a layout can share out the room.
 */
fun Modifier.shrinkToFit(): Modifier = this then ShrinkToFit

private object ShrinkToFit : LayoutModifier {

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val text = measurable.measure(Constraints())
        if (text.width <= constraints.maxWidth) return layout(text.width, text.height) { text.place(0, 0) }
        val scale = constraints.maxWidth.toFloat() / text.width
        return layout((text.width * scale).roundToInt(), (text.height * scale).roundToInt()) {
            text.placeWithLayer(0, 0) {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0f)
            }
        }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int): Int = 0
}

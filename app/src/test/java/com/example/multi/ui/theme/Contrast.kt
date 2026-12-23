package com.example.multi.ui.theme

import androidx.compose.ui.graphics.Color
import kotlin.math.pow

/** How much two colors stand out from each other, from 1 (not at all) to 21, as WCAG 2 measures it. */
internal fun contrast(a: Color, b: Color): Double {
    val (lighter, darker) = listOf(luminance(a), luminance(b)).sortedDescending()
    return (lighter + 0.05) / (darker + 0.05)
}

/** WCAG 2's relative luminance, as AI Multi's test computes it. */
internal fun luminance(color: Color): Double {
    fun channel(value: Float): Double {
        val c = value.toDouble()
        return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
}

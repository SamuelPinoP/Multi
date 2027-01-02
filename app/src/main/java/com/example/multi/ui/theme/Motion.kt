package com.example.multi.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing

/**
 * Motion tokens, from DESIGN.md. Compose follows Android's "Remove animations"
 * setting on its own, so with it on everything changes at once.
 */
object MultiMotion {
    /** 120 ms: presses, checking a task off, toggles, and a ⋯ menu coming in. */
    const val DurationFast = 120

    /** 150 ms: the page behind a sheet or a dialog getting its blur and its shade, and losing them. */
    const val DurationScrim = 150

    /** 160 ms: a dialog coming in. */
    const val DurationDialog = 160

    /**
     * 240 ms: sheets, the menu, and the AI bar opening into its sheet. They
     * come in with [EasingEmphasized] and leave a little faster.
     */
    const val DurationMedium = 240

    /** 400 ms: a message coming in, and moving back or up as others come and go. It leaves in [DurationMessageOut]. */
    const val DurationMessage = 400
    const val DurationMessageOut = 200

    /** Material's emphasized curve: a quick start that settles gently. */
    val EasingEmphasized: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
}

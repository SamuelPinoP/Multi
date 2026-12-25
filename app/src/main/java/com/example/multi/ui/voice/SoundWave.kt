package com.example.multi.ui.voice

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.multi.ui.theme.MultiMotion
import kotlin.math.abs
import kotlin.math.sin

/**
 * How loud the person speaks, on the AI bar's listening panel (#899) and the
 * recording page (#905): [bars], 3 dp wide and 3 dp apart, that are dots in
 * silence and grow with the [level]. It says nothing to TalkBack.
 */
@Composable
internal fun SoundWave(level: State<Float>, color: Color, bars: Int, modifier: Modifier = Modifier) {
    val shown = animateFloatAsState(level.value, tween(MultiMotion.DurationFast), label = "sound level")
    Canvas(modifier.size(width = (6 * bars - 3).dp, height = 26.dp)) {
        val bar = 3.dp.toPx()
        repeat(bars) { index ->
            val height = 6.dp.toPx() + 18.dp.toPx() * abs(sin(index * 1.3f + 0.6f)) * shown.value
            drawRoundRect(
                color = color,
                topLeft = Offset(index * 2 * bar, (size.height - height) / 2),
                size = Size(bar, height),
                cornerRadius = CornerRadius(bar / 2),
            )
        }
    }
}

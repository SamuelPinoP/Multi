package com.example.multi.ui.goals

import android.animation.ValueAnimator
import android.content.res.Configuration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.ui.components.ButtonKind
import com.example.multi.ui.components.DialogButtons
import com.example.multi.ui.components.DialogPadding
import com.example.multi.ui.components.DialogText
import com.example.multi.ui.components.DialogTitle
import com.example.multi.ui.components.MultiButton
import com.example.multi.ui.components.MultiDialog
import com.example.multi.ui.theme.MultiColors
import com.example.multi.ui.theme.MultiTheme
import nl.dionsegijn.konfetti.compose.KonfettiView
import nl.dionsegijn.konfetti.core.Angle
import nl.dionsegijn.konfetti.core.Party
import nl.dionsegijn.konfetti.core.Position
import nl.dionsegijn.konfetti.core.Rotation
import nl.dionsegijn.konfetti.core.emitter.Emitter
import nl.dionsegijn.konfetti.core.models.Shape
import java.util.concurrent.TimeUnit
import nl.dionsegijn.konfetti.core.models.Size as PieceSize

/** How long the confetti for a goal that's done stays on the page. */
internal const val CONFETTI_MS = 3_000L

/** Confetti for a goal that's done, from all four sides of the page. With Android's "Remove animations" on, none falls. */
@Composable
internal fun GoalConfetti(modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    val parties = remember(colors) { if (ValueAnimator.areAnimatorsEnabled()) confetti(colors) else emptyList() }
    KonfettiView(parties = parties, modifier = modifier.alpha(0.98f))
}

private fun confetti(colors: MultiColors): List<Party> {
    fun from(
        x: Double,
        y: Double,
        angle: Int,
        spread: Int,
        maxSpeed: Float,
        timeToLive: Long,
        emitMillis: Long,
        perSecond: Int,
        speed: Float = 0f,
    ) = Party(
        angle = angle,
        spread = spread,
        speed = speed,
        maxSpeed = maxSpeed,
        rotation = Rotation.enabled(),
        timeToLive = timeToLive,
        colors = with(colors) { listOf(accent, success, warning, aiFrom, aiSpark) }.map { it.toArgb() },
        shapes = listOf(Shape.Square, Shape.Circle),
        size = listOf(PieceSize.SMALL, PieceSize.MEDIUM, PieceSize.LARGE),
        position = Position.Relative(x, y),
        emitter = Emitter(emitMillis, TimeUnit.MILLISECONDS).perSecond(perSecond),
    )
    return listOf(
        from(0.5, 0.0, Angle.BOTTOM, spread = 70, maxSpeed = 22f, timeToLive = 3_500, emitMillis = 1_200, perSecond = 140),
        from(0.0, 0.4, Angle.RIGHT, spread = 45, speed = 4f, maxSpeed = 18f, timeToLive = 3_000, emitMillis = 1_000, perSecond = 90),
        from(1.0, 0.4, Angle.LEFT, spread = 45, speed = 4f, maxSpeed = 18f, timeToLive = 3_000, emitMillis = 1_000, perSecond = 90),
        from(0.5, 1.0, Angle.TOP, spread = 80, maxSpeed = 20f, timeToLive = 3_200, emitMillis = 1_400, perSecond = 120),
    )
}

/** A `success` glow along the page's edges, from when every goal is done until the week ends. */
@Composable
internal fun WeekDoneEdges(modifier: Modifier = Modifier) {
    val glow = MultiTheme.colors.success.copy(alpha = 0.16f)
    Canvas(modifier) {
        val width = 32.dp.toPx()
        val inwards = listOf(glow, Color.Transparent)
        val outwards = inwards.reversed()
        val bottom = Offset(0f, size.height - width)
        val right = Offset(size.width - width, 0f)
        drawRect(Brush.verticalGradient(inwards, endY = width), size = Size(size.width, width))
        drawRect(Brush.verticalGradient(outwards, startY = bottom.y, endY = size.height), bottom, Size(size.width, width))
        drawRect(Brush.horizontalGradient(inwards, endX = width), size = Size(width, size.height))
        drawRect(Brush.horizontalGradient(outwards, startX = right.x, endX = size.width), right, Size(width, size.height))
    }
}

/** Says that every goal of the week is done, once it is. */
@Composable
internal fun WeekCompletedDialog(onDismiss: () -> Unit, onOpenPastWeeks: () -> Unit) {
    MultiDialog(onDismissRequest = onDismiss) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(DialogPadding),
        ) {
            Text("🏆", fontSize = 40.sp, modifier = Modifier.clearAndSetSemantics {})
            DialogTitle("Week Completed!")
            DialogText("You crushed every goal this week.\nKeep the streak alive!", textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            DialogButtons {
                MultiButton("Awesome!", onClick = onDismiss, kind = ButtonKind.PRIMARY, modifier = Modifier.fillMaxWidth())
                MultiButton("Past weeks", onClick = onOpenPastWeeks, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun WeekCompletedDialogPreview() {
    MultiTheme { WeekCompletedDialog(onDismiss = {}, onOpenPastWeeks = {}) }
}

package com.example.multi.ui.chats

import android.content.res.Configuration
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.R
import com.example.multi.data.chats.ChatProblem
import com.example.multi.ui.components.PageError
import com.example.multi.ui.components.PageOffline
import com.example.multi.ui.theme.MultiTheme

/** A project's chat that nobody has written in, as on AI Multi (#915): an icon that floats, and what the chat is for. */
@Composable
internal fun NoMessages() {
    val colors = MultiTheme.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
    ) {
        FloatingIcon(Modifier.padding(bottom = 14.dp))
        Text(
            text = "Start the project conversation.",
            style = MultiTheme.typography.cardTitle.copy(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight(700)),
            color = colors.ink,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = "Post a kickoff update, decision, blocker, or handoff.",
            style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp, lineBreak = LineBreak.Heading),
            color = colors.muted,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .padding(top = 2.dp)
                .widthIn(max = 272.dp),
        )
    }
}

/** The icon moves up and down a little while a ring grows from it and fades. With "Remove animations" on, neither does. */
@Composable
private fun FloatingIcon(modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    val shape = RoundedCornerShape(14.dp)
    val movement = rememberInfiniteTransition(label = "empty chat")
    val lift = movement.animateFloat(
        initialValue = 0f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            keyframes {
                durationMillis = FLOAT_MS
                0f at 0 using EaseInOut
                1f at FLOAT_MS / 2 using EaseInOut
            },
        ),
        label = "lift",
    )
    val ring = movement.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            keyframes {
                durationMillis = FLOAT_MS
                0f at 0 using EaseOut
                1f at FLOAT_MS * 7 / 10
            },
        ),
        label = "ring",
    )
    Box(modifier.size(48.dp)) {
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    scaleX = 1f + 0.45f * ring.value
                    scaleY = scaleX
                    alpha = 0.35f * (1f - ring.value)
                }
                .border(2.dp, colors.accent, shape),
        )
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer { translationY = -4.dp.toPx() * lift.value }
                .background(colors.accentSoft, shape),
        ) {
            Icon(painterResource(R.drawable.ic_messages_square), contentDescription = null, tint = colors.accent, modifier = Modifier.size(22.dp))
        }
    }
}

private const val FLOAT_MS = 3_200

/** CSS's `ease-in-out` and `ease-out`. */
private val EaseInOut = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)
private val EaseOut = CubicBezierEasing(0f, 0f, 0.58f, 1f)

/** A page of chats that this phone has nothing of, because of [problem]. */
@Composable
internal fun CouldNotGet(problem: ChatProblem, onRetry: () -> Unit) {
    if (problem == ChatProblem.Unreachable) PageOffline(onRetry) else PageError(onRetry, reason = problem.reason())
}

/** What AI Multi says is wrong, or null when it doesn't. */
private fun ChatProblem.reason(): String? = when (this) {
    is ChatProblem.Busy -> message
    ChatProblem.Unauthorized, ChatProblem.FilesLost -> null
    else -> words()
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NoMessagesPreview() {
    MultiTheme { NoMessages() }
}

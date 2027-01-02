package com.example.multi.ui.components

import android.content.res.Configuration
import androidx.compose.animation.core.Ease
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.example.multi.R
import com.example.multi.ui.theme.MultiMotion
import com.example.multi.ui.theme.MultiTheme
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * One of the messages that a [MessageHost] draws: how it comes and goes, and how a finger takes it away.
 *
 * @param behind how many newer ones are in front of it. Then only its top edge shows, unless they're spread out.
 * @param spread from 0, while each is behind the newer one, to 1, once each is above it.
 * @param stands whether the time of all of them stands still: while a finger is on one of them, or while they're spread out.
 */
@Composable
internal fun MessageCard(one: ShownMessage, messages: Messages, behind: Int, spread: State<Float>, stands: Boolean, modifier: Modifier) {
    DisposableEffect(one) {
        one.isDrawn = true
        onDispose {
            one.isDrawn = false
            if (one.isLeaving) messages.remove(one)
        }
    }
    LaunchedEffect(one.isLeaving) {
        if (one.isLeaving) {
            one.presence.animateTo(0f, tween(MultiMotion.DurationMessageOut, easing = Ease))
            messages.remove(one)
        } else {
            one.presence.animateTo(1f, tween(MultiMotion.DurationMessage, easing = Ease))
        }
    }
    LaunchedEffect(behind) { one.depth.animateTo(behind.toFloat(), tween(MultiMotion.DurationMessage, easing = Ease)) }
    CountDown(one, stands)
    // How much shows of what is in the card. The card itself shows all the same.
    val contentAlpha = { maxOf(1 - one.depth.value, spread.value).coerceIn(0f, 1f) }
    val isOpen by remember { derivedStateOf { contentAlpha() > 0 } }
    Box(
        modifier
            .graphicsLayer {
                val away = one.sentTo?.let { Offset(it.x * size.width, it.y * size.height) } ?: Offset(0f, MessageGap.toPx())
                val absence = 1 - one.presence.value
                val back = one.depth.value * (1 - spread.value)
                translationX = one.moved.value.x + away.x * absence
                translationY = one.moved.value.y + away.y * absence - MessageStep.toPx() * back
                scaleX = 1 - 0.05f * back
                scaleY = scaleX
                alpha = one.presence.value * (MOST_MESSAGES - one.depth.value).coerceIn(0f, 1f)
                // Otherwise the shadow, which is around the card, would show only once the card is all there.
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .then(Modifier.saysItsPlace(one, messages, behind))
            .followsFinger(one)
            .spreadsOut(messages),
    ) {
        // The room between it and the next one is its own, as on the web: a finger there isn't beside them.
        if (messages.isSpread) Box(Modifier.matchParentSize().offset(y = -MessageStep).followsFinger(one).spreadsOut(messages))
        LookOf(
            message = one.message,
            messages = messages,
            contentAlpha = contentAlpha,
            isOpen = isOpen,
            onAction = { one.close(isAction = true) },
            onClose = { one.close() },
        )
    }
}

/**
 * What a screen reader finds of a message: all of it, once it shows. Of those behind the newest, it finds one button, which
 * spreads them out.
 */
private fun Modifier.saysItsPlace(one: ShownMessage, messages: Messages, behind: Int): Modifier = when {
    one.isLeaving -> clearAndSetSemantics {}
    behind == 0 || messages.isSpread && behind < MOST_MESSAGES -> semantics {
        isTraversalGroup = true
        if (behind == 0) liveRegion = LiveRegionMode.Polite
        dismiss {
            one.close()
            true
        }
    }
    behind == 1 -> {
        val count = messages.shown.size.coerceAtMost(MOST_MESSAGES)
        clearAndSetSemantics {
            role = Role.Button
            contentDescription = "Show the last $count messages"
            onClick {
                messages.spreadOut()
                true
            }
            traversalIndex = 1f
        }
    }
    else -> clearAndSetSemantics {}
}

/** Lets a screen reader put the [messages] behind the newest one again, while they're spread out. */
private fun Modifier.canBePutBack(messages: Messages): Modifier = if (!messages.isSpread) {
    this
} else {
    semantics {
        customActions = listOf(
            CustomAccessibilityAction("Show only the newest message") {
                messages.putBack()
                true
            },
        )
    }
}

/**
 * Spreads the [messages] out once the person taps on this, which is one of them. What reaches out of its card needs this too:
 * Compose doesn't tell the card of a finger there.
 */
private fun Modifier.spreadsOut(messages: Messages): Modifier = onTap(messages) { messages.spreadOut() }

/**
 * Puts the [messages] behind the newest one again once the person taps anywhere on this, which is what is around them, such as
 * the whole app or a sheet. A tap on them comes by here too, but then to themselves, and that has the last word.
 */
internal fun Modifier.tapPutsBack(messages: Messages): Modifier = onTap(messages) { messages.putBack() }

/** Calls [onTap] after each short touch here that didn't move, also one on a button, and leaves the touch to whatever it's for. */
private fun Modifier.onTap(key: Any, onTap: () -> Unit): Modifier = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val isTap = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            var finger = down
            while (finger.pressed) {
                finger = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull false
                // Android took the touch away, or the finger went somewhere.
                if (finger.isConsumed || (finger.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                    return@withTimeoutOrNull false
                }
            }
            true
        }
        if (isTap == true) onTap()
    }
}

/** @param isOpen whether any of what is in the card shows. Otherwise, nothing in it takes a tap. */
@Composable
private fun BoxScope.LookOf(
    message: Message,
    messages: Messages,
    contentAlpha: () -> Float,
    isOpen: Boolean,
    onAction: () -> Unit,
    onClose: () -> Unit,
) {
    if (message.link == null) {
        WholeMessage(message, messages, contentAlpha, isOpen, onAction)
        // It reaches out of the card, so it must be gone with what it's on: it would take the taps there.
        if (isOpen) CloseButton(messages, onClose, Modifier.align(Alignment.TopStart).graphicsLayer { alpha = contentAlpha() })
    } else {
        SmallMessage(message, message.link, messages, contentAlpha, isOpen, onAction, onClose)
    }
}

/** Closes [one] when its time is over. Its time also stands still while the app isn't on the screen. */
@Composable
private fun CountDown(one: ShownMessage, stands: Boolean) {
    val wanted = one.message.millis.toLong()
    val millis = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(
        wanted, containsIcons = true, containsText = true, containsControls = one.message.action != null,
    ) ?: wanted
    val app by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val runs = !stands && app.isAtLeast(Lifecycle.State.STARTED)
    LaunchedEffect(one, runs, millis) {
        if (!runs) return@LaunchedEffect
        while (one.millisShown < millis) {
            delay(STEP_MS)
            one.millisShown += STEP_MS.toInt()
        }
        one.close()
    }
}

/**
 * Lets a finger take [one] away, as on the web: it goes along to the right and down, and hardly the other ways. Let go far
 * enough or fast enough, it leaves that way. Otherwise it comes back.
 */
@Composable
private fun Modifier.followsFinger(one: ShownMessage): Modifier {
    val scope = rememberCoroutineScope()
    return pointerInput(one) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            one.isHeld = true
            try {
                var isAcross = false
                val start = awaitTouchSlopOrCancellation(down.id) { change, over ->
                    isAcross = abs(over.x) > abs(over.y)
                    change.consume()
                } ?: return@awaitEachGesture
                var way = 0f
                var millis = 1L
                val isLetGo = drag(start.id) { change ->
                    way += change.positionChange().let { if (isAcross) it.x else it.y }
                    millis = change.uptimeMillis - down.uptimeMillis
                    change.consume()
                    val to = goesAlong(way).let { if (isAcross) Offset(it, 0f) else Offset(0f, it) }
                    scope.launch { one.moved.snapTo(to) }
                }
                val moved = goesAlong(way).toDp().value
                if (isLetGo && (abs(moved) >= FAR_DP || abs(moved) / millis > FAST_DP_PER_MS)) {
                    one.sentTo = if (isAcross) Offset(sign(moved), 0f) else Offset(0f, sign(moved))
                    one.close()
                } else {
                    scope.launch { one.moved.animateTo(Offset.Zero, tween(MultiMotion.DurationMessage, easing = Ease)) }
                }
            } finally {
                one.isHeld = false
            }
        }
    }
}

/** How far a message goes when the finger goes [way] pixels. */
private fun Density.goesAlong(way: Float): Float = if (way > 0) way else way / (1.5f + abs(way).toDp().value / 20)

/** The icon of its kind, its words, and its action in `accent`. */
@Composable
private fun WholeMessage(message: Message, messages: Messages, contentAlpha: () -> Float, isOpen: Boolean, onAction: () -> Unit) {
    val colors = MultiTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .raisedCard(12.dp)
            .graphicsLayer { alpha = contentAlpha() }
            .padding(start = 13.dp, top = 17.dp, end = 17.dp, bottom = 17.dp),
    ) {
        // The web's icon is a little larger than the place it has.
        Icon(
            painterResource(message.kind.icon),
            contentDescription = null,
            tint = colors.ink,
            modifier = Modifier
                .size(width = 20.dp, height = 16.dp)
                .requiredSize(20.dp),
        )
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .weight(1f)
                .padding(start = 7.dp)
                .semantics(mergeDescendants = true) {}
                .canBePutBack(messages),
        ) {
            Text(message.text, style = style(13f, lineHeight = 19.5f, weight = 500), color = colors.ink)
            if (message.detail != null) Text(message.detail, style = style(13f, lineHeight = 18.2f), color = colors.muted)
        }
        if (message.action != null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .padding(start = 6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(colors.accent)
                    .clickable(enabled = isOpen, role = Role.Button, onClick = onAction)
                    .heightIn(min = 24.dp)
                    .padding(horizontal = 8.dp),
            ) {
                Text(message.action, style = style(12f, lineHeight = 18f, weight = 500), color = colors.accentInk)
            }
        }
    }
}

/** The web's message after the AI bar is hidden: "Moved to", the [link], and the action after a hairline. */
@Composable
private fun SmallMessage(
    message: Message,
    link: MessageLink,
    messages: Messages,
    contentAlpha: () -> Float,
    isOpen: Boolean,
    onAction: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = MultiTheme.colors
    val semibold = style(13f, lineHeight = 19.5f, weight = 600)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxHeight()
            .raisedCard(10.dp)
            .graphicsLayer { alpha = contentAlpha() }
            .heightIn(min = 36.dp)
            .padding(start = 13.dp, end = 5.dp),
    ) {
        Text(
            message.text,
            style = style(13f, lineHeight = 19.5f),
            color = colors.muted,
            modifier = Modifier
                .weight(1f, fill = false)
                .canBePutBack(messages),
        )
        Box(
            Modifier
                .padding(start = 4.dp)
                .clip(RoundedCornerShape(4.dp))
                .clickable(enabled = isOpen, role = Role.Button) {
                    onClose()
                    link.onOpen()
                },
        ) {
            Text(link.name, style = semibold, color = colors.accent)
        }
        if (message.action != null) {
            Box(
                Modifier
                    .padding(start = 10.dp, end = 8.dp)
                    .size(width = 1.dp, height = 16.dp)
                    .background(colors.line),
            )
            Box(
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(enabled = isOpen, role = Role.Button, onClick = onAction)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(message.action, style = semibold, color = colors.ink)
            }
        }
    }
}

/** The × on the message's corner. A finger has more room for it than the circle: 48 dp. The other [messages] stay as they are. */
@Composable
private fun CloseButton(messages: Messages, onClick: () -> Unit, modifier: Modifier) {
    val look = if (MultiTheme.colors.canvas.luminance() < 0.5f) CloseInDark else CloseInLight
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .offset(x = (-20).dp, y = (-20).dp)
            .size(48.dp)
            .spreadsOut(messages)
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = "Close message"
                // After what the message says, though it's over it.
                traversalIndex = 1f
            },
    ) {
        Icon(
            painterResource(R.drawable.ic_message_close),
            contentDescription = null,
            tint = look.ink,
            modifier = Modifier
                .size(20.dp)
                .background(look.ground, CircleShape)
                .border(1.dp, look.line, CircleShape)
                .padding(4.dp),
        )
    }
}

private class CloseLook(val ground: Color, val line: Color, val ink: Color)

// The grays of the web's toast library, which aren't among the design's colors.
private val CloseInLight = CloseLook(ground = Color.White, line = Color(0xFFEDEDED), ink = Color(0xFF171717))
private val CloseInDark = CloseLook(ground = Color.Black, line = Color(0xFF333333), ink = Color(0xFFFCFCFC))

/** The phone's own letters, as on the web: its messages are the one part that isn't in Geist. */
@Composable
private fun style(size: Float, lineHeight: Float, weight: Int = 400): TextStyle = MultiTheme.typography.secondary.copy(
    fontFamily = FontFamily.Default,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    fontWeight = FontWeight(weight),
)

private const val STEP_MS = 100L

// From here on, a message that is let go leaves.
private const val FAR_DP = 45f
private const val FAST_DP_PER_MS = 0.11f

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0E1514, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun MessagesPreview() {
    val messages = rememberMessages()
    MultiTheme {
        Column(verticalArrangement = Arrangement.spacedBy(24.dp), modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp)) {
            listOf(
                Message("Task completed", "Plan next week’s sprint", action = "Undo"),
                Message("Couldn’t reach AI Multi. Check your connection, then try again.", kind = MessageKind.ERROR),
                Message("Moved to", link = MessageLink("AI page") {}, action = "Undo"),
            ).forEach { Box { LookOf(it, messages, contentAlpha = { 1f }, isOpen = true, onAction = {}, onClose = {}) } }
        }
    }
}

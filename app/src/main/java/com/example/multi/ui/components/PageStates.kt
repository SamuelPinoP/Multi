package com.example.multi.ui.components

import android.content.res.Configuration
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.example.multi.ui.aibar.LocalAiBarSpace
import com.example.multi.ui.theme.MultiColors
import com.example.multi.ui.theme.MultiTheme
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.floor

/*
 * What a page shows while it loads, when it has nothing yet and when it couldn't be loaded, as on AI Multi (#915). The
 * web's border takes room of its own, and Compose's is drawn over the content, so each padding here has 1 dp more.
 */

/** The web's card of a page that has nothing yet, with a dashed line around it: what goes there, and how to start. */
@Composable
internal fun EmptyCard(
    title: String,
    text: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    actionHeight: Dp = 0.dp,
    onAction: () -> Unit = {},
) {
    EmptyWords(
        title = title,
        text = text,
        action = action,
        actionHeight = actionHeight,
        onAction = onAction,
        modifier = modifier
            .dashedCard(MultiTheme.colors)
            .padding(horizontal = 25.dp, vertical = 41.dp),
    )
}

/** The same words without a card, for a page that is one already, such as Tasks. */
@Composable
internal fun EmptyWords(
    title: String,
    text: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    actionHeight: Dp = 0.dp,
    onAction: () -> Unit = {},
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MultiTheme.typography.cardTitle.copy(fontSize = 16.sp, lineHeight = 24.sp),
            color = MultiTheme.colors.ink,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = text,
            style = quiet(),
            color = MultiTheme.colors.muted,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .padding(top = 4.dp)
                .widthIn(max = 448.dp),
        )
        if (action != null) {
            MultiButton(action, onAction, Modifier.padding(top = 16.dp).heightIn(min = actionHeight), isSmall = true)
        }
    }
}

/** One line in `muted` where a list would be, and under it where to go instead, if there is somewhere. */
@Composable
internal fun EmptyLine(text: String, modifier: Modifier = Modifier, link: String? = null, onLink: () -> Unit = {}) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier.fillMaxWidth()) {
        Text(text = text, style = quiet(), color = MultiTheme.colors.muted, textAlign = TextAlign.Center)
        if (link != null) AccentLink(link, onLink, Modifier.padding(top = 8.dp), weight = 600)
    }
}

/** Words in `accent` that lead somewhere. */
@Composable
internal fun AccentLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, weight: Int = 500) {
    // The words in a box: a text with a click of its own isn't a button to TalkBack.
    Box(modifier.clip(RoundedCornerShape(4.dp)).clickable(role = Role.Button, onClick = onClick)) {
        Text(text = text, style = quiet().copy(fontWeight = FontWeight(weight)), color = MultiTheme.colors.accent, textAlign = TextAlign.Center)
    }
}

/** 14 / 20, which the web has most of this in. */
@Composable
private fun quiet() = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp)

/** `surface` with 12 dp corners and a dashed line around it. */
internal fun Modifier.dashedCard(colors: MultiColors): Modifier = this
    .background(colors.surface, RoundedCornerShape(12.dp))
    .dashedLine(colors.line, 12.dp)

/**
 * A dashed line as Chrome draws the web's: in whole pixels, along its own middle, clockwise from the left end of the top,
 * with dashes three times as long as the line is thick, or twice from 3 pixels on, and with even gaps all the way round.
 */
private fun Modifier.dashedLine(color: Color, corners: Dp): Modifier = drawWithCache {
    val width = floor(1.dp.toPx()).coerceAtLeast(1f)
    val path = roundedPath(Rect(0f, 0f, size.width, size.height).deflate(width / 2), corners.toPx() - width / 2)
    val length = PathMeasure().apply { setPath(path, forceClosed = true) }.length
    val dash = width * if (width < 3f) 3 else 2
    val dashes = PathEffect.dashPathEffect(floatArrayOf(dash, evenGap(length, dash, gap = width * if (width < 3f) 2 else 1)))
    onDrawWithContent {
        drawContent()
        drawPath(path, color, style = Stroke(width, pathEffect = dashes))
    }
}

private fun roundedPath(around: Rect, corner: Float) = Path().apply {
    val turn = Size(corner * 2, corner * 2)
    fun Rect.corner(x: Float, y: Float) = Rect(Offset(x, y), turn)
    moveTo(around.left + corner, around.top)
    lineTo(around.right - corner, around.top)
    arcTo(around.corner(around.right - turn.width, around.top), -90f, 90f, forceMoveTo = false)
    lineTo(around.right, around.bottom - corner)
    arcTo(around.corner(around.right - turn.width, around.bottom - turn.height), 0f, 90f, forceMoveTo = false)
    lineTo(around.left + corner, around.bottom)
    arcTo(around.corner(around.left, around.bottom - turn.height), 90f, 90f, forceMoveTo = false)
    lineTo(around.left, around.top + corner)
    arcTo(around.corner(around.left, around.top), 180f, 90f, forceMoveTo = false)
    close()
}

/** The gap nearest to [gap] with which a whole number of dashes goes round a line of this [length]. */
internal fun evenGap(length: Float, dash: Float, gap: Float): Float {
    val fewer = floor(length / (dash + gap)).coerceAtLeast(1f)
    val wide = (length - fewer * dash) / fewer
    val narrow = (length - (fewer + 1) * dash) / (fewer + 1)
    return if (narrow <= 0f || abs(wide - gap) < abs(narrow - gap)) wide.coerceAtLeast(0f) else narrow
}

/** The page that couldn't be loaded, with the web's card and its margins. It scrolls, since large letters need more room. */
@Composable
internal fun PageError(onRetry: () -> Unit, modifier: Modifier = Modifier, reason: String? = null) {
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 40.dp),
    ) { ErrorCard(onRetry, reason = reason) }
}

/** The page that this phone doesn't have yet while AI Multi can't be reached, with the web's card in its middle. */
@Composable
internal fun PageOffline(onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) { OfflineCard(onRetry) }
}

/** What a page says when what it shows can't be read: the web's card, and a way to try again. */
@Composable
internal fun ErrorCard(onRetry: () -> Unit, modifier: Modifier = Modifier, reason: String? = null) {
    val colors = MultiTheme.colors
    val look = if (colors.canvas.luminance() < 0.5f) ErrorInDark else ErrorInLight
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .smallShadow(16.dp)
            // Opaque: on the web the shadow doesn't go under the card.
            .background(look.ground.compositeOver(colors.canvas), shape)
            .border(1.dp, look.line, shape)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(25.dp),
    ) {
        Text(
            text = "Something went wrong".uppercase(),
            style = quiet().copy(fontWeight = FontWeight(600), letterSpacing = 0.16.em),
            color = colors.alert,
            modifier = Modifier.semantics { contentDescription = "Something went wrong" },
        )
        Text(
            text = "We couldn’t load this page.",
            style = MultiTheme.typography.pageTitle.copy(fontWeight = FontWeight(600)),
            color = colors.ink,
            modifier = Modifier
                .padding(top = 8.dp)
                .semantics { heading() },
        )
        Text(
            text = "Your notes, tasks, projects, and events are still safe. " + (reason ?: "Try loading it again."),
            style = quiet().copy(lineHeight = 24.sp),
            color = look.text,
            modifier = Modifier.padding(top = 12.dp),
        )
        MultiButton("Try again", onRetry, Modifier.padding(top = 20.dp))
    }
}

private class ErrorLook(val ground: Color, val line: Color, val text: Color)

private val ErrorInLight = ErrorLook(ground = Color(0xFFFEF2F2).copy(alpha = 0.8f), line = Color(0xFFFFC9C9), text = Color(0xFF3A4643))
private val ErrorInDark =
    ErrorLook(ground = Color(0xFF460809).copy(alpha = 0.2f), line = Color(0xFF82181A).copy(alpha = 0.6f), text = Color(0xFFC7D1CE))

/** The web's page for what this phone doesn't have yet while AI Multi can't be reached. */
@Composable
internal fun OfflineCard(onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .background(colors.surface, shape)
            .border(1.dp, colors.line, shape)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(29.dp),
    ) {
        Text(
            text = "You’re offline",
            style = MultiTheme.typography.itemTitle.copy(fontWeight = FontWeight(700), letterSpacing = 0.em),
            color = colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = "This page hasn’t been saved on this device yet. Pages you’ve opened before are still available. " +
                "Reconnect to load this one.",
            style = MultiTheme.typography.body.copy(fontSize = 16.sp, lineHeight = 24.sp),
            color = colors.muted,
            modifier = Modifier.padding(top = 8.dp),
        )
        // Not a MultiButton: on this page of its own, the web's has larger words.
        Box(
            Modifier
                .padding(top = 20.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.accent)
                .clickable(role = Role.Button, onClick = onRetry)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            val words = MultiTheme.typography.body.copy(fontSize = 16.sp, lineHeight = 19.sp, fontWeight = FontWeight(600))
            Text(text = "Try again", style = words, color = colors.accentInk)
        }
    }
}

/** The web's line over a list that couldn't be read, such as "Could not load events.". All of it tries again. */
@Composable
internal fun CouldNotLoad(text: String, onRetry: () -> Unit, modifier: Modifier = Modifier, isBand: Boolean = false) {
    val colors = MultiTheme.colors
    val shape = RoundedCornerShape(if (isBand) 0.dp else 12.dp)
    val line = colors.danger.copy(alpha = 0.3f)
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.dangerSoft)
            .then(if (isBand) Modifier.bottomLine(line) else Modifier.border(1.dp, line, shape))
            .clickable(role = Role.Button, onClick = onRetry)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .heightIn(min = 48.dp)
            .padding(horizontal = if (isBand) 16.dp else 17.dp, vertical = 12.dp),
    ) {
        Text(
            text = buildAnnotatedString {
                append("$text ")
                withStyle(SpanStyle(fontWeight = FontWeight(600), textDecoration = TextDecoration.Underline)) { append("Try again") }
            },
            style = quiet(),
            color = colors.danger,
        )
    }
}

/** A hairline along the bottom. */
internal fun Modifier.bottomLine(color: Color): Modifier = drawWithCache {
    val width = 1.dp.toPx()
    onDrawWithContent {
        drawContent()
        drawRect(color, topLeft = Offset(0f, size.height - width), size = Size(size.width, width))
    }
}

/**
 * What a page shows while it loads, called [what] by TalkBack. The phone mostly has everything in a moment, so it shows
 * only once that took longer: it would flash otherwise. The [content] gets the pulse that parts of it are [fading] with.
 */
@Composable
internal fun Loading(what: String, modifier: Modifier = Modifier, content: @Composable (pulse: State<Float>) -> Unit) {
    Box(
        modifier.semantics {
            contentDescription = what
            progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
        },
    ) {
        if (rememberTakesLong()) content(rememberPulse())
    }
}

/** Whether what calls this has been there long enough to say that something is loading. */
@Composable
internal fun rememberTakesLong(): Boolean {
    var takesLong by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(LOADING_SHOWS_AFTER_MS)
        takesLong = true
    }
    return takesLong
}

/** The web's `animate-pulse`. With "Remove animations" on, what has it stays as it is. */
@Composable
private fun rememberPulse(): State<Float> = rememberInfiniteTransition(label = "loading").animateFloat(
    initialValue = 1f,
    targetValue = 1f,
    animationSpec = infiniteRepeatable(
        keyframes {
            durationMillis = PULSE_MS
            1f at 0 using PulseEasing
            0.5f at PULSE_MS / 2 using PulseEasing
        },
    ),
    label = "pulse",
)

/** As strong as the [pulse] of what loads. */
internal fun Modifier.fading(pulse: State<Float>): Modifier = graphicsLayer { alpha = pulse.value }

/** Where a list's cards will be: [count] of them, as tall as most of them are. */
@Composable
internal fun LoadingCards(what: String, count: Int, height: Dp, gap: Dp, modifier: Modifier = Modifier, corners: Dp = 12.dp) {
    val colors = MultiTheme.colors
    val shape = RoundedCornerShape(corners)
    Loading(what, modifier) { pulse ->
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            repeat(count) {
                Box(
                    Modifier
                        .fading(pulse)
                        .fillMaxWidth()
                        .height(height)
                        .background(colors.surface, shape)
                        .border(1.dp, colors.line, shape),
                )
            }
        }
    }
}

/** The web's `PageSkeleton` under the page's title, which the app has at once: where a field, numbers and cards will be. */
@Composable
internal fun PageSkeleton(what: String, modifier: Modifier = Modifier) {
    Loading(what, modifier.fillMaxSize().cutOff(past = LocalAiBarSpace.current)) { pulse ->
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                // As tall as it is, also on a page with less room.
                .wrapContentHeight(Alignment.Top, unbounded = true)
                .padding(horizontal = 16.dp, vertical = 4.dp),
        ) {
            SkeletonCard(Modifier.height(44.dp), hasShadow = false) {}
            SkeletonNumbers(pulse)
            SkeletonCards(pulse)
        }
    }
}

/** Goes on for so much [past] the page's end, where the AI bar is, and no further. */
private fun Modifier.cutOff(past: Dp) = drawWithContent {
    clipRect(bottom = size.height + past.toPx()) { this@drawWithContent.drawContent() }
}

/** A skeleton's three numbers. Home has them, and its cards, where its own will be. */
@Composable
internal fun SkeletonNumbers(pulse: State<Float>) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(3) {
            SkeletonCard(Modifier.weight(1f)) {
                Column(Modifier.padding(horizontal = 13.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Bar(pulse, height = 12.dp, width = 80.dp)
                    Bar(pulse, height = 24.dp, width = 32.dp)
                }
            }
        }
    }
}

/** A skeleton's cards, each with so many lines. */
@Composable
internal fun SkeletonCards(pulse: State<Float>) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        listOf(5, 3, 2, 3, 3).forEach { rows ->
            SkeletonCard {
                Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Bar(pulse, height = 16.dp, width = 96.dp, modifier = Modifier.padding(bottom = 2.dp))
                    repeat(rows) { Bar(pulse, height = 16.dp) }
                }
            }
        }
    }
}

@Composable
private fun SkeletonCard(modifier: Modifier = Modifier, hasShadow: Boolean = true, content: @Composable () -> Unit) {
    val colors = MultiTheme.colors
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier
            .fillMaxWidth()
            .then(if (hasShadow) Modifier.cardShadow(12.dp) else Modifier)
            .background(colors.surface, shape)
            .border(1.dp, colors.line, shape),
    ) { content() }
}

/** A line of text to come, as wide as the place it's in or [width]. */
@Composable
private fun Bar(pulse: State<Float>, height: Dp, modifier: Modifier = Modifier, width: Dp = Dp.Infinity) {
    val colors = MultiTheme.colors
    Box(
        modifier
            .fading(pulse)
            .widthIn(max = width)
            .fillMaxWidth()
            .height(height)
            .background(colors.skeleton, RoundedCornerShape(8.dp)),
    )
}

/** The web's `zinc-200`, and `zinc-800` in dark. */
private val MultiColors.skeleton: Color get() = if (canvas.luminance() < 0.5f) Color(0xFF25302E) else line

/** How long a page may take before it shows that it's loading. */
internal const val LOADING_SHOWS_AFTER_MS = 250L

private const val PULSE_MS = 2_000
private val PulseEasing = CubicBezierEasing(0.4f, 0f, 0.6f, 1f)

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7, heightDp = 900)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, uiMode = Configuration.UI_MODE_NIGHT_YES, heightDp = 900)
@Composable
private fun PageStatesPreview() {
    MultiTheme {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(16.dp)) {
            EmptyCard("No notes yet.", "Capture meeting takeaways, research and ideas.", action = "Write your first note")
            EmptyLine("No goals for this week yet. Two or three is plenty.", Modifier.dashedCard(MultiTheme.colors).padding(horizontal = 17.dp, vertical = 25.dp))
            ErrorCard(onRetry = {})
            OfflineCard(onRetry = {})
            CouldNotLoad("Could not load events.", onRetry = {})
        }
    }
}

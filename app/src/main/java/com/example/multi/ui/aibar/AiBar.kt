package com.example.multi.ui.aibar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.multi.R
import com.example.multi.data.assistant.Availability
import com.example.multi.ui.tasks.LINE_BREAK
import com.example.multi.ui.theme.MultiTheme

/**
 * What the bar does with what is sent, in words.
 *
 * @property label what the bar, the ✦ and the open bar's text box are called, and what TalkBack says for them.
 * @property placeholder what the bar says while nothing is typed.
 */
enum class AiBarWords(val label: String, val placeholder: String) {
    /** The phone makes a task, an event or a note of it by itself (#759). */
    PHONE("Add a task", "Add a task…"),

    /** AI Multi's assistant answers it (#766). */
    ASSISTANT("Ask AI Multi", "Create a task, ask, or create an event"),

    /** Not known yet, for a moment after the app starts. */
    UNKNOWN("Add a task", ""),
    ;

    companion object {
        fun of(assistant: Availability): AiBarWords = when (assistant) {
            Availability.UNKNOWN -> UNKNOWN
            Availability.ON -> ASSISTANT
            Availability.NOT_CONNECTED, Availability.MISSING -> PHONE
        }
    }
}

/**
 * How much of the bottom of the page the AI bar or its ✦ takes, above the
 * tabs (DESIGN.md, rule 3): the page ends that much higher, so the bar never
 * covers its last row or a field. Nothing while the bar is hidden, or while
 * the page's keyboard is up and the bar steps aside.
 */
val LocalAiBarSpace = compositionLocalOf { 0.dp }

/** The room the bar takes where it is: the 56 dp bar 8 dp above the tabs, or the 56 dp ✦ 12 dp above them. */
fun AiBarPlace.space(): Dp = when (this) {
    AiBarPlace.BAR -> 72.dp
    AiBarPlace.BUTTON -> 76.dp
    AiBarPlace.HIDDEN -> 0.dp
}

/**
 * The AI bar where it rests above the tabs (#759): the bar with what is typed
 * in it, or the ✦ button, as the person put it. A tap opens it.
 *
 * @param microphone what the round button of an empty bar is (#899), or null on a phone that can't turn speech into text.
 */
@Composable
fun AiBarDock(
    place: AiBarPlace,
    text: String,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    words: AiBarWords = AiBarWords.PHONE,
    microphone: AiBarMicrophone? = null,
) {
    when (place) {
        AiBarPlace.BAR -> RestingBar(text, words, microphone, onOpen, modifier.fillMaxWidth())
        AiBarPlace.BUTTON ->
            Box(modifier.fillMaxWidth(), contentAlignment = Alignment.BottomEnd) { SparkButton(words.label, onOpen) }
        AiBarPlace.HIDDEN -> Unit
    }
}

/**
 * The bar: ✦, the text kept in it on one line or the placeholder, and the
 * round button: the [microphone] while it's empty, and Send, lit up, once
 * there is text.
 */
@Composable
private fun RestingBar(text: String, words: AiBarWords, microphone: AiBarMicrophone?, onOpen: () -> Unit, modifier: Modifier) {
    val colors = MultiTheme.colors
    val shape = RoundedCornerShape(28.dp)
    val shown = text.replace(LINE_BREAK, ' ').trim()
    val speaks = microphone != null && shown.isEmpty()
    val place = remember { PlaceOnScreen() }
    Box(contentAlignment = Alignment.CenterEnd, modifier = modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .keepsPlace(place)
                .shadow(6.dp, shape)
                .clip(shape)
                .background(colors.raised)
                .border(1.dp, colors.line, shape)
                .clickable(role = Role.Button, onClick = onOpen)
                .semantics { contentDescription = if (shown.isEmpty()) words.label else "${words.label}: $shown" }
                .padding(start = 17.dp, end = 6.dp)
                .clearAndSetSemantics {},
        ) {
            Spark(22.dp)
            Text(
                text = shown.ifEmpty { words.placeholder },
                style = MultiTheme.typography.body,
                color = if (shown.isEmpty()) colors.muted else colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (speaks) Spacer(Modifier.size(44.dp)) else SendCircle(ready = shown.isNotEmpty())
        }
        // Over the bar rather than in it: it's a button of its own, for a finger and for TalkBack.
        if (microphone != null && speaks) MicrophoneCircle(onClick = { microphone.speakInto(place) }, Modifier.padding(end = 4.dp))
    }
}

/** The bar minimized: a 56 dp ✦ at the bottom right. */
@Composable
private fun SparkButton(label: String, onOpen: () -> Unit) {
    val colors = MultiTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .padding(end = 12.dp, bottom = 12.dp)
            .size(56.dp)
            .shadow(6.dp, CircleShape)
            .clip(CircleShape)
            .background(colors.raised)
            .border(1.dp, colors.line, CircleShape)
            .clickable(role = Role.Button, onClick = onOpen)
            .semantics { contentDescription = label },
    ) {
        Spark(26.dp)
    }
}

/**
 * Send: a 44 dp circle with an arrow, filled with AI Multi's gradient once
 * there is text to send. In the resting bar it only shows that; in the open
 * bar it's the button, with [onClick], which TalkBack calls [label].
 */
@Composable
internal fun SendCircle(ready: Boolean, modifier: Modifier = Modifier, label: String = "Send", onClick: (() -> Unit)? = null) {
    val colors = MultiTheme.colors
    val fill = if (ready) {
        Modifier.background(Brush.linearGradient(listOf(colors.aiFrom, colors.aiTo)), CircleShape)
    } else {
        Modifier.background(colors.sunken, CircleShape)
    }
    val button = if (onClick == null) Modifier else Modifier.roundButton(label, enabled = ready, onClick = onClick)
    Box(contentAlignment = Alignment.Center, modifier = modifier.then(button).size(44.dp).then(fill)) {
        Icon(
            painterResource(R.drawable.ic_arrow_up),
            contentDescription = null,
            tint = if (ready) colors.accentInk else colors.muted,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** A round button that TalkBack calls [label], at least 48 dp for a finger. */
internal fun Modifier.roundButton(label: String, enabled: Boolean = true, onClick: () -> Unit): Modifier =
    minimumInteractiveComponentSize()
        .clip(CircleShape)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }

/** AI Multi's spark, ✦: a large four-pointed star in `accent` and a small one in `aiSpark`. It says nothing to TalkBack. */
@Composable
fun Spark(size: Dp, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    val paths = remember { SPARK_PATHS.map { PathParser().parsePathString(it).toPath() } }
    Canvas(modifier.size(size)) {
        scale(this.size.minDimension / SPARK_VIEWPORT, pivot = Offset.Zero) {
            drawPath(paths[0], colors.accent)
            drawPath(paths[1], colors.aiSpark)
        }
    }
}

/** The spark's paths, as AI Multi draws it on a 24 × 24 grid. */
private val SPARK_PATHS = listOf(
    "M10.5 4.5C11.2 10.1 12.9 11.8 18.5 12.5C12.9 13.2 11.2 14.9 10.5 20.5C9.8 14.9 8.1 13.2 2.5 12.5C8.1 11.8 9.8 10.1 10.5 4.5Z",
    "M19 2.5C19.3 4.4 19.6 4.7 21.5 5C19.6 5.3 19.3 5.6 19 7.5C18.7 5.6 18.4 5.3 16.5 5C18.4 4.7 18.7 4.4 19 2.5Z",
)

private const val SPARK_VIEWPORT = 24f

@Preview(showBackground = true)
@Composable
private fun AiBarDockPreview() {
    MultiTheme {
        Column {
            AiBarDock(AiBarPlace.BAR, "", onOpen = {})
            AiBarDock(AiBarPlace.BAR, "", onOpen = {}, words = AiBarWords.ASSISTANT, microphone = AiBarMicrophone {})
            AiBarDock(AiBarPlace.BAR, "Buy flowers for Lisa's birthday", onOpen = {})
            AiBarDock(AiBarPlace.BUTTON, "", onOpen = {})
        }
    }
}

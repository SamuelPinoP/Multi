package com.example.multi.ui.aibar

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.multi.R
import com.example.multi.ui.components.FullScreen
import com.example.multi.ui.theme.MultiMotion
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.voice.DICTATION_REASON
import com.example.multi.ui.voice.DictationResults
import com.example.multi.ui.voice.DictationState
import com.example.multi.ui.voice.DictationViewModel
import com.example.multi.ui.voice.SoundWave
import com.example.multi.ui.voice.rememberMicrophoneAccess
import com.example.multi.ui.voice.stillChanging

/**
 * The AI bar's microphone (#899). While there's nothing to send, it's the
 * round button of the resting bar, of the open bar's box and of the AI page's,
 * one microphone for all of them: what is said goes into the bar's one text.
 */
@Stable
class AiBarMicrophone internal constructor(private val listen: () -> Unit) {
    private var tapped by mutableStateOf<PlaceOnScreen?>(null)

    /** Where the bar or the box is whose microphone was tapped last: the listening panel covers it. */
    internal val box: Rect? get() = tapped?.bounds

    /** Starts to listen, for the bar or the box at [place]. */
    internal fun speakInto(place: PlaceOnScreen) {
        tapped = place
        listen()
    }
}

/** The microphone that starts [dictation], which asks for Android's permission first. Null on a phone that can't turn speech into text. */
@Composable
fun rememberAiBarMicrophone(dictation: DictationViewModel): AiBarMicrophone? {
    if (!dictation.available) return null
    val listen by rememberUpdatedState(rememberMicrophoneAccess(DICTATION_REASON) { dictation.toggle() })
    return remember { AiBarMicrophone { listen() } }
}

/** Where something is on the screen, in pixels, also while it moves, as the open bar's box does when the keyboard closes. */
@Stable
internal class PlaceOnScreen {
    var bounds by mutableStateOf<Rect?>(null)
}

/** Tells [place] where this is. */
internal fun Modifier.keepsPlace(place: PlaceOnScreen): Modifier =
    onGloballyPositioned { place.bounds = Rect(it.positionOnScreen(), it.size.toSize()) }

/** The microphone: a 44 dp `accent-soft` circle where Send comes once there's text. TalkBack calls it "Speak". */
@Composable
internal fun MicrophoneCircle(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .roundButton("Speak", onClick = onClick)
            .size(44.dp)
            .background(colors.accentSoft, CircleShape),
    ) {
        Icon(painterResource(R.drawable.ic_mic), contentDescription = null, tint = colors.accent, modifier = Modifier.size(21.dp))
    }
}

/**
 * What the AI bar shows while its microphone is on: the listening panel, over
 * the bar or the box that was tapped, with the page dimmed behind it. Once the
 * person stops it or pauses, what was said goes to [onHeard]; when there's
 * nothing, [onProblem] says why. Cancel and Back drop it. A tap beside the
 * panel does nothing, so that no words are lost by accident.
 *
 * Voice note hands over the words so far, to go on with them as a voice note
 * (#905). [voiceNote] is asked when the panel opens for what takes them; when
 * there's none, as while another one records, the panel has no such button.
 *
 * TalkBack says "Listening" once the microphone is on, then starts at Stop, so
 * a double tap stops, and says "Stopped" once it's off. It doesn't say the
 * words, so it doesn't talk over the person.
 */
@Composable
internal fun AiBarListening(
    microphone: AiBarMicrophone,
    dictation: DictationViewModel,
    onHeard: (String) -> Unit,
    onProblem: (String) -> Unit,
    voiceNote: () -> ((String) -> Unit)? = { null },
) {
    val view = LocalView.current
    val state by dictation.state.collectAsStateWithLifecycle()
    DictationResults(dictation, onHeard)
    (state as? DictationState.Error)?.let { error ->
        LaunchedEffect(error) {
            onProblem(error.message)
            dictation.dismissError()
        }
    }
    val isOn = (state as? DictationState.Listening)?.ready == true
    var wasOn by remember { mutableStateOf(false) }
    LaunchedEffect(isOn) {
        if (wasOn && !isOn) view.announceForAccessibility("Stopped")
        wasOn = isOn
    }

    val listening = state as? DictationState.Listening ?: return
    val onVoiceNote = remember { voiceNote() }
    FullScreen(onClose = dictation::cancel, isSeeThrough = true) {
        OverThePage(microphone.box) { modifier ->
            ListeningCard(
                state = listening,
                level = dictation.level.collectAsStateWithLifecycle(),
                onCancel = dictation::cancel,
                onStop = dictation::stop,
                onVoiceNote = onVoiceNote?.let { goOn ->
                    {
                        dictation.cancel()
                        goOn(listening.words)
                    }
                },
                modifier = modifier,
            )
        }
    }
}

/**
 * The page, a little dimmed, with [content] over [box]: as wide as it, and
 * ending where it ends. When Android made the activity again meanwhile, as when
 * the phone goes dark, it's where the bar rests.
 */
@Composable
private fun OverThePage(box: Rect?, content: @Composable (Modifier) -> Unit) {
    val scrim = MultiTheme.colors.scrim
    val screen = remember { PlaceOnScreen() }
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(MultiMotion.DurationFast)) }
    Box(
        Modifier
            .fillMaxSize()
            .keepsPlace(screen)
            .graphicsLayer { alpha = shown.value }
            // Lighter than behind a sheet: the page stays the one the person is on.
            .background(scrim.copy(alpha = scrim.alpha * 0.55f)),
    ) {
        val all = screen.bounds ?: return@Box
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 8.dp
        val place = if (box == null) {
            val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            Modifier.padding(start = 12.dp, top = top, end = 12.dp, bottom = bottom + 69.dp) // 8 dp above the tabs.
        } else {
            with(LocalDensity.current) {
                Modifier.absolutePadding(
                    left = (box.left - all.left).toDp().coerceAtLeast(0.dp),
                    top = top,
                    right = (all.right - box.right).toDp().coerceAtLeast(0.dp),
                    bottom = (all.bottom - box.bottom).toDp().coerceAtLeast(0.dp),
                )
            }
        }
        content(place.align(Alignment.BottomCenter))
    }
}

/**
 * The listening panel: "Listening" and how loud the person speaks, the words
 * so far, Cancel, Voice note, and the round button that stops.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ListeningCard(
    state: DictationState.Listening,
    level: State<Float>,
    onCancel: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    onVoiceNote: (() -> Unit)? = null,
) {
    val colors = MultiTheme.colors
    val shape = RoundedCornerShape(28.dp)
    val doing = if (state.ready) "Listening" else "Starting…"
    Column(
        modifier
            .semantics {
                paneTitle = doing // TalkBack says it when the panel opens, and again when it changes.
                isTraversalGroup = true
            }
            .fillMaxWidth()
            .shadow(6.dp, shape)
            .clip(shape)
            .background(colors.raised)
            .border(1.dp, colors.accent.copy(alpha = 0.45f).compositeOver(colors.line), shape)
            .padding(start = 19.dp, top = 15.dp, end = 15.dp, bottom = 13.dp),
    ) {
        val tone = if (state.ready) colors.accent else colors.muted
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(painterResource(R.drawable.ic_mic), contentDescription = null, tint = tone, modifier = Modifier.size(18.dp))
            Text(
                text = doing,
                style = MultiTheme.typography.secondary.copy(fontWeight = FontWeight(600)),
                color = tone,
                modifier = Modifier.weight(1f),
            )
            SoundWave(level, tone, BARS)
        }
        Words(
            state,
            Modifier
                .weight(1f, fill = false)
                .padding(top = 8.dp, end = 4.dp, bottom = 12.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            // With a big font the two go on two lines, rather than cut a word.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
            ) {
                QuietButton("Cancel", onCancel)
                if (onVoiceNote != null) QuietButton("Voice note", onVoiceNote, icon = R.drawable.ic_audio_lines)
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .semantics { traversalIndex = -1f }
                    .roundButton("Stop", onClick = onStop)
                    .size(44.dp)
                    .background(colors.danger, CircleShape),
            ) {
                Icon(painterResource(R.drawable.ic_square), contentDescription = null, tint = colors.dangerInk, modifier = Modifier.size(17.dp))
            }
        }
    }
}

/** One of the panel's quiet buttons, 44 dp high, with an [icon] before its [label] if it has one. */
@Composable
private fun QuietButton(label: String, onClick: () -> Unit, icon: Int? = null) {
    val colors = MultiTheme.colors
    OutlinedButton(
        onClick = onClick,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, colors.line),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = colors.surface, contentColor = colors.ink),
        contentPadding = PaddingValues(horizontal = 14.dp),
        modifier = Modifier.heightIn(min = 44.dp),
    ) {
        if (icon != null) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(label)
    }
}

/** The words so far, on up to six lines, the latest ones in sight. The ones that may still change are `muted`, and end in "…". */
@Composable
private fun Words(state: DictationState.Listening, modifier: Modifier) {
    val colors = MultiTheme.colors
    val style = MultiTheme.typography.body.copy(fontSize = 17.sp, lineHeight = 25.sp)
    if (state.words.isEmpty()) {
        Text("Your words show here as you speak.", style = style, color = colors.muted, modifier = modifier)
        return
    }
    Text(
        text = buildAnnotatedString {
            append(state.words.take(state.settled))
            if (state.settled < state.words.length) {
                withStyle(SpanStyle(color = colors.muted)) { append(stillChanging(state.words.drop(state.settled))) }
            }
        },
        style = style,
        color = colors.ink,
        modifier = modifier
            .heightIn(max = with(LocalDensity.current) { style.lineHeight.toDp() * 6 }) // Whole lines, however big the phone's text is.
            .verticalScroll(rememberScrollState(), reverseScrolling = true),
    )
}

/** How many bars show the sound level. */
private const val BARS = 14

@Preview(showBackground = true)
@Composable
private fun ListeningCardPreview() {
    val level = remember { mutableFloatStateOf(1f) }
    MultiTheme {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ListeningCard(DictationState.Listening(), level, onCancel = {}, onStop = {})
            ListeningCard(
                state = DictationState.Listening("Dentist Thursday at three, and add it to", ready = true, settled = 26),
                level = level,
                onCancel = {},
                onStop = {},
                onVoiceNote = {},
            )
        }
    }
}

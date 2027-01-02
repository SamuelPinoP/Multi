package com.example.multi

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.multi.data.AudioNoteState
import com.example.multi.data.RecordingMode
import com.example.multi.data.RecordingPause
import com.example.multi.data.joinWords
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.components.DeleteForeverDialog
import com.example.multi.ui.components.FloatingMessages
import com.example.multi.ui.components.Messages
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.notes.AudioNoteViewModel
import com.example.multi.ui.notes.audioNoteProblem
import com.example.multi.ui.notes.wordsStoppedMessage
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.voice.MicrophoneReason
import com.example.multi.ui.voice.SoundWave
import com.example.multi.ui.voice.rememberMicrophoneAccess
import com.example.multi.ui.voice.stillChanging
import com.example.multi.util.formatDuration
import com.example.multi.util.spokenDuration

/**
 * The recording page (#737, #905): a voice note records, with the time, how
 * loud the person speaks and, on Android 13 and later, the words as they're
 * said. Stop and save opens its note, with the sound in it. Older phones
 * choose between the sound and the words first, and then tap Record.
 *
 * The recording goes on with the screen off or the page closed, and its
 * notification brings the page back.
 *
 * @param screen what was said before to the AI bar, and the note that gets the recording, if there's one already.
 */
@Composable
fun AudioNoteDestination(screen: Screen.AudioNote, navigator: Navigator, messages: Messages) {
    val context = LocalContext.current
    val viewModel: AudioNoteViewModel = viewModel(
        factory = AudioNoteViewModel.factory(
            recorder = ServiceLocator.provideAudioNoteRecorder(context),
            preferences = ServiceLocator.provideAudioNotePreferences(context),
            before = screen.said,
            noteId = screen.noteId,
        ),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val elapsed by viewModel.elapsed.collectAsStateWithLifecycle()
    val mode by viewModel.mode.collectAsStateWithLifecycle()
    (state as? AudioNoteState.Saved)?.let { saved ->
        LaunchedEffect(saved) {
            // The note that was there already is right below.
            if (saved.note.id == screen.noteId) navigator.back() else navigator.replaceWith(Screen.Note(saved.note.id))
            viewModel.acknowledge()
        }
    }
    SegmentPage(title = "Voice note", onBack = navigator::back, titleAtStart = true) {
        AudioNotePage(
            state = state,
            elapsed = elapsed,
            level = viewModel.level.collectAsStateWithLifecycle(),
            mode = mode,
            modes = viewModel.modes,
            before = screen.said,
            onChoose = { viewModel.choose(it) },
            onRecord = { viewModel.record() },
            onPause = { viewModel.pause() },
            onResume = { viewModel.resume() },
            onStop = { viewModel.stop() },
            onDiscard = {
                viewModel.discard()
                navigator.back()
            },
            aboveButtons = { FloatingMessages(messages) },
        )
    }
}

/**
 * The recording page's content: the voice note that records or is saved, or Record, with the choice of older phones over it.
 *
 * @param aboveButtons the shell's messages, which show above the buttons of a voice note that records.
 */
@Composable
internal fun AudioNotePage(
    state: AudioNoteState,
    elapsed: Long,
    level: State<Float>,
    mode: RecordingMode?,
    modes: List<RecordingMode>,
    before: String,
    onChoose: (RecordingMode) -> Unit,
    onRecord: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onDiscard: () -> Unit,
    aboveButtons: @Composable () -> Unit = {},
) {
    val recording = state as? AudioNoteState.Recording
    if (recording == null && state !is AudioNoteState.Saving) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                ReadyToRecord((state as? AudioNoteState.Failed)?.let(::audioNoteProblem), mode, modes, before, onChoose, onRecord)
            }
            aboveButtons()
        }
        return
    }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    val sound: @Composable () -> Unit = {
        Status(state)
        Time(elapsed)
        SoundWave(level, MultiTheme.colors.accent, BARS, Modifier.padding(top = 14.dp))
    }
    val words: @Composable (Modifier) -> Unit = { modifier -> SpokenWords(state, modifier) }
    val buttons: @Composable (Modifier) -> Unit = { modifier ->
        RecordingButtons(
            recording = recording,
            onDiscard = { if (recording != null && recording.isWorthAsking(elapsed)) confirmDiscard = true else onDiscard() },
            onStop = onStop,
            onPause = onPause,
            onResume = onResume,
            modifier = modifier,
        )
    }
    // The design's distance to the bottom of the screen, where Android's own bar takes a part of it.
    val bottom = (56.dp - WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()).coerceAtLeast(16.dp)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth > maxHeight && maxHeight < LOW_PAGE) {
            // A low window, as with two apps on the screen: the words go beside the rest, which leaves them no room below.
            Row(Modifier.fillMaxSize()) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 16.dp),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) { sound() }
                    buttons(Modifier.padding(top = 20.dp))
                }
                words(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(start = 8.dp, end = 24.dp, bottom = 16.dp),
                )
            }
            // Over the words: a window that is wider than high has them on that side.
            Box(Modifier.align(Alignment.BottomCenter)) { aboveButtons() }
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 26.dp, bottom = bottom),
            ) {
                sound()
                words(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(start = 24.dp, top = 26.dp, end = 24.dp, bottom = 16.dp),
                )
                aboveButtons()
                buttons(Modifier)
            }
        }
    }

    if (confirmDiscard && recording != null) {
        DiscardDialog(
            keepsSound = recording.mode != RecordingMode.TEXT,
            onDiscard = {
                confirmDiscard = false
                onDiscard()
            },
            onKeep = { confirmDiscard = false },
        )
    }
}

/** Whether Discard asks first: there's more than a few seconds, or what was said to the AI bar would go too. */
private fun AudioNoteState.Recording.isWorthAsking(elapsed: Long): Boolean = elapsed >= A_FEW_SECONDS_MS || before.isNotEmpty()

/**
 * Before a recording: Record, under the switch between Sound and Words on a
 * phone that can't do both, or under what went wrong with the last one.
 */
@Composable
private fun ReadyToRecord(
    problem: String?,
    mode: RecordingMode?,
    modes: List<RecordingMode>,
    before: String,
    onChoose: (RecordingMode) -> Unit,
    onRecord: () -> Unit,
) {
    val colors = MultiTheme.colors
    val record = rememberMicrophoneAccess(microphoneReason(mode)) { onRecord() }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, top = 16.dp, end = 20.dp, bottom = 24.dp),
    ) {
        if (modes.size > 1 && mode != null) SoundOrWords(modes, mode, onChoose)
        Text(
            text = modeExplanation(mode, modes),
            style = MultiTheme.typography.body,
            color = colors.muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 16.dp, bottom = 18.dp),
        )
        RoundButton(
            label = "Record",
            icon = R.drawable.ic_mic,
            iconSize = 30.dp,
            isMain = true,
            enabled = mode != null,
            onClick = record,
        )
        if (problem != null) Problem(problem, Modifier.padding(top = 24.dp))
        if (before.isNotBlank()) {
            Text(
                text = before,
                style = wordsStyle(),
                color = colors.ink,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 26.dp),
            )
        }
    }
}

/** The design's switch for a phone that can't keep the sound and write the words at once. TalkBack reads each as a tab. */
@Composable
private fun SoundOrWords(modes: List<RecordingMode>, selected: RecordingMode, onSelect: (RecordingMode) -> Unit) {
    val colors = MultiTheme.colors
    val shape = RoundedCornerShape(11.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .background(colors.sunken, RoundedCornerShape(14.dp))
            .padding(4.dp)
            .selectableGroup(),
    ) {
        modes.forEach { mode ->
            val isSelected = mode == selected
            val tone = if (isSelected) colors.ink else colors.muted
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .heightIn(min = 44.dp)
                    .clip(shape)
                    .then(if (isSelected) Modifier.background(colors.surface).border(1.dp, colors.line, shape) else Modifier)
                    .selectable(selected = isSelected, role = Role.Tab, onClick = { onSelect(mode) })
                    .padding(horizontal = 8.dp),
            ) {
                val icon = if (mode == RecordingMode.TEXT) R.drawable.ic_align_left else R.drawable.ic_audio_lines
                Icon(painterResource(icon), contentDescription = null, tint = tone, modifier = Modifier.size(18.dp))
                Text(
                    text = if (mode == RecordingMode.TEXT) "Words" else "Sound",
                    style = MultiTheme.typography.body.copy(fontWeight = FontWeight(if (isSelected) 650 else 550)),
                    color = tone,
                )
            }
        }
    }
}

/** "Recording" or "Listening" in `danger` after a dot while the microphone is on; otherwise, in `muted`, why it isn't. */
@Composable
private fun Status(state: AudioNoteState) {
    val colors = MultiTheme.colors
    val recording = state as? AudioNoteState.Recording
    val isOn = recording?.runningSince != null
    val text = when {
        recording == null -> "Saving…"
        recording.pause == RecordingPause.PERSON -> "Paused"
        recording.pause == RecordingPause.MICROPHONE_TAKEN -> "Waiting for the microphone"
        !isOn -> "Starting…"
        recording.mode == RecordingMode.TEXT -> "Listening"
        else -> "Recording"
    }
    val tone = if (isOn) colors.danger else colors.muted
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) {
        if (isOn) Box(Modifier.size(10.dp).background(tone, CircleShape))
        Text(text, style = MultiTheme.typography.cardTitle.copy(fontSize = 14.sp, lineHeight = 22.sp), color = tone)
    }
}

@Composable
private fun Time(elapsed: Long) {
    val line = 56.sp
    Text(
        text = formatDuration(elapsed),
        style = MultiTheme.typography.stat.copy(fontSize = 48.sp, lineHeight = line, letterSpacing = (-0.02).em),
        color = MultiTheme.colors.ink,
        modifier = Modifier
            .padding(top = 6.dp)
            // Compose makes a line at least as tall as the font asks, 62 here, and what's under it would sit lower than on the web.
            .height(with(LocalDensity.current) { line.toDp() })
            .wrapContentHeight(unbounded = true)
            .semantics { contentDescription = spokenDuration(elapsed) },
    )
}

/**
 * The words so far, the latest ones in sight, with the ones that may still
 * change in `muted` and "…" after them; or that they aren't written, and why.
 * TalkBack reads them only when asked, so it doesn't talk over the person.
 */
@Composable
private fun SpokenWords(state: AudioNoteState, modifier: Modifier) {
    val colors = MultiTheme.colors
    val recording = state as? AudioNoteState.Recording
    val mode = recording?.mode ?: (state as? AudioNoteState.Saving)?.mode
    val settled = if (recording != null) joinWords(recording.before, recording.said) else (state as? AudioNoteState.Saving)?.transcript.orEmpty()
    val changing = recording?.changing.orEmpty()
    val scroll = rememberScrollState()
    LaunchedEffect(scroll) {
        snapshotFlow { scroll.maxValue }.collect { scroll.animateScrollTo(it) }
    }
    Column(modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (recording?.pause == RecordingPause.MICROPHONE_TAKEN) {
            Hint("A call or another app is using the microphone. The recording goes on once it’s free.", isNews = true)
        }
        if (settled.isNotEmpty() || changing.isNotEmpty()) {
            Text(
                text = buildAnnotatedString {
                    append(settled)
                    if (changing.isNotEmpty()) {
                        withStyle(SpanStyle(color = colors.muted)) { append((if (settled.isEmpty()) "" else " ") + stillChanging(changing)) }
                    }
                },
                style = wordsStyle(),
                color = colors.ink,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        when {
            mode == RecordingMode.AUDIO -> Hint("The words aren’t written.")
            recording?.wordsStopped != null -> Hint(wordsStoppedMessage(recording.wordsStopped), isNews = true)
            settled.isEmpty() && changing.isEmpty() -> Hint("Your words show here as you speak.")
        }
    }
}

/** A line in the middle of the words' place. When it [isNews], TalkBack reads it as it appears. */
@Composable
private fun Hint(text: String, isNews: Boolean = false) = Text(
    text = text,
    style = MultiTheme.typography.body.copy(fontSize = 16.sp, lineHeight = 24.sp),
    color = MultiTheme.colors.muted,
    textAlign = TextAlign.Center,
    modifier = Modifier
        .fillMaxWidth()
        .then(if (isNews) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier),
)

@Composable
private fun wordsStyle() = MultiTheme.typography.body.copy(fontSize = 18.sp, lineHeight = 28.sp)

/** Discard, Stop and save, and Pause or Resume. Without a [recording], as while it's saved, none can be tapped. */
@Composable
private fun RecordingButtons(
    recording: AudioNoteState.Recording?,
    onDiscard: () -> Unit,
    onStop: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier.fillMaxWidth()) {
        val isActive = recording != null
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            RoundButton("Discard", R.drawable.ic_trash_2, enabled = isActive, onClick = onDiscard)
        }
        RoundButton(
            label = if (isActive) "Stop and save" else "Saving…",
            icon = R.drawable.ic_square,
            iconSize = 26.dp,
            isMain = true,
            enabled = isActive,
            busy = !isActive,
            onClick = onStop,
        )
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            if (recording?.pause == RecordingPause.PERSON) {
                RoundButton("Resume", R.drawable.ic_mic, onClick = onResume)
            } else {
                RoundButton("Pause", R.drawable.ic_pause, enabled = isActive, onClick = onPause)
            }
        }
    }
}

/** A round button with its [label] under it, which TalkBack reads as the button's name. The main one is bigger, in `accent`. */
@Composable
private fun RoundButton(
    label: String,
    icon: Int,
    onClick: () -> Unit,
    iconSize: Dp = 22.dp,
    isMain: Boolean = false,
    enabled: Boolean = true,
    busy: Boolean = false,
) {
    val colors = MultiTheme.colors
    val content = if (isMain) colors.accentInk else colors.ink
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(if (isMain) 76.dp else 56.dp)
                .alpha(if (enabled || busy) 1f else 0.5f)
                .background(if (isMain) colors.accent else colors.sunken, CircleShape),
        ) {
            if (busy) {
                CircularProgressIndicator(color = content, strokeWidth = 3.dp, modifier = Modifier.size(30.dp))
            } else {
                Icon(painterResource(icon), contentDescription = null, tint = content, modifier = Modifier.size(iconSize))
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(label, style = MultiTheme.typography.secondary, color = colors.muted, textAlign = TextAlign.Center)
    }
}

/** Why there's no note, as the listening panel shows a problem. TalkBack reads it when it appears. */
@Composable
private fun Problem(text: String, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    val shape = RoundedCornerShape(16.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .background(colors.raised, shape)
            .border(1.dp, colors.line, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(28.dp)
                .background(colors.sunken, CircleShape),
        ) {
            Icon(Icons.Outlined.MicOff, contentDescription = null, tint = colors.muted, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(text, style = MultiTheme.typography.body, color = colors.ink)
    }
}

@Composable
private fun DiscardDialog(keepsSound: Boolean, onDiscard: () -> Unit, onKeep: () -> Unit) {
    DeleteForeverDialog(
        title = "Discard this recording?",
        detail = if (keepsSound) "The sound and its words are deleted." else "The words are deleted.",
        confirmText = "Discard",
        cancelText = "Keep recording",
        onConfirm = onDiscard,
        onDismiss = onKeep,
    )
}

private fun modeExplanation(mode: RecordingMode?, modes: List<RecordingMode>): String = when (mode) {
    RecordingMode.AUDIO_AND_TEXT -> "Play it again any time.\nIts words are the note’s text."
    RecordingMode.AUDIO ->
        if (modes.size > 1) "Play it again any time.\nThe words aren’t written." else "Play it again any time.\nThis phone can’t write the words."
    RecordingMode.TEXT -> "Read and correct them any time.\nThe sound isn’t kept."
    null -> "This phone has no microphone."
}

/**
 * What a tap on a "Voice note" button does (#905): [start] runs once the
 * person allows the microphone, or at once on a phone with two ways to make
 * one, whose recording page asks which one before anything records.
 */
@Composable
internal fun rememberVoiceNoteStart(modes: List<RecordingMode>, start: () -> Unit): () -> Unit {
    val access = rememberMicrophoneAccess(microphoneReason(modes.firstOrNull()), start)
    return if (modes.size == 1) access else start
}

/** Why a voice note made in [mode] wants the microphone. */
internal fun microphoneReason(mode: RecordingMode?) = MicrophoneReason(
    title = "Record voice notes",
    text = when (mode) {
        RecordingMode.TEXT -> "AI Multi uses the microphone only while you record, and keeps only what you say, as text."
        RecordingMode.AUDIO -> "AI Multi uses the microphone only while a voice note records."
        else -> "AI Multi uses the microphone only while a voice note records, and what you say becomes its text."
    },
    note = if (mode == RecordingMode.AUDIO) {
        null
    } else {
        "If this phone can't recognize your language by itself, Android's speech service " +
            "may send the audio to Google to turn it into text."
    },
    settings = "AI Multi isn't allowed to use the microphone. To record voice notes, open Settings, " +
        "then Permissions › Microphone, and allow it while using the app.",
)

/** How many bars show the sound level. */
private const val BARS = 34

/** Discard throws away less than this without asking. */
private const val A_FEW_SECONDS_MS = 5_000L

/** A page lower than this, and wider than high, has its words beside the rest. */
private val LOW_PAGE = 480.dp

@Preview(showBackground = true, heightDp = 760)
@Composable
private fun AudioNotePagePreview() {
    val level = remember { mutableFloatStateOf(1f) }
    MultiTheme {
        AudioNotePage(
            state = AudioNoteState.Recording(
                mode = RecordingMode.AUDIO_AND_TEXT,
                runningSince = 0,
                said = "Ask Leo about the apartment near the river, and book the tram tour before Friday.",
                changing = "The museum is closed on",
            ),
            elapsed = 24_000,
            level = level,
            mode = RecordingMode.AUDIO_AND_TEXT,
            modes = listOf(RecordingMode.AUDIO_AND_TEXT),
            before = "",
            onChoose = {}, onRecord = {}, onPause = {}, onResume = {}, onStop = {}, onDiscard = {},
        )
    }
}

package com.example.multi

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.multi.data.AudioNoteState
import com.example.multi.data.RecordingMode
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.components.SegmentedControl
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.notes.AudioNoteViewModel
import com.example.multi.ui.notes.audioNoteProblem
import com.example.multi.ui.notes.wordsStoppedMessage
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.voice.MicrophoneReason
import com.example.multi.ui.voice.rememberMicrophoneAccess
import com.example.multi.util.formatDuration
import com.example.multi.util.spokenDuration

/**
 * Makes an audio note (#737): Record, then Stop to save it or Discard to
 * throw it away. While it records, the page shows the time and, on Android
 * 13 and later, the words as they're said. Older phones choose between
 * keeping the audio and keeping only the words.
 *
 * The recording goes on with the screen off or the page closed, and its
 * notification brings the page back. Once saved, the note opens in the
 * editor, where its words can be changed.
 */
@Composable
fun AudioNoteDestination(navigator: Navigator) {
    val context = LocalContext.current
    val viewModel: AudioNoteViewModel = viewModel(
        factory = AudioNoteViewModel.factory(
            ServiceLocator.provideAudioNoteRecorder(context),
            ServiceLocator.provideAudioNotePreferences(context),
        ),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val elapsed by viewModel.elapsed.collectAsStateWithLifecycle()
    val mode by viewModel.mode.collectAsStateWithLifecycle()
    (state as? AudioNoteState.Saved)?.let { saved ->
        LaunchedEffect(saved) {
            navigator.replaceWith(Screen.Note(saved.note.id))
            viewModel.acknowledge()
        }
    }
    SegmentPage(title = "Audio note", onBack = navigator::back) {
        AudioNotePage(
            state = state,
            elapsed = elapsed,
            mode = mode,
            modes = viewModel.modes,
            onChoose = { viewModel.choose(it) },
            onRecord = { viewModel.record() },
            onStop = { viewModel.stop() },
            onDiscard = {
                viewModel.discard()
                navigator.back()
            },
        )
    }
}

/**
 * The recording page: the time in Geist Mono at the top, the words or what
 * the page does in the middle, and Record, or Discard and Stop, at the bottom.
 */
@Composable
internal fun AudioNotePage(
    state: AudioNoteState,
    elapsed: Long,
    mode: RecordingMode?,
    modes: List<RecordingMode>,
    onChoose: (RecordingMode) -> Unit,
    onRecord: () -> Unit,
    onStop: () -> Unit,
    onDiscard: () -> Unit,
) {
    val colors = MultiTheme.colors
    val spacing = MultiTheme.spacing
    val recording = state as? AudioNoteState.Recording
    val saving = state as? AudioNoteState.Saving
    val active = recording != null || saving != null
    // The way the note on screen is made: the one recording, or the next one.
    val shownMode = recording?.mode ?: saving?.mode ?: mode
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    val record = rememberMicrophoneAccess(microphoneReason(mode)) { onRecord() }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = spacing.gutter, vertical = spacing.lg),
    ) {
        Status(state)
        Text(
            text = formatDuration(elapsed),
            style = MultiTheme.typography.stat.copy(fontSize = 48.sp, lineHeight = 56.sp),
            color = if (active) colors.ink else colors.muted,
            modifier = Modifier.semantics { contentDescription = spokenDuration(elapsed) },
        )
        Spacer(Modifier.height(spacing.lg))

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing.md),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            when {
                active && shownMode == RecordingMode.AUDIO -> Explanation(
                    "Only the audio is kept. This phone can't type what's said while it records.",
                )
                active -> {
                    Transcript(recording?.transcript ?: saving?.transcript.orEmpty())
                    recording?.wordsStopped?.let { Explanation(wordsStoppedMessage(it)) }
                }
                else -> {
                    if (modes.size > 1 && mode != null) {
                        SegmentedControl(
                            options = modes,
                            selected = mode,
                            onSelect = onChoose,
                            label = { modeLabel(it) },
                        )
                    }
                    Explanation(modeExplanation(mode, modes))
                    (state as? AudioNoteState.Failed)?.let { Problem(audioNoteProblem(it)) }
                }
            }
        }

        Spacer(Modifier.height(spacing.lg))
        if (active) {
            Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth()) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    RoundButton(
                        label = "Discard",
                        icon = Icons.Outlined.Delete,
                        size = 56.dp,
                        container = colors.sunken,
                        content = colors.ink,
                        enabled = recording != null,
                        onClick = { confirmDiscard = true },
                    )
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    RoundButton(
                        label = if (saving != null) "Saving…" else "Stop",
                        icon = Icons.Filled.Stop,
                        size = 72.dp,
                        container = colors.accent,
                        content = colors.accentInk,
                        enabled = recording != null,
                        busy = saving != null,
                        onClick = onStop,
                    )
                }
                Spacer(Modifier.weight(1f))
            }
        } else {
            RoundButton(
                label = "Record",
                icon = Icons.Filled.Mic,
                size = 72.dp,
                container = colors.accent,
                content = colors.accentInk,
                enabled = mode != null,
                onClick = record,
            )
        }
        Spacer(Modifier.height(spacing.md))
        Text(
            text = footer(active, shownMode),
            style = MultiTheme.typography.small,
            color = colors.muted,
            textAlign = TextAlign.Center,
        )
    }

    if (confirmDiscard && recording != null) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            containerColor = colors.raised,
            title = { Text("Discard this recording?") },
            text = {
                Text(
                    text = if (recording.mode == RecordingMode.TEXT) "The words are deleted." else "The audio and its words are deleted.",
                    style = MultiTheme.typography.body,
                    color = colors.ink,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    onDiscard()
                }) { Text("Discard", color = colors.danger) }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep recording") } },
        )
    }
}

/** "Recording" or "Listening" with an `accent` dot, "Starting…" or "Saving…"; nothing before Record. */
@Composable
private fun Status(state: AudioNoteState) {
    val colors = MultiTheme.colors
    val text = when (state) {
        is AudioNoteState.Recording -> when {
            state.startedAt == null -> "Starting…"
            state.mode == RecordingMode.TEXT -> "Listening"
            else -> "Recording"
        }
        is AudioNoteState.Saving -> "Saving…"
        else -> null
    }
    val live = state is AudioNoteState.Recording && state.startedAt != null
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MultiTheme.spacing.sm),
        modifier = Modifier
            .heightIn(min = 24.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) {
        if (live) Box(Modifier.size(10.dp).background(colors.accent, CircleShape))
        if (text != null) Text(text, style = MultiTheme.typography.cardTitle, color = if (live) colors.accent else colors.muted)
    }
}

/** The words so far, in a `raised` box that fills the middle and follows the latest ones. TalkBack reads them only when asked. */
@Composable
private fun ColumnScope.Transcript(words: String) {
    val colors = MultiTheme.colors
    val scroll = rememberScrollState()
    LaunchedEffect(scroll) {
        snapshotFlow { scroll.maxValue }.collect { scroll.animateScrollTo(it) }
    }
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .clip(shape)
            .background(colors.raised)
            .border(1.dp, colors.line, shape)
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        if (words.isBlank()) {
            Text("Your words show here as you speak.", style = MultiTheme.typography.body, color = colors.muted)
        } else {
            Text(words, style = MultiTheme.typography.body, color = colors.ink)
        }
    }
}

@Composable
private fun Explanation(text: String) {
    Text(
        text = text,
        style = MultiTheme.typography.secondary,
        color = MultiTheme.colors.muted,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Why there's no note, as the listening panel shows a problem. TalkBack reads it when it appears. */
@Composable
private fun Problem(text: String) {
    val colors = MultiTheme.colors
    val shape = RoundedCornerShape(16.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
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
        Text(text, style = MultiTheme.typography.body, color = colors.ink)
    }
}

/** A round button with its [label] under it, which TalkBack reads as the button's name. */
@Composable
private fun RoundButton(
    label: String,
    icon: ImageVector,
    size: Dp,
    container: Color,
    content: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    busy: Boolean = false,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(MultiTheme.spacing.xs),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(size)
                .alpha(if (enabled || busy) 1f else 0.5f)
                .background(container, CircleShape),
        ) {
            if (busy) {
                CircularProgressIndicator(color = content, strokeWidth = 3.dp, modifier = Modifier.size(size / 2.5f))
            } else {
                Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(size / 2.25f))
            }
        }
        Spacer(Modifier.height(MultiTheme.spacing.sm))
        Text(label, style = MultiTheme.typography.body, color = MultiTheme.colors.ink)
    }
}

private fun modeLabel(mode: RecordingMode): String = when (mode) {
    RecordingMode.AUDIO_AND_TEXT -> "Audio and text"
    RecordingMode.AUDIO -> "Keep audio"
    RecordingMode.TEXT -> "Text only"
}

private fun modeExplanation(mode: RecordingMode?, modes: List<RecordingMode>): String = when (mode) {
    RecordingMode.AUDIO_AND_TEXT -> "Records on this phone, and types what you say as the note's text."
    RecordingMode.AUDIO ->
        if (RecordingMode.TEXT in modes) {
            "Keeps the recording. This phone can't type what's said while it records."
        } else {
            "Keeps the recording. This phone can't type what's said."
        }
    RecordingMode.TEXT -> "Types what you say as the note's text, and keeps no recording."
    null -> "This phone has no microphone."
}

private fun footer(active: Boolean, mode: RecordingMode?): String = when {
    active && mode == RecordingMode.TEXT -> "Stop it here or from the notification."
    active -> "Recording goes on with the screen off. Stop it here or from the notification."
    mode == RecordingMode.TEXT -> "Only the words are kept, as a note."
    else -> "Recordings stay on this phone, out of Google Drive backups."
}

private fun microphoneReason(mode: RecordingMode?) = MicrophoneReason(
    title = "Record audio notes",
    text = when (mode) {
        RecordingMode.TEXT -> "AI Multi uses the microphone only while you record, and keeps only what you say, as text."
        RecordingMode.AUDIO -> "AI Multi uses the microphone only while an audio note records, and the recording stays on this phone."
        else -> "AI Multi uses the microphone only while an audio note records. The recording stays on this phone, " +
            "and what you say becomes its text."
    },
    note = if (mode == RecordingMode.AUDIO) {
        null
    } else {
        "If this phone can't recognize your language by itself, Android's speech service " +
            "may send the audio to Google to turn it into text."
    },
    settings = "AI Multi isn't allowed to use the microphone. To record audio notes, open Settings, " +
        "then Permissions › Microphone, and allow it while using the app.",
)

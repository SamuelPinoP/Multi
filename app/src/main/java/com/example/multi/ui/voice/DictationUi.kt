package com.example.multi.ui.voice

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.multi.ui.theme.MultiTheme
import kotlinx.coroutines.delay

/**
 * The microphone button: a tap starts listening, and while it listens it is a
 * filled `accent` circle that a tap stops. The first time, it says in a line
 * why Multi wants the microphone before Android asks; once Android won't ask
 * any more, it says how to allow it in Settings. TalkBack reads [label],
 * "Speak to type" in the editors, then "Stop listening" while it listens.
 */
@Composable
fun MicrophoneButton(
    dictation: Dictation,
    modifier: Modifier = Modifier,
    tint: Color = MultiTheme.colors.muted,
    label: String = "Speak to type",
) {
    val colors = MultiTheme.colors
    val state by dictation.state.collectAsStateWithLifecycle()
    val listening = state is DictationState.Listening
    val listen = rememberMicrophoneAccess(DICTATION_REASON) { dictation.toggle() }

    IconButton(
        onClick = { if (listening) dictation.toggle() else listen() },
        modifier = modifier.semantics { if (listening) stateDescription = "Listening" },
    ) {
        if (listening) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .background(colors.accent, CircleShape),
            ) {
                Icon(Icons.Filled.Mic, contentDescription = "Stop listening", tint = colors.accentInk, modifier = Modifier.size(20.dp))
            }
        } else {
            Icon(Icons.Outlined.Mic, contentDescription = label, tint = tint)
        }
    }
}

/**
 * What Multi says about the microphone: in [title] and [text], with an
 * optional [note], why it wants it, before Android asks; and in [settings],
 * how to allow it once Android won't ask any more.
 */
data class MicrophoneReason(val title: String, val text: String, val note: String? = null, val settings: String)

/** Why the microphone button wants the microphone (#736). */
private val DICTATION_REASON = MicrophoneReason(
    title = "Speak to type",
    text = "AI Multi listens only while the microphone button is on, and types what you say.",
    note = "If this phone can't recognize your language by itself, Android's speech service " +
        "may send the audio to Google to turn it into text.",
    settings = "AI Multi isn't allowed to use the microphone. To speak notes and tasks, open Settings, " +
        "then Permissions › Microphone, and allow it while using the app.",
)

/**
 * Asks for the microphone the way Multi always does: a tap says why, from
 * [reason], before Android asks; once Android won't ask any more, it says how
 * to allow it in Settings. Returns what a tap calls: [onAllowed] runs at once
 * when the microphone is allowed, or once Android allows it.
 */
@Composable
fun rememberMicrophoneAccess(reason: MicrophoneReason, onAllowed: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val allowed by rememberUpdatedState(onAllowed)
    // Whether Android was asked from this screen, so a "no" it gives without asking means Settings.
    var asked by rememberSaveable { mutableStateOf(false) }
    var dialog by rememberSaveable { mutableStateOf<MicrophoneStep?>(null) }

    fun take(step: MicrophoneStep?) {
        when (step) {
            MicrophoneStep.LISTEN -> allowed()
            MicrophoneStep.REASON, MicrophoneStep.SETTINGS -> dialog = step
            null -> Unit
        }
    }

    val askAndroid = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        asked = true
        take(microphoneAnswerStep(granted, context.canAskForMicrophone()))
    }

    when (dialog) {
        MicrophoneStep.REASON -> MicrophoneDialog(
            title = reason.title,
            text = reason.text,
            note = reason.note,
            confirm = "Continue",
            onConfirm = {
                dialog = null
                askAndroid.launch(Manifest.permission.RECORD_AUDIO)
            },
            onDismiss = { dialog = null },
        )
        MicrophoneStep.SETTINGS -> MicrophoneDialog(
            title = "Allow the microphone",
            text = reason.settings,
            confirm = "Open settings",
            onConfirm = {
                dialog = null
                context.openAppSettings()
            },
            onDismiss = { dialog = null },
        )
        else -> Unit
    }
    return { take(microphoneStep(context.hasMicrophonePermission(), context.canAskForMicrophone(), asked)) }
}

/**
 * The listening panel: while the microphone is on, a `raised` box with the
 * words recognized so far, the latest ones when they're many, or "Listening…"
 * before any; and for a few seconds after listening fails, what went wrong.
 * TalkBack says "Listening" when the microphone turns on and reads the
 * problem, but not the words, so it doesn't talk over the person.
 */
@Composable
fun ListeningPanel(dictation: Dictation, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    val view = LocalView.current
    val state by dictation.state.collectAsStateWithLifecycle()

    val ready = (state as? DictationState.Listening)?.ready == true
    LaunchedEffect(ready) {
        if (ready) view.announceForAccessibility("Listening")
    }
    (state as? DictationState.Error)?.let { error ->
        LaunchedEffect(error) {
            view.announceForAccessibility(error.message)
            delay(ERROR_SHOWN_MS)
            dictation.dismissError()
        }
    }

    val shown = state
    if (shown !is DictationState.Listening && shown !is DictationState.Error) return
    val failed = shown is DictationState.Error
    val shape = RoundedCornerShape(16.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .background(colors.raised, shape)
            .border(1.dp, colors.line, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(28.dp)
                .background(if (failed) colors.sunken else colors.accent, CircleShape),
        ) {
            Icon(
                imageVector = if (failed) Icons.Outlined.MicOff else Icons.Filled.Mic,
                contentDescription = null,
                tint = if (failed) colors.muted else colors.accentInk,
                modifier = Modifier.size(16.dp),
            )
        }
        when (shown) {
            is DictationState.Error -> Text(shown.message, style = MultiTheme.typography.body, color = colors.ink)
            is DictationState.Listening ->
                if (shown.words.isEmpty()) {
                    Text("Listening…", style = MultiTheme.typography.body, color = colors.muted)
                } else {
                    Text(latestWords(shown.words), style = MultiTheme.typography.body, color = colors.ink)
                }
            else -> Unit
        }
    }
}

/** Puts each text heard in with [insert], once, then tells [dictation] it's in. */
@Composable
fun DictationResults(dictation: Dictation, insert: (String) -> Unit) {
    val state by dictation.state.collectAsStateWithLifecycle()
    val currentInsert by rememberUpdatedState(insert)
    val result = state as? DictationState.Result ?: return
    LaunchedEffect(result) {
        currentInsert(result.text)
        dictation.consumeResult()
    }
}

/** A dialog about the microphone: a [title], a line of [text], an optional [note], and Not now and [confirm]. */
@Composable
private fun MicrophoneDialog(
    title: String,
    text: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    note: String? = null,
) {
    val colors = MultiTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.raised,
        icon = { Icon(Icons.Outlined.Mic, contentDescription = null, tint = colors.accent) },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text, style = MultiTheme.typography.body, color = colors.ink)
                if (note != null) Text(note, style = MultiTheme.typography.small, color = colors.muted)
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Not now") } },
    )
}

/** How long a problem stays in the listening panel. */
private const val ERROR_SHOWN_MS = 5_000L

private fun Context.hasMicrophonePermission(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/** Whether Android shows its question again after a "no": false before the first one and after the last. */
private fun Context.canAskForMicrophone(): Boolean =
    findActivity()?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.RECORD_AUDIO) } ?: false

private fun Context.openAppSettings() {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
    if (findActivity() == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { startActivity(intent) }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

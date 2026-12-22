package com.example.multi.ui.voice

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.theme.MultiTheme
import java.time.LocalDate
import java.util.Locale

/**
 * Spoken requests: what [dictation] hears goes to AI Multi's assistant first,
 * on a phone connected to it ([spoken], #744), which shows its answer and what
 * it proposes in the AI bar's sheet. Otherwise, or when it comes back with why
 * the assistant couldn't take it, which [say] tells the person, it's
 * understood on the phone (#738), with [parseVoiceCommand] in the [words] of
 * the language the phone listens in, and the editor of what it asks for opens
 * filled in. When the sentence doesn't say what to make, a dialog asks, with
 * the words heard. Nothing is saved until the person taps the editor's button,
 * or Apply on what the assistant proposes.
 */
@Composable
fun VoiceCommands(
    dictation: Dictation,
    onOpen: (Screen) -> Unit,
    spoken: SpokenRequests? = null,
    say: (String) -> Unit = {},
    today: () -> LocalDate = { LocalDate.now() },
    words: () -> VoiceWords = { voiceWordsFor(Locale.getDefault()) },
) {
    var unclear by rememberSaveable { mutableStateOf<String?>(null) }

    fun open(heard: String, target: VoiceTarget?) {
        val screen = parseVoiceCommand(heard, today(), target, words()).screen()
        if (screen != null) onOpen(screen) else unclear = heard
    }

    DictationResults(dictation) { heard -> if (spoken?.ask(heard) != true) open(heard, target = null) }

    if (spoken != null) {
        val returned by spoken.returned.collectAsStateWithLifecycle()
        returned?.let { request ->
            LaunchedEffect(request) {
                spoken.consumeReturned()
                request.why?.let(say)
                open(request.heard, target = null)
            }
        }
    }

    unclear?.let { heard ->
        WhatToMakeDialog(
            heard = heard,
            onPick = { target ->
                unclear = null
                open(heard, target)
            },
            onDismiss = { unclear = null },
        )
    }
}

/** Asks whether [heard] is an event, a task or a note. */
@Composable
private fun WhatToMakeDialog(heard: String, onPick: (VoiceTarget) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("What should AI Multi make?") },
        text = { Text("“$heard”", style = MultiTheme.typography.body, color = MultiTheme.colors.ink) },
        confirmButton = {
            Row {
                TextButton(onClick = { onPick(VoiceTarget.EVENT) }) { Text("Event") }
                TextButton(onClick = { onPick(VoiceTarget.TASK) }) { Text("Task") }
                TextButton(onClick = { onPick(VoiceTarget.NOTE) }) { Text("Note") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

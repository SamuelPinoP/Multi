package com.example.multi.ui.voice

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.theme.MultiTheme
import java.time.LocalDate
import java.util.Locale

/**
 * Spoken requests (#738): what [dictation] hears is understood with
 * [parseVoiceCommand], in the [words] of the language the phone listens in,
 * and the editor of what it asks for opens filled in. When the sentence
 * doesn't say what to make, a dialog asks, with the words heard. Nothing is
 * saved until the person taps the editor's button.
 */
@Composable
fun VoiceCommands(
    dictation: Dictation,
    onOpen: (Screen) -> Unit,
    today: () -> LocalDate = { LocalDate.now() },
    words: () -> VoiceWords = { voiceWordsFor(Locale.getDefault()) },
) {
    var unclear by rememberSaveable { mutableStateOf<String?>(null) }

    fun open(heard: String, target: VoiceTarget?) {
        val screen = parseVoiceCommand(heard, today(), target, words()).screen()
        if (screen != null) onOpen(screen) else unclear = heard
    }

    DictationResults(dictation) { heard -> open(heard, target = null) }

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
        title = { Text("What should Multi make?") },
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

package com.example.multi.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.multi.ui.attachments.AddFilesButton
import com.example.multi.ui.attachments.FilePickers
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.voice.Dictation
import com.example.multi.ui.voice.MicrophoneButton

/** How tall the [NoteTools] are, with the line over them. Bigger letters can make them taller. */
internal val NOTE_TOOLS_HEIGHT = 52.dp

/**
 * The note page's tools (#906), in AI Multi's order: the paperclip adds files, the microphone writes only the words,
 * where the cursor is, and "Voice note" keeps the sound too. They're at the page's bottom, so right above the keyboard
 * while it's up. Making a task from marked words goes before the paperclip and linking after it, once they work (#937).
 *
 * @param dictation null on a phone that can't turn speech into text.
 * @param onVoiceNote null when the note has a recording, or the phone can't record.
 */
@Composable
internal fun NoteTools(pickers: FilePickers, dictation: Dictation?, onVoiceNote: (() -> Unit)?, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    Column(
        modifier
            .fillMaxWidth()
            .background(colors.surface),
    ) {
        HorizontalDivider(thickness = 1.dp, color = colors.line)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .heightIn(min = NOTE_TOOLS_HEIGHT - 1.dp)
                .padding(horizontal = 6.dp),
        ) {
            val button = Modifier.size(46.dp)
            AddFilesButton(pickers, button)
            if (dictation != null) MicrophoneButton(dictation, button)
            Box(contentAlignment = Alignment.CenterEnd, modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                if (onVoiceNote != null) VoiceNoteButton(onVoiceNote)
            }
        }
    }
}

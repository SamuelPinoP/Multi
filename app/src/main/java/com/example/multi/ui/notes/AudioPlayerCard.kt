package com.example.multi.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.util.formatDuration
import com.example.multi.util.spokenDuration

/** What an [AudioPlayerCard] plays, with the [word] for it. */
enum class Played(internal val word: String, internal val brokenIcon: ImageVector) {
    RECORDING("recording", Icons.Outlined.MicOff),
    VIDEO("video", Icons.Outlined.VideocamOff),
}

/**
 * The player on an audio note (#737), above its title: a `surface` card with
 * a `line` border and 16 dp corners. It holds a 40 dp `accent` play button in
 * a 48 dp target, a slider to seek, and the time played and the length in
 * Geist Mono. A recording that isn't on the phone says so instead.
 *
 * An attached video (#865) has the same one, over the bottom of its picture.
 */
@Composable
fun AudioPlayerCard(
    state: PlayerState,
    onToggle: () -> Unit,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    plays: Played = Played.RECORDING,
) {
    val colors = MultiTheme.colors
    val spacing = MultiTheme.spacing
    val shape = RoundedCornerShape(16.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .background(colors.surface, shape)
            .border(1.dp, colors.line, shape)
            .padding(start = spacing.xs, end = spacing.lg, top = spacing.xs, bottom = spacing.xs),
    ) {
        when (state) {
            PlayerState.Loading -> {
                PlayButton(playing = false, enabled = false, plays = plays, onClick = {})
                Text("Opening the ${plays.word}…", style = MultiTheme.typography.secondary, color = colors.muted)
            }
            PlayerState.Missing, PlayerState.Unplayable -> {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp)) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(40.dp)
                            .background(colors.sunken, CircleShape),
                    ) {
                        Icon(plays.brokenIcon, contentDescription = null, tint = colors.muted, modifier = Modifier.size(20.dp))
                    }
                }
                Column(Modifier.weight(1f).padding(vertical = spacing.sm)) {
                    if (state == PlayerState.Missing) {
                        Text("This recording isn't on this phone.", style = MultiTheme.typography.body, color = colors.ink)
                        Text(
                            "Recordings stay out of Google Drive backups, so a restored note comes back without its audio.",
                            style = MultiTheme.typography.small,
                            color = colors.muted,
                        )
                    } else {
                        Text("This ${plays.word} can't be played.", style = MultiTheme.typography.body, color = colors.ink)
                    }
                }
            }
            is PlayerState.Ready -> {
                // While the thumb is dragged, it shows where it is; the recording goes there on release.
                var dragged by remember { mutableStateOf<Float?>(null) }
                val shown = dragged?.toLong() ?: state.position
                PlayButton(playing = state.playing, enabled = true, plays = plays, onClick = onToggle)
                Column(Modifier.weight(1f)) {
                    Slider(
                        value = shown.toFloat(),
                        onValueChange = { dragged = it },
                        onValueChangeFinished = {
                            dragged?.let { onSeek(it.toLong()) }
                            dragged = null
                        },
                        valueRange = 0f..state.duration.coerceAtLeast(1L).toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = colors.accent,
                            activeTrackColor = colors.accent,
                            inactiveTrackColor = colors.sunken,
                        ),
                        modifier = Modifier.semantics {
                            contentDescription = "Position in the ${plays.word}"
                            stateDescription = "${spokenDuration(shown)} of ${spokenDuration(state.duration)}"
                        },
                    )
                    Row(Modifier.clearAndSetSemantics {}) {
                        Text(formatDuration(shown), style = MultiTheme.typography.numbers, color = colors.muted)
                        Spacer(Modifier.weight(1f))
                        Text(formatDuration(state.duration), style = MultiTheme.typography.numbers, color = colors.muted)
                    }
                }
            }
        }
    }
}

/** Play or pause: a 40 dp `accent` circle in a 48 dp target, `sunken` while it can't play yet. */
@Composable
private fun PlayButton(playing: Boolean, enabled: Boolean, plays: Played, onClick: () -> Unit) {
    val colors = MultiTheme.colors
    IconButton(onClick = onClick, enabled = enabled) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(40.dp)
                .background(if (enabled) colors.accent else colors.sunken, CircleShape),
        ) {
            Icon(
                imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (playing) "Pause the ${plays.word}" else "Play the ${plays.word}",
                tint = if (enabled) colors.accentInk else colors.muted,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

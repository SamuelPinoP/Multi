package com.example.multi.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.R
import com.example.multi.ui.aibar.roundButton
import com.example.multi.ui.components.cardShadow
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.util.formatDuration
import com.example.multi.util.spokenDuration

/** What an [AudioPlayerCard] plays, with the [word] for it. */
enum class Played(internal val word: String, internal val brokenIcon: ImageVector) {
    RECORDING("recording", Icons.Outlined.MicOff),
    VIDEO("video", Icons.Outlined.VideocamOff),
}

/**
 * The player of a voice note (#737, #905), over its words: a `surface` card
 * with a `line` border and 16 dp corners. It holds a 44 dp `accent` play
 * button, a line to drag, the time played and the length in Geist Mono, the
 * speed, which [onSpeed] changes, and [more], its ⋯. A recording that isn't
 * on the phone says so instead.
 *
 * An attached video (#865) has the same one, over the bottom of its picture,
 * without the speed and ⋯.
 */
@Composable
fun AudioPlayerCard(
    state: PlayerState,
    onToggle: () -> Unit,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    plays: Played = Played.RECORDING,
    onSpeed: (() -> Unit)? = null,
    more: (@Composable () -> Unit)? = null,
) {
    val colors = MultiTheme.colors
    val corners = 16.dp
    val shape = RoundedCornerShape(corners)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 70.dp)
            .cardShadow(corners)
            .background(colors.surface, shape)
            .border(1.dp, colors.line, shape)
            .padding(start = 11.dp, end = 5.dp),
    ) {
        when (state) {
            PlayerState.Loading -> {
                PlayButton(playing = false, enabled = false, plays = plays, onClick = {})
                Text(
                    text = "Opening the ${plays.word}…",
                    style = MultiTheme.typography.secondary,
                    color = colors.muted,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp),
                )
            }
            PlayerState.Missing, PlayerState.Unplayable -> CantPlay(state == PlayerState.Missing, plays)
            is PlayerState.Ready -> {
                PlayButton(playing = state.playing, enabled = true, plays = plays, onClick = onToggle)
                Position(state, plays, onSeek)
                if (onSpeed != null) SpeedButton(state.speed, onSpeed)
            }
        }
        more?.invoke()
    }
}

/** Why there's nothing to play. */
@Composable
private fun RowScope.CantPlay(isMissing: Boolean, plays: Played) {
    val colors = MultiTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .padding(start = 2.dp)
            .size(44.dp)
            .background(colors.sunken, CircleShape),
    ) {
        Icon(plays.brokenIcon, contentDescription = null, tint = colors.muted, modifier = Modifier.size(20.dp))
    }
    Column(
        Modifier
            .weight(1f)
            .padding(start = 12.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
    ) {
        if (isMissing) {
            Text("This recording isn't on this phone.", style = MultiTheme.typography.body, color = colors.ink)
            Text(
                "Recordings stay out of Google Drive backups, so a restored note comes back without its sound.",
                style = MultiTheme.typography.small,
                color = colors.muted,
            )
        } else {
            Text("This ${plays.word} can't be played.", style = MultiTheme.typography.body, color = colors.ink)
        }
    }
}

/** The line to drag, 5 dp thick in its 48 dp target, over the time played and the length. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RowScope.Position(state: PlayerState.Ready, plays: Played, onSeek: (Long) -> Unit) {
    val colors = MultiTheme.colors
    // While the thumb is dragged, it shows where it is; the recording goes there on release.
    var dragged by remember { mutableStateOf<Float?>(null) }
    val shown = dragged?.toLong() ?: state.position
    val end = state.duration.coerceAtLeast(1L).toFloat()
    Box(
        Modifier
            .weight(1f)
            // The slider keeps half of the thumb's room on both sides of the line.
            .padding(start = 10.dp - THUMB_ROOM / 2, end = 12.dp - THUMB_ROOM / 2, top = 5.dp, bottom = 12.5.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = THUMB_ROOM / 2, end = THUMB_ROOM / 2, top = 34.5.dp)
                .clearAndSetSemantics {},
        ) {
            val style = MultiTheme.typography.numbers.copy(fontSize = 12.sp, lineHeight = 16.sp)
            Text(formatDuration(shown), style = style, color = colors.muted)
            Spacer(Modifier.weight(1f))
            Text(formatDuration(state.duration), style = style, color = colors.muted)
        }
        Slider(
            value = shown.toFloat(),
            onValueChange = { dragged = it },
            onValueChangeFinished = {
                dragged?.let { onSeek(it.toLong()) }
                dragged = null
            },
            valueRange = 0f..end,
            thumb = {
                Box(Modifier.size(THUMB_ROOM), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .size(15.dp)
                            .background(colors.accent, CircleShape),
                    )
                }
            },
            track = {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(colors.accent.copy(alpha = 0.22f)),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth((shown / end).coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .background(colors.accent),
                    )
                }
            },
            modifier = Modifier.semantics {
                contentDescription = "Position in the ${plays.word}"
                stateDescription = "${spokenDuration(shown)} of ${spokenDuration(state.duration)}"
            },
        )
    }
}

/** Play or pause: a 44 dp `accent` circle in a 48 dp target, `sunken` while it can't play yet. */
@Composable
private fun PlayButton(playing: Boolean, enabled: Boolean, plays: Played, onClick: () -> Unit) {
    val colors = MultiTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .roundButton(if (playing) "Pause the ${plays.word}" else "Play the ${plays.word}", enabled, onClick)
            .size(44.dp)
            .background(if (enabled) colors.accent else colors.sunken, CircleShape),
    ) {
        Icon(
            painter = painterResource(if (playing) R.drawable.ic_pause_filled else R.drawable.ic_play_filled),
            contentDescription = null,
            tint = if (enabled) colors.accentInk else colors.muted,
            modifier = Modifier.size(19.dp),
        )
    }
}

/** How fast it plays: "1×", and a tap makes it the next one. */
@Composable
private fun SpeedButton(speed: Float, onClick: () -> Unit) {
    val colors = MultiTheme.colors
    val shape = RoundedCornerShape(15.dp)
    val times = if (speed % 1f == 0f) "${speed.toInt()}" else "$speed"
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            // It takes taps 48 dp wide and high, as everything that's smaller does.
            .padding(end = 2.dp)
            .clip(shape)
            .clickable(role = Role.Button, onClickLabel = "change it", onClick = onClick)
            .border(1.dp, colors.line, shape)
            .sizeIn(minWidth = 42.dp, minHeight = 30.dp)
            .padding(horizontal = 8.dp),
    ) {
        Text(
            text = "$times×",
            style = MultiTheme.typography.secondary.copy(fontWeight = FontWeight(600)),
            color = colors.ink,
            modifier = Modifier.clearAndSetSemantics { contentDescription = if (speed == 1f) "Speed, normal" else "Speed, $times times" },
        )
    }
}

/** The room Material gives the thumb, however small it's drawn. */
private val THUMB_ROOM = 20.dp

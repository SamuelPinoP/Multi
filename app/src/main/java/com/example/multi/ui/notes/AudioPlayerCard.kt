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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.R
import com.example.multi.ui.aibar.roundButton
import com.example.multi.ui.components.cardShadow
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.util.formatDuration
import com.example.multi.util.spokenDuration

/** What an [AudioPlayerCard] plays, with the [word] for it. */
enum class Played(internal val word: String) {
    RECORDING("recording"),
    VIDEO("video"),
}

/**
 * The player of a voice note (#737, #905), over its words: a `surface` card
 * with a `line` border and 16 dp corners. It holds a 44 dp `accent` play
 * button, a line to drag, the time played and the length in Geist Mono, the
 * speed, which [onSpeed] changes, and [more], its ⋯. In a note with several
 * recordings (#907), its [name] is over the line, such as "Recording 2 ·
 * 3:15 PM".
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
    name: String? = null,
    onSpeed: (() -> Unit)? = null,
    more: (@Composable () -> Unit)? = null,
) {
    PlayerFrame(modifier, more) {
        when (state) {
            PlayerState.Loading -> {
                PlayButton(playing = false, enabled = false, plays = plays, onClick = {})
                Text(
                    text = "Opening the ${plays.word}…",
                    style = MultiTheme.typography.secondary,
                    color = MultiTheme.colors.muted,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp),
                )
            }
            PlayerState.Unplayable -> NothingToPlay("This ${plays.word} can’t be played on this phone.", name, onGet = null)
            is PlayerState.Ready -> {
                PlayButton(playing = state.playing, enabled = true, plays = plays, onClick = onToggle)
                Position(state, plays, name, onSeek)
                if (onSpeed != null) SpeedButton(state.speed, onSpeed)
            }
        }
    }
}

/**
 * The card of a recording that isn't on the phone (#907): why, and a button
 * that gets it, unless [onGet] is null because there's nothing to get now.
 *
 * @param name which one it is, for TalkBack, in a note with several.
 */
@Composable
internal fun AwayPlayerCard(
    text: String,
    onGet: (() -> Unit)?,
    modifier: Modifier = Modifier,
    name: String? = null,
    more: (@Composable () -> Unit)? = null,
) = PlayerFrame(modifier, more) { NothingToPlay(text, name, onGet) }

/** The card around a player's parts, with [more] at its end. */
@Composable
private fun PlayerFrame(modifier: Modifier, more: (@Composable () -> Unit)?, content: @Composable RowScope.() -> Unit) {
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
            .padding(start = 11.dp, end = 5.dp, top = 1.dp, bottom = 1.dp)
            // TalkBack goes through one player before the next one.
            .semantics { isTraversalGroup = true },
    ) {
        content()
        more?.invoke()
    }
}

/** Why there's nothing to play, after a 44 dp `sunken` circle that gets it while that can be asked for. */
@Composable
private fun RowScope.NothingToPlay(text: String, name: String?, onGet: (() -> Unit)?) {
    val colors = MultiTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = (if (onGet != null) Modifier.roundButton("Get the recording", onClick = onGet) else Modifier.padding(horizontal = 2.dp))
            .size(44.dp)
            .background(colors.sunken, CircleShape),
    ) {
        Icon(
            painter = painterResource(if (onGet != null) R.drawable.ic_download else R.drawable.ic_play_filled),
            contentDescription = null,
            tint = colors.muted,
            modifier = Modifier.size(19.dp),
        )
    }
    Text(
        text = text,
        style = MultiTheme.typography.body,
        color = colors.muted,
        modifier = Modifier
            .weight(1f)
            .padding(start = 10.dp, end = 2.dp, top = 12.dp, bottom = 12.dp)
            .semantics {
                liveRegion = LiveRegionMode.Polite
                if (name != null) contentDescription = "$name. $text"
            },
    )
}

/** The line to drag, 5 dp thick in its 48 dp target, under the [name] and over the time played and the length. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RowScope.Position(state: PlayerState.Ready, plays: Played, name: String?, onSeek: (Long) -> Unit) {
    val colors = MultiTheme.colors
    // While the thumb is dragged, it shows where it is; the recording goes there on release.
    var dragged by remember { mutableStateOf<Float?>(null) }
    val shown = dragged?.toLong() ?: state.position
    val end = state.duration.coerceAtLeast(1L).toFloat()
    Column(
        Modifier
            .weight(1f)
            .padding(start = 10.dp, end = 12.dp, top = if (name == null) 26.5.dp else 12.dp, bottom = if (name == null) 12.5.dp else 12.dp),
    ) {
        if (name != null) {
            Text(
                text = name,
                style = MultiTheme.typography.small.copy(lineHeight = 16.sp, fontWeight = FontWeight(550), lineBreak = LineBreak.Heading),
                color = colors.ink,
                modifier = Modifier
                    .padding(bottom = 9.dp)
                    // It says which one the play button before it is for.
                    .semantics { traversalIndex = -1f },
            )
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
                        .height(LINE_HEIGHT)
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
            modifier = Modifier
                .asBigAsItsLine()
                .semantics {
                    contentDescription = "Position in the ${plays.word}"
                    stateDescription = "${spokenDuration(shown)} of ${spokenDuration(state.duration)}"
                },
        )
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .clearAndSetSemantics {},
        ) {
            val style = MultiTheme.typography.numbers.copy(fontSize = 12.sp, lineHeight = 16.sp)
            Text(formatDuration(shown), style = style, color = colors.muted)
            Spacer(Modifier.weight(1f))
            Text(formatDuration(state.duration), style = style, color = colors.muted)
        }
    }
}

/**
 * Takes only the room of the slider's line: its thumb goes past both ends, and a finger can take it from over and under it
 * too, 48 dp in all.
 */
private fun Modifier.asBigAsItsLine(): Modifier = layout { measurable, constraints ->
    val room = THUMB_ROOM.roundToPx()
    val slider = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + room, maxWidth = constraints.maxWidth + room))
    val height = LINE_HEIGHT.roundToPx()
    layout(constraints.maxWidth, height) { slider.place(-room / 2, (height - slider.height) / 2) }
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

/** How thick the line is. */
private val LINE_HEIGHT = 5.dp

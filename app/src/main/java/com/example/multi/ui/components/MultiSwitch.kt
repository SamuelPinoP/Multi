package com.example.multi.ui.components

import android.content.res.Configuration
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.multi.ui.theme.MultiMotion
import com.example.multi.ui.theme.MultiTheme

/**
 * What a switch looks like, as AI Multi's `SwitchTrack` (`ui/switch.tsx`, #915): a 28 × 16 dp track, `accent` while it's
 * [on], and a 12 dp thumb. What it's in turns it on and off, and says so to TalkBack.
 */
@Composable
internal fun SwitchTrack(on: Boolean, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    val track by animateColorAsState(if (on) colors.accent else colors.switchOff, tween(MultiMotion.DurationFast), label = "track")
    val thumb by animateColorAsState(if (on) colors.accentInk else Color.White, tween(MultiMotion.DurationFast), label = "thumb")
    val moved by animateDpAsState(if (on) 12.dp else 0.dp, tween(MultiMotion.DurationFast), label = "moved")
    Box(
        modifier
            .size(width = 28.dp, height = 16.dp)
            .background(track, CircleShape),
    ) {
        Box(
            Modifier
                .padding(2.dp)
                .offset { IntOffset(moved.roundToPx(), 0) }
                .size(12.dp)
                .smallShadow(corners = 6.dp)
                .background(thumb, CircleShape),
        )
    }
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFFFFFFF)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF182221, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SwitchTrackPreview() {
    MultiTheme {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(8.dp)) {
            SwitchTrack(on = true)
            SwitchTrack(on = false)
        }
    }
}

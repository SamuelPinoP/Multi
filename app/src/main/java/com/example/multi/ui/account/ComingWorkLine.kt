package com.example.multi.ui.account

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.multi.ui.theme.MultiTheme

/**
 * The thin line under the top bar of whatever page the person signed in on
 * (#908): that their account's work is on its way, until it's all here, or that
 * it couldn't come, with a way to try again. TalkBack says it when it changes.
 */
@Composable
fun ComingWorkLine(work: ComingWork?, onAgain: () -> Unit) {
    // What it said last stays on it while it goes.
    val last = remember { arrayOfNulls<ComingWork>(1) }
    if (work != null) last[0] = work
    AnimatedVisibility(visible = work != null, enter = EnterTransition.None, exit = shrinkVertically() + fadeOut()) {
        if (last[0] == ComingWork.FAILED) Failed(onAgain) else Coming()
    }
}

@Composable
private fun Coming() {
    val colors = MultiTheme.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.canvas),
    ) {
        Text(
            text = "Getting your work…",
            style = MultiTheme.typography.small,
            color = colors.muted,
            modifier = Modifier
                .padding(start = 16.dp, end = 16.dp, bottom = 5.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
        LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = colors.accent, trackColor = colors.line)
    }
}

@Composable
private fun Failed(onAgain: () -> Unit) {
    val colors = MultiTheme.colors
    val style = MultiTheme.typography.secondary
    Column(Modifier.fillMaxWidth().background(colors.canvas)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onAgain)
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        ) {
            Text("Couldn’t get your work.", style = style, color = colors.muted, modifier = Modifier.weight(1f, fill = false))
            Text("Try again", style = style.copy(fontWeight = FontWeight(600)), color = colors.accent)
        }
        HorizontalDivider(color = colors.line)
    }
}

@Preview(name = "Light", widthDp = 412)
@Composable
private fun ComingWorkLinePreview() {
    MultiTheme {
        Column {
            ComingWorkLine(ComingWork.COMING, onAgain = {})
            ComingWorkLine(ComingWork.FAILED, onAgain = {})
        }
    }
}

package com.example.multi.ui.account

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.R
import com.example.multi.data.account.AccountStatus
import com.example.multi.ui.components.MultiMark
import com.example.multi.ui.theme.MultiTheme

/**
 * The first thing a new phone shows (#850), as its design has it (#910): what
 * AI Multi is, why an account helps, in one sentence, and three things it gives;
 * then, within reach of a thumb, the ways to sign in and Use it without an
 * account, after which the app works on its own. Where it doesn't fit, as with
 * large text or on a phone on its side, it scrolls.
 *
 * @param onNotNow what Use it without an account does, and Back too.
 */
@Composable
fun SignInOffer(state: AccountUiState, actions: SignInActions, onNotNow: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(enabled = !state.isBusy, onBack = onNotNow)
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MultiTheme.colors.canvas)
            .safeDrawingPadding(),
    ) {
        val height = maxHeight
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
            Column(
                verticalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .heightIn(min = height)
                    .widthIn(max = 480.dp)
                    .padding(horizontal = 20.dp),
            ) {
                WhatItIs(Modifier.padding(top = 34.dp, bottom = 24.dp))
                // The design's 40 dp under the last button are also Android's gesture bar, 24, and 2 of where it takes taps.
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 14.dp)) {
                    // Over the buttons, which then stay where they are.
                    SignInNews(state)
                    SignInButtons(state, actions, onNotNow)
                }
            }
        }
    }
}

@Composable
private fun WhatItIs(modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    Column(modifier) {
        MultiMark(Modifier.padding(start = 2.dp))
        // Geist is taller than the title's lines, and Compose adds the rest over the first one and under the last: 1.5 dp of
        // the design's 30 over it, and of its 10 under it.
        Text(
            text = "One workspace, on your phone and on the web",
            style = MultiTheme.typography.pageTitle,
            color = colors.ink,
            modifier = Modifier
                .padding(top = 28.5.dp)
                .semantics { heading() },
        )
        Text(
            text = "Sign in once. What you change in one place shows in the other.",
            style = MultiTheme.typography.body.copy(fontSize = 16.sp, lineHeight = 24.sp),
            color = colors.muted,
            modifier = Modifier.padding(top = 8.5.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 26.dp)) {
            Benefit(R.drawable.ic_monitor_smartphone, "Your tasks, notes, projects and events, the same everywhere")
            Benefit(R.drawable.ic_sparkles, "The AI assistant, by typing or by voice")
            Benefit(R.drawable.ic_messages_square, "Chats with the people in your projects")
        }
    }
}

/** One of the things an account gives, in a few words. */
@Composable
private fun Benefit(@DrawableRes icon: Int, text: String) {
    val colors = MultiTheme.colors
    Row(horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = colors.accent,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(21.dp),
        )
        Text(text, style = MultiTheme.typography.body, color = colors.ink)
    }
}

@Preview(name = "Light", showBackground = true, heightDp = 860)
@Preview(name = "Dark", showBackground = true, heightDp = 860, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Big text", showBackground = true, fontScale = 2f)
@Preview(name = "On its side", showBackground = true, widthDp = 860, heightDp = 380)
@Composable
private fun SignInOfferPreview() {
    MultiTheme {
        SignInOffer(
            state = AccountUiState("ai-multi.example", AccountStatus.SignedOut, offersGoogle = true, notice = AccountNotice.GoogleClosed),
            actions = SignInActions({}, {}, {}),
            onNotNow = {},
        )
    }
}

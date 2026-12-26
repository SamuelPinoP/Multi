package com.example.multi.ui.account

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.multi.data.account.AccountStatus
import com.example.multi.ui.components.MultiMark
import com.example.multi.ui.theme.MultiTheme

/**
 * The first thing a new phone shows (#850): what an AI Multi account adds, the
 * ways to sign in, and Not now, after which the app works on its own. Back does
 * what Not now does. With large text or on a small screen, it scrolls.
 */
@Composable
fun SignInOffer(state: AccountUiState, actions: SignInActions, onNotNow: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    BackHandler(enabled = !state.isBusy, onBack = onNotNow)
    BoxWithConstraints(
        contentAlignment = Alignment.TopCenter,
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas)
            .safeDrawingPadding(),
    ) {
        val height = maxHeight
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
            Column(
                verticalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .heightIn(min = height)
                    .widthIn(max = 480.dp)
                    .padding(horizontal = 16.dp),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(top = 16.dp, bottom = 24.dp),
                ) {
                    MultiMark(Modifier.padding(bottom = 20.dp))
                    Text(
                        text = "Sign in to AI Multi",
                        style = MultiTheme.typography.pageTitle,
                        color = colors.ink,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        "Your notes, tasks, projects and one-day events are then the same on this phone and on the web, " +
                            "and AI Multi's assistant can help you with them here.",
                        style = MultiTheme.typography.body,
                        color = colors.ink,
                    )
                    Text(
                        "The app works without an account too: everything stays on this phone, and you can sign in later with " +
                            "Sign in at the top of the screen.",
                        style = MultiTheme.typography.body,
                        color = colors.muted,
                    )
                }
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(bottom = 8.dp),
                ) {
                    // Over the buttons, which then stay where they are.
                    SignInNews(state)
                    SignInButtons(state, actions)
                    TextButton(
                        onClick = onNotNow,
                        enabled = !state.isBusy,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.wide(),
                    ) { Text("Not now") }
                }
            }
        }
    }
}

@Preview(name = "Light", showBackground = true, heightDp = 780)
@Preview(name = "Dark", showBackground = true, heightDp = 780, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Big text", showBackground = true, fontScale = 2f)
@Composable
private fun SignInOfferPreview() {
    MultiTheme {
        SignInOffer(
            state = AccountUiState("ai-multi.example", AccountStatus.SignedOut, offersGoogle = true),
            actions = SignInActions({}, {}, {}),
            onNotNow = {},
        )
    }
}

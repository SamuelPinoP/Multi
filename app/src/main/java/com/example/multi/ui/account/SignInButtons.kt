package com.example.multi.ui.account

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.multi.R
import com.example.multi.ui.theme.MultiTheme

/** What the buttons that sign in do ([SignInButtons]). */
class SignInActions(
    val onGoogle: () -> Unit,
    val onEmail: () -> Unit,
    val onNewAccount: () -> Unit,
)

/**
 * The ways to sign in to AI Multi, the same on the first launch and in Settings
 * (#850): Continue with Google, where AI Multi offers it, Sign in with email,
 * which is the screen's primary button, and Create account. They wait while
 * one of them is at work.
 */
@Composable
internal fun SignInButtons(state: AccountUiState, actions: SignInActions, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Until AI Multi has said whether it offers Google, its place is kept, so no button moves under a finger.
        if (state.offersGoogle != false) {
            val isKnown = state.offersGoogle == true
            GoogleSignIn(
                origin = state.origin,
                onClick = actions.onGoogle,
                enabled = isKnown && !state.isBusy,
                modifier = if (isKnown) Modifier else Modifier.alpha(0f).clearAndSetSemantics {},
            )
        }
        WideButton("Sign in with email", actions.onEmail, enabled = !state.isBusy)
        OutlinedButton(
            onClick = actions.onNewAccount,
            enabled = !state.isBusy,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.wide(),
        ) { Text("Create account", textAlign = TextAlign.Center) }
    }
}

/** Google's button, as its branding rules want it, and what the person agrees to with it. AI Multi's page says it for email. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoogleSignIn(origin: String, onClick: () -> Unit, enabled: Boolean, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    val browser = LocalUriHandler.current
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            shape = MaterialTheme.shapes.small,
            colors = ButtonDefaults.outlinedButtonColors(containerColor = colors.surface, contentColor = colors.ink),
            modifier = Modifier.wide(),
        ) {
            Image(
                painter = painterResource(R.drawable.ic_google),
                contentDescription = null,
                modifier = Modifier
                    .size(20.dp)
                    .alpha(if (enabled) 1f else 0.38f),
            )
            Text("Continue with Google", modifier = Modifier.padding(start = 10.dp), textAlign = TextAlign.Center)
        }
        Text(
            text = "By continuing with Google, you agree to AI Multi's terms:",
            style = MultiTheme.typography.small,
            color = colors.muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
        FlowRow(horizontalArrangement = Arrangement.Center) {
            listOf("Terms of Service" to "/terms", "Privacy Policy" to "/privacy").forEach { (name, path) ->
                // Nothing happens on a phone without a browser.
                TextButton(onClick = { runCatching { browser.openUri(origin + path) } }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(name, style = MultiTheme.typography.small)
                }
            }
        }
    }
}

/** That signing in is under way, or why it didn't work. TalkBack reads it when it changes. */
@Composable
internal fun SignInNews(state: AccountUiState, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    val notice = state.notice
    val news = when {
        state.busyWith == AccountWork.SigningIn -> "Signing in…"
        notice != null -> notice.text(state.address)
        else -> return
    }
    Text(
        text = news,
        style = MultiTheme.typography.secondary,
        color = if (notice == null || notice.isTheirChoice()) colors.muted else colors.danger,
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** Whether the person ended the sign-in, so nothing went wrong. */
private fun AccountNotice.isTheirChoice() = this == AccountNotice.Cancelled || this == AccountNotice.GoogleClosed

internal fun AccountNotice.text(address: String) = when (this) {
    AccountNotice.Unreachable -> "Couldn't reach $address. Check your connection and try again."
    AccountNotice.Off -> "This AI Multi doesn't let the app sign in yet."
    AccountNotice.Busy -> "Too many tries. Wait a few minutes, then try again."
    AccountNotice.Expired -> "That sign-in ran out of time. Try again."
    AccountNotice.Failed -> "Something went wrong while signing in. Try again."
    AccountNotice.NoBrowser -> "Signing in with email needs a browser, such as Chrome, and this phone doesn't have one turned on."
    AccountNotice.Cancelled -> "Not signed in: you closed AI Multi's page or tapped Cancel."
    AccountNotice.GoogleClosed -> "Not signed in: you closed Google's sign-in."
    AccountNotice.NoGoogleAccount ->
        "Google found no account to sign in with on this phone. Add one in the phone's settings, or sign in with email."
    AccountNotice.NoPlayServices -> "This phone can't sign in with Google: it needs Google Play services. Sign in with email instead."
    AccountNotice.GoogleFailed -> "Google sign-in didn't work. Try again, or sign in with email."
    AccountNotice.GoogleOff -> "Google sign-in is off on this AI Multi now. Sign in with email instead."
    AccountNotice.GoogleUnreachable -> "AI Multi couldn't check with Google just now. Try again in a minute, or sign in with email."
    AccountNotice.UnknownApp -> "This app can't sign in with Google on this AI Multi. Sign in with email instead."
    AccountNotice.UnconfirmedEmail -> "Google hasn't confirmed that email address, so it can't be used to sign in. Pick another account, or sign in with email."
    AccountNotice.AccountExists ->
        "AI Multi already has an account with this email address, which signs in with a password. Tap Sign in with email."
    AccountNotice.NoNewAccounts ->
        "No account uses that Google address, and this AI Multi doesn't take new accounts. If you have one, sign in with email."
    AccountNotice.StillListed ->
        "Signed out here, but AI Multi couldn't be told. Also disconnect AI Multi for Android on AI Multi, in Integrations › Connected apps."
}

/** The page's primary button. */
@Composable
internal fun WideButton(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.wide(),
    ) { Text(text, textAlign = TextAlign.Center) }
}

/** As wide as the card or the screen, and a touch target tall. */
internal fun Modifier.wide() = fillMaxWidth().heightIn(min = 48.dp)

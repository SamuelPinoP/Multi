package com.example.multi.ui.account

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.R
import com.example.multi.ui.theme.MultiTheme

/** What the buttons that sign in do ([SignInButtons]). */
class SignInActions(
    val onGoogle: () -> Unit,
    val onEmail: () -> Unit,
    val onNewAccount: () -> Unit,
)

/**
 * The first start's buttons (#910): Continue with Google, where AI Multi offers
 * it, Sign in with email, which is the page's primary button, Create an account,
 * and Use it without an account, which is [onNotNow]. What the person agrees to
 * with Google comes last, as on the web's log-in page. They wait while one of
 * them is at work.
 */
@Composable
internal fun SignInButtons(state: AccountUiState, actions: SignInActions, onNotNow: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    Column(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            GoogleButton(state, actions.onGoogle)
            EmailButton(state, actions.onEmail)
            BigButton("Create an account", actions.onNewAccount, !state.isBusy, colors.surface, colors.ink, border = colors.line)
        }
        // It takes taps 48 dp tall, so 2 dp of what is over and under it is its own.
        PlainButton("Use it without an account", onNotNow, !state.isBusy, colors.muted, Modifier.padding(top = 8.dp))
        IfGoogleIsOffered(state) { isKnown, keepsPlace ->
            Agreement(origin = state.origin.takeIf { isKnown }, modifier = Modifier.padding(top = 2.dp).then(keepsPlace))
        }
    }
}

/**
 * The same ways to sign in, as the account sheet (#900) has them, with Create an
 * account as text. What the person agrees to with Google comes last, over the
 * sheet's own links to the terms.
 */
@Composable
internal fun SheetSignInButtons(state: AccountUiState, actions: SignInActions, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        GoogleButton(state, actions.onGoogle)
        EmailButton(state, actions.onEmail)
        PlainButton("Create an account", actions.onNewAccount, !state.isBusy, colors.accent)
        IfGoogleIsOffered(state) { _, keepsPlace ->
            Text(
                text = "By continuing with Google, you agree to AI Multi's Terms and Privacy Policy.",
                style = MultiTheme.typography.small,
                color = colors.muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().then(keepsPlace),
            )
        }
    }
}

/** Until AI Multi has said whether it offers Google, the place of [content] is kept, so no button moves under a finger. */
@Composable
private fun IfGoogleIsOffered(state: AccountUiState, content: @Composable (isKnown: Boolean, keepsPlace: Modifier) -> Unit) {
    if (state.offersGoogle == false) return
    val isKnown = state.offersGoogle == true
    content(isKnown, if (isKnown) Modifier else Modifier.alpha(0f).clearAndSetSemantics {})
}

/** Google's button, as its branding rules want it: its logo in its own colors and `ink` words on `surface`. */
@Composable
private fun GoogleButton(state: AccountUiState, onClick: () -> Unit) {
    val colors = MultiTheme.colors
    IfGoogleIsOffered(state) { isKnown, keepsPlace ->
        BigButton(
            text = "Continue with Google",
            onClick = onClick,
            enabled = isKnown && !state.isBusy,
            container = colors.surface,
            content = colors.ink,
            modifier = keepsPlace,
            border = colors.line,
            logo = R.drawable.ic_google,
        )
    }
}

/** The primary one. */
@Composable
private fun EmailButton(state: AccountUiState, onClick: () -> Unit) {
    val colors = MultiTheme.colors
    BigButton("Sign in with email", onClick, !state.isBusy, colors.accent, colors.accentInk)
}

/** The least of them: only its words, in [color]. */
@Composable
private fun PlainButton(text: String, onClick: () -> Unit, enabled: Boolean, color: Color, modifier: Modifier = Modifier) =
    BigButton(text, onClick, enabled, container = Color.Transparent, content = color, modifier = modifier, minHeight = 44.dp)

/** A button as wide as the page, at the design's sizes. While it can't be tapped, it fades as the web's buttons do. */
@Composable
private fun BigButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean,
    container: Color,
    content: Color,
    modifier: Modifier = Modifier,
    border: Color? = null,
    minHeight: Dp = 50.dp,
    @DrawableRes logo: Int? = null,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.small,
        colors = ButtonDefaults.buttonColors(container, content, disabledContainerColor = container, disabledContentColor = content),
        border = border?.let { BorderStroke(1.dp, it) },
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .alpha(if (enabled) 1f else 0.6f),
    ) {
        if (logo != null) {
            Image(
                painterResource(logo),
                contentDescription = null,
                modifier = Modifier
                    .padding(end = 10.dp)
                    .size(20.dp),
            )
        }
        Text(
            text = text,
            style = MultiTheme.typography.cardTitle.copy(fontSize = 15.5.sp, lineHeight = 21.sp),
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * What the person agrees to with Google, as the web's log-in page says it, with
 * its links, which TalkBack has among the sentence's actions. AI Multi's own page
 * says it for email.
 *
 * @param origin where AI Multi's pages are, or null while this only keeps its place: its links open nothing then.
 */
@Composable
private fun Agreement(origin: String?, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    val link = SpanStyle(color = colors.ink, fontWeight = FontWeight.Medium, textDecoration = TextDecoration.Underline)
    val styles = TextLinkStyles(link, pressedStyle = SpanStyle(color = colors.accent))
    Text(
        text = buildAnnotatedString {
            fun page(name: String, path: String) =
                if (origin == null) withStyle(link) { append(name) } else withLink(LinkAnnotation.Url(origin + path, styles)) { append(name) }
            append("By continuing with Google, you agree to the ")
            page("Terms of Service", "/terms")
            append(" and the ")
            page("Privacy Policy", "/privacy")
            append(".")
        },
        style = MultiTheme.typography.small.copy(lineHeight = 20.sp),
        color = colors.muted,
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth(),
    )
}

/** That signing in is under way, or why it didn't work, in the web's message box. TalkBack says each as it comes in. */
@Composable
internal fun SignInNews(state: AccountUiState, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    val shape = MaterialTheme.shapes.small
    val isUnderWay = state.busyWith == AccountWork.SigningIn
    val news = if (isUnderWay) "Signing in…" else state.notice?.text(state.retryAfterSeconds) ?: return
    // Each is a new one: when only the words of the one that's there changed, TalkBack stayed silent.
    key(news) {
        Text(
            text = news,
            style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp),
            color = if (isUnderWay) colors.ink else colors.alert,
            modifier = modifier
                .fillMaxWidth()
                .background(if (isUnderWay) colors.sunken else colors.alertSoft, shape)
                .border(1.dp, if (isUnderWay) colors.line else colors.alertLine, shape)
                // The web's 12 and 8, and its line, which goes round the box and not inside it.
                .padding(horizontal = 13.dp, vertical = 9.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

/**
 * What the person reads: the web's own words, from its log-in page and its
 * log-in pop-up (#910), and the app's for what only happens on a phone.
 *
 * @param retryAfterSeconds how long to wait, if AI Multi said so with [AccountNotice.Busy].
 */
internal fun AccountNotice.text(retryAfterSeconds: Long? = null) = when (this) {
    AccountNotice.Unreachable -> "We couldn't reach AI Multi. Check your connection and try again."
    AccountNotice.Busy -> tooManyAttempts(retryAfterSeconds)
    AccountNotice.Failed -> "We couldn't log you in just now. Try again in a moment."
    AccountNotice.GoogleClosed -> "Google sign-in was cancelled."
    AccountNotice.GoogleFailed -> "Google sign-in didn't work. Try again."
    AccountNotice.GoogleOff -> "Google sign-in isn't set up on this deployment."
    AccountNotice.UnconfirmedEmail -> "Google hasn't confirmed that email address, so it can't be used to sign in."
    AccountNotice.AccountExists -> "An account with this email already exists. Log in with your email or username and password."
    AccountNotice.NoNewAccounts -> "No account uses that Google address, and sign-up is closed on this deployment."

    AccountNotice.Off -> "This AI Multi doesn't let the app sign in yet."
    AccountNotice.Expired -> "That sign-in ran out of time. Try again."
    AccountNotice.NoBrowser -> "Signing in with email needs a browser, such as Chrome, and this phone doesn't have one turned on."
    AccountNotice.Cancelled -> "Sign-in was cancelled."
    AccountNotice.NoGoogleAccount ->
        "Google found no account to sign in with on this phone. Add one in the phone's settings, or sign in with email."
    AccountNotice.NoPlayServices -> "This phone can't sign in with Google: it needs Google Play services. Sign in with email instead."
    AccountNotice.GoogleUnreachable -> "AI Multi couldn't check with Google just now. Try again in a minute, or sign in with email."
    AccountNotice.UnknownApp -> "This app can't sign in with Google on this AI Multi. Sign in with email instead."
    AccountNotice.StillListed ->
        "Logged out here, but AI Multi couldn't be told. Also disconnect AI Multi for Android on AI Multi, in Integrations › Connected apps."
}

/** The web's `tooManyAttemptsMessage`: whole minutes, rounded up, and one when AI Multi didn't say. */
private fun tooManyAttempts(retryAfterSeconds: Long?): String {
    val minutes = (((retryAfterSeconds ?: 0) + 59) / 60).coerceAtLeast(1)
    return "Too many sign-in attempts. Try again in $minutes minute${if (minutes == 1L) "" else "s"}."
}

/** The page's primary button. */
@Composable
internal fun WideButton(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
    ) { Text(text, textAlign = TextAlign.Center) }
}

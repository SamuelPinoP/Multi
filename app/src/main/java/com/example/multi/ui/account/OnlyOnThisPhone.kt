package com.example.multi.ui.account

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.multi.R
import com.example.multi.ui.components.MultiCard
import com.example.multi.ui.navigation.LocalPageChrome
import com.example.multi.ui.navigation.WhoIsSignedIn
import com.example.multi.ui.theme.MultiTheme

/** What the account sheet, Home and the pages that need an account say to someone who isn't signed in. */
internal const val ONLY_ON_THIS_PHONE = "Your work is only on this phone"

/** What it says once AI Multi has ended the sign-in: the work is there too, up to that day. */
internal const val SIGNED_OUT_BY_AI_MULTI = "AI Multi signed this phone out"

/** What to do then: with the same account, everything goes on where it was (#909). */
internal const val SIGN_IN_TO_KEEP_SYNCING = "Sign in again to keep syncing."

/**
 * Says that the person's work is only on this phone, and what signing in gives
 * (#902): on Home until [onNotNow] puts it away, and without that button on the
 * pages that need an account ([NeedsAccount]).
 *
 * @param isEnded whether they were signed in until AI Multi ended it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnlyOnThisPhone(onSignIn: () -> Unit, modifier: Modifier = Modifier, isEnded: Boolean = false, onNotNow: (() -> Unit)? = null) {
    val colors = MultiTheme.colors
    // The design's 14 dp and its border, which takes room of its own, where MultiCard's is drawn over the content. The
    // buttons take taps 48 dp tall, so 6 dp of what is over and under them is theirs.
    MultiCard(modifier, contentPadding = PaddingValues(start = 15.dp, top = 15.dp, end = 15.dp, bottom = 9.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(
                painterResource(R.drawable.ic_smartphone),
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(20.dp),
            )
            Column {
                Text(
                    text = if (isEnded) SIGNED_OUT_BY_AI_MULTI else ONLY_ON_THIS_PHONE,
                    style = MultiTheme.typography.cardTitle.copy(lineHeight = 21.sp),
                    color = colors.ink,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = if (isEnded) SIGN_IN_TO_KEEP_SYNCING else "Sign in to see the same tasks, notes and events here and on the web.",
                    style = MultiTheme.typography.secondary.copy(fontSize = 13.5.sp, lineHeight = 19.sp),
                    color = colors.muted,
                    modifier = Modifier.padding(top = 2.dp),
                )
                // One under the other where large text leaves a narrow phone no room for both.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    val small = Modifier.heightIn(min = 36.dp)
                    val padding = PaddingValues(horizontal = 12.dp)
                    val label = MultiTheme.typography.cardTitle.copy(fontSize = 13.5.sp, lineHeight = 19.sp)
                    Button(onSignIn, small, shape = MaterialTheme.shapes.small, contentPadding = padding) { Text("Sign in", style = label) }
                    if (onNotNow != null) {
                        TextButton(
                            onClick = onNotNow,
                            shape = MaterialTheme.shapes.small,
                            colors = ButtonDefaults.textButtonColors(contentColor = colors.muted),
                            contentPadding = PaddingValues(horizontal = 13.dp), // 12, and the design's border, which is transparent.
                            modifier = small,
                        ) { Text("Not now", style = label) }
                    }
                }
            }
        }
    }
}

/**
 * What a page that needs an account shows to someone without one: [what] the
 * page has, over the same words and the same button on every page (#902).
 */
@Composable
fun NeedsAccount(icon: ImageVector, what: String, onSignIn: () -> Unit, modifier: Modifier = Modifier) {
    val who = LocalPageChrome.current.signedIn?.collectAsStateWithLifecycle()?.value
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = MultiTheme.spacing.xl),
    ) {
        Icon(icon, contentDescription = null, tint = MultiTheme.colors.accent, modifier = Modifier.size(44.dp))
        Text(
            text = what,
            style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp),
            color = MultiTheme.colors.muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 300.dp),
        )
        OnlyOnThisPhone(
            onSignIn = onSignIn,
            isEnded = who == WhoIsSignedIn.SignedOutByAiMulti,
            modifier = Modifier
                .padding(top = 6.dp)
                .widthIn(max = 480.dp),
        )
    }
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Narrow, with large text", showBackground = true, backgroundColor = 0xFFF6F8F7, widthDp = 320, fontScale = 2f)
@Composable
private fun OnlyOnThisPhonePreview() {
    MultiTheme {
        Column {
            OnlyOnThisPhone(onSignIn = {}, modifier = Modifier.padding(16.dp), onNotNow = {})
            NeedsAccount(Icons.Outlined.Forum, "Each of your projects on AI Multi has a chat with everyone in it.", onSignIn = {})
        }
    }
}

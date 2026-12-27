package com.example.multi.ui.navigation

import android.content.res.Configuration
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.multi.R
import com.example.multi.ui.components.AccountPicture
import com.example.multi.ui.components.MultiMark
import com.example.multi.ui.components.shrinkToFit
import com.example.multi.ui.theme.MultiTheme
import kotlinx.coroutines.flow.MutableStateFlow

/** Whom the top bar shows as signed in to AI Multi (#895). */
sealed interface WhoIsSignedIn {

    /** The phone hasn't looked yet, which takes a moment when the app starts. */
    data object Unknown : WhoIsSignedIn

    data object Nobody : WhoIsSignedIn

    /** Nobody either, since AI Multi ended the sign-in: it has their work as well, up to that day (#902). */
    data object SignedOutByAiMulti : WhoIsSignedIn

    /**
     * @property name what AI Multi calls them, or null while the phone doesn't know it.
     * @property accountId AI Multi's ID of their account, or null before the first sync.
     */
    data class Person(val name: String?, val accountId: String?) : WhoIsSignedIn
}

/** What is between the bar's parts. */
private val Gap = 2.dp

/**
 * The top bar of every page with ☰ (#895): ☰, AI Multi's mark, which opens
 * Home, the page's own [actions], Search, and at the end the picture of whoever
 * is signed in, or a Sign in button. Everything is the size it has in a phone's
 * browser, where it's `TopBar` in AI Multi's top-bar.tsx: 56 dp tall on `canvas`.
 *
 * Every button is 48 dp to a finger. Where large text or a narrow screen leaves
 * less room than the words need, "AI Multi" and "Sign in" get smaller together,
 * so that both stay whole.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopBar(chrome: PageChrome, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    val colors = MultiTheme.colors
    Surface(color = colors.canvas, contentColor = colors.ink, modifier = modifier.fillMaxWidth()) {
        Layout(
            content = {
                BarButton(R.drawable.ic_menu, 22.dp, "Open the menu", chrome.openMenu)
                MultiMark(
                    Modifier
                        .padding(start = Gap)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClickLabel = "Open Home", role = Role.Button, onClick = chrome.openHome)
                        .height(48.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(Gap), verticalAlignment = Alignment.CenterVertically) {
                    actions()
                    BarButton(R.drawable.ic_search, 21.dp, "Search", chrome.openSearch)
                }
                when (val who = chrome.signedIn?.collectAsStateWithLifecycle()?.value) {
                    null -> Unit
                    // The room that a picture takes, so that nothing moves when it comes.
                    WhoIsSignedIn.Unknown -> Spacer(Modifier.size(48.dp))
                    WhoIsSignedIn.Nobody, WhoIsSignedIn.SignedOutByAiMulti -> SignInButton(chrome.openAccount)
                    is WhoIsSignedIn.Person -> AccountButton(who, chrome.openAccount)
                }
            },
            measurePolicy = BarRow,
            modifier = Modifier
                .windowInsetsPadding(TopAppBarDefaults.windowInsets)
                .height(56.dp)
                .padding(horizontal = 4.dp),
        )
    }
}

/** An icon button that takes taps 48 dp wide, with the web's own icon, from Lucide, [size] wide. */
@Composable
private fun BarButton(@DrawableRes icon: Int, size: Dp, name: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Icon(painterResource(icon), contentDescription = name, modifier = Modifier.size(size))
    }
}

@Composable
private fun AccountButton(who: WhoIsSignedIn.Person, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        AccountPicture(
            name = who.name,
            accountId = who.accountId,
            modifier = Modifier.semantics { contentDescription = listOfNotNull("Account", who.name).joinToString() },
        )
    }
}

/** It's drawn 36 dp tall, or more with large text, and takes taps 48 dp tall. */
@Composable
private fun SignInButton(onClick: () -> Unit) {
    val colors = MultiTheme.colors
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = colors.accentSoft,
        contentColor = colors.accent,
        modifier = Modifier
            .padding(end = 8.dp)
            .heightIn(min = 36.dp)
            .semantics { role = Role.Button },
    ) {
        SignInWords()
    }
}

/** What is on the round Sign in button, here and in the menu. */
@Composable
internal fun SignInWords() {
    Text(
        text = "Sign in",
        style = MultiTheme.typography.cardTitle,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        modifier = Modifier
            .wrapContentHeight()
            .padding(horizontal = 14.dp)
            .shrinkToFit(),
    )
}

/**
 * Puts the bar's parts in a row, with the free room after ☰ and the mark. When
 * there's too little of it, the parts with a word that shrinks to fit share
 * what the others leave, so that each word is as much smaller as the other.
 */
private object BarRow : MeasurePolicy {

    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val (width, height) = constraints.maxWidth to constraints.maxHeight
        val gap = Gap.roundToPx()
        val least = measurables.map { it.minIntrinsicWidth(height) }
        val most = measurables.map { it.maxIntrinsicWidth(height) }
        val room = width - gap * (measurables.size - 1) - least.sum()
        val share = (room.toFloat() / (most.sum() - least.sum()).coerceAtLeast(1)).coerceIn(0f, 1f)
        val parts = measurables.mapIndexed { index, part ->
            part.measure(Constraints(maxWidth = least[index] + ((most[index] - least[index]) * share).toInt(), maxHeight = height))
        }
        val free = width - parts.sumOf { it.width } - gap * (parts.size - 1)
        return layout(width, height) {
            var x = 0
            parts.forEachIndexed { index, part ->
                if (index == 2) x += free
                part.placeRelative(x, (height - part.height) / 2)
                x += part.width + gap
            }
        }
    }
}

@Preview(name = "Light", widthDp = 412)
@Preview(name = "Dark", widthDp = 412, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Narrow, with large text", widthDp = 320, fontScale = 2f)
@Composable
private fun TopBarPreview() {
    MultiTheme {
        Column {
            listOf(WhoIsSignedIn.Person("Ana Ruiz", "ana"), WhoIsSignedIn.Nobody).forEach {
                TopBar(PageChrome(isTopLevel = true, signedIn = MutableStateFlow(it)))
            }
        }
    }
}

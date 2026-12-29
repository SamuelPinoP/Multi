package com.example.multi.ui.navigation

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import com.example.multi.ui.account.ComingWork
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow

/**
 * What the app's shell tells a screen about its place (#758), so its top bar
 * can show the menu or Back.
 *
 * @property isTopLevel whether the screen is the first one of its section, as
 *   the notes list is: it has the [TopBar] with the menu and Multi's mark
 *   instead of Back.
 * @property openMenu slides the menu in.
 * @property openHome opens Home, as its tab does.
 * @property openSearch opens Search over the screen (#765).
 * @property signedIn whom the bar shows as signed in to AI Multi (#895), or
 *   null in a build without its address.
 * @property openAccount opens the account sheet over the screen (#900), to sign in or out.
 * @property comingWork how the account's work comes after signing in, for the
 *   line under the bar (#908), and [getWork] tries again. Null in a build
 *   without AI Multi's address.
 * @property scrollToTop says when the person taps the tab that's lit while
 *   this screen is in front, to go back to its top.
 * @property isWhole tells the shell that the screen has all that it shows,
 *   such as its list. Until then, the page before stays on the screen (#959).
 */
@Immutable
class PageChrome(
    val isTopLevel: Boolean = false,
    val openMenu: () -> Unit = {},
    val openHome: () -> Unit = {},
    val openSearch: () -> Unit = {},
    val signedIn: StateFlow<WhoIsSignedIn>? = null,
    val openAccount: () -> Unit = {},
    val comingWork: StateFlow<ComingWork?>? = null,
    val getWork: () -> Unit = {},
    val scrollToTop: Flow<Unit> = emptyFlow(),
    val isWhole: () -> Unit = {},
)

/** The [PageChrome] of the screen being drawn. Outside the shell, as in a test of one screen, it's a page with Back. */
val LocalPageChrome = staticCompositionLocalOf { PageChrome() }

/** Goes back to the top of [state]'s list when the person taps the tab they're on. */
@Composable
fun ScrollsToTopOnReselect(state: LazyListState) {
    val scrollToTop = LocalPageChrome.current.scrollToTop
    LaunchedEffect(state, scrollToTop) { scrollToTop.collect { state.animateScrollToItem(0) } }
}

/** Goes back to the top of [state]'s page when the person taps the tab they're on. */
@Composable
fun ScrollsToTopOnReselect(state: ScrollState) {
    val scrollToTop = LocalPageChrome.current.scrollToTop
    LaunchedEffect(state, scrollToTop) { scrollToTop.collect { state.animateScrollTo(0) } }
}

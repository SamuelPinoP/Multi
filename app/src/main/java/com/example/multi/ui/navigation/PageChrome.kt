package com.example.multi.ui.navigation

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * What the app's shell tells a screen about its place (#758), so its top bar
 * can show the menu or Back.
 *
 * @property isTopLevel whether the screen is the first one of its section, as
 *   the Notes tab's list is: its top bar opens the menu and shows Multi's mark
 *   instead of Back.
 * @property openMenu slides the menu in.
 * @property openSearch opens Search over the screen (#765).
 * @property scrollToTop says when the person taps the tab that's lit while
 *   this screen is in front, to go back to its top.
 */
@Immutable
class PageChrome(
    val isTopLevel: Boolean = false,
    val openMenu: () -> Unit = {},
    val openSearch: () -> Unit = {},
    val scrollToTop: Flow<Unit> = emptyFlow(),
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

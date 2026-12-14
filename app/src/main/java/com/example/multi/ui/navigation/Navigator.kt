package com.example.multi.ui.navigation

import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController

/**
 * How the screen of [entry] goes to other screens. It works only while that
 * screen is the one in front, so a second tap while the next screen comes in
 * opens nothing twice and goes back only once.
 *
 * @param keep keeps a screen as the one that the app reopens on.
 */
class Navigator(
    private val controller: NavHostController,
    private val entry: NavBackStackEntry,
    private val keep: (Screen) -> Unit,
) {
    private val isInFront: Boolean get() = controller.currentBackStackEntry?.id == entry.id

    /** Opens [screen] over this one. */
    fun open(screen: Screen) {
        if (isInFront) controller.navigate(screen.route)
    }

    /** Opens [screen] in place of this one, so Back goes to the screen below. */
    fun replaceWith(screen: Screen) {
        if (isInFront) {
            controller.navigate(screen.route) {
                popUpTo(entry.destination.id) { inclusive = true }
            }
        }
    }

    /** Closes this screen. */
    fun back() {
        if (isInFront) controller.popBackStack()
    }

    /** Closes every screen but the first one and opens [screen] over that, as the app does when it opens. */
    fun startOver(screen: Screen) {
        if (isInFront) controller.navigate(screen.route) { popUpTo(ScreenTypes.home.pattern) }
    }

    /** Stays on this screen, but the app reopens on [screen], which shows what this one has now. */
    fun becomes(screen: Screen) {
        if (isInFront) keep(screen)
    }
}

/**
 * Opens a screen asked for from outside the app ([linkIntent]), or the one the
 * app opens on, over the one in front, unless it's the one in front already.
 */
internal fun NavHostController.openLink(screen: Screen) {
    val current = currentBackStackEntry?.screen()
    val alreadyOpen = current == screen || (current is Screen.Note && screen is Screen.Note && current.id == screen.id)
    if (!alreadyOpen) navigate(screen.route)
}

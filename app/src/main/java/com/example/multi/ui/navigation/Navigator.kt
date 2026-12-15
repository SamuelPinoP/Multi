package com.example.multi.ui.navigation

import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController

/**
 * How the screen of [entry] goes to other screens. It works only while that
 * screen is the one in front, so a second tap while the next screen comes in
 * opens nothing twice and goes back only once.
 *
 * @param sections moves between the app's sections (#758).
 * @param keep keeps a screen as the one that the app reopens on.
 * @param show shows a screen in its own section ([Sections.show]), which the
 *   app's shell does for a new task by opening its sheet instead.
 */
class Navigator(
    private val controller: NavController,
    private val entry: NavBackStackEntry,
    private val sections: Sections,
    private val keep: (Screen) -> Unit,
    private val show: (Screen) -> Unit = sections::show,
) {
    private val isInFront: Boolean get() = controller.currentBackStackEntry?.id == entry.id

    /** Opens [screen] over this one, in the same section. */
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

    /** Opens [section] with the screens it had, as its tab does. */
    fun open(section: Section) {
        if (isInFront) sections.open(section)
    }

    /** Opens [screen] in its own section, as a link from outside the app does ([Sections.show]). */
    fun go(screen: Screen) {
        if (isInFront) show(screen)
    }

    /** Stays on this screen, but the app reopens on [screen], which shows what this one has now. */
    fun becomes(screen: Screen) {
        if (isInFront) keep(screen)
    }
}

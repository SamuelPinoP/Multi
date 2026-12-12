package com.example.multi.ui.navigation

import android.content.Context
import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.navigation.createGraph
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** How a screen goes to others: once per tap, however fast the taps come. */
@RunWith(RobolectricTestRunner::class)
class NavigatorTest {

    private val controller = NavHostController(ApplicationProvider.getApplicationContext<Context>()).apply {
        navigatorProvider.addNavigator(ComposeNavigator())
        graph = createGraph(startDestination = ScreenTypes.home.pattern) {
            ScreenTypes.all.forEach { type -> composable(type.pattern, type.arguments) {} }
        }
    }

    /** The navigator of the screen in front, as that screen has it. */
    private fun front() = Navigator(controller, checkNotNull(controller.currentBackStackEntry))

    private val inFront: Screen? get() = controller.currentBackStackEntry?.screen()
    private val below: Screen? get() = controller.previousBackStackEntry?.screen()

    @Test
    fun twoTapsOnTheSameScreen_openOneScreen() {
        val home = front()
        home.open(Screen.Notes)
        home.open(Screen.Notes)

        assertEquals(Screen.Notes, inFront)
        assertEquals(Screen.Home, below)
    }

    @Test
    fun twoTapsOnBack_goBackOnce() {
        front().open(Screen.Notes)
        front().open(Screen.Note(5))
        val note = front()
        note.back()
        note.back()

        assertEquals(Screen.Notes, inFront)
    }

    @Test
    fun replacing_leavesTheScreenBelow() {
        front().open(Screen.Notes)
        front().open(Screen.AudioNote)
        front().replaceWith(Screen.Note(5))

        assertEquals(Screen.Note(5), inFront)
        assertEquals(Screen.Notes, below)
    }

    @Test
    fun aLink_opensOverTheScreenInFront() {
        front().open(Screen.WeeklyGoals())
        controller.openLink(Screen.Note(5))

        assertEquals(Screen.Note(5), inFront)
        assertEquals(Screen.WeeklyGoals(), below)
    }

    @Test
    fun aLinkToTheScreenInFront_opensNothing() {
        front().open(Screen.Note(5, backToNotes = true))
        controller.openLink(Screen.Note(5))
        assertEquals(Screen.Home, below)

        controller.openLink(Screen.Note(6))
        assertEquals(Screen.Note(6), inFront)
        assertEquals(Screen.Note(5, backToNotes = true), below)
    }
}

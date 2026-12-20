package com.example.multi.ui.components

import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.roundToIntRect
import androidx.core.view.drawToBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.SegmentPage
import com.example.multi.ui.navigation.AppMenu
import com.example.multi.ui.navigation.LocalPageChrome
import com.example.multi.ui.navigation.PageChrome
import com.example.multi.ui.navigation.Section
import com.example.multi.ui.theme.DarkMultiColors
import com.example.multi.ui.theme.LightMultiColors
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Multi's mark in the top bar and in the menu: its "M" stays in its square, however big the phone's text is (#830). */
@RunWith(AndroidJUnit4::class)
class MultiMarkTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var isDark by mutableStateOf(false)
    private var fontScale by mutableFloatStateOf(1f)
    private lateinit var screen: View

    private fun show(content: @Composable () -> Unit) = composeRule.setContent {
        screen = LocalView.current
        MultiTheme(darkTheme = isDark) {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, fontScale),
                content = content,
            )
        }
    }

    private fun showTopBar() = show {
        CompositionLocalProvider(LocalPageChrome provides PageChrome(isTopLevel = true)) {
            SegmentPage(title = "Notes", onBack = {}) {}
        }
    }

    private fun showMenu() = show {
        AppMenu(
            current = Section.NOTES,
            offersAi = true,
            trashCount = 0,
            isDark = isDark,
            onOpen = {},
            onSwitchTheme = {},
            onClose = {},
        )
    }

    /** The square, then the letter as it's drawn in it: one that is cut or gone still has its place in the layout. */
    private fun squareAndLetter(): Pair<Rect, Rect> {
        val square = composeRule.onNodeWithText("M", useUnmergedTree = true).fetchSemanticsNode()
            .layoutInfo.parentInfo!!.coordinates.boundsInRoot()
        val picture = composeRule.runOnIdle { screen.drawToBitmap() }
        val color = (if (isDark) DarkMultiColors else LightMultiColors).accentInk.toArgb()
        val inside = square.roundToIntRect()
        val points = (inside.top until inside.bottom).flatMap { y ->
            (inside.left until inside.right).filter { x -> picture.getPixel(x, y) == color }.map { x -> Offset(x.toFloat(), y.toFloat()) }
        }
        assertTrue("The square is empty at $fontScale, dark: $isDark", points.isNotEmpty())
        return square to Rect(points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x } + 1, points.maxOf { it.y } + 1)
    }

    private fun assertLetterStaysInTheMiddle() = listOf(false, true).forEach { dark ->
        listOf(1f, 1.3f, 2f).forEach { scale ->
            composeRule.runOnIdle {
                isDark = dark
                fontScale = scale
            }
            val (square, letter) = squareAndLetter()
            val where = "The letter, $letter, in its square, $square, at $scale, dark: $dark."
            val oneDp = composeRule.density.density
            assertEquals("$where From left to right", square.center.x, letter.center.x, oneDp)
            assertEquals("$where From top to bottom", square.center.y, letter.center.y, oneDp)
            assertEquals("$where A whole M is 10 dp tall", 10 * oneDp, letter.height, oneDp)
        }
    }

    @Test
    fun inTheTopBar_theLetterStaysInTheMiddleOfItsSquare() {
        showTopBar()

        assertLetterStaysInTheMiddle()
    }

    @Test
    fun inTheMenu_theLetterStaysInTheMiddleOfItsSquare() {
        showMenu()

        assertLetterStaysInTheMiddle()
    }

    @Test
    fun inTheMenu_talkBackReadsTheMarkOnce() {
        showMenu()

        composeRule.onNodeWithContentDescription("Multi").assertExists()
        composeRule.onNodeWithText("Multi").assertDoesNotExist()
        composeRule.onNodeWithText("M").assertDoesNotExist()
    }
}

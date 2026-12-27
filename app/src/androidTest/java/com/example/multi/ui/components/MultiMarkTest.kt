package com.example.multi.ui.components

import android.content.Context
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.core.graphics.alpha
import androidx.core.graphics.blue
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.green
import androidx.core.graphics.red
import androidx.core.view.drawToBitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.R
import com.example.multi.SegmentPage
import com.example.multi.ui.navigation.AppMenu
import com.example.multi.ui.navigation.AppMenuActions
import com.example.multi.ui.navigation.LocalPageChrome
import com.example.multi.ui.navigation.MenuState
import com.example.multi.ui.navigation.PageChrome
import com.example.multi.ui.navigation.Section
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * AI Multi's mark in the top bar and in the menu: the logo, five woven
 * arrows in their own soft colors, shows as it's drawn in light and dark and with
 * any size of text (#844, #871, #877), and TalkBack reads the mark once.
 */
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
            state = MenuState(),
            current = Section.NOTES,
            openProjects = emptySet(),
            offersAi = true,
            signedIn = null,
            actions = AppMenuActions({}, {}, {}, {}, {}, { _, _ -> }, {}, {}),
        )
    }

    /**
     * The biggest difference in color between the logo on the screen and its drawing, from 0 to 1: the arrows in
     * their own colors, and between and round them what is behind the mark. The logo is [logoDp] wide, at the
     * start of the mark. The pixels at the arrows' edges don't count: Compose and Android smooth them a little
     * differently.
     */
    private fun differenceFromTheDrawing(logoDp: Int): Float {
        val side = (logoDp * composeRule.density.density).roundToInt()
        // A copy of its own: otherwise Android may take the picture it last made of it, in another size, and scale it.
        val logo = ApplicationProvider.getApplicationContext<Context>().getDrawable(R.drawable.logo)!!.mutate()
        val drawing = logo.toBitmap(side, side)
        val mark = composeRule.onNodeWithContentDescription("AI Multi").fetchSemanticsNode().boundsInRoot
        val left = mark.left.roundToInt()
        val top = (mark.top + (mark.height - side) / 2).roundToInt()
        val picture = composeRule.runOnIdle { screen.drawToBitmap() }
        val behind = picture.getPixel(left, top)

        var difference = 0f
        var arrows = 0
        var gaps = 0
        for (y in 1 until side - 1) {
            for (x in 1 until side - 1) {
                val alphas = (y - 1..y + 1).flatMap { row -> (x - 1..x + 1).map { drawing.getPixel(it, row).alpha } }
                val expected = when {
                    alphas.all { it == 255 } -> drawing.getPixel(x, y).also { arrows++ }
                    alphas.all { it == 0 } -> behind.also { gaps++ }
                    else -> continue
                }
                val seen = picture.getPixel(left + x, top + y)
                difference = maxOf(
                    difference,
                    abs(expected.red - seen.red) / 255f,
                    abs(expected.green - seen.green) / 255f,
                    abs(expected.blue - seen.blue) / 255f,
                )
            }
        }
        val all = side * side
        assertTrue("The drawing has arrows and gaps: $arrows and $gaps of $all pixels", arrows > all / 8 && gaps > all / 4)
        return difference
    }

    private fun assertTheLogoIsAsDrawnInBothThemes_withAnySizeOfText(logoDp: Int) {
        for (dark in listOf(false, true)) {
            for (scale in listOf(1f, 1.3f, 2f)) {
                composeRule.runOnIdle {
                    isDark = dark
                    fontScale = scale
                }
                assertEquals("Dark: $dark, text at $scale. Different from the drawing by", 0f, differenceFromTheDrawing(logoDp), 0.05f)
            }
        }
    }

    @Test
    fun inTheTopBar_theLogoIsAsDrawnInLightAndDark_withAnySizeOfText() {
        showTopBar()

        assertTheLogoIsAsDrawnInBothThemes_withAnySizeOfText(logoDp = 28)
    }

    @Test
    fun inTheMenu_theLogoIsAsDrawnInLightAndDark_withAnySizeOfText() {
        showMenu()

        assertTheLogoIsAsDrawnInBothThemes_withAnySizeOfText(logoDp = 32)
    }

    @Test
    fun inTheMenu_talkBackReadsTheMarkOnce() {
        showMenu()

        composeRule.onNodeWithContentDescription("AI Multi").assertExists()
        composeRule.onNodeWithText("AI Multi").assertDoesNotExist()
    }
}

package com.example.multi.ui.components

import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.core.view.drawToBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.SegmentPage
import com.example.multi.ui.navigation.AppMenu
import com.example.multi.ui.navigation.LocalPageChrome
import com.example.multi.ui.navigation.PageChrome
import com.example.multi.ui.navigation.Section
import com.example.multi.ui.theme.LightMultiColors
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Multi's mark in the top bar and in the menu: the logo, white arrows round a
 * white hub on seafoam, looks the same in light and dark and with any size of
 * text (#844, #848), and TalkBack reads the mark once.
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
            current = Section.NOTES,
            offersAi = true,
            trashCount = 0,
            isDark = isDark,
            onOpen = {},
            onSwitchTheme = {},
            onClose = {},
            unreadChats = null,
        )
    }

    /**
     * What the logo's square shows: how much of it the arrows and the hub cover, how many
     * pixels are neither of the logo's two colors nor a blend of them at an edge, and the
     * color in its middle.
     */
    private data class Logo(val arrows: Float, val otherColors: Int, val middle: Color)

    /** The circle inside the logo's 26 dp square, which its round corners leave whole, in pixels. */
    private val radius get() = 13 * composeRule.density.density - 1

    private fun logo(): Logo {
        // The mark is the logo's 26 dp square, then the word, in a row centered from top to bottom.
        val mark = composeRule.onNodeWithContentDescription("AI Multi").fetchSemanticsNode().boundsInRoot
        val side = 26 * composeRule.density.density
        val square = Rect(mark.left, mark.center.y - side / 2, mark.left + side, mark.center.y + side / 2)
        val picture = composeRule.runOnIdle { screen.drawToBitmap() }
        var inside = 0
        var arrows = 0f
        var other = 0
        for (y in square.top.roundToInt() until square.bottom.roundToInt()) {
            for (x in square.left.roundToInt() until square.right.roundToInt()) {
                if (hypot(x + 0.5f - square.center.x, y + 0.5f - square.center.y) > radius) continue
                inside++
                val share = Color(picture.getPixel(x, y)).logoShare()
                if (share == null) other++ else arrows += share
            }
        }
        val middle = Color(picture.getPixel(square.center.x.toInt(), square.center.y.toInt()))
        return Logo(arrows / inside, other, middle)
    }

    /**
     * How far a pixel is from the logo's seafoam ground to its white: 0 on the ground, 1 on an
     * arrow or the hub, and between at an edge, where the two mix. Null for any other color.
     */
    private fun Color.logoShare(): Float? {
        val from = LightMultiColors.logoGround
        val to = LightMultiColors.logo
        val share = (green - from.green) / (to.green - from.green)
        val mixed = share in -0.01f..1.01f &&
            abs(from.red + (to.red - from.red) * share - red) < 0.02f &&
            abs(from.blue + (to.blue - from.blue) * share - blue) < 0.02f
        return if (mixed) share.coerceIn(0f, 1f) else null
    }

    private fun assertTheLogoIsTheSameInBothThemes_withAnySizeOfText() {
        // The five arrows and the hub are 2,521 of the 10,000 square units of their 100 × 100
        // drawing, and the drawing is 21 dp wide.
        val unit = 21 * composeRule.density.density / 100
        val drawn = 2521 * unit * unit / (PI.toFloat() * radius * radius)
        val seen = mutableListOf<Pair<String, Logo>>()
        for (dark in listOf(false, true)) {
            for (scale in listOf(1f, 1.3f, 2f)) {
                composeRule.runOnIdle {
                    isDark = dark
                    fontScale = scale
                }
                seen += "Dark: $dark, text at $scale" to logo()
            }
        }
        for ((where, logo) in seen) {
            assertEquals("$where. Pixels in colors that aren't the logo's", 0, logo.otherColors)
            assertEquals("$where. The middle, the hub", LightMultiColors.logo, logo.middle)
            assertEquals("$where. The logo's share of the circle, as drawn", drawn, logo.arrows, 0.02f)
            assertEquals("$where. The arrows, as in light at 100%", seen.first().second.arrows, logo.arrows, 0.01f)
        }
    }

    @Test
    fun inTheTopBar_theLogoLooksTheSameInLightAndDark_withAnySizeOfText() {
        showTopBar()

        assertTheLogoIsTheSameInBothThemes_withAnySizeOfText()
    }

    @Test
    fun inTheMenu_theLogoLooksTheSameInLightAndDark_withAnySizeOfText() {
        showMenu()

        assertTheLogoIsTheSameInBothThemes_withAnySizeOfText()
    }

    @Test
    fun inTheMenu_talkBackReadsTheMarkOnce() {
        showMenu()

        composeRule.onNodeWithContentDescription("AI Multi").assertExists()
        composeRule.onNodeWithText("AI Multi").assertDoesNotExist()
    }
}

package com.example.multi.ui.components

import android.content.Context
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.core.graphics.drawable.toBitmap
import androidx.core.view.drawToBitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.R
import com.example.multi.SegmentPage
import com.example.multi.ui.navigation.AppMenu
import com.example.multi.ui.navigation.LocalPageChrome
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
 * AI Multi's mark in the top bar and in the menu: the logo, a ribbon in its own
 * soft colors, shows as it's drawn in light and dark and with any size of text
 * (#844, #871), and TalkBack reads the mark once.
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
        )
    }

    /**
     * The biggest difference in color between the logo on the screen and its drawing, from 0 to 1,
     * wherever the ribbon hides what is behind it: 28 dp wide, at the start of the mark.
     */
    private fun differenceFromTheDrawing(): Float {
        val side = (28 * composeRule.density.density).roundToInt()
        val drawing = ApplicationProvider.getApplicationContext<Context>().getDrawable(R.drawable.logo)!!.toBitmap(side, side)
        val mark = composeRule.onNodeWithContentDescription("AI Multi").fetchSemanticsNode().boundsInRoot
        val left = mark.left.roundToInt()
        val top = (mark.top + (mark.height - side) / 2).roundToInt()
        val picture = composeRule.runOnIdle { screen.drawToBitmap() }
        var difference = 0f
        var ribbon = 0
        for (y in 0 until side) {
            for (x in 0 until side) {
                val drawn = Color(drawing.getPixel(x, y))
                if (drawn.alpha < 1f) continue
                ribbon++
                val seen = Color(picture.getPixel(left + x, top + y))
                difference = maxOf(difference, abs(drawn.red - seen.red), abs(drawn.green - seen.green), abs(drawn.blue - seen.blue))
            }
        }
        // The ribbon covers about 42% of its drawing, a little less without the pixels at its edges.
        assertTrue("The drawing has a ribbon: $ribbon of ${side * side} pixels", ribbon > side * side * 0.3f)
        return difference
    }

    private fun assertTheLogoIsAsDrawnInBothThemes_withAnySizeOfText() {
        for (dark in listOf(false, true)) {
            for (scale in listOf(1f, 1.3f, 2f)) {
                composeRule.runOnIdle {
                    isDark = dark
                    fontScale = scale
                }
                assertEquals("Dark: $dark, text at $scale. Different from the drawing by", 0f, differenceFromTheDrawing(), 0.05f)
            }
        }
    }

    @Test
    fun inTheTopBar_theLogoIsAsDrawnInLightAndDark_withAnySizeOfText() {
        showTopBar()

        assertTheLogoIsAsDrawnInBothThemes_withAnySizeOfText()
    }

    @Test
    fun inTheMenu_theLogoIsAsDrawnInLightAndDark_withAnySizeOfText() {
        showMenu()

        assertTheLogoIsAsDrawnInBothThemes_withAnySizeOfText()
    }

    @Test
    fun inTheMenu_talkBackReadsTheMarkOnce() {
        showMenu()

        composeRule.onNodeWithContentDescription("AI Multi").assertExists()
        composeRule.onNodeWithText("AI Multi").assertDoesNotExist()
    }
}

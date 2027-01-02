package com.example.multi

import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.view.drawToBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.ui.aibar.LocalAiBarSpace
import com.example.multi.ui.navigation.LocalPageChrome
import com.example.multi.ui.navigation.PageChrome
import com.example.multi.ui.theme.DarkMultiColors
import com.example.multi.ui.theme.LightMultiColors
import com.example.multi.ui.theme.MultiColors
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.trash.TrashActions
import com.example.multi.ui.trash.TrashScreen
import com.example.multi.ui.trash.TrashUiState
import com.example.multi.ui.trash.trashItems
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.roundToInt

/** Behind what's on it, a page has one color from top to bottom, `canvas`, as the web's have (#957). */
@RunWith(AndroidJUnit4::class)
class PageColorTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var isDark by mutableStateOf(false)
    private var isTopLevel by mutableStateOf(false)
    private lateinit var screen: View

    /** Shows a page with [content], and room for the AI bar at its end. */
    private fun showPage(content: @Composable () -> Unit) = composeRule.setContent {
        screen = LocalView.current
        MultiTheme(darkTheme = isDark) {
            CompositionLocalProvider(
                LocalPageChrome provides PageChrome(isTopLevel = isTopLevel),
                LocalAiBarSpace provides 72.dp,
            ) {
                SegmentPage(title = "Page", onBack = {}, content = content)
            }
        }
    }

    private fun inLightAndDark(check: (theme: String, colors: MultiColors) -> Unit) {
        composeRule.runOnIdle { isDark = false }
        check("light", LightMultiColors)
        composeRule.runOnIdle { isDark = true }
        check("dark", DarkMultiColors)
    }

    /** Each color down the left edge of the screen, where a page has nothing of its own, from [top] to the end. */
    private fun colorsDownTheEdge(top: Int = 0): List<String> {
        val picture = composeRule.runOnIdle { screen.drawToBitmap() }
        return (top until picture.height).map { picture.getPixel(0, it).hex() }.distinct()
    }

    private fun Int.hex() = "#%06x".format(this and 0xffffff)
    private fun Color.hex() = toArgb().hex()

    @Test
    fun aPage_hasOneColorFromTopToBottom() {
        showPage {}

        inLightAndDark { theme, colors ->
            for (first in listOf(true, false)) {
                composeRule.runOnIdle { isTopLevel = first }
                assertEquals("In $theme, the first page of a section: $first", listOf(colors.canvas.hex()), colorsDownTheEdge())
            }
        }
    }

    /** The Trash's rows are on `surface`, and only they are: it went on to the end of the page, however few they were. */
    @Test
    fun theTrash_hasThePagesColorUnderItsLastRow() {
        val day = 24 * 60 * 60 * 1000L
        val note = TrashedNote(id = 1, header = "Summer recipes", content = "Gazpacho", created = 0, deleted = day)
        showPage {
            TrashScreen(
                state = TrashUiState(items = trashItems(notes = listOf(note), events = emptyList(), tasks = emptyList()), isLoading = false),
                actions = TrashActions({}, {}, {}, {}, {}, {}),
                now = 2 * day,
            )
        }

        inLightAndDark { theme, colors ->
            val row = composeRule.onNode(hasText("Summer recipes") and hasClickAction()).fetchSemanticsNode().boundsInRoot
            val underTheRow = row.bottom + with(composeRule.density) { 2.dp.toPx() } // Past the line that ends the rows.
            assertEquals("On the row, in $theme", colors.surface.hex(), colorsDownTheEdge(row.center.y.roundToInt()).first())
            assertEquals("Under it, in $theme", listOf(colors.canvas.hex()), colorsDownTheEdge(underTheRow.roundToInt()))
        }
    }
}

package com.example.multi.ui.home

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * Home's three numbers (#903): what each counts shows whole on any phone, where it said "Done this w…", and they have
 * the web's sizes, those of `Stat` in AI Multi's page.tsx, in a browser 412 px wide. The side-by-side check (#896)
 * compares the pictures.
 */
@RunWith(AndroidJUnit4::class)
class HomeNumbersTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var width by mutableStateOf(412)
    private var fontScale by mutableStateOf(1f)

    private fun show() = composeRule.setContent {
        CompositionLocalProvider(LocalDensity provides Density(density = 2f, fontScale)) {
            MultiTheme {
                HomeScreen(
                    state = HomeUiState(today = LocalDate.of(2026, 12, 7), greeting = "Good morning", isLoading = false),
                    quickAddText = "",
                    actions = HomeActions({ true }, { true }, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}),
                    modifier = Modifier.width(width.dp),
                )
            }
        }
    }

    /** How the words over a number are drawn. */
    private fun label(name: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText(name, useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        return layouts.single()
    }

    @Test
    fun whatANumberCounts_isNeverCut_howeverSmallThePhoneOrLargeItsText() {
        show()
        for (phone in listOf(412, 360, 320)) {
            for (text in listOf(1f, 1.3f, 2f)) {
                composeRule.runOnIdle {
                    width = phone
                    fontScale = text
                }
                composeRule.waitForIdle()
                for (name in listOf("Due today", "Overdue", "Done this week")) {
                    val what = "$name on a phone $phone dp wide with its text at $text"
                    val layout = label(name)
                    // Not hasVisualOverflow: it says so of any words narrower than the room they have.
                    assertFalse(what, layout.didOverflowHeight || layout.isLineEllipsized(layout.lineCount - 1))
                    if (phone >= 360 && text == 1f) assertEquals(what, 1, layout.lineCount)
                }
            }
        }
    }

    @Test
    fun theNumbers_haveTheWebsSizes() {
        show()
        for (name in listOf("Due today", "Overdue", "Done this week")) {
            composeRule.onNode(hasContentDescription("$name: 0", substring = true) and hasClickAction())
                .assertWidthIsEqualTo(125.33.dp)
                .assertHeightIsEqualTo(90.dp)
            composeRule.onNodeWithText(name, useUnmergedTree = true).assertHeightIsEqualTo(16.dp)
        }
    }
}

package com.example.multi.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** How the segmented control shares its width, with the Trash's four words on a small phone (#764). */
@RunWith(AndroidJUnit4::class)
class SegmentedControlTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val words = listOf("All", "Notes", "Events", "Tasks")

    /** Shows [words], [selected] one of them, as wide as a page of a 360 dp phone has room for. */
    private fun show(fontScale: Float, selected: String) = composeRule.setContent {
        MultiTheme {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                Box(Modifier.width(328.dp)) {
                    SegmentedControl(options = words, selected = selected, onSelect = {}, label = { it })
                }
            }
        }
    }

    private fun widthOf(word: String): Float {
        val segment = hasText(word) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        return composeRule.onNode(segment).fetchSemanticsNode().boundsInRoot.width
    }

    /** Whether [word] is cut, as "Even…" is. */
    private fun isCut(word: String): Boolean {
        val text = hasText(word) and SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult)
        val config = composeRule.onNode(text, useUnmergedTree = true).fetchSemanticsNode().config
        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.runOnIdle { config[SemanticsActions.GetTextLayoutResult].action!!(layouts) }
        return layouts.single().let { it.isLineEllipsized(it.lineCount - 1) }
    }

    @Test
    fun theSegments_areAsWideAsEachOther() {
        show(fontScale = 1f, selected = "All")

        val widths = words.map(::widthOf)
        assertEquals(widths.max(), widths.min(), 1f) // Whole pixels, so one can have one more.
        words.forEach { assertFalse(it, isCut(it)) }
    }

    @Test
    fun withTheBiggestFont_noWordIsCut_andTheShortOnesMakeRoom() {
        show(fontScale = 2f, selected = "Events")

        words.forEach { assertFalse(it, isCut(it)) }
        assertTrue(widthOf("All") < widthOf("Events"))
    }
}

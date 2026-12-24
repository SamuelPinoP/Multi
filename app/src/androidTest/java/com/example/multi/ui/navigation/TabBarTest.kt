package com.example.multi.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertPositionInRootIsEqualTo
import androidx.compose.ui.test.assertTopPositionInRootIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.ui.theme.MultiColors
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The tabs next to the web's (#897). The sizes are those of `MobileTabs` in AI Multi's app-shell.tsx, in a browser
 * 412 px wide. The side-by-side check (#896) compares the pictures, icons included.
 */
@RunWith(AndroidJUnit4::class)
class TabBarTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var current by mutableStateOf(Section.HOME)
    private lateinit var colors: MultiColors

    /** Shows the bar without the space it leaves for Android's own bar. */
    @OptIn(ExperimentalLayoutApi::class)
    private fun show(fontScale: Float = 1f) = composeRule.setContent {
        CompositionLocalProvider(LocalDensity provides Density(density = 2f, fontScale)) {
            MultiTheme {
                colors = MultiTheme.colors
                Box(Modifier.consumeWindowInsets(WindowInsets.navigationBars)) {
                    TabBar(current = current, onOpen = {}, onNewTask = {}, modifier = Modifier.width(412.dp).testTag(BAR))
                }
            }
        }
    }

    private fun tab(name: String): SemanticsNodeInteraction =
        composeRule.onNode(hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))

    /** The word in the tab [name]. */
    private fun label(name: String): SemanticsNodeInteraction = composeRule.onNode(hasText(name) and !hasClickAction(), useUnmergedTree = true)

    @Test
    fun theTabsAndThePlus_haveTheWebsOrder_placesAndSizes() {
        show()
        mapOf("Home" to 0, "Tasks" to 1, "Calendar" to 3, "Projects" to 4).forEach { (name, slot) ->
            tab(name).assertPositionInRootIsEqualTo((6 + 80 * slot).dp, 1.dp).assertWidthIsEqualTo(80.dp).assertHeightIsEqualTo(52.dp)
            label(name).assertTopPositionInRootIsEqualTo(33.dp).assertHeightIsEqualTo(16.dp)
        }
        composeRule.onNodeWithContentDescription("New task")
            .assertPositionInRootIsEqualTo(184.dp, 8.dp).assertWidthIsEqualTo(44.dp).assertHeightIsEqualTo(44.dp)
        composeRule.onNodeWithTag(BAR).assertHeightIsEqualTo(61.dp)
    }

    @Test
    fun theCurrentTab_isBold_inTheAccent_andASectionFromTheMenu_marksNone() {
        show()
        for (section in listOf(Section.HOME, Section.PROJECTS, Section.NOTES)) {
            composeRule.runOnIdle { current = section }
            Section.tabs.forEach { tab ->
                val isCurrent = tab == section
                val layouts = mutableListOf<TextLayoutResult>()
                composeRule.waitForIdle()
                label(tab.label).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
                val style = layouts.single().layoutInput.style
                val what = "${tab.label} on ${section.label}"
                assertEquals(what, if (isCurrent) FontWeight.Bold else FontWeight.Normal, style.fontWeight)
                assertEquals(what, if (isCurrent) colors.accent else colors.muted, style.color)
            }
        }
    }

    /** The web's grows too, icons and all, with a text size of its own. */
    @Test
    fun theBar_growsWithThePhonesText() {
        show(fontScale = 2f)
        Section.tabs.forEach {
            tab(it.label).assertHeightIsEqualTo(68.dp)
            label(it.label).assertTopPositionInRootIsEqualTo(33.dp).assertHeightIsEqualTo(32.dp)
        }
        composeRule.onNodeWithTag(BAR).assertHeightIsEqualTo(77.dp)
    }

    private companion object {
        const val BAR = "bar"
    }
}

package com.example.multi.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.Label
import com.example.multi.ui.home.HomeActions
import com.example.multi.ui.home.HomeScreen
import com.example.multi.ui.home.HomeUiState
import com.example.multi.ui.home.QUICK_ADD_LABEL
import com.example.multi.ui.search.SearchField
import com.example.multi.ui.theme.DarkMultiColors
import com.example.multi.ui.theme.LightMultiColors
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import kotlin.math.abs

/**
 * Chips, buttons and text fields have one look on every page, AI Multi's (#1017). The side-by-side check (#896) compares their
 * colors and letters with the web's, and `DialogsTest` sees to it that the pages use these buttons.
 */
@RunWith(AndroidJUnit4::class)
class OneLookTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var isDark by mutableStateOf(false)
    private var fontScale by mutableStateOf(1f)
    private val pressed = mutableListOf<String>()

    private val colors get() = if (isDark) DarkMultiColors else LightMultiColors
    private val isButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    private fun show(content: @Composable () -> Unit) = composeRule.setContent {
        CompositionLocalProvider(LocalDensity provides Density(SCALE, fontScale)) {
            MultiTheme(darkTheme = isDark) {
                Box(Modifier.width(360.dp).background(MultiTheme.colors.canvas).testTag("page")) { content() }
            }
        }
    }

    private fun picture(): PixelMap = composeRule.onNodeWithTag("page").captureToImage().toPixelMap()
    private operator fun PixelMap.get(x: Dp, y: Dp): Color = this[(x.value * SCALE).toInt(), (y.value * SCALE).toInt()]

    private fun assertColor(what: String, expected: Color, actual: Color) {
        val (want, got) = expected.toArgb() to actual.toArgb()
        val isTheSame = listOf(16, 8, 0).all { abs((want shr it and 0xff) - (got shr it and 0xff)) <= 2 }
        assertTrue("$what is #%06x and should be #%06x".format(got and 0xffffff, want and 0xffffff), isTheSame)
    }

    /** 3 dp into a chip's corner is outside of round ends, and inside of the 8 dp corners that chips used to have. */
    @Test
    fun everyChip_hasRoundEnds_inLightAndDark() {
        show {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(16.dp)) {
                Pill("Dec 7")
                PillTone.entries.minus(PillTone.Neutral).forEach { Pill("3 days left", tone = it) }
                LabelChip(Label("1", "Errands", "#b45309"))
            }
        }
        for (dark in listOf(false, true)) {
            composeRule.runOnIdle { isDark = dark }
            val page = picture()
            repeat(5) { chip ->
                val top = 16.dp + 40.dp * chip
                assertColor("The corner of chip $chip", colors.canvas, page[19.dp, top + 3.dp])
                assertTrue("Chip $chip isn't there", page[19.dp, top + 12.dp] != page[2.dp, 2.dp])
            }
        }
    }

    @Test
    fun aChipThatOpensSomething_hasRoomForAFinger() {
        show { Pill("Event · Dentist", tone = PillTone.Accent, onClick = { pressed += "event" }) }
        composeRule.onNode(hasText("Event · Dentist") and hasClickAction()).assert(isButton).assertTouchHeightIsEqualTo(48.dp).performClick()
        assertEquals(listOf("event"), pressed)
    }

    /** The web's `max-w-40`, which grows with the text too. */
    @Test
    fun aLongLabel_takesNoMoreRoomThanOnTheWeb() {
        show { LabelChip(Label("1", "Everything for the trip to the mountains and back", "#b45309"), Modifier.testTag("chip")) }
        composeRule.onNodeWithTag("chip").assertWidthIsEqualTo(160.dp).assertHeightIsEqualTo(24.dp)
        composeRule.runOnIdle { fontScale = 2f }
        composeRule.onNodeWithTag("chip").assertWidthIsEqualTo(320.dp).assertHeightIsAtLeast(32.dp)
    }

    @Test
    fun aButton_isAsTallAsTheWebs_withRoomForAFinger_andSaysWhatItsFor() {
        show {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(16.dp)) {
                MultiButton("Note", onClick = { pressed += "note" }, kind = ButtonKind.NEW, says = "New note")
                MultiButton("Restore", onClick = { pressed += "restore" }, says = "Restore Piano lessons", isSmall = true)
                MultiButton("Today", onClick = { pressed += "today" }, isSmall = true, isRound = true)
            }
        }
        val heights = mapOf(hasContentDescription("New note") to 36.dp, hasContentDescription("Restore Piano lessons") to 34.dp, hasText("Today") to 34.dp)
        for ((name, height) in heights) {
            composeRule.onNode(name and hasClickAction()).assert(isButton).assertHeightIsEqualTo(height).assertTouchHeightIsEqualTo(48.dp).performClick()
        }
        assertEquals(listOf("note", "restore", "today"), pressed)
    }

    /** `focus-within:border-accent focus-within:ring-2 focus-within:ring-accent/25`, as the web's fields to search have. */
    @Test
    fun searchsField_hasTheWebsRing_whileThePersonTypes() {
        show { Box(Modifier.padding(16.dp)) { SearchField("", onType = {}, focus = FocusRequester()) } }
        picture().let {
            assertColor("The room around the field", colors.canvas, it[15.dp, 40.dp])
            assertColor("The field's edge", colors.line, it[16.5.dp, 40.dp])
        }
        composeRule.onNode(hasSetTextAction()).performClick()
        for (dark in listOf(false, true)) {
            composeRule.runOnIdle { isDark = dark }
            val page = picture()
            assertColor("The ring", colors.accent.copy(alpha = 0.25f).compositeOver(colors.canvas), page[15.dp, 40.dp])
            assertColor("What is beside the ring", colors.canvas, page[13.dp, 40.dp])
            assertColor("The field's edge", colors.accent, page[16.5.dp, 40.dp])
        }
    }

    /** `focus-within:border-accent focus-within:ring-4 focus-within:ring-accent-soft`, as the web's quick add has. */
    @Test
    fun homesQuickAdd_hasTheWebsRing_whileThePersonTypes() {
        show {
            HomeScreen(
                state = HomeUiState(LocalDate.of(2027, 1, 4), isLoading = false),
                quickAddText = "",
                actions = HomeActions({ true }, { true }, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, onRetry = {}),
            )
        }
        val field = hasContentDescription(QUICK_ADD_LABEL) and hasSetTextAction()
        val middle = composeRule.onNode(field).fetchSemanticsNode().boundsInRoot.center.y.toInt()
        fun PixelMap.beside(x: Dp) = this[(x.value * SCALE).toInt(), middle]
        assertColor("The room around the card", colors.canvas, picture().beside(14.dp))

        composeRule.onNode(field).performClick()
        for (dark in listOf(false, true)) {
            composeRule.runOnIdle { isDark = dark }
            val page = picture()
            assertColor("The ring", colors.accentSoft, page.beside(14.dp))
            assertColor("What is beside the ring", colors.canvas, page.beside(10.dp))
            assertColor("The card's edge", colors.accent, page.beside(16.5.dp))
        }
    }

    private companion object {
        /** So that a border of 1 dp is two whole pixels. */
        const val SCALE = 2f
    }
}

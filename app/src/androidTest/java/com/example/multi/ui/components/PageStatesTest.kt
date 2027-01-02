package com.example.multi.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertTopPositionInRootIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
import kotlin.math.abs

/** What a page shows while it loads, when it has nothing yet and when it couldn't be loaded (#915), as on AI Multi. */
@RunWith(AndroidJUnit4::class)
class PageStatesTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val pressed = mutableListOf<String>()
    private var isDark by mutableStateOf(false)
    private var fontScale by mutableStateOf(1f)
    private var width by mutableStateOf(412)
    private var content by mutableStateOf<@Composable () -> Unit>({})

    private fun show(what: @Composable () -> Unit) {
        content = what
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f, fontScale)) {
                MultiTheme(darkTheme = isDark) {
                    Box(Modifier.width(width.dp).background(MultiTheme.colors.canvas).testTag("page")) { content() }
                }
            }
        }
    }

    private fun picture(): PixelMap = composeRule.onNodeWithTag("page").captureToImage().toPixelMap()

    private fun assertColor(what: String, expected: Long, actual: Color) {
        val (want, got) = expected.toInt() to actual.toArgb()
        val isTheSame = listOf(16, 8, 0).all { abs((want shr it and 0xff) - (got shr it and 0xff)) <= 1 }
        assertTrue("$what is #%06x and should be #%06x".format(got and 0xffffff, want and 0xffffff), isTheSame)
    }

    private val isButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    private val empty = @Composable {
        EmptyCard(
            title = "No notes yet.",
            text = "Capture meeting takeaways, research and ideas.",
            modifier = Modifier.padding(16.dp),
            action = "Write your first note",
            onAction = { pressed += "new note" },
        )
    }

    @Test
    fun anEmptyPage_saysWhatGoesThere_andItsButtonStartsIt_inTheWebsSizes() {
        show(empty)

        // 16 dp around the card, then the web's 1 px line and its 40 px.
        composeRule.onNode(hasText("No notes yet.") and isHeading()).assertTopPositionInRootIsEqualTo(57.dp).assertHeightIsEqualTo(24.dp)
        composeRule.onNodeWithText("Capture meeting takeaways, research and ideas.").assertTopPositionInRootIsEqualTo(85.dp).assertHeightIsEqualTo(20.dp)
        val button = composeRule.onNode(hasText("Write your first note") and hasClickAction()).assert(isButton)
        button.assertTopPositionInRootIsEqualTo(121.dp).assertHeightIsEqualTo(34.dp)
        composeRule.onNodeWithTag("page").assertHeightIsEqualTo((121 + 34 + 41 + 16).dp)

        button.performClick()
        assertEquals(listOf("new note"), pressed)
    }

    /** Along the top of the card, from the end of its corner: three pixels of line, then two without, as Chrome draws it at 1 px. */
    @Test
    fun theLineAroundAnEmptyPage_isDashed_inTheWebsColor() {
        show(empty)

        listOf(false to 0xFFDEE5E2, true to 0xFF2A3634).forEach { (dark, line) ->
            composeRule.runOnIdle { isDark = dark }
            val top = picture().let { page -> (32 + 24 until page.width - 32 - 24).map { page[it, 32] } }
            assertColor("The line", line, top.first())
            val dashes = top.zipWithNext().count { (one, next) -> one == top.first() && next != top.first() }
            assertEquals("Dashes of 6 px with 4 px between them along ${top.size} px", top.size / 10f, dashes.toFloat(), 1f)
        }
    }

    @Test
    fun whatLoads_isSaidAtOnce_andShowsOnlyOnceItTakesLong() {
        val loading = hasContentDescription("Loading notes") and hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)
        composeRule.mainClock.autoAdvance = false
        show { LoadingCards("Loading notes", count = 3, height = 144.dp, gap = 12.dp, corners = 16.dp) }

        composeRule.onNode(loading).assertExists()
        composeRule.mainClock.advanceTimeBy(LOADING_SHOWS_AFTER_MS - 50)
        composeRule.onNode(loading).assertHeightIsEqualTo(0.dp)

        composeRule.mainClock.advanceTimeBy(100)
        composeRule.onNode(loading).assertHeightIsEqualTo((3 * 144 + 2 * 12).dp)
    }

    @Test
    fun aPageThatCouldNotBeLoaded_saysSo_andTriesAgain() {
        show { PageError(onRetry = { pressed += "again" }) }

        composeRule.onNode(hasContentDescription("Something went wrong")).assertExists()
        composeRule.onNode(hasText("We couldn’t load this page.") and isHeading()).assertExists()
        composeRule.onNodeWithText("Your notes, tasks, projects, and events are still safe. Try loading it again.").assertExists()
        composeRule.onNode(hasText("Try again") and isButton).performClick()
        assertEquals(listOf("again"), pressed)

        // What AI Multi says about it takes the place of the last sentence.
        composeRule.runOnIdle { content = { PageError({}, reason = "AI Multi is busy.") } }
        composeRule.onNodeWithText("Your notes, tasks, projects, and events are still safe. AI Multi is busy.").assertExists()
    }

    /** Measured on the web: `bg-red-50/80` and `border-red-200`, and in dark `bg-red-950/20` and `border-red-900/60`, on its canvas. */
    @Test
    fun theErrorCard_hasTheWebsColors() {
        show { ErrorCard(onRetry = {}, Modifier.padding(16.dp)) }

        fun assertColors(theme: String, line: Long, ground: Long) = picture().let { page ->
            assertColor("In $theme, the line", line, page[32, page.height / 2])
            assertColor("In $theme, the card", ground, page[32 + 8, page.height / 2])
        }
        assertColors("light", line = 0xFFFFC9C9, ground = 0xFFFCF3F3)
        composeRule.runOnIdle { isDark = true }
        assertColors("dark", line = 0xFF571415, ground = 0xFF160E0D)
    }

    @Test
    fun offline_saysWhatStillWorks_andTriesAgain() {
        show { OfflineCard(onRetry = { pressed += "again" }) }

        composeRule.onNode(hasText("You’re offline") and isHeading()).assertExists()
        composeRule.onNode(hasText("Pages you’ve opened before are still available.", substring = true)).assertExists()
        composeRule.onNode(hasText("Try again") and isButton).performClick()
        assertEquals(listOf("again"), pressed)
    }

    /** On the web only the two words are the button. Here the whole line is, since they are 20 dp tall. */
    @Test
    fun aListThatCouldNotBeRead_isOneLine_whichTriesAgain() {
        show { CouldNotLoad("Could not load events.", onRetry = { pressed += "again" }) }

        val line = composeRule.onNode(hasText("Could not load events. Try again") and hasClickAction())
        line.assert(isButton).assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf("again"), pressed)
    }

    @Test
    fun withTheLargestText_nothingIsCut_onASmallPhone() {
        val states = mapOf<String, @Composable () -> Unit>(
            "empty" to empty,
            "a line" to { EmptyLine("Each project has a team chat. Create a project to start one.", link = "Go to Projects") },
            "an error" to { PageError(onRetry = {}) },
            "offline" to { PageOffline(onRetry = {}) },
            "a list that couldn't be read" to { CouldNotLoad("Could not load everything in the trash.", onRetry = {}) },
        )
        width = 320
        fontScale = 2f
        show {}

        for ((name, state) in states) {
            composeRule.runOnIdle { content = state }
            val isText = SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult)
            val texts = composeRule.onAllNodes(isText, useUnmergedTree = true).fetchSemanticsNodes()
            assertTrue(name, texts.isNotEmpty())
            for (text in texts) {
                val layouts = mutableListOf<TextLayoutResult>()
                composeRule.runOnIdle { text.config[SemanticsActions.GetTextLayoutResult].action!!(layouts) }
                // Not hasVisualOverflow: it says so of any words narrower than the room they have.
                val isCut = layouts.single().let { it.didOverflowHeight || it.isLineEllipsized(it.lineCount - 1) }
                assertFalse("$name: ${text.config.getOrNull(SemanticsProperties.Text)}", isCut)
            }
            assertTrue("$name goes past the side", texts.all { it.boundsInRoot.left >= 0 && it.boundsInRoot.right <= 2 * width })
        }
    }
}

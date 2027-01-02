package com.example.multi.ui.account

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertLeftPositionInRootIsEqualTo
import androidx.compose.ui.test.assertTopPositionInRootIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.Task
import com.example.multi.ui.home.HomeActions
import com.example.multi.ui.home.HomeScreen
import com.example.multi.ui.home.HomeUiState
import com.example.multi.ui.home.NowAndNext
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * What Home and the pages that need an account say to someone who isn't signed in (#902): the design's sizes, and
 * nothing cut on a small phone with large text. `WhoIsSignedInTest` has it in the app.
 */
@RunWith(AndroidJUnit4::class)
class OnlyOnThisPhoneTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var width by mutableStateOf(412)
    private var fontScale by mutableStateOf(1f)
    private var isOnlyHere by mutableStateOf(true)
    private val tapped = mutableListOf<String>()

    private val title = "Your work is only on this phone"
    private val sentence = "Sign in to see the same tasks, notes and events here and on the web."

    /** What to do now, at the top of the card under it. */
    private val nextCard = hasContentDescription("Now, ", substring = true) and hasClickAction()

    private fun showHome() = composeRule.setContent {
        CompositionLocalProvider(LocalDensity provides Density(density = 2f, fontScale)) {
            MultiTheme {
                HomeScreen(
                    state = HomeUiState(
                        today = LocalDate.of(2026, 12, 23),
                        isLoading = false,
                        isOnlyHere = isOnlyHere,
                        band = NowAndNext(task = Task(1, "Pay the rent")),
                    ),
                    quickAddText = "",
                    actions = HomeActions(
                        { true }, { true }, {}, {}, {}, {}, {}, {}, {}, {}, {}, {},
                        onSignIn = { tapped += "Sign in" },
                        onNotNow = { tapped += "Not now" },
                        onRetry = {},
                    ),
                    modifier = Modifier.width(width.dp),
                )
            }
        }
    }

    private fun showPage() = composeRule.setContent {
        CompositionLocalProvider(LocalDensity provides Density(density = 2f, fontScale)) {
            MultiTheme {
                Column(
                    Modifier
                        .width(width.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    NeedsAccount(Icons.Outlined.Forum, "What the page has.", onSignIn = { tapped += "Sign in" })
                }
            }
        }
    }

    /** Whether any of [words] is left out where they are drawn. */
    private fun isCut(words: String): Boolean {
        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText(words, useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        return layouts.single().let { it.didOverflowHeight || it.isLineEllipsized(it.lineCount - 1) }
    }

    private fun assertNothingIsCut(vararg buttons: String) {
        for (phone in listOf(412, 360, 320)) {
            for (text in listOf(1f, 1.3f, 2f)) {
                composeRule.runOnIdle {
                    width = phone
                    fontScale = text
                }
                composeRule.waitForIdle()
                val what = "on a phone $phone dp wide with its text at $text"
                (listOf(title, sentence) + buttons).forEach { assertFalse("“$it” is cut $what", isCut(it)) }
                for (button in buttons) {
                    val bounds = composeRule.onNodeWithText(button).getUnclippedBoundsInRoot()
                    assertTrue("$button is on the card $what: $bounds", bounds.left >= 47.dp && bounds.right <= (phone - 31).dp)
                    composeRule.onNodeWithText(button).assertHeightIsAtLeast(36.dp)
                }
            }
        }
    }

    /** `.only` in the design's same.css: 14 px around it and between its cards, a 1 px border, the words 32 px after the icon. */
    @Test
    fun homesCard_isUnderTheDay_atTheDesignsSizes_andPushesTheOthersDown() {
        showHome()

        composeRule.onNode(hasText(title) and isHeading()).assertTopPositionInRootIsEqualTo(81.dp).assertLeftPositionInRootIsEqualTo(63.dp)
        composeRule.onNodeWithText(sentence).assertTopPositionInRootIsEqualTo(104.dp)
        val signIn = composeRule.onNodeWithText("Sign in").getUnclippedBoundsInRoot()
        val notNow = composeRule.onNodeWithText("Not now").getUnclippedBoundsInRoot()
        assertEquals("Two lines of 19, and 10 to the buttons", 152.dp, signIn.top)
        assertEquals(36.dp, signIn.height)
        assertEquals("Both on one row", signIn.top, notNow.top)
        assertEquals(8f, (notNow.left - signIn.right).value, 0.5f)
        // 36 of the button, 14 and 1 to the card's edge, 14 between the cards, and 1 into the next one.
        composeRule.onNode(nextCard).assertTopPositionInRootIsEqualTo(218.dp)

        composeRule.runOnIdle { isOnlyHere = false }
        composeRule.onNodeWithText(title).assertDoesNotExist()
        composeRule.onNode(nextCard).assertTopPositionInRootIsEqualTo(67.dp)
    }

    @Test
    fun homesCard_isNeverCut_howeverSmallThePhoneOrLargeItsText_andItsButtonsWork() {
        showHome()
        assertNothingIsCut("Sign in", "Not now")

        composeRule.onNodeWithText("Sign in").performScrollTo().performClick()
        composeRule.onNodeWithText("Not now").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals(listOf("Sign in", "Not now"), tapped.toList()) }
    }

    @Test
    fun aPageThatNeedsAnAccount_saysWhatItHas_andTheSameWithOneButton() {
        showPage()
        assertNothingIsCut("Sign in")

        composeRule.onNodeWithText("What the page has.").assertExists()
        composeRule.onAllNodes(hasClickAction()).assertCountEquals(1)
        composeRule.onNodeWithText("Sign in").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals(listOf("Sign in"), tapped.toList()) }
    }
}

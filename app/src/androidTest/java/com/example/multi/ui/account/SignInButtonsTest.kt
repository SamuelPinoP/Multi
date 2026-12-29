package com.example.multi.ui.account

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.data.account.AccountStatus
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The first start's page, and the ways to sign in to AI Multi there and on the account sheet (#850, #900, #910). */
@RunWith(AndroidJUnit4::class)
class SignInButtonsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var state by mutableStateOf(AccountUiState("ai-multi.example", AccountStatus.SignedOut, offersGoogle = true))
    private var size by mutableStateOf(DpSize(412.dp, 861.dp))
    private var fontScale by mutableStateOf(1f)
    private val tapped = mutableListOf<String>()
    private val opened = mutableListOf<String>()
    private val actions = SignInActions({ tapped += "Google" }, { tapped += "email" }, { tapped += "new account" })

    private val google = "Continue with Google"
    private val ways = listOf(google, "Sign in with email", "Create an account")
    private val withoutAccount = "Use it without an account"

    private val title = "One workspace, on your phone and on the web"
    private val reason = "Sign in once. What you change in one place shows in the other."
    private val benefits = listOf(
        "Your tasks, notes, projects and events, the same everywhere",
        "The AI assistant, by typing or by voice",
        "Chats with the people in your projects",
    )
    private val terms = "By continuing with Google, you agree to the Terms of Service and the Privacy Policy."

    private fun show(content: @Composable () -> Unit) = composeRule.setContent { MultiTheme(content = content) }

    /** On a phone of [size] with its text at [fontScale], whatever the one under the test has at its edges. */
    @OptIn(ExperimentalLayoutApi::class)
    private fun showOffer() = composeRule.setContent {
        val browser = object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }
        // One pixel for each dp, so that a phone of any size fits on the one under the test, and places are the design's.
        CompositionLocalProvider(LocalDensity provides Density(1f, fontScale), LocalUriHandler provides browser) {
            MultiTheme {
                Box(Modifier.requiredSize(size).consumeWindowInsets(WindowInsets.safeDrawing)) {
                    SignInOffer(state, actions, onNotNow = { tapped += "without an account" })
                }
            }
        }
    }

    private fun change(newState: AccountUiState) {
        composeRule.runOnUiThread { state = newState }
        composeRule.waitForIdle()
    }

    private fun place(node: SemanticsMatcher) =
        with(composeRule.onNode(node).fetchSemanticsNode()) { IntRect(positionInRoot.round(), size) }

    private fun top(text: String) = composeRule.onNodeWithText(text).getUnclippedBoundsInRoot().top

    /** How [text] is drawn. */
    private fun layoutOf(text: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        return layouts.single()
    }

    /** Where [page]'s name is, in the line about the terms. */
    private fun link(page: String): Offset =
        composeRule.onNodeWithText(terms).fetchSemanticsNode().positionInRoot +
            layoutOf(terms).getBoundingBox(terms.indexOf(page) + 2).center

    /** `.welcome` and `.big` in the design's same.css, whose last 40 px hold the 24 of the phone's gesture bar. */
    @Test
    fun theFirstStart_isTheDesignsPage_atItsSizes() {
        state = state.copy(offersGoogle = false)
        showOffer()
        val page = place(hasContentDescription("AI Multi")).topLeft - IntOffset(22, 34)
        fun assertPlace(node: SemanticsMatcher, left: Int, top: Int, height: Int) =
            assertEquals(node.description, IntOffset(left, top) to height, place(node).let { it.topLeft - page to it.height })
        assertPlace(hasText(title) and isHeading(), left = 20, top = 91, height = 70) // Two lines of 34, and 1 over and under them.
        assertPlace(hasText(reason), left = 20, top = 170, height = 48)
        assertPlace(hasText(benefits[0]), left = 54, top = 244, height = 44)
        assertPlace(hasText(benefits[1]), left = 54, top = 302, height = 22)
        assertPlace(hasText(benefits[2]), left = 54, top = 338, height = 22)
        assertPlace(hasText(ways[1]), left = 20, top = 681, height = 50)
        assertPlace(hasText(ways[2]), left = 20, top = 741, height = 50)
        assertPlace(hasText(withoutAccount), left = 20, top = 801, height = 44)
        assertEquals(48f, composeRule.onNodeWithText(withoutAccount).fetchSemanticsNode().touchBoundsInRoot.height)

        // With Google, its button comes first, and what the person agrees to with it last, under all of them.
        change(state.copy(offersGoogle = true))
        val (withGoogle, email) = ways.take(2).map { place(hasText(it)) }
        assertEquals(50, withGoogle.height)
        assertEquals(10, email.top - withGoogle.bottom)
        assertEquals("14 over the gesture bar", 847, place(hasText(terms)).bottom - page.y)
    }

    @Test
    fun googlesPlace_isKeptUntilAiMultiHasAnswered_soNoButtonMoves() {
        state = state.copy(offersGoogle = null)
        show { SheetSignInButtons(state, actions) }
        composeRule.onAllNodesWithText(google).assertCountEquals(0)
        val email = top("Sign in with email")

        change(state.copy(offersGoogle = true))
        composeRule.onNodeWithText(google).assertIsEnabled()
        composeRule.onNodeWithText("By continuing with Google, you agree", substring = true).assertIsDisplayed()
        assertEquals(email, top("Sign in with email"))

        change(state.copy(offersGoogle = false))
        composeRule.onAllNodesWithText(google).assertCountEquals(0)
        composeRule.onAllNodesWithText("By continuing with Google, you agree", substring = true).assertCountEquals(0)
    }

    @Test
    fun onTheOffer_theButtonsStayInPlace_whateverIsSaidAboveThem() {
        state = state.copy(offersGoogle = null)
        showOffer()
        val others = ways.drop(1) + withoutAccount
        val before = others.map { top(it) }
        change(state.copy(offersGoogle = true, notice = AccountNotice.NoPlayServices))
        composeRule.onNodeWithText("This phone can't sign in with Google", substring = true).assertIsDisplayed()
        assertEquals(before, others.map { top(it) })
    }

    @Test
    fun whileOneIsAtWork_theyAllWait_andTalkBackHearsIt() {
        state = state.copy(busyWith = AccountWork.SigningIn)
        showOffer()
        (ways + withoutAccount).forEach { composeRule.onNodeWithText(it).assertIsNotEnabled() }
        val aloud = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        fun message(words: String) = composeRule.onNode(hasText(words) and aloud).fetchSemanticsNode().id
        val underWay = message("Signing in…")

        change(state.copy(busyWith = null, notice = AccountNotice.GoogleClosed))
        (ways + withoutAccount).forEach { composeRule.onNodeWithText(it).assertIsEnabled() }
        val closed = message("Google sign-in was cancelled.")
        change(state.copy(busyWith = AccountWork.SigningIn))
        val again = message("Signing in…")
        // TalkBack says a message that comes in. It stayed silent when only the words of one changed.
        assertEquals("Each message is a new one", 3, setOf(underWay, closed, again).size)
    }

    @Test
    fun googlesTerms_openOnAiMulti_onceTheyShow() {
        showOffer()
        val links = listOf("Terms of Service", "Privacy Policy").map(::link)
        fun tapThem() = links.forEach { place ->
            composeRule.onRoot().performTouchInput { click(place) }
            composeRule.waitForIdle()
        }

        // Until AI Multi has answered, there's only their place.
        change(state.copy(offersGoogle = null))
        composeRule.onAllNodesWithText(terms).assertCountEquals(0)
        tapThem()
        assertEquals(emptyList<String>(), opened)

        change(state.copy(offersGoogle = true))
        tapThem()
        val pages = listOf("https://ai-multi.example/terms", "https://ai-multi.example/privacy")
        assertEquals(pages, opened)
        assertEquals(emptyList<String>(), tapped)

        // TalkBack reads the sentence whole, and its Actions menu has the links that the words come with.
        val words = composeRule.onNodeWithText(terms).fetchSemanticsNode().config[SemanticsProperties.Text].single()
        assertEquals(pages, words.getLinkAnnotations(0, words.length).map { (it.item as LinkAnnotation.Url).url })
    }

    @Test
    fun everythingIsWithinReach_onASmallPhone_onAPhoneOnItsSide_andWithTheLargestText() {
        state = state.copy(notice = AccountNotice.NoGoogleAccount)
        showOffer()
        val words = listOf(title, reason) + benefits + AccountNotice.NoGoogleAccount.text() + ways + withoutAccount + terms
        for (phone in listOf(DpSize(320.dp, 480.dp), DpSize(412.dp, 861.dp), DpSize(860.dp, 360.dp))) {
            for (text in listOf(1f, 1.3f, 2f)) {
                composeRule.runOnIdle {
                    size = phone
                    fontScale = text
                    tapped.clear()
                }
                composeRule.waitForIdle()
                val what = "on a phone of $phone with its text at $text"
                words.forEach {
                    composeRule.onNodeWithText(it).performScrollTo().assertIsDisplayed()
                    val isCut = with(layoutOf(it)) { didOverflowHeight || isLineEllipsized(lineCount - 1) }
                    assertFalse("“$it” is cut $what", isCut)
                }
                (ways + withoutAccount).forEach { composeRule.onNodeWithText(it).performScrollTo().performClick() }
                composeRule.runOnIdle { assertEquals(what, listOf("Google", "email", "new account", "without an account"), tapped.toList()) }
            }
        }
    }
}

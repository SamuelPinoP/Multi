package com.example.multi.ui.account

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.data.account.AccountStatus
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The ways to sign in to AI Multi, on the first launch's offer and on the account sheet (#850, #900). */
@RunWith(AndroidJUnit4::class)
class SignInButtonsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var state by mutableStateOf(AccountUiState("ai-multi.example", AccountStatus.SignedOut, offersGoogle = true))
    private val tapped = mutableListOf<String>()
    private val actions = SignInActions({ tapped += "Google" }, { tapped += "email" }, { tapped += "new account" })

    private val google = "Continue with Google"
    private val ways = listOf(google, "Sign in with email", "Create an account")

    private fun show(content: @Composable () -> Unit) = composeRule.setContent { MultiTheme(content = content) }

    private fun showOffer() = show { SignInOffer(state, actions, onNotNow = { tapped += "Not now" }) }

    private fun change(newState: AccountUiState) {
        composeRule.runOnUiThread { state = newState }
        composeRule.waitForIdle()
    }

    private fun top(text: String) = composeRule.onNodeWithText(text).getUnclippedBoundsInRoot().top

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
        showOffer()
        val before = ways.map { top(it) }
        change(state.copy(notice = AccountNotice.NoPlayServices))
        composeRule.onNodeWithText("This phone can't sign in with Google", substring = true).assertIsDisplayed()
        assertEquals(before, ways.map { top(it) })
    }

    @Test
    fun whileOneIsAtWork_theyAllWait_andTalkBackHearsIt() {
        state = state.copy(busyWith = AccountWork.SigningIn)
        showOffer()
        (ways + "Not now").forEach { composeRule.onNodeWithText(it).assertIsNotEnabled() }
        val aloud = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        composeRule.onNode(hasText("Signing in…") and aloud).assertExists()

        change(state.copy(busyWith = null, notice = AccountNotice.GoogleClosed))
        (ways + "Not now").forEach { composeRule.onNodeWithText(it).assertIsEnabled() }
        composeRule.onNode(hasText("Not signed in: you closed Google's sign-in.") and aloud).assertExists()
    }

    @Test
    fun googlesTerms_openOnAiMulti() {
        val opened = mutableListOf<String>()
        val browser = object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }
        show {
            CompositionLocalProvider(LocalUriHandler provides browser) { SignInOffer(state, actions, onNotNow = {}) }
        }
        composeRule.onNodeWithText("Terms of Service").performScrollTo().performClick()
        composeRule.onNodeWithText("Privacy Policy").performScrollTo().performClick()
        assertEquals(listOf("https://ai-multi.example/terms", "https://ai-multi.example/privacy"), opened)
    }

    @Test
    fun withTheLargestText_onASmallPhone_everyButtonIsWithinReach() {
        show {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                Box(Modifier.requiredSize(320.dp, 480.dp)) { SignInOffer(state, actions, onNotNow = { tapped += "Not now" }) }
            }
        }
        (ways + "Not now").forEach {
            composeRule.onNodeWithText(it).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        }
        assertEquals(listOf("Google", "email", "new account", "Not now"), tapped)
    }
}

package com.example.multi.ui.account

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.ThemeChoice
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.sync.FirstUpload
import com.example.multi.data.sync.ItemCounts
import com.example.multi.data.sync.RefusedItem
import com.example.multi.data.sync.SyncProblem
import com.example.multi.data.sync.SyncStatus
import com.example.multi.data.sync.WaitingItem
import com.example.multi.pressBackIn
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The account sheet (#900): who is signed in, how sync is going, the theme and Log out, or what signing in gives and how to. */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(AndroidJUnit4::class)
class AccountSheetTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val synced = SyncStatus(syncedAt = 1_800_000_000_000L)
    private val ana = AccountStatus.Connected(canWrite = true, name = "Ana Ruiz", email = "ana@example.com")
    private var state by mutableStateOf(AccountUiState("ai-multi.example", ana, offersGoogle = true, sync = synced))
    private var theme by mutableStateOf(ThemeChoice.SYSTEM)

    /** What was pressed, in order, and what it opened in the browser. */
    private val pressed = mutableListOf<String>()
    private val actions = AccountSheetActions(
        signIn = SignInActions({ pressed += "Google" }, { pressed += "email" }, { pressed += "new account" }),
        onLogOut = { pressed += "log out" },
        onLogOutAnyway = { pressed += "log out anyway" },
        onStayLoggedIn = { pressed += "stay" },
        onOpenPage = { pressed += "page" },
        onTheme = { theme = it },
        onOpenSettings = { pressed += "settings" },
        onClose = { pressed += "close" },
    )

    private val ways = listOf("Continue with Google", "Sign in with email", "Create an account")
    private val isButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button) and hasClickAction()
    private val isRadioButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
    private val isSaidAloud = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)

    private fun show(content: @Composable () -> Unit) = composeRule.setContent { MultiTheme(content = content) }

    /** The whole sheet, in its own window. */
    private fun showSheet() = show { AccountSheet(state, theme, actions, rememberModalBottomSheetState(skipPartiallyExpanded = true)) }

    /** What is in the sheet, as a page. */
    private fun showContent() = show { AccountSheetContent(state, theme, actions) }

    private fun change(newState: AccountUiState) {
        composeRule.runOnUiThread { state = newState }
        composeRule.waitForIdle()
    }

    private fun assertShown(text: String) = composeRule.onNodeWithText(text).performScrollTo().assertIsDisplayed()
    private fun assertAbsent(text: String) = composeRule.onAllNodesWithText(text).assertCountEquals(0)

    @Test
    fun signedIn_itSaysWhoIsAndHowSyncIsGoing_andHasTheThemeAndLogOut() {
        showContent()
        composeRule.onNode(hasContentDescription("Account: Ana Ruiz") and isHeading()).assertIsDisplayed()
        listOf("Ana Ruiz", "ana@example.com", "Up to date", "Same on this phone and on the web", "Theme").forEach { assertShown(it) }
        ways.forEach { assertAbsent(it) }

        composeRule.onNode(hasText("Log out") and isButton).performScrollTo().performClick()
        assertEquals(listOf("log out"), pressed)

        change(state.copy(busyWith = AccountWork.SigningOut))
        composeRule.onNode(hasText("Logging out…")).assertIsNotEnabled()
    }

    @Test
    fun withoutAName_theEmailTakesItsPlace_andWithoutEither_itSaysThatSomeoneIsSignedIn() {
        state = state.copy(status = ana.copy(name = null))
        showContent()
        composeRule.onNodeWithContentDescription("Account: ana@example.com").assertIsDisplayed()
        composeRule.onAllNodesWithText("ana@example.com").assertCountEquals(1)

        change(state.copy(status = AccountStatus.Connected(canWrite = true)))
        assertShown("Signed in to AI Multi")
        assertShown("Log out")
    }

    @Test
    fun notSignedIn_itSaysWhereTheWorkIs_whatSigningInGives_andHasTheThreeWaysAndTheTheme() {
        state = state.copy(status = AccountStatus.SignedOut)
        showContent()
        listOf(
            "You're not signed in",
            "Your work is only on this phone",
            "Sign in to see the same tasks, notes, projects and events here and on the web.",
            "Theme",
        ).forEach { assertShown(it) }
        listOf("Log out", "Up to date").forEach { assertAbsent(it) }
        ways.forEach { composeRule.onNode(hasText(it) and isButton).performScrollTo().performClick() }
        assertEquals(listOf("Google", "email", "new account"), pressed)

        change(state.copy(busyWith = AccountWork.SigningIn))
        assertShown("Signing in…")
        ways.forEach { composeRule.onNodeWithText(it).assertIsNotEnabled() }
    }

    /** The menu doesn't list Settings, as the web's doesn't (#901). */
    @Test
    fun settings_openFromHere_whoeverIsSignedIn() {
        showContent()
        listOf(ana, AccountStatus.SignedOut, AccountStatus.Disconnected).forEach {
            change(state.copy(status = it))
            pressed.clear()
            composeRule.onNode(hasText("Settings") and isButton).performScrollTo().performClick()
            assertEquals("$it", listOf("settings"), pressed)
        }
    }

    @Test
    fun aSignInThatAiMultiEnded_saysWhy_andHasTheSameThreeWays() {
        state = state.copy(status = AccountStatus.Disconnected)
        showContent()
        assertShown("AI Multi signed this phone out")
        assertShown("Your work is still on this phone")
        composeRule.onNodeWithText("your password changed", substring = true).assertIsDisplayed()
        ways.forEach { composeRule.onNodeWithText(it).performScrollTo().assertIsEnabled() }
        assertAbsent("Log out")
    }

    @Test
    fun syncsLine_isSaidAloud_andOpensThePageWithWhatWaits_whenThereIsMoreToSay() {
        showContent()
        val changes = List(3) { WaitingItem("task", "Task $it") }
        val refused = List(2) { RefusedItem("Note $it", "It's too long to sync.") }
        val offline = synced.copy(problem = SyncProblem.Unreachable)
        val read = state.copy(status = ana.copy(canWrite = false))
        val offered = synced.copy(firstUpload = FirstUpload.Offered(ItemCounts(notes = 2)))
        val started = synced.copy(running = true, firstUpload = FirstUpload.Started(ItemCounts(notes = 170), total = 270))
        listOf(
            Triple(state, "Up to date", false),
            Triple(state.copy(sync = synced.copy(running = true)), "Syncing…", false),
            Triple(state.copy(sync = synced.copy(waiting = changes)), "Syncing…", false),
            Triple(state.copy(sync = offline), "Offline", true),
            Triple(state.copy(sync = offline.copy(waiting = changes)), "Offline: 3 changes waiting", true),
            Triple(state.copy(sync = synced.copy(refused = refused)), "2 changes weren't accepted", true),
            Triple(state.copy(sync = synced.copy(refused = refused.take(1))), "1 change wasn't accepted", true),
            Triple(state.copy(sync = synced.copy(problem = SyncProblem.Busy, waiting = changes)), "Couldn't sync: 3 changes waiting", true),
            Triple(state.copy(sync = SyncStatus(problem = SyncProblem.Unavailable)), "Not syncing", true),
            Triple(state.copy(isPhoneFull = true), "This phone is almost full, so new files don't come", true),
            Triple(state.copy(sync = offered), "2 notes are only on this phone", true),
            Triple(state.copy(sync = started), "100 of 270 uploaded", true),
            Triple(read, "What you change here stays on this phone", true),
        ).forEach { (newState, words, opens) ->
            change(newState)
            pressed.clear()
            val line = composeRule.onNode(hasText(words) and isSaidAloud).performScrollTo().assertIsDisplayed()
            if (opens) {
                line.performClick()
                assertEquals(words, listOf("page"), pressed)
            } else {
                composeRule.onNode(hasText(words) and hasClickAction()).assertDoesNotExist()
            }
        }
    }

    @Test
    fun theTheme_isOneOfThree_andTalkBackHearsWhichOne() {
        showContent()
        composeRule.onNode(hasText("System") and isRadioButton).assertIsSelected()
        composeRule.onNode(hasText("Dark") and isRadioButton).assertIsNotSelected().performClick().assertIsSelected()
        composeRule.onNode(hasText("System") and isRadioButton).assertIsNotSelected()
        assertEquals(ThemeChoice.DARK, theme)
    }

    @Test
    fun beforeLoggingOut_itNamesTheFilesThatNoOtherDeviceHas_overTheSheet() {
        state = state.copy(onlyHere = listOf("roses.jpg"))
        showSheet()
        composeRule.onNodeWithText("Log out of AI Multi?").assertIsDisplayed()
        composeRule.onNodeWithText("No other device has “roses.jpg” yet. It stays on this phone", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        assertEquals(listOf("stay"), pressed)

        change(state.copy(onlyHere = listOf("a.jpg", "b.pdf", "c.zip", "d.png", "e.txt")))
        composeRule.onNodeWithText("No other device has “a.jpg”, “b.pdf”, “c.zip” and 2 more yet. They stay", substring = true).assertIsDisplayed()
        composeRule.onNode(hasText("Log out") and hasAnyAncestor(isDialog()) and hasAnyAncestor(hasText("Cancel")).not()).performClick()
        assertEquals(listOf("stay", "log out anyway"), pressed)

        change(state.copy(onlyHere = emptyList()))
        assertAbsent("Cancel")
        composeRule.onNodeWithText("ana@example.com").assertIsDisplayed()
    }

    @Test
    fun closeAndBack_closeIt() {
        showSheet()
        composeRule.onNodeWithContentDescription("Close").performClick()
        composeRule.runOnIdle { assertEquals(listOf("close"), pressed) }
        composeRule.pressBackIn(hasText("ana@example.com"))
        composeRule.waitUntil(TIMEOUT_MS) { pressed.size == 2 }
        assertEquals(listOf("close", "close"), pressed)
    }

    @Test
    fun whatGoesWrongWhileSigningIn_isSaidOverTheButtons_whichStayInPlace() {
        state = state.copy(status = AccountStatus.SignedOut, offersGoogle = null)
        showSheet()
        assertAbsent("Continue with Google")
        fun places() = ways.drop(1).map { composeRule.onNodeWithText(it).getUnclippedBoundsInRoot().top.value }
        val before = places()
        change(state.copy(offersGoogle = true, notice = AccountNotice.GoogleClosed))
        composeRule.onNodeWithText("Not signed in: you closed Google's sign-in.").assertIsDisplayed()
        places().forEachIndexed { i, top -> assertEquals(ways[i + 1], before[i], top, 0.5f) }
    }

    /** With AI Multi's own page as the last thing in the sheet, for someone who reads before they sign in. */
    @Test
    fun privacyAndTerms_openOnAiMulti() {
        val browser = object : UriHandler {
            override fun openUri(uri: String) {
                pressed += uri
            }
        }
        state = state.copy(status = AccountStatus.SignedOut)
        show { CompositionLocalProvider(LocalUriHandler provides browser) { AccountSheetContent(state, theme, actions) } }
        listOf("Privacy Policy", "Terms of Service").forEach {
            composeRule.onNode(hasContentDescription(it) and isButton).performScrollTo().assertTouchHeightIsEqualTo(48.dp).performClick()
        }
        assertEquals(listOf("https://ai-multi.example/privacy", "https://ai-multi.example/terms"), pressed)
    }

    @Test
    fun withTheLargestText_onASmallPhone_everythingIsWithinReach_andBigEnoughToTap() {
        val longName = "Ana Ruiz ".repeat(40).trim()
        state = state.copy(status = ana.copy(name = longName), sync = synced.copy(problem = SyncProblem.Unreachable))
        show {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                Box(Modifier.requiredSize(320.dp, 640.dp)) { Column { AccountSheetContent(state, theme, actions) } }
            }
        }
        fun assertInReach(node: SemanticsMatcher) {
            val bounds = composeRule.onNode(node).performScrollTo().assertIsDisplayed().fetchSemanticsNode().touchBoundsInRoot
            assertTrue("$node is ${bounds.height} px tall", bounds.height >= with(composeRule.density) { 47.9.dp.toPx() })
        }
        val radio = ThemeChoice.entries.map { hasText(it.label) and isRadioButton }
        val alwaysThere = radio + listOf("Privacy Policy", "Terms of Service").map { hasContentDescription(it) and isButton }
        (alwaysThere + (hasText("Log out") and isButton) + (hasText("Offline") and isButton)).forEach { assertInReach(it) }
        composeRule.onNodeWithContentDescription("Close").assertIsDisplayed()

        change(state.copy(status = AccountStatus.SignedOut, notice = AccountNotice.NoGoogleAccount))
        (alwaysThere + ways.map { hasText(it) and isButton }).forEach { assertInReach(it) }
        ways.forEach { composeRule.onNodeWithText(it).performSemanticsAction(SemanticsActions.OnClick) }
        assertEquals(listOf("Google", "email", "new account"), pressed)
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L
    }
}

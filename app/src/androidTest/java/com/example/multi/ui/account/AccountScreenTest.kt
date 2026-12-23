package com.example.multi.ui.account

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.sync.FirstUpload
import com.example.multi.data.sync.ItemCounts
import com.example.multi.data.sync.RefusedItem
import com.example.multi.data.sync.SyncProblem
import com.example.multi.data.sync.SyncStatus
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The AI Multi page says who is signed in (#850), asks before it uploads what was on the phone, and says how that goes (#743). */
@RunWith(AndroidJUnit4::class)
class AccountScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var status: AccountStatus by mutableStateOf(AccountStatus.Connected(canWrite = true))
    private var sync by mutableStateOf(SyncStatus())
    private var isPhoneFull by mutableStateOf(false)
    private var onlyHere by mutableStateOf(emptyList<String>())
    private var uploads = 0
    private val answers = mutableListOf<String>()

    @Before
    fun setUp() = composeRule.setContent {
        MultiTheme {
            AccountScreen(
                state = AccountUiState(
                    "ai-multi.example", status, offersGoogle = true, sync = sync, isPhoneFull = isPhoneFull, onlyHere = onlyHere,
                ),
                signIn = SignInActions({}, {}, {}),
                onSignOut = {},
                onUpload = { uploads++ },
                onSignOutAnyway = { answers += "sign out" },
                onStayConnected = { answers += "stay" },
            )
        }
    }

    private fun show(newSync: SyncStatus) {
        sync = newSync
        composeRule.waitForIdle()
    }

    private fun show(newStatus: AccountStatus) {
        status = newStatus
        composeRule.waitForIdle()
    }

    private fun assertShown(text: String) = composeRule.onNodeWithText(text, substring = true).performScrollTo().assertIsDisplayed()
    private fun assertAbsent(text: String) = composeRule.onAllNodesWithText(text, substring = true).assertCountEquals(0)
    private fun tap(button: String) = composeRule.onNodeWithText(button).performScrollTo().performClick()

    private fun progress(): ProgressBarRangeInfo = composeRule
        .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
        .fetchSemanticsNode().config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)!!

    @Test
    fun itSaysWhoIsSignedIn_orHowToSignIn() {
        assertShown("Signed in to AI Multi") // An AI Multi that doesn't say who.
        assertAbsent("Create account")

        show(AccountStatus.Connected(canWrite = true, email = "ana@example.com"))
        assertShown("Signed in as ana@example.com")

        listOf(
            AccountStatus.SignedOut to "Sign in to AI Multi",
            AccountStatus.Disconnected to "AI Multi signed this phone out",
        ).forEach { (signedOut, title) ->
            show(signedOut)
            assertShown(title)
            listOf("Continue with Google", "Sign in with email", "Create account").forEach { assertShown(it) }
            assertAbsent("Signed in")
        }
    }

    @Test
    fun itSaysWhatItWouldUpload_andAsksFirst() {
        show(SyncStatus(syncedAt = 1_800_000_000_000L, firstUpload = FirstUpload.Offered(ItemCounts(notes = 212, events = 40, tasks = 18, inTrash = 12))))

        assertShown("Upload what was on this phone?")
        assertShown("212 notes, 40 events and 18 tasks from before you signed in are only on this phone.")
        assertShown("12 of them are in the trash")
        assertEquals(0, uploads)
        tap("Upload")
        assertEquals(1, uploads)

        show(sync.copy(firstUpload = FirstUpload.Offered(ItemCounts(notes = 1))))
        assertShown("1 note from before you signed in is only on this phone. Upload it to have it on AI Multi too.")
        assertAbsent("trash")
    }

    @Test
    fun itSaysHowFarItIs_thenThatItIsDone() {
        val started = SyncStatus(running = true, syncedAt = 1_800_000_000_000L)
        show(started.copy(firstUpload = FirstUpload.Started(ItemCounts(notes = 200), total = 200)))
        assertShown("0 of 200 done")
        assertEquals("It only moves until the first batch is there", ProgressBarRangeInfo.Indeterminate, progress())

        show(started.copy(firstUpload = FirstUpload.Started(ItemCounts(notes = 50), total = 200)))
        assertShown("Uploading to AI Multi")
        assertShown("150 of 200 done")
        assertEquals(0.75f, progress().current, 0.001f)
        assertAbsent("Syncing…")
        assertAbsent("Try again")

        show(SyncStatus(syncedAt = 1_800_000_000_000L, firstUpload = FirstUpload.Done))
        assertShown("What was on this phone before you signed in is on AI Multi now.")

        show(sync.copy(refused = listOf(RefusedItem("A book", "It's too long to sync."))))
        assertShown("except what's under “Only on this phone”.")
        assertShown("A book")
    }

    @Test
    fun whenItStops_itSaysWhatIsLeft_andTriesAgain() {
        show(
            SyncStatus(
                syncedAt = 1_800_000_000_000L,
                problem = SyncProblem.Unreachable,
                firstUpload = FirstUpload.Started(ItemCounts(notes = 112, events = 1), total = 200),
            )
        )

        assertShown("The upload isn't finished")
        assertShown("112 notes and 1 event aren't on AI Multi yet.")
        assertShown("Couldn't reach AI Multi.")
        tap("Try again")
        assertEquals(1, uploads)

        show(sync.copy(firstUpload = FirstUpload.Started(ItemCounts(events = 1), total = 200)))
        assertShown("1 event isn't on AI Multi yet. It's safe on this phone")
    }

    @Test
    fun itAsksNothing_beforeTheFirstSyncIsOver_orWithoutTheRightToUpload() {
        val offered = SyncStatus(firstUpload = FirstUpload.Offered(ItemCounts(notes = 2)))
        show(offered)
        assertAbsent("Upload")

        show(AccountStatus.Connected(canWrite = false))
        show(offered.copy(syncedAt = 1_800_000_000_000L))
        assertAbsent("Upload")
        assertShown("What was on this phone before you signed in isn't on AI Multi yet.")

        show(AccountStatus.SignedOut)
        assertAbsent("Upload")
        assertShown("This app asks before it uploads what is on this phone already.")
    }

    @Test
    fun itSaysThatFilesSyncToo_onceAiMultiHasThem_andWhenThePhoneIsAlmostFull() {
        show(SyncStatus(syncedAt = 1_800_000_000_000L))
        assertShown("Notes, tasks, labels, projects and one-day events sync")
        assertShown("Weekly goals, reminders, files on notes and tasks, recordings")
        assertAbsent("almost full")

        show(sync.copy(files = true))
        assertShown("Notes and tasks with their files, labels, projects and one-day events sync")
        assertShown("Weekly goals, reminders, recordings, and events")

        isPhoneFull = true
        composeRule.waitForIdle()
        assertShown("This phone is almost full, so new files on your tasks and notes don't come to it.")
    }

    @Test
    fun beforeSigningOut_itNamesTheFilesThatNoOtherDeviceHas() {
        onlyHere = listOf("roses.jpg")
        composeRule.onNodeWithText("Sign out of AI Multi?").assertIsDisplayed()
        composeRule.onNodeWithText("No other device has “roses.jpg” yet. It stays on this phone", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        assertEquals(listOf("stay"), answers)

        onlyHere = listOf("a.jpg", "b.pdf", "c.zip", "d.png", "e.txt")
        composeRule.onNodeWithText("No other device has “a.jpg”, “b.pdf”, “c.zip” and 2 more yet. They stay", substring = true).assertIsDisplayed()
        composeRule.onNode(hasText("Sign out") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(listOf("stay", "sign out"), answers)
    }
}

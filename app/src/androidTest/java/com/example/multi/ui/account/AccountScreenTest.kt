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
import com.example.multi.data.sync.WaitingItem
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The AI Multi page says who is signed in (#850), how an upload goes (#743), how much is only on the phone (#908), and
 * what is waiting to go to AI Multi, and why (#900).
 */
@RunWith(AndroidJUnit4::class)
class AccountScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var status: AccountStatus by mutableStateOf(AccountStatus.Connected(canWrite = true))
    private var sync by mutableStateOf(SyncStatus())
    private var isPhoneFull by mutableStateOf(false)
    private var apart by mutableStateOf(0)
    private var uploads = 0
    private var opened = 0
    private var signIns = 0

    @Before
    fun setUp() = composeRule.setContent {
        MultiTheme {
            AccountScreen(
                state = AccountUiState("ai-multi.example", status, sync = sync, apart = apart, isPhoneFull = isPhoneFull),
                onSignIn = { signIns++ },
                onUpload = { uploads++ },
                onOpenOnlyHere = { opened++ },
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
    fun itSaysWhoIsSignedIn_orOpensTheSheetToSignIn() {
        assertShown("Signed in to AI Multi") // An AI Multi that doesn't say who.
        assertAbsent("Sign in")

        show(AccountStatus.Connected(canWrite = true, email = "ana@example.com"))
        assertShown("Signed in as ana@example.com")

        listOf(
            AccountStatus.SignedOut to "You're not signed in",
            AccountStatus.Disconnected to "AI Multi signed this phone out",
        ).forEach { (signedOut, title) ->
            show(signedOut)
            assertShown(title)
            signIns = 0
            tap("Sign in")
            assertEquals(1, signIns)
        }
    }

    @Test
    fun itListsWhatWaits_andWhy() {
        val offline = SyncStatus(syncedAt = 1_800_000_000_000L, problem = SyncProblem.Unreachable)
        show(offline)
        assertAbsent("Waiting to go")
        assertShown("Couldn't reach AI Multi. The app tries again when you change something or open it.")

        val changes = listOf(
            WaitingItem("task", "Water the plants", isNew = true),
            WaitingItem("note", ""),
            WaitingItem("event", "Dentist", isDeleted = true),
            WaitingItem("task", "", isDeleted = true),
        )
        show(offline.copy(waiting = changes))
        assertShown("Couldn't reach AI Multi. Your changes are safe here, and the app tries again by itself.")
        assertShown("Waiting to go to AI Multi")
        assertShown("These changes are safe on this phone until then.")
        listOf("Water the plants", "New task", "Untitled", "Changed note", "Dentist", "Deleted event", "Deleted for good", "Deleted task")
            .forEach { assertShown(it) }

        show(offline.copy(waiting = List(53) { WaitingItem("task", "Task number $it.") }))
        assertShown("Task number 49.")
        assertAbsent("Task number 50.")
        assertShown("And 3 more.")

        show(AccountStatus.Connected(canWrite = false))
        assertAbsent("Waiting to go")
    }

    /** What the person left out, and what they haven't answered about yet (#908). */
    @Test
    fun itSaysHowMuchIsOnlyOnThePhone_andOpensThatPage() {
        show(SyncStatus(syncedAt = 1_800_000_000_000L, firstUpload = FirstUpload.Offered(ItemCounts(notes = 7))))
        assertAbsent("Only on this phone")
        assertAbsent("Upload")

        apart = 7
        composeRule.waitForIdle()
        assertShown("Not in your account.")
        assertEquals(0, opened)
        tap("Only on this phone (7)")
        assertEquals(1, opened)
    }

    @Test
    fun itSaysHowFarItIs_untilItIsDone() {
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

        show(SyncStatus(syncedAt = 1_800_000_000_000L, firstUpload = FirstUpload.Done(199, refused = 1)))
        assertAbsent("Uploading")
        assertAbsent("The upload")

        show(sync.copy(refused = listOf(RefusedItem("A book", "It's too long to sync."))))
        assertShown("Not accepted by AI Multi")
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
        assertShown("112 notes and 1 event aren't on AI Multi yet. They're safe on this phone, and the app goes on by itself.")
        assertShown("Couldn't reach AI Multi. Your changes are safe here, and the app tries again by itself.")
        tap("Try again")
        assertEquals(1, uploads)

        show(sync.copy(firstUpload = FirstUpload.Started(ItemCounts(events = 1), total = 200)))
        assertShown("1 event isn't on AI Multi yet. It's safe on this phone")
    }

    @Test
    fun withoutTheRightToUpload_nothingSaysThatItGoesOn() {
        show(AccountStatus.Connected(canWrite = false))
        show(SyncStatus(syncedAt = 1_800_000_000_000L, firstUpload = FirstUpload.Started(ItemCounts(notes = 2), total = 4)))
        assertAbsent("The upload")
        assertAbsent("Try again")
    }

    @Test
    fun itSaysThatFilesSyncToo_onceAiMultiHasThem_andWhenThePhoneIsAlmostFull() {
        show(SyncStatus(syncedAt = 1_800_000_000_000L))
        assertShown("Notes, tasks, labels, projects and one-day events sync")
        assertShown("What you change offline goes to AI Multi once you're online again.")
        assertShown("Weekly goals, reminders, files on notes and tasks, and events that repeat or have no day stay on this phone.")
        assertAbsent("almost full")

        show(sync.copy(files = true))
        assertShown("Notes and tasks with their files, labels, projects and one-day events sync")
        assertShown("Weekly goals, reminders, and events that repeat or have no day stay on this phone.")
        assertAbsent("recordings")

        isPhoneFull = true
        composeRule.waitForIdle()
        assertShown("This phone is almost full, so new files on your tasks and notes don't come to it.")
    }
}

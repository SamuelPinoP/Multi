package com.example.multi

import android.Manifest
import android.os.Build
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.multi.data.EventDatabase
import com.example.multi.data.PrivateAudioFiles
import com.example.multi.data.RoomEventsRepository
import com.example.multi.data.RoomNotesRepository
import com.example.multi.data.RoomTasksRepository
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.AiMultiAccount
import com.example.multi.data.account.AuthProblem
import com.example.multi.data.account.AuthServerException
import com.example.multi.data.account.GoogleSignInRequest
import com.example.multi.data.sync.AiMultiSync
import com.example.multi.data.sync.RefusedItem
import com.example.multi.data.sync.SyncProblem
import com.example.multi.data.sync.SyncStatus
import com.example.multi.data.sync.WaitingItem
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.navigation.Screen
import com.example.multi.util.LastVisitedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Who is signed in to AI Multi, in the top bar of the app's own pages, or a way to sign in (#895), and the account sheet that both open (#900). */
@RunWith(AndroidJUnit4::class)
class WhoIsSignedInTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var database: EventDatabase

    private val account = Account()

    private val isButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button) and hasClickAction()
    private val inMessage = hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
    private val signIn = hasText("Sign in") and isButton and !inMessage
    private val picture = hasContentDescription("Account, Ana Ruiz") and isButton

    /** What the app says once AI Multi has ended the sign-in, wherever the person is. */
    private val ended = hasText("AI Multi signed this phone out. ", substring = true)

    /** What only the account sheet has, for someone who isn't signed in, and for someone who is. */
    private val waysToSignIn = hasText("Sign in with email") and isEnabled()
    private val logOut = hasText("Log out") and isButton

    /** The phone's sign-in, as the test sets it. AI Multi's own page can't be reached, so no browser opens. */
    private class Account : AiMultiAccount {
        override val address = "ai-multi.example"
        override val origin = "https://ai-multi.example"
        override val status = MutableStateFlow<AccountStatus?>(AccountStatus.SignedOut)
        override val endToTell = MutableStateFlow(false)

        fun signIn() = onMain {
            status.value = AccountStatus.Connected(canWrite = true, email = "ana@example.com", name = "Ana Ruiz")
        }

        /** What AI Multi does to it when the person disconnects the phone there. */
        fun end() = onMain {
            status.value = AccountStatus.Disconnected
            endToTell.value = true
        }

        override fun endTold() {
            endToTell.value = false
        }

        override suspend fun currentStatus() = checkNotNull(status.value)
        override suspend fun refresh(force: Boolean) = Unit
        override suspend fun offersGoogle() = false
        override suspend fun startGoogleSignIn() = GoogleSignInRequest("ai-multi.apps.googleusercontent.com", "nonce")
        override suspend fun finishGoogleSignIn(idToken: String) = Unit
        override suspend fun startSignIn(newAccount: Boolean): AuthorizationRequest =
            throw AuthServerException(AuthProblem.Unreachable, "The test's AI Multi has no page")

        override suspend fun finishSignIn(response: AuthorizationResponse) = Unit
        override suspend fun accessToken(rejected: String?): String? = null
        override suspend fun signOut(): Boolean {
            status.value = AccountStatus.SignedOut
            return true
        }
    }

    private val syncStatus = MutableStateFlow(SyncStatus(syncedAt = System.currentTimeMillis()))
    private val sync = object : AiMultiSync {
        override val status = syncStatus
        override val accountId = flowOf("ana-1")
        override fun onOpen() = Unit
        override fun onLeave() = Unit
        override fun onConnect() = Unit
        override fun onUpload() = Unit
        override fun onSignOut() = Unit
        override fun onPushAddress(address: String) = Unit
        override suspend fun onChanged(sentAt: Long) = Unit
        override suspend fun sync() = Unit
        override suspend fun sendChanges() = null
    }

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context)
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        val attachedFiles = ServiceLocator.provideAttachedFiles(context)
        val recordings = PrivateAudioFiles(File(context.cacheDir, "who-is-signed-in-test"))
        ServiceLocator.setNotesRepository(RoomNotesRepository(database, recordings, attachedFiles))
        ServiceLocator.setEventsRepository(RoomEventsRepository(database))
        ServiceLocator.setTasksRepository(RoomTasksRepository(database, attachedFiles))
        ServiceLocator.setAiMultiAccount(account)
        ServiceLocator.setAiMultiSync(sync)
    }

    @After
    fun tearDown() {
        ThemePreferences.setChoice(context, ThemeChoice.SYSTEM)
        ServiceLocator.reset() // Drops the assistant too, made with this test's account: the next test's app would get that one.
        LastVisitedPreferences.forget(context) // So the next test's app opens on the home screen.
        database.close()
    }

    /** Opens the app from its icon, and closes it after [block]. */
    private fun openApp(block: () -> Unit) = ActivityScenario.launch(MainActivity::class.java).use { block() }

    private fun isThere(node: SemanticsMatcher) = try {
        composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty()
    } catch (e: IllegalStateException) {
        false // One activity has closed and the next hasn't drawn yet.
    }

    private fun waitFor(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) { isThere(node) }
    private fun waitUntilGone(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) { !isThere(node) }

    private fun tap(node: SemanticsMatcher) {
        waitFor(node)
        composeRule.onNode(node).tap()
    }

    private fun tab(name: String) = hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    private fun pressBack() {
        composeRule.waitForIdle()
        val activity = activityInFront()
        instrumentation.runOnMainSync { activity.onBackPressedDispatcher.onBackPressed() }
    }

    /** Opens Settings from the menu, and its AI Multi page. */
    private fun openAiMultiPage() {
        composeRule.openSettings()
        val row = hasText("AI Multi") and hasClickAction()
        waitFor(row)
        composeRule.onNode(row).performScrollTo()
        tap(row)
    }

    @Test
    fun signedIn_thePictureIsOnEveryPageWithTheMenu_andOpensTheirAccountOverIt() {
        account.signIn()
        openApp {
            waitFor(home)
            waitFor(picture)
            composeRule.onAllNodes(signIn).assertCountEquals(0)
            listOf("Tasks", "Calendar", "Projects").forEach {
                tap(tab(it))
                waitFor(picture)
            }
            tap(picture)
            waitFor(logOut)
            composeRule.onNode(hasText("ana@example.com")).assertExists()
            composeRule.pressBackIn(logOut)
            waitUntilGone(logOut)
            waitFor(picture)
            composeRule.onNode(tab("Projects")).assertIsSelected()
        }
    }

    @Test
    fun notSignedIn_theButtonOpensTheWaysToSignIn_overThePageItWasOn_andThenSaysWhoIs() {
        openApp {
            waitFor(home)
            tap(tab("Tasks"))
            tap(signIn)
            waitFor(waysToSignIn)
            tap(hasContentDescription("Close"))
            waitUntilGone(waysToSignIn)
            composeRule.onNode(tab("Tasks")).assertIsSelected()

            tap(signIn)
            tap(waysToSignIn)
            waitFor(hasText("Couldn't reach ai-multi.example.", substring = true))
            account.signIn()
            waitFor(logOut)
            composeRule.onNode(hasText("Up to date")).assertExists()
            tap(hasContentDescription("Close"))
            waitUntilGone(logOut)
            waitFor(picture)
            composeRule.onAllNodes(signIn).assertCountEquals(0)

            // The sheet has forgotten what went wrong before.
            onMain { account.status.value = AccountStatus.SignedOut }
            tap(signIn)
            waitFor(waysToSignIn)
            composeRule.onAllNodes(hasText("Couldn't reach ai-multi.example.", substring = true)).assertCountEquals(0)
        }
    }

    @Test
    fun theMenusLastRow_opensTheSameSheet_andItsThemeIsTheApps() {
        openApp {
            waitFor(home)
            tap(hasContentDescription("Open the menu"))
            tap(hasText("Only on this phone") and isButton)
            waitFor(waysToSignIn)
            tap(hasContentDescription("Close"))
            waitUntilGone(waysToSignIn)

            account.signIn()
            tap(hasContentDescription("Open the menu"))
            tap(hasText("Settings and theme") and isButton)
            waitFor(logOut)
            val dark = hasText("Dark") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
            tap(dark)
            waitFor(dark and isSelected())
            assertEquals(ThemeChoice.DARK, ThemePreferences.choice(context))
        }
    }

    @Test
    fun whatWaitsOrWasntAccepted_opensFromTheSheet_withTheReason() {
        account.signIn()
        syncStatus.value = syncStatus.value.copy(
            problem = SyncProblem.Unreachable,
            waiting = listOf(WaitingItem("task", "Water the plants", isNew = true)),
        )
        openApp {
            waitFor(home)
            tap(picture)
            tap(hasText("Offline: 1 change waiting") and isButton)
            waitFor(hasText("Water the plants"))
            waitUntilGone(logOut)
            composeRule.onNode(hasText("Couldn't reach AI Multi.", substring = true)).assertExists()
            pressBack()
            waitFor(picture)

            onMain { syncStatus.value = SyncStatus(syncedAt = 5_000L, refused = listOf(RefusedItem("A book", "It's too long to sync."))) }
            tap(picture)
            tap(hasText("1 change wasn't accepted") and isButton)
            waitFor(hasText("It's too long to sync."))
        }
    }

    /** A note has its tools where the other pages have the AI bar and the tabs (#906). */
    @Test
    fun onANotesPage_theMessageIsAboveItsTools() {
        val note = runBlocking { ServiceLocator.provideNotesRepository(context).insert(Note(header = "Groceries", content = "Milk")) }
        account.signIn()
        openApp {
            waitFor(home)
            composeRule.openLink(Screen.Note(note))
            val tool = hasContentDescription("Add files")
            waitFor(tool)
            composeRule.waitForTheKeyboard() // The tools are right above it, and so the message shows while typing too.
            account.end()
            waitFor(ended)
            // Both at the same moment: the keyboard can still be moving them.
            val nodes = listOf(ended, tool).map { composeRule.onNode(it).fetchSemanticsNode() }
            val (message, tools) = composeRule.runOnIdle { nodes.map { it.boundsInRoot } }
            assertTrue("The message $message covers the tools $tools", message.bottom <= tools.top)
        }
    }

    @Test
    fun loggingOut_leavesTheWaysToSignInAgain() {
        account.signIn()
        openApp {
            waitFor(home)
            tap(picture)
            tap(logOut)
            waitFor(waysToSignIn)
            tap(hasContentDescription("Close"))
            waitFor(signIn)
        }
    }

    @Test
    fun theLogoAndTheName_openHome() {
        openApp {
            waitFor(home)
            tap(tab("Tasks"))
            waitFor(hasText("No tasks yet"))
            tap(hasContentDescription("AI Multi") and isButton)
            waitFor(home)
            composeRule.onNode(tab("Home")).assertIsSelected()
        }
    }

    @Test
    fun aSignInThatAiMultiEnded_isSaidOnce_andTheButtonIsBack() {
        account.signIn()
        openApp {
            waitFor(home)
            waitFor(picture)
            account.end()
            waitFor(ended)
            waitFor(signIn)
            tap(hasText("Sign in") and isButton and inMessage)
            waitFor(waysToSignIn)
            waitUntilGone(ended)
            composeRule.pressBackIn(waysToSignIn)
            waitUntilGone(waysToSignIn)
            waitFor(home)
        }
        openApp {
            waitFor(home)
            waitFor(signIn)
            composeRule.onAllNodes(ended).assertCountEquals(0)
        }
    }

    @Test
    fun aSignInThatEndedWhileTheAppWasClosed_isSaidWhenItOpens_exceptOnThePageThatSaysIt() {
        account.end()
        openApp {
            waitFor(home)
            waitFor(ended)
            tap(hasText("Sign in") and isButton and inMessage)
            waitFor(waysToSignIn)
            tap(hasContentDescription("Close"))
            waitUntilGone(waysToSignIn)
            openAiMultiPage()
            waitFor(hasText("Sign in again to use your AI Multi account here.", substring = true))
        }
        // The app opens on the page it was left on, which says why itself.
        account.end()
        openApp {
            waitFor(hasText("It was disconnected there, ", substring = true) and !inMessage)
            composeRule.waitUntil(TIMEOUT_MS) { !account.endToTell.value }
            composeRule.waitForIdle()
            composeRule.onAllNodes(ended).assertCountEquals(0)
        }
    }
}

/**
 * Changes what the app shows on the main thread, as the app does. Two changes at once from the test's own thread meet in
 * Compose, and now and then only one of them reached the screen (#973).
 */
private fun onMain(change: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(change)

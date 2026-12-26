package com.example.multi

import android.Manifest
import android.os.Build
import android.util.Log
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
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
import com.example.multi.data.sync.SyncStatus
import com.example.multi.di.ServiceLocator
import com.example.multi.util.LastVisitedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Who is signed in to AI Multi, in the top bar of the app's own pages, or a way to sign in (#895). */
@RunWith(AndroidJUnit4::class)
class EndedProbeTest {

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

    /** What only the AI Multi page has, for someone who isn't signed in. */
    private val signInPage = hasText("Sign in with email") and isEnabled()

    /** The phone's sign-in, as the test sets it. AI Multi's own page can't be reached, so no browser opens. */
    private class Account : AiMultiAccount {
        override val address = "ai-multi.example"
        override val origin = "https://ai-multi.example"
        override val status = MutableStateFlow<AccountStatus?>(AccountStatus.SignedOut)
        override val endToTell = MutableStateFlow(false)

        fun signIn() {
            status.value = AccountStatus.Connected(canWrite = true, email = "ana@example.com", name = "Ana Ruiz")
        }

        /** What AI Multi does to it when the person disconnects the phone there. */
        fun end() {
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
        override suspend fun signOut() = true
    }

    private val sync = object : AiMultiSync {
        override val status = flowOf(SyncStatus())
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
        val recordings = PrivateAudioFiles(File(context.cacheDir, "ended-probe-test"))
        ServiceLocator.setNotesRepository(RoomNotesRepository(database, recordings, attachedFiles))
        ServiceLocator.setEventsRepository(RoomEventsRepository(database))
        ServiceLocator.setTasksRepository(RoomTasksRepository(database, attachedFiles))
        ServiceLocator.setAiMultiAccount(account)
        ServiceLocator.setAiMultiSync(sync)
    }

    @After
    fun tearDown() {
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

    private fun comes(condition: () -> Boolean) = try {
        composeRule.waitUntil(3_000, condition)
        true
    } catch (e: ComposeTimeoutException) {
        false
    }

    /** Never merged (#973): opens the app signed in and ends the sign-in at once, as WhoIsSignedInTest does, again and again, and counts what never shows. */
    private fun count(name: String, change: (() -> Unit) -> Unit) {
        var rounds = 0
        var noButton = 0
        var noMessage = 0
        val end = System.nanoTime() + 100 * 1_000_000_000L
        while (System.nanoTime() < end) {
            instrumentation.runOnMainSync {
                account.endToTell.value = false
                account.signIn()
            }
            openApp {
                waitFor(home)
                waitFor(picture)
                change { account.end() }
                rounds++
                val message = comes { isThere(ended) }
                val button = comes { isThere(signIn) }
                if (!message) noMessage++
                if (!button) noButton++
                if (!message || !button) {
                    Log.i("P973", "$name, round $rounds: message $message, button $button, picture still there ${isThere(picture)}, but the account is ${account.status.value} and still to tell ${account.endToTell.value}")
                }
            }
            LastVisitedPreferences.forget(context)
        }
        Log.i("P973", "SUM $name: $rounds times, $noButton without the button, $noMessage without the message")
    }

    @Test
    fun fromTheTestsThread() = count("from the test's thread") { it() }

    @Test
    fun onTheMainThread() = count("on the main thread") { instrumentation.runOnMainSync(it) }
}

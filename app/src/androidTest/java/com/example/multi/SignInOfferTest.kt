package com.example.multi

import android.Manifest
import android.app.Activity
import android.os.Build
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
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
import com.example.multi.data.account.GoogleAccounts
import com.example.multi.data.account.GoogleAnswer
import com.example.multi.data.account.GoogleSignInRequest
import com.example.multi.data.sync.AiMultiSync
import com.example.multi.data.sync.SyncStatus
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.navigation.Screen
import com.example.multi.util.LastVisitedPreferences
import com.example.multi.util.SignInOfferPreferences
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/** The offer to sign in to AI Multi, which a new phone shows before the app's screens (#850). */
@RunWith(AndroidJUnit4::class)
class SignInOfferTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var database: EventDatabase
    private lateinit var notes: RoomNotesRepository

    private val withoutAccount = "Use it without an account"
    private val offer = hasText(withoutAccount)
    private val tabs = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    private val account = NewPhone()
    private val google = GooglesList()

    /** What asked for a sync, in order. */
    private val synced = CopyOnWriteArrayList<String>()

    /** AI Multi, for a phone that nobody signed in on yet. Its page can't be reached, so no browser opens. */
    private class NewPhone : AiMultiAccount {
        override val address = "ai-multi.example"
        override val origin = "https://ai-multi.example"
        override val status = MutableStateFlow<AccountStatus?>(null)
        override val endToTell = MutableStateFlow(false)

        /** Whether each sign-in with AI Multi's page was for a new account. */
        val pages = CopyOnWriteArrayList<Boolean>()
        val idTokens = CopyOnWriteArrayList<String>()

        override fun endTold() = Unit
        override suspend fun currentStatus() = status.value ?: AccountStatus.SignedOut.also { status.value = it }

        override suspend fun refresh(force: Boolean) {
            currentStatus()
        }

        override suspend fun offersGoogle() = true
        override suspend fun startGoogleSignIn() = GoogleSignInRequest("ai-multi.apps.googleusercontent.com", "nonce")
        override suspend fun finishGoogleSignIn(idToken: String) {
            idTokens += idToken
            status.value = AccountStatus.Connected(canWrite = true, email = "ana@example.com")
        }

        override suspend fun startSignIn(newAccount: Boolean): AuthorizationRequest {
            pages += newAccount
            throw AuthServerException(AuthProblem.Unreachable, "The test's AI Multi has no page")
        }

        override suspend fun finishSignIn(response: AuthorizationResponse) = error("It has no page")
        override suspend fun accessToken(rejected: String?): String? = null
        override suspend fun signOut() = true
    }

    /** Google's list of the phone's accounts, open until the test answers. */
    private class GooglesList : GoogleAccounts {
        val openedOver = CopyOnWriteArrayList<Activity>()
        val answers = Channel<GoogleAnswer>(Channel.UNLIMITED)

        override suspend fun pick(activity: Activity, request: GoogleSignInRequest): GoogleAnswer {
            openedOver += activity
            return answers.receive()
        }

        override suspend fun forget() = Unit
    }

    private val sync = object : AiMultiSync {
        override val status = flowOf(SyncStatus())
        override val accountId = flowOf(null)
        override fun onOpen() = Unit
        override fun onLeave() = Unit
        override fun onConnect() {
            synced += "signed in"
        }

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
        SignInOfferPreferences.setAnswered(context, false) // SignInOfferAnswered did.
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        val attachedFiles = ServiceLocator.provideAttachedFiles(context)
        notes = RoomNotesRepository(database, PrivateAudioFiles(File(context.cacheDir, "sign-in-offer-test")), attachedFiles)
        ServiceLocator.setNotesRepository(notes)
        ServiceLocator.setEventsRepository(RoomEventsRepository(database))
        ServiceLocator.setTasksRepository(RoomTasksRepository(database, attachedFiles))
        ServiceLocator.setAiMultiAccount(account)
        ServiceLocator.setAiMultiSync(sync)
        ServiceLocator.setGoogleAccounts(google)
    }

    @After
    fun tearDown() {
        ServiceLocator.reset() // Drops the assistant too, made with this test's account: the next test's app would get that one.
        LastVisitedPreferences.forget(context) // So the next test's app opens on the home screen.
        database.close()
    }

    /** Opens the app from its icon, and closes it after [block]. */
    private fun openApp(block: (ActivityScenario<MainActivity>) -> Unit) = ActivityScenario.launch(MainActivity::class.java).use(block)

    private fun isThere(node: SemanticsMatcher) = try {
        composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty()
    } catch (e: IllegalStateException) {
        false // One activity has closed and the next hasn't drawn yet.
    }

    private fun waitFor(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) { isThere(node) }

    /** Taps the button that says [text], once it's there and can be tapped. */
    private fun tap(text: String) {
        val button = hasText(text) and hasClickAction() and isEnabled()
        waitFor(button)
        composeRule.onNode(button).performScrollTo().tap()
    }

    private fun pressBack() {
        composeRule.waitForIdle()
        val activity = activityInFront()
        instrumentation.runOnMainSync { activity.onBackPressedDispatcher.onBackPressed() }
    }

    @Test
    fun aNewPhone_isOfferedToSignIn_andUsingItWithoutAnAccount_opensTheAppForGood() {
        openApp {
            waitFor(offer)
            composeRule.onAllNodes(tabs).assertCountEquals(0)
            tap(withoutAccount)
            waitFor(home)
        }
        openApp {
            waitFor(home)
            composeRule.onAllNodes(offer).assertCountEquals(0)
            // From now on, the top bar has the way in.
            composeRule.onNode(hasText("Sign in") and hasClickAction()).tap()
            waitFor(hasText("Sign in with email"))
        }
    }

    @Test
    fun back_usesTheAppWithoutAnAccountToo() {
        openApp {
            waitFor(offer)
            pressBack()
            waitFor(home)
        }
        openApp { waitFor(home) }
    }

    @Test
    fun closingTheApp_isNoAnswer() {
        openApp { waitFor(offer) }
        openApp { waitFor(offer) }
    }

    @Test
    fun continueWithGoogle_startsTheFirstSync_andOpensTheApp() {
        openApp {
            tap("Continue with Google")
            waitFor(hasText("Signing in…"))
            google.answers.trySend(GoogleAnswer.Picked("the.id.token"))
            waitFor(home)
        }
        assertEquals(listOf("the.id.token"), account.idTokens)
        assertEquals(listOf("signed in"), synced)
        openApp { waitFor(home) }
    }

    @Test
    fun withANoteOnThePhone_signingIn_opensThePageThatAsksToUploadIt() {
        runBlocking { notes.insert(Note(header = "Groceries", content = "Milk")) }
        openApp {
            tap("Continue with Google")
            google.answers.trySend(GoogleAnswer.Picked("the.id.token"))
            waitFor(hasText("Signed in as ana@example.com"))
            pressBack()
            waitFor(hasText("Theme")) // Settings, which has that page.
            pressBack()
            waitFor(home)
        }
    }

    @Test
    fun turningThePhone_whileGooglesListIsOpen_opensItAgain() {
        openApp { app ->
            tap("Continue with Google")
            composeRule.waitUntil(TIMEOUT_MS) { google.openedOver.size == 1 }
            app.recreate()
            composeRule.waitUntil(TIMEOUT_MS) { google.openedOver.size == 2 }
            assertNotSame(google.openedOver[0], google.openedOver[1])
            google.answers.trySend(GoogleAnswer.Picked("the.id.token"))
            waitFor(home)
        }
        assertEquals(listOf("the.id.token"), account.idTokens)
    }

    @Test
    fun afterClosingGooglesList_theOtherWaysStillWork_andSayWhatGoesWrong() {
        openApp {
            tap("Continue with Google")
            google.answers.trySend(GoogleAnswer.Closed)
            waitFor(hasText("Google sign-in was cancelled."))

            tap("Sign in with email")
            waitFor(hasText("We couldn't reach AI Multi. Check your connection and try again."))
            tap("Create an account")
            composeRule.waitUntil(TIMEOUT_MS) { account.pages.size == 2 }
            waitFor(offer and isEnabled())
        }
        assertEquals("Create an account opens AI Multi's page on signing up", listOf(false, true), account.pages)
        assertTrue(synced.isEmpty())
    }

    @Test
    fun theAccountSheet_keepsTheSameChoices_fromSettingsToo_andSignsIn() {
        openApp {
            tap("Continue with Google")
            google.answers.trySend(GoogleAnswer.Closed)
            waitFor(hasText("Google sign-in was cancelled."))
            tap(withoutAccount)
            waitFor(home)
            composeRule.openSettings()
            tap("AI Multi")
            tap("Sign in")
            listOf("Continue with Google", "Sign in with email", "Create an account").forEach {
                waitFor(hasText(it) and hasClickAction() and isEnabled())
            }
            // What went wrong on the offer isn't news here.
            composeRule.onAllNodes(hasText("Google sign-in was cancelled.")).assertCountEquals(0)

            tap("Continue with Google")
            google.answers.trySend(GoogleAnswer.Picked("the.id.token"))
            waitFor(hasText("Signed in as ana@example.com")) // On the page that the sheet was over, which it leaves (#902).
            composeRule.waitUntil(TIMEOUT_MS) { !isThere(hasText("Log out")) }
        }
        assertEquals(listOf("the.id.token"), account.idTokens)
        assertEquals(listOf("signed in"), synced)
    }

    @Test
    fun aLink_opensItsScreen_andTheNextStartMakesTheOfferAgain() {
        val note = runBlocking { notes.insert(Note(header = "Groceries", content = "Milk")) }
        openApp {
            waitFor(offer)
            composeRule.openLink(Screen.Note(note))
            waitFor(hasText("Groceries") and hasSetTextAction())
        }
        openApp { waitFor(offer) }
    }
}

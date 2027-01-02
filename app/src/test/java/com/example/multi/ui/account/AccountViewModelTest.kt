package com.example.multi.ui.account

import android.net.Uri
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.AuthProblem
import com.example.multi.data.account.GoogleAnswer
import com.example.multi.data.account.LogOutStep
import com.example.multi.data.sync.AiMultiSync
import com.example.multi.data.sync.ApartItem
import com.example.multi.data.sync.FirstUpload
import com.example.multi.data.sync.ItemCounts
import com.example.multi.data.sync.SyncProblem
import com.example.multi.data.sync.SyncStatus
import com.example.multi.testutil.FakeAiMultiAccount
import com.example.multi.testutil.FakeAiMultiFiles
import com.example.multi.testutil.FakeAiMultiSync
import com.example.multi.testutil.FakeLogOut
import com.example.multi.testutil.UnreadableSync
import com.example.multi.ui.Reading
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationServiceConfiguration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class AccountViewModelTest {

    private val request = AuthorizationRequest.Builder(
        AuthorizationServiceConfiguration(Uri.parse("https://ai-multi.example/a"), Uri.parse("https://ai-multi.example/t")),
        "client",
        "code",
        Uri.parse("com.example.multi:/oauth2redirect"),
    ).build()
    private val allowed = SignInResult.Allowed(AuthorizationResponse.Builder(request).setAuthorizationCode("code").build())
    private val account = FakeAiMultiAccount(request)
    private val sync = FakeAiMultiSync()
    private val files = FakeAiMultiFiles()
    private val logOut = FakeLogOut()

    /** The screens in front, which collect what the view models say. */
    private val screens = CoroutineScope(UnconfinedTestDispatcher())

    /** The AI Multi page's, or the account sheet's, which doesn't check the connection. */
    private fun newViewModel(checksConnection: Boolean = true, sync: AiMultiSync = this.sync, reading: Reading = Reading()) =
        AccountViewModel(account, sync, files, logOut, checksConnection, reading).also { screens.launch { it.uiState.collect {} } }

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() {
        screens.cancel()
        Dispatchers.resetMain()
    }

    @Test
    fun openingThePage_asksAiMultiWhetherThePhoneIsStillConnected() {
        account.onServer = AccountStatus.Disconnected
        val viewModel = newViewModel()
        assertEquals(listOf(true), account.refreshes)
        assertEquals(AccountStatus.Disconnected, viewModel.uiState.value.status)
    }

    @Test
    fun openingTheSheet_showsWhatThePhoneKnows_andAsksAiMultiNothing() {
        account.saved = AccountStatus.Connected(canWrite = true, name = "Ana Ruiz", email = "ana@example.com")
        sync.accountId.value = "ana-1"
        val viewModel = newViewModel(checksConnection = false)
        assertEquals(account.saved, viewModel.uiState.value.status)
        assertEquals("ana-1", viewModel.uiState.value.accountId)
        assertTrue(account.refreshes.isEmpty())
        assertEquals(0, account.googleLooks)
        assertTrue(sync.asked.isEmpty())
    }

    /** The app closed when the sheet opened (#1018). */
    @Test
    fun withADatabaseThatCantBeRead_theSheetSaysWhoIsSignedIn_andThatSyncDoesntWork() {
        account.saved = AccountStatus.Connected(canWrite = true, name = "Ana Ruiz", email = "ana@example.com")
        sync.accountId.value = "ana-1"
        sync.status.value = SyncStatus(syncedAt = 1)
        var fails = true
        val reading = Reading()
        val viewModel = newViewModel(checksConnection = false, sync = UnreadableSync(sync) { fails }, reading = reading)
        assertEquals(account.saved, viewModel.uiState.value.status)
        assertEquals(SyncProblem.Failed, viewModel.uiState.value.sync.problem)

        fails = false
        reading.again()
        assertEquals(SyncStatus(syncedAt = 1), viewModel.uiState.value.sync)
        assertEquals("ana-1", viewModel.uiState.value.accountId)
    }

    @Test
    fun closingTheSheet_endsASignInThatWaitedForThePerson_andForgetsWhatItSaid() {
        val viewModel = newViewModel(checksConnection = false)
        account.gate = CompletableDeferred()
        viewModel.signIn()
        assertTrue(viewModel.uiState.value.isBusy)
        viewModel.closed()
        assertFalse(viewModel.uiState.value.isBusy)
        account.gate!!.complete(Unit)
        assertNull("AI Multi's page doesn't open over another one", viewModel.uiState.value.signInRequest)

        viewModel.continueWithGoogle()
        assertEquals(account.googleRequest, viewModel.uiState.value.googleRequest)
        viewModel.closed()
        assertNull(viewModel.uiState.value.googleRequest)
        assertFalse(viewModel.uiState.value.isBusy)

        viewModel.signIn()
        viewModel.signInPageClosed(SignInResult.Cancelled)
        assertEquals(AccountNotice.Cancelled, viewModel.uiState.value.notice)
        viewModel.closed()
        assertNull(viewModel.uiState.value.notice)
    }

    @Test
    fun closingTheSheet_doesntStopASignInThatIsAlmostOver_andSaysHowItWentTheNextTime() {
        val viewModel = newViewModel(checksConnection = false)
        viewModel.signIn()
        account.finishGate = CompletableDeferred()
        viewModel.signInPageClosed(allowed)
        viewModel.closed()
        assertTrue(viewModel.uiState.value.isBusy)
        account.finishGate!!.complete(Unit)
        assertEquals(AccountStatus.Connected(canWrite = true), viewModel.uiState.value.status)
        assertEquals(listOf("connect"), sync.asked)
    }

    /** It goes on by itself, and the shell asks if something would be lost (#909). */
    @Test
    fun loggingOut_isBusyUntilItsOver_alsoOnceTheSheetHasClosedAndOpenedAgain() {
        account.saved = AccountStatus.Connected(canWrite = true)
        val viewModel = newViewModel(checksConnection = false)
        viewModel.signOut()
        assertEquals(listOf("start"), logOut.asked)

        logOut.step.value = LogOutStep.UnderWay
        assertEquals(AccountWork.SigningOut, viewModel.uiState.value.busyWith)
        viewModel.closed()
        assertEquals(AccountWork.SigningOut, newViewModel(checksConnection = false).uiState.value.busyWith)
        assertEquals("Closing it is no answer", listOf("start"), logOut.asked)

        logOut.step.value = LogOutStep.None
        assertFalse(viewModel.uiState.value.isBusy)
        assertEquals(account.saved, viewModel.uiState.value.status)
    }

    /** Until the phone is signed out too, it looks as if the account's work had never been here. */
    @Test
    fun whileTheWorkLeavesThePhone_theSheetGoesOnSayingWhatItSaid() {
        account.saved = AccountStatus.Connected(canWrite = true)
        val upToDate = SyncStatus(syncedAt = 5_000L)
        sync.status.value = upToDate
        sync.accountId.value = "ana-1"
        val viewModel = newViewModel(checksConnection = false)

        logOut.step.value = LogOutStep.UnderWay
        val gone = SyncStatus(isArriving = true)
        sync.status.value = gone
        sync.accountId.value = null
        assertEquals(upToDate, viewModel.uiState.value.sync)
        assertEquals("ana-1", viewModel.uiState.value.accountId)

        logOut.step.value = LogOutStep.None
        assertEquals(gone, viewModel.uiState.value.sync)
    }

    /** The app has started over by then, with the offer to sign in, so that is what says it. */
    @Test
    fun whoeverHasLoggedOut_isToldOnce_ifAiMultiStillListsTheApp() {
        logOut.isStillListed = true
        assertEquals(AccountNotice.StillListed, newViewModel(checksConnection = false).uiState.value.notice)
        assertNull(newViewModel(checksConnection = false).uiState.value.notice)
    }

    @Test
    fun signingIn_opensThePageOnce_andEndsConnected() {
        val viewModel = newViewModel()
        viewModel.signIn()
        assertEquals(request, viewModel.uiState.value.signInRequest)
        viewModel.signInPageOpened()
        assertNull(viewModel.uiState.value.signInRequest)
        assertTrue(viewModel.uiState.value.isBusy)

        viewModel.signInPageClosed(allowed)
        assertEquals(listOf(allowed.response), account.finished)
        assertEquals(AccountStatus.Connected(canWrite = true), viewModel.uiState.value.status)
        assertFalse(viewModel.uiState.value.isBusy)
        assertNull(viewModel.uiState.value.notice)
    }

    @Test
    fun signingIn_startsTheFirstSync_andThePageSaysHowItGoes_andUploads() {
        val viewModel = newViewModel()
        viewModel.signIn()
        account.problem = AuthProblem.Unreachable
        viewModel.signInPageClosed(allowed)
        assertTrue("Not while it isn't connected", sync.asked.isEmpty())

        account.problem = null
        viewModel.signInPageClosed(allowed)
        assertEquals(listOf("connect"), sync.asked)

        val done = SyncStatus(syncedAt = 5_000L, firstUpload = FirstUpload.Offered(ItemCounts(notes = 2)))
        sync.status.value = done
        sync.apart.value = List(2) { ApartItem("$it", "note", "Note $it", 1) }
        assertEquals(done to 2, viewModel.uiState.value.let { it.sync to it.apart })

        viewModel.upload()
        assertEquals(listOf("connect", "try again"), sync.asked)
    }

    @Test
    fun aSecondTapWhileSigningIn_doesNothing() {
        account.gate = CompletableDeferred()
        val viewModel = newViewModel()
        viewModel.signIn()
        viewModel.signIn()
        viewModel.continueWithGoogle()
        assertEquals(1, account.started.size)
        assertNull(viewModel.uiState.value.googleRequest)
    }

    @Test
    fun creatingAnAccount_asksForThePageThatMakesOne() {
        val viewModel = newViewModel()
        viewModel.signIn(newAccount = true)
        assertEquals(listOf(true), account.started)
        assertEquals(request, viewModel.uiState.value.signInRequest)
    }

    @Test
    fun google_isOfferedOnceAiMultiSaysSo_andOnlyToSomeoneSignedOut() {
        account.googleGate = CompletableDeferred()
        val viewModel = newViewModel()
        assertNull("Nobody knows yet", viewModel.uiState.value.offersGoogle)
        account.googleGate!!.complete(Unit)
        assertEquals(true, viewModel.uiState.value.offersGoogle)

        account.onServer = AccountStatus.Connected(canWrite = true)
        account.googleGate = null
        account.googleLooks = 0
        val signedIn = newViewModel()
        signedIn.lookForGoogle()
        assertNull(signedIn.uiState.value.offersGoogle)
        assertEquals("AI Multi isn't asked for nothing", 0, account.googleLooks)

        account.status.value = AccountStatus.SignedOut
        assertEquals(true, signedIn.uiState.value.offersGoogle)
    }

    @Test
    fun aPhoneThatWasOffline_looksForGoogleAgain_whenThePageComesBack() {
        account.offersGoogle = false
        val viewModel = newViewModel()
        assertEquals(false, viewModel.uiState.value.offersGoogle)

        account.offersGoogle = true
        viewModel.lookForGoogle()
        assertEquals(true, viewModel.uiState.value.offersGoogle)
    }

    @Test
    fun continuingWithGoogle_opensItsList_andSignsIn_withTheFirstSync() {
        val viewModel = newViewModel()
        viewModel.continueWithGoogle()
        assertEquals(account.googleRequest, viewModel.uiState.value.googleRequest)
        assertTrue(viewModel.uiState.value.isBusy)

        viewModel.googleAnswered(GoogleAnswer.Picked("the.id.token"))

        assertEquals(listOf("the.id.token"), account.idTokens)
        assertEquals(listOf("connect"), sync.asked)
        val state = viewModel.uiState.value
        assertEquals(AccountStatus.Connected(canWrite = true, email = "ana@example.com"), state.status)
        assertNull(state.googleRequest)
        assertFalse(state.isBusy)
        assertNull(state.notice)
    }

    @Test
    fun whateverGooglesListAnswers_isTold_andTheOtherWaysStillWork() {
        val viewModel = newViewModel()
        mapOf(
            GoogleAnswer.Closed to AccountNotice.GoogleClosed,
            GoogleAnswer.NoAccount to AccountNotice.NoGoogleAccount,
            GoogleAnswer.NoPlayServices to AccountNotice.NoPlayServices,
            GoogleAnswer.Failed to AccountNotice.GoogleFailed,
        ).forEach { (answer, notice) ->
            viewModel.continueWithGoogle()
            assertNull(viewModel.uiState.value.notice)
            viewModel.googleAnswered(answer)
            assertEquals(notice, viewModel.uiState.value.notice)
            assertNull(viewModel.uiState.value.googleRequest)
            assertFalse(viewModel.uiState.value.isBusy)
        }
        assertTrue(account.idTokens.isEmpty())

        viewModel.signIn()
        viewModel.signInPageClosed(allowed)
        assertEquals(AccountStatus.Connected(canWrite = true), viewModel.uiState.value.status)
        assertNull(viewModel.uiState.value.notice)
    }

    @Test
    fun eachRefusalOfGoogleSignIn_isTold_beforeAndAfterTheList() {
        val viewModel = newViewModel()
        mapOf(
            AuthProblem.GoogleFailed to AccountNotice.GoogleFailed,
            AuthProblem.GoogleUnreachable to AccountNotice.GoogleUnreachable,
            AuthProblem.UnknownApp to AccountNotice.UnknownApp,
            AuthProblem.UnconfirmedEmail to AccountNotice.UnconfirmedEmail,
            AuthProblem.AccountExists to AccountNotice.AccountExists,
            AuthProblem.NoNewAccounts to AccountNotice.NoNewAccounts,
            AuthProblem.Ended to AccountNotice.Expired,
            AuthProblem.Unreachable to AccountNotice.Unreachable,
        ).forEach { (problem, notice) ->
            account.googleProblem = null
            viewModel.continueWithGoogle()
            account.googleProblem = problem
            viewModel.googleAnswered(GoogleAnswer.Picked("the.id.token"))
            assertEquals(notice, viewModel.uiState.value.notice)
            assertFalse(viewModel.uiState.value.isBusy)

            viewModel.continueWithGoogle()
            assertEquals(notice, viewModel.uiState.value.notice)
            assertNull(viewModel.uiState.value.googleRequest)
        }
        assertTrue("Not while nobody is signed in", sync.asked.isEmpty())
        assertEquals("It may work the next time", true, viewModel.uiState.value.offersGoogle)
    }

    @Test
    fun googleTurnedOffMeanwhile_isSaid_andNoLongerOffered() {
        val viewModel = newViewModel()
        account.googleProblem = AuthProblem.GoogleOff
        viewModel.continueWithGoogle()
        assertEquals(AccountNotice.GoogleOff, viewModel.uiState.value.notice)
        assertEquals(false, viewModel.uiState.value.offersGoogle)
    }

    @Test
    fun theAnswerCounts_whenAndroidEndedTheAppMeanwhile() {
        // A new ViewModel, which never asked for the page.
        val viewModel = newViewModel()
        viewModel.signInPageClosed(allowed)
        assertEquals(AccountStatus.Connected(canWrite = true), viewModel.uiState.value.status)
    }

    @Test
    fun whatWentWrong_isTold_andTheButtonWorksAgain() {
        val viewModel = newViewModel()
        mapOf(
            AuthProblem.Unreachable to AccountNotice.Unreachable,
            AuthProblem.Off to AccountNotice.Off,
            AuthProblem.Busy to AccountNotice.Busy,
            AuthProblem.Ended to AccountNotice.Expired,
            AuthProblem.Failed to AccountNotice.Failed,
        ).forEach { (problem, notice) ->
            account.problem = problem
            viewModel.signIn()
            assertEquals(notice, viewModel.uiState.value.notice)
            assertFalse(viewModel.uiState.value.isBusy)
        }
        account.problem = null

        viewModel.signIn()
        assertNull(viewModel.uiState.value.notice)
        viewModel.signInPageClosed(SignInResult.Cancelled)
        assertEquals(AccountNotice.Cancelled, viewModel.uiState.value.notice)

        viewModel.signIn()
        viewModel.signInPageClosed(SignInResult.Failed)
        assertEquals(AccountNotice.Failed, viewModel.uiState.value.notice)

        viewModel.signIn()
        viewModel.noBrowser()
        assertEquals(AccountNotice.NoBrowser, viewModel.uiState.value.notice)
        assertNull(viewModel.uiState.value.signInRequest)
        assertFalse(viewModel.uiState.value.isBusy)
    }

    @Test
    fun afterTooManyTries_itTellsHowLongToWait() {
        account.problem = AuthProblem.Busy
        account.retryAfterSeconds = 540
        val viewModel = newViewModel()
        viewModel.signIn()
        assertEquals(AccountNotice.Busy, viewModel.uiState.value.notice)
        assertEquals(540L, viewModel.uiState.value.retryAfterSeconds)
    }

    @Test
    fun aPhoneThatIsAlmostFull_isSaid_andOnlyWhileItIs() {
        val viewModel = newViewModel()
        assertFalse(viewModel.uiState.value.isPhoneFull)
        files.isPhoneFull.value = true
        assertTrue(viewModel.uiState.value.isPhoneFull)
        files.isPhoneFull.value = false
        assertFalse(viewModel.uiState.value.isPhoneFull)
    }
}

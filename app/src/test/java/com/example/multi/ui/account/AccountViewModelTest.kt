package com.example.multi.ui.account

import android.net.Uri
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.AuthProblem
import com.example.multi.data.sync.FirstUpload
import com.example.multi.data.sync.ItemCounts
import com.example.multi.data.sync.SyncStatus
import com.example.multi.testutil.FakeAiMultiAccount
import com.example.multi.testutil.FakeAiMultiFiles
import com.example.multi.testutil.FakeAiMultiSync
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun openingThePage_asksAiMultiWhetherThePhoneIsStillConnected() {
        account.onServer = AccountStatus.Disconnected
        val viewModel = AccountViewModel(account, sync, files)
        assertEquals(listOf(true), account.refreshes)
        assertEquals(AccountStatus.Disconnected, viewModel.uiState.value.status)
    }

    @Test
    fun connecting_opensThePageOnce_andEndsConnected() {
        val viewModel = AccountViewModel(account, sync, files)
        viewModel.connect()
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
    fun connecting_startsTheFirstSync_andThePageSaysHowItGoes_andUploads() {
        val viewModel = AccountViewModel(account, sync, files)
        viewModel.connect()
        account.problem = AuthProblem.Unreachable
        viewModel.signInPageClosed(allowed)
        assertTrue("Not while it isn't connected", sync.asked.isEmpty())

        account.problem = null
        viewModel.signInPageClosed(allowed)
        assertEquals(listOf("connect"), sync.asked)

        val done = SyncStatus(syncedAt = 5_000L, firstUpload = FirstUpload.Offered(ItemCounts(notes = 2)))
        sync.status.value = done
        assertEquals(done, viewModel.uiState.value.sync)

        viewModel.upload()
        assertEquals(listOf("connect", "upload"), sync.asked)
    }

    @Test
    fun aSecondTapWhileConnecting_doesNothing() {
        account.gate = CompletableDeferred()
        val viewModel = AccountViewModel(account, sync, files)
        viewModel.connect()
        viewModel.connect()
        assertEquals(1, account.started)
    }

    @Test
    fun theAnswerCounts_whenAndroidEndedTheAppMeanwhile() {
        // A new ViewModel, which never asked for the page.
        val viewModel = AccountViewModel(account, sync, files)
        viewModel.signInPageClosed(allowed)
        assertEquals(AccountStatus.Connected(canWrite = true), viewModel.uiState.value.status)
    }

    @Test
    fun whatWentWrong_isTold_andTheButtonWorksAgain() {
        val viewModel = AccountViewModel(account, sync, files)
        mapOf(
            AuthProblem.Unreachable to AccountNotice.Unreachable,
            AuthProblem.Off to AccountNotice.Off,
            AuthProblem.Busy to AccountNotice.Busy,
            AuthProblem.Ended to AccountNotice.Expired,
            AuthProblem.Failed to AccountNotice.Failed,
        ).forEach { (problem, notice) ->
            account.problem = problem
            viewModel.connect()
            assertEquals(notice, viewModel.uiState.value.notice)
            assertFalse(viewModel.uiState.value.isBusy)
        }
        account.problem = null

        viewModel.connect()
        assertNull(viewModel.uiState.value.notice)
        viewModel.signInPageClosed(SignInResult.Cancelled)
        assertEquals(AccountNotice.Cancelled, viewModel.uiState.value.notice)

        viewModel.connect()
        viewModel.signInPageClosed(SignInResult.Failed)
        assertEquals(AccountNotice.Failed, viewModel.uiState.value.notice)

        viewModel.connect()
        viewModel.noBrowser()
        assertEquals(AccountNotice.NoBrowser, viewModel.uiState.value.notice)
        assertNull(viewModel.uiState.value.signInRequest)
        assertFalse(viewModel.uiState.value.isBusy)
    }

    @Test
    fun signingOut_saysWhenAiMultiCouldNotBeTold() {
        account.onServer = AccountStatus.Connected(canWrite = true)
        val viewModel = AccountViewModel(account, sync, files)
        viewModel.signOut()
        assertEquals(AccountStatus.SignedOut, viewModel.uiState.value.status)
        assertNull(viewModel.uiState.value.notice)
        assertEquals("AI Multi's messages have to stop", listOf("sign out"), sync.asked)

        account.canTellServer = false
        viewModel.signOut()
        assertEquals(AccountNotice.StillListed, viewModel.uiState.value.notice)
    }

    @Test
    fun signingOut_asksFirst_whenNoOtherDeviceHasSomeOfTheFiles() {
        account.onServer = AccountStatus.Connected(canWrite = true)
        files.onlyHere = listOf("roses.jpg", "plan.pdf")
        val viewModel = AccountViewModel(account, sync, files)

        viewModel.signOut()
        assertEquals(listOf("roses.jpg", "plan.pdf"), viewModel.uiState.value.onlyHere)
        assertEquals(AccountStatus.Connected(canWrite = true), viewModel.uiState.value.status)
        assertFalse(viewModel.uiState.value.isBusy)

        viewModel.stayConnected()
        assertTrue(viewModel.uiState.value.onlyHere.isEmpty())
        assertEquals(AccountStatus.Connected(canWrite = true), viewModel.uiState.value.status)
        assertTrue(sync.asked.isEmpty())

        viewModel.signOut()
        viewModel.signOutAnyway()
        assertTrue(viewModel.uiState.value.onlyHere.isEmpty())
        assertEquals(AccountStatus.SignedOut, viewModel.uiState.value.status)
        assertEquals(listOf("sign out"), sync.asked)
    }

    @Test
    fun aPhoneThatIsAlmostFull_isSaid_andOnlyWhileItIs() {
        val viewModel = AccountViewModel(account, sync, files)
        assertFalse(viewModel.uiState.value.isPhoneFull)
        files.isPhoneFull.value = true
        assertTrue(viewModel.uiState.value.isPhoneFull)
        files.isPhoneFull.value = false
        assertFalse(viewModel.uiState.value.isPhoneFull)
    }
}

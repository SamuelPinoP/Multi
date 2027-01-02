package com.example.multi.ui.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.AiMultiAccount
import com.example.multi.data.account.AuthProblem
import com.example.multi.data.account.AuthServerException
import com.example.multi.data.account.GoogleAnswer
import com.example.multi.data.account.GoogleSignInRequest
import com.example.multi.data.account.LogOut
import com.example.multi.data.account.LogOutStep
import com.example.multi.data.account.heldDuring
import com.example.multi.data.attachments.AiMultiFiles
import com.example.multi.data.sync.AiMultiSync
import com.example.multi.data.sync.SyncProblem
import com.example.multi.data.sync.SyncStatus
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.Reading
import com.example.multi.ui.orElse
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.openid.appauth.AuthorizationRequest

/** What the account sheet and the offer to sign in tell the person by their buttons. */
enum class AccountNotice {
    Unreachable, Off, Busy, Expired, Failed, NoBrowser, Cancelled,

    // Only after Continue with Google (#850): what its list of accounts ended with, and what AI Multi refuses.
    GoogleClosed, NoGoogleAccount, NoPlayServices, GoogleFailed, GoogleOff, GoogleUnreachable,
    UnknownApp, UnconfirmedEmail, AccountExists, NoNewAccounts,

    /** Logged out here, but AI Multi couldn't be told. */
    StillListed,
}

/** What the sheet or the offer can be in the middle of. Their buttons wait for it. */
enum class AccountWork { SigningIn, SigningOut }

/** Immutable snapshot the account sheet, the AI Multi page and the offer to sign in render from. */
data class AccountUiState(
    val address: String,
    /** Null until it's known. */
    val status: AccountStatus? = null,
    /** AI Multi's address as its pages' links start. */
    val origin: String = "https://$address",
    /** AI Multi's ID of the account, which its picture's color comes from. Null before the first sync. */
    val accountId: String? = null,
    /** Whether AI Multi lets people continue with Google. Null until it's known, for someone signed out. */
    val offersGoogle: Boolean? = null,
    /** What is under way right now, or null. */
    val busyWith: AccountWork? = null,
    val notice: AccountNotice? = null,
    /** How long to wait after [AccountNotice.Busy], or null if AI Multi didn't say. */
    val retryAfterSeconds: Long? = null,
    /** The sign-in page to open now, once. */
    val signInRequest: AuthorizationRequest? = null,
    /** What to open Google's list of accounts with. It stays until the list has answered. */
    val googleRequest: GoogleSignInRequest? = null,
    /** How sync is going, which only counts while the phone is connected. */
    val sync: SyncStatus = SyncStatus(),
    /** Whether the phone is too full for the files on tasks and notes. */
    val isPhoneFull: Boolean = false,
    /** How many items are only on this phone (#908). */
    val apart: Int = 0,
) {
    val isBusy: Boolean get() = busyWith != null
}

/**
 * Owns the account sheet (#900) and the offer to sign in on the first launch
 * (#850): signing in, in three steps (the request, AI Multi's own page in the
 * browser or Google's list of the phone's accounts, and its answer), which
 * starts the first sync (#741), and starting to log out, which goes on by
 * itself (#909). Also the AI Multi page (#740), with an instance of its own,
 * where an upload that didn't finish goes on (#743).
 *
 * @param checksConnection whether to ask AI Multi right away if it has ended
 *   the connection, as the AI Multi page does when it opens. The sheet shows
 *   what the phone knows already.
 */
class AccountViewModel(
    private val account: AiMultiAccount,
    private val sync: AiMultiSync,
    files: AiMultiFiles,
    private val logOut: LogOut,
    checksConnection: Boolean = false,
    reading: Reading = Reading(),
) : ViewModel() {

    private val page = MutableStateFlow(AccountUiState(account.address, origin = account.origin))

    val uiState: StateFlow<AccountUiState> =
        combine(
            page,
            account.status,
            // Without the phone's database, no sync works either.
            reading.of { sync.status }.orElse(SyncStatus(problem = SyncProblem.Failed)),
            reading.of { sync.accountId }.orElse(null),
            reading.of { files.isPhoneFull }.orElse(false),
        ) { page, status, sync, accountId, isPhoneFull ->
            page.copy(status = status, sync = sync, accountId = accountId, isPhoneFull = isPhoneFull)
        }
            .combine(reading.of { sync.apart }.orElse(emptyList())) { page, apart -> page.copy(apart = apart.size) }
            .heldDuring(logOut)
            .combine(logOut.step) { page, step -> if (step == LogOutStep.None) page else page.copy(busyWith = AccountWork.SigningOut) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), page.value)

    init {
        // Whoever has just logged out finds the offer to sign in, which is the first that can say it.
        if (logOut.takeIsStillListed()) page.update { it.copy(notice = AccountNotice.StillListed) }
        viewModelScope.launch { if (checksConnection) account.refresh(force = true) else account.currentStatus() }
        viewModelScope.launch { account.status.map { it.isSignedOut() }.distinctUntilChanged().collect { lookForGoogle() } }
    }

    private fun AccountStatus?.isSignedOut() = this == AccountStatus.SignedOut || this == AccountStatus.Disconnected

    private var look: Job? = null

    /** Asks AI Multi whether people can continue with Google. Again when the page comes back, if the phone was offline. */
    fun lookForGoogle() {
        if (look?.isActive == true || !account.status.value.isSignedOut() || page.value.offersGoogle == true) return
        look = viewModelScope.launch {
            val offersGoogle = account.offersGoogle()
            page.update { it.copy(offersGoogle = offersGoogle) }
        }
    }

    /** Getting ready for AI Multi's own page or Google's list, and waiting for what the person does there. */
    private var opening: Job? = null

    /** Opens AI Multi's own page, which starts with signing up for a [newAccount]. */
    fun signIn(newAccount: Boolean = false) = open {
        val request = account.startSignIn(newAccount)
        page.update { it.copy(signInRequest = request) }
    }

    fun signInPageOpened() = page.update { it.copy(signInRequest = null) }

    fun noBrowser() = page.update { it.copy(signInRequest = null, busyWith = null, notice = AccountNotice.NoBrowser) }

    /** Also after Android ended the app while the sign-in page was open: [result] has all it takes. */
    fun signInPageClosed(result: SignInResult) {
        when (result) {
            is SignInResult.Allowed -> {
                page.update { it.copy(busyWith = null) }
                work {
                    account.finishSignIn(result.response)
                    sync.onConnect()
                }
            }
            SignInResult.Cancelled -> page.update { it.copy(busyWith = null, notice = AccountNotice.Cancelled) }
            SignInResult.Failed -> page.update { it.copy(busyWith = null, notice = AccountNotice.Failed) }
        }
    }

    fun continueWithGoogle() = open {
        val request = account.startGoogleSignIn()
        page.update { it.copy(googleRequest = request) }
    }

    /**
     * The person closed the sheet, or uses the app without an account: a sign-in
     * that waited for them is over, and so is what the sheet had told them. One
     * that AI Multi has all it takes for goes on, and the sheet says how that
     * went when it opens again.
     */
    fun closed() {
        if (page.value.busyWith == null || opening != null) {
            opening?.cancel()
            opening = null
            page.update { it.copy(signInRequest = null, googleRequest = null, busyWith = null, notice = null) }
        }
    }

    fun googleAnswered(answer: GoogleAnswer) {
        val notice = when (answer) {
            is GoogleAnswer.Picked -> null
            GoogleAnswer.Closed -> AccountNotice.GoogleClosed
            GoogleAnswer.NoAccount -> AccountNotice.NoGoogleAccount
            GoogleAnswer.NoPlayServices -> AccountNotice.NoPlayServices
            GoogleAnswer.Failed -> AccountNotice.GoogleFailed
        }
        page.update { it.copy(googleRequest = null, busyWith = null, notice = notice) }
        if (answer !is GoogleAnswer.Picked) return
        work {
            account.finishGoogleSignIn(answer.idToken)
            sync.onConnect()
        }
    }

    /** Goes on with what the person added to their account (#743). */
    fun upload() = sync.onTryAgain()

    /** Logs out. The shell asks the person if something would be lost, whether the sheet is still open or not. */
    fun signOut() = logOut.start()

    /** Runs [block], which gets something for the person to open. The buttons go on waiting for that. */
    private fun open(block: suspend () -> Unit) {
        work(stayBusy = true, block = block)?.let { opening = it }
    }

    /** Runs [block] unless something is already going on, and says what went wrong. With [stayBusy], it isn't over yet. */
    private fun work(stayBusy: Boolean = false, block: suspend () -> Unit): Job? {
        if (page.value.isBusy) return null
        opening = null
        page.update { it.copy(busyWith = AccountWork.SigningIn, notice = null) }
        return viewModelScope.launch {
            try {
                block()
                if (!stayBusy) page.update { it.copy(busyWith = null) }
            } catch (e: AuthServerException) {
                page.update {
                    // Turned off since the page looked.
                    val offersGoogle = if (e.problem == AuthProblem.GoogleOff) false else it.offersGoogle
                    it.copy(busyWith = null, notice = e.problem.notice(), retryAfterSeconds = e.retryAfterSeconds, offersGoogle = offersGoogle)
                }
            }
        }
    }

    private fun AuthProblem.notice() = when (this) {
        AuthProblem.Unreachable -> AccountNotice.Unreachable
        AuthProblem.Off -> AccountNotice.Off
        AuthProblem.Busy -> AccountNotice.Busy
        AuthProblem.Ended -> AccountNotice.Expired
        AuthProblem.Failed -> AccountNotice.Failed
        AuthProblem.GoogleOff -> AccountNotice.GoogleOff
        AuthProblem.GoogleUnreachable -> AccountNotice.GoogleUnreachable
        AuthProblem.GoogleFailed -> AccountNotice.GoogleFailed
        AuthProblem.UnknownApp -> AccountNotice.UnknownApp
        AuthProblem.UnconfirmedEmail -> AccountNotice.UnconfirmedEmail
        AuthProblem.AccountExists -> AccountNotice.AccountExists
        AuthProblem.NoNewAccounts -> AccountNotice.NoNewAccounts
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        /** Factory so the screen can hand in what's in the [com.example.multi.di.ServiceLocator]. */
        fun factory(
            account: AiMultiAccount,
            sync: AiMultiSync,
            files: AiMultiFiles,
            logOut: LogOut,
            checksConnection: Boolean = false,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(AccountViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return AccountViewModel(account, sync, files, logOut, checksConnection, ServiceLocator.reading) as T
                }
            }
    }
}

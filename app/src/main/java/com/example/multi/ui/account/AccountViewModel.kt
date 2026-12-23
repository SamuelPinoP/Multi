package com.example.multi.ui.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.AiMultiAccount
import com.example.multi.data.account.AuthProblem
import com.example.multi.data.account.AuthServerException
import com.example.multi.data.attachments.AiMultiFiles
import com.example.multi.data.sync.AiMultiSync
import com.example.multi.data.sync.SyncStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.openid.appauth.AuthorizationRequest

/** What the AI Multi page tells the person under its button. */
enum class AccountNotice {
    Unreachable, Off, Busy, Expired, Failed, NoBrowser, Cancelled,

    /** Signed out here, but AI Multi couldn't be told. */
    StillListed,
}

/** Immutable snapshot the AI Multi page renders from. */
data class AccountUiState(
    val address: String,
    /** Null until it's known. */
    val status: AccountStatus? = null,
    /** Signing in or out right now. */
    val isBusy: Boolean = false,
    val notice: AccountNotice? = null,
    /** The sign-in page to open now, once. */
    val signInRequest: AuthorizationRequest? = null,
    /** How sync is going, which only counts while the phone is connected. */
    val sync: SyncStatus = SyncStatus(),
    /** Whether the phone is too full for the files on tasks and notes. */
    val isPhoneFull: Boolean = false,
    /** The names of the files that no other device has, to ask about before signing out, or none. */
    val onlyHere: List<String> = emptyList(),
)

/**
 * Owns the AI Multi page (#740): signing in, in three steps (the request, AI
 * Multi's own page in the browser, and its answer), which starts the first
 * sync (#741), uploading what was on the phone before (#743), and signing out,
 * which asks first if there are files that only this phone has (#864).
 * Opening the page checks that AI Multi hasn't ended the connection.
 */
class AccountViewModel(
    private val account: AiMultiAccount,
    private val sync: AiMultiSync,
    private val files: AiMultiFiles,
) : ViewModel() {

    private val page = MutableStateFlow(AccountUiState(account.address))

    val uiState: StateFlow<AccountUiState> =
        combine(page, account.status, sync.status, files.isPhoneFull) { page, status, sync, isPhoneFull ->
            page.copy(status = status, sync = sync, isPhoneFull = isPhoneFull)
        }
            .stateIn(viewModelScope, SharingStarted.Eagerly, page.value.copy(status = account.status.value))

    init {
        viewModelScope.launch { account.refresh(force = true) }
    }

    fun connect() = work(stayBusy = true) {
        val request = account.startSignIn()
        page.update { it.copy(signInRequest = request) }
    }

    fun signInPageOpened() = page.update { it.copy(signInRequest = null) }

    fun noBrowser() = page.update { it.copy(signInRequest = null, isBusy = false, notice = AccountNotice.NoBrowser) }

    /** Also after Android ended the app while the sign-in page was open: [result] has all it takes. */
    fun signInPageClosed(result: SignInResult) {
        when (result) {
            is SignInResult.Allowed -> {
                page.update { it.copy(isBusy = false) }
                work {
                    account.finishSignIn(result.response)
                    sync.onConnect()
                }
            }
            SignInResult.Cancelled -> page.update { it.copy(isBusy = false, notice = AccountNotice.Cancelled) }
            SignInResult.Failed -> page.update { it.copy(isBusy = false, notice = AccountNotice.Failed) }
        }
    }

    /** Lets what was on the phone before it was connected go to AI Multi, or tries again (#743). */
    fun upload() = sync.onUpload()

    /** Signs out, or asks first: once this phone is signed out, no other device can get the files that only it has. */
    fun signOut() = work {
        val onlyHere = files.namesOnlyHere()
        if (onlyHere.isEmpty()) leave() else page.update { it.copy(onlyHere = onlyHere) }
    }

    fun signOutAnyway() {
        stayConnected()
        work { leave() }
    }

    fun stayConnected() = page.update { it.copy(onlyHere = emptyList()) }

    private suspend fun leave() {
        val isTold = account.signOut()
        sync.onSignOut()
        if (!isTold) page.update { it.copy(notice = AccountNotice.StillListed) }
    }

    /** Runs [block] unless something is already going on, and says what went wrong. With [stayBusy], it isn't over yet. */
    private fun work(stayBusy: Boolean = false, block: suspend () -> Unit) {
        if (page.value.isBusy) return
        page.update { it.copy(isBusy = true, notice = null) }
        viewModelScope.launch {
            try {
                block()
                if (!stayBusy) page.update { it.copy(isBusy = false) }
            } catch (e: AuthServerException) {
                page.update { it.copy(isBusy = false, notice = e.problem.notice()) }
            }
        }
    }

    private fun AuthProblem.notice() = when (this) {
        AuthProblem.Unreachable -> AccountNotice.Unreachable
        AuthProblem.Off -> AccountNotice.Off
        AuthProblem.Busy -> AccountNotice.Busy
        AuthProblem.Ended -> AccountNotice.Expired
        AuthProblem.Failed -> AccountNotice.Failed
    }

    companion object {
        /** Factory so the screen can hand in the account, sync and the files from the [com.example.multi.di.ServiceLocator]. */
        fun factory(account: AiMultiAccount, sync: AiMultiSync, files: AiMultiFiles): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(AccountViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return AccountViewModel(account, sync, files) as T
                }
            }
    }
}

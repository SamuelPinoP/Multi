package com.example.multi.testutil

import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.AiMultiAccount
import com.example.multi.data.account.AuthProblem
import com.example.multi.data.account.AuthServerException
import com.example.multi.data.account.GoogleSignInRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse

/** An [AiMultiAccount] that does what the test says, with no server. */
class FakeAiMultiAccount(private val request: AuthorizationRequest? = null) : AiMultiAccount {

    override val address = "ai-multi.example"
    override val origin = "https://ai-multi.example"
    override val status = MutableStateFlow<AccountStatus?>(null)
    override val endToTell = MutableStateFlow(false)

    /** The connection that the phone has saved, which [currentStatus] reads. */
    var saved: AccountStatus? = null

    /** What AI Multi says about the connection when it's asked. */
    var onServer: AccountStatus = AccountStatus.SignedOut

    /** What the next steps of signing in fail with. */
    var problem: AuthProblem? = null

    /** How long AI Multi asks to wait then, if it does. */
    var retryAfterSeconds: Long? = null

    /** Holds [startSignIn] until it completes. */
    var gate: CompletableDeferred<Unit>? = null

    /** Holds [finishSignIn] until it completes. */
    var finishGate: CompletableDeferred<Unit>? = null

    /** Whether AI Multi lets people continue with Google. */
    var offersGoogle = true

    /** Holds [offersGoogle] until it completes. */
    var googleGate: CompletableDeferred<Unit>? = null

    /** How often the app asked AI Multi whether it does. */
    var googleLooks = 0

    val googleRequest = GoogleSignInRequest("ai-multi.apps.googleusercontent.com", "nonce")

    /** What the next steps of continuing with Google fail with. */
    var googleProblem: AuthProblem? = null

    var canTellServer = true

    /** When the person signed in, as far as the phone knows. */
    var signedInAt: Long? = null

    /** Holds [accessToken] until it completes, as getting a new one does. */
    var tokenGate: CompletableDeferred<Unit>? = null

    /** The access token, and the one that takes its place once AI Multi rejects it. */
    var accessToken: String? = "token"
    var nextAccessToken: String? = null

    /** Whether each sign-in that started was for a new account. */
    val started = mutableListOf<Boolean>()
    val finished = mutableListOf<AuthorizationResponse>()

    /** Google's word for who the person is, each time that signing in took it. */
    val idTokens = mutableListOf<String>()
    val refreshes = mutableListOf<Boolean>()

    override fun endTold() {
        endToTell.value = false
    }

    override suspend fun startSignIn(newAccount: Boolean): AuthorizationRequest {
        started += newAccount
        gate?.await()
        fail()
        return checkNotNull(request)
    }

    override suspend fun finishSignIn(response: AuthorizationResponse) {
        finishGate?.await()
        fail()
        finished += response
        status.value = AccountStatus.Connected(canWrite = true)
    }

    override suspend fun offersGoogle(): Boolean {
        googleLooks++
        googleGate?.await()
        return offersGoogle
    }

    override suspend fun startGoogleSignIn(): GoogleSignInRequest {
        googleProblem?.let { throw AuthServerException(it, "The test's problem") }
        return googleRequest
    }

    override suspend fun finishGoogleSignIn(idToken: String) {
        googleProblem?.let { throw AuthServerException(it, "The test's problem") }
        idTokens += idToken
        status.value = AccountStatus.Connected(canWrite = true, email = "ana@example.com")
    }

    override suspend fun currentStatus(): AccountStatus =
        status.value ?: (saved ?: AccountStatus.SignedOut).also { status.value = it }

    override suspend fun refresh(force: Boolean) {
        refreshes += force
        status.value = onServer
    }

    override suspend fun accessToken(rejected: String?): String? {
        tokenGate?.await()
        fail()
        if (rejected != null && rejected == accessToken) accessToken = nextAccessToken
        return accessToken.takeIf { status.value is AccountStatus.Connected }
    }

    override suspend fun signedInAt(): Long? = signedInAt

    override suspend fun signOut(): Boolean {
        onServer = AccountStatus.SignedOut // There's no connection left to ask about.
        status.value = AccountStatus.SignedOut
        return canTellServer
    }

    private fun fail() {
        problem?.let { throw AuthServerException(it, "The test's problem", retryAfterSeconds = retryAfterSeconds) }
    }
}

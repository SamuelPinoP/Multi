package com.example.multi.testutil

import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.AiMultiAccount
import com.example.multi.data.account.AuthProblem
import com.example.multi.data.account.AuthServerException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse

/** An [AiMultiAccount] that does what the test says, with no server. */
class FakeAiMultiAccount(private val request: AuthorizationRequest? = null) : AiMultiAccount {

    override val address = "ai-multi.example"
    override val status = MutableStateFlow<AccountStatus?>(null)

    /** What AI Multi says about the connection when it's asked. */
    var onServer: AccountStatus = AccountStatus.SignedOut

    /** What the next steps of signing in fail with. */
    var problem: AuthProblem? = null

    /** Holds [startSignIn] until it completes. */
    var gate: CompletableDeferred<Unit>? = null

    var canTellServer = true

    /** Holds [accessToken] until it completes, as getting a new one does. */
    var tokenGate: CompletableDeferred<Unit>? = null

    /** The access token, and the one that takes its place once AI Multi rejects it. */
    var accessToken: String? = "token"
    var nextAccessToken: String? = null

    var started = 0
    val finished = mutableListOf<AuthorizationResponse>()
    val refreshes = mutableListOf<Boolean>()

    override suspend fun startSignIn(): AuthorizationRequest {
        started++
        gate?.await()
        fail()
        return checkNotNull(request)
    }

    override suspend fun finishSignIn(response: AuthorizationResponse) {
        fail()
        finished += response
        status.value = AccountStatus.Connected(canWrite = true)
    }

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

    override suspend fun signOut(): Boolean {
        status.value = AccountStatus.SignedOut
        return canTellServer
    }

    private fun fail() {
        problem?.let { throw AuthServerException(it, "The test's problem") }
    }
}

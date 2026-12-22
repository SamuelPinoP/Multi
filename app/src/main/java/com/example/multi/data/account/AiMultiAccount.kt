package com.example.multi.data.account

import android.net.Uri
import androidx.core.net.toUri
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.ResponseTypeValues

/** Whether this phone is signed in to AI Multi. */
sealed interface AccountStatus {
    data object SignedOut : AccountStatus

    /** AI Multi ended the connection, for example from its Connected apps page. The tokens are gone. */
    data object Disconnected : AccountStatus

    /** @param canWrite whether the person let the app change their work, or only see it. */
    data class Connected(val canWrite: Boolean) : AccountStatus
}

/**
 * The app's connection to the person's AI Multi account (#740), through AI
 * Multi's OAuth 2.1 sign-in. The person signs in on AI Multi's own page, so
 * the app gets tokens and never sees the password.
 *
 * [startSignIn] and [finishSignIn] throw [AuthServerException] when they can't.
 */
interface AiMultiAccount {

    /** Where the person signs in, such as "ai-multi.example". */
    val address: String

    /** Null until the saved connection has been read, which [refresh] does. */
    val status: StateFlow<AccountStatus?>

    /** Registers the app with AI Multi and makes the request that opens the sign-in page. */
    suspend fun startSignIn(): AuthorizationRequest

    /** Trades the one-time code that the sign-in page came back with for tokens, and saves them. */
    suspend fun finishSignIn(response: AuthorizationResponse)

    /**
     * Gets new tokens if the access token has expired, or always with [force].
     * A connection that AI Multi has ended becomes [AccountStatus.Disconnected];
     * one that can't be checked, such as with the phone offline, stays as it was.
     */
    suspend fun refresh(force: Boolean = false)

    /**
     * An access token for AI Multi's API, a new one if the last has expired or
     * AI Multi just [rejected] it. Null when the phone isn't connected, or AI
     * Multi has ended the connection.
     *
     * @throws AuthServerException when it needs a new one and can't get it now.
     */
    suspend fun accessToken(rejected: String? = null): String?

    /**
     * Deletes the tokens, then tells AI Multi.
     *
     * @return false if AI Multi couldn't be told, so it still lists the app.
     */
    suspend fun signOut(): Boolean
}

/**
 * [AiMultiAccount] against the AI Multi at [server]. AppAuth makes the sign-in
 * request, with its PKCE secret and its `state`, and checks the `state` of the
 * answer.
 *
 * @param redirectUri where the sign-in page sends the person back to, an
 *   address of the app's own scheme.
 */
class OAuthAiMultiAccount(
    private val server: AuthServer,
    private val store: AccountStore,
    private val redirectUri: Uri,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
) : AiMultiAccount {

    override val address: String = server.address

    private val _status = MutableStateFlow<AccountStatus?>(null)
    override val status: StateFlow<AccountStatus?> = _status

    /** One change at a time: a refresh token works once, and using it twice makes AI Multi end the connection. */
    private val lock = Mutex()

    // A new registration for every sign-in. AI Multi deletes the ones nobody finished after a while, and its sign-in
    // page can't tell the app that the one it kept is gone.
    override suspend fun startSignIn(): AuthorizationRequest = withContext(io) {
        val endpoints = server.discover()
        val clientId = server.register(endpoints, CLIENT_NAME, redirectUri.toString(), SCOPE)
        val configuration = AuthorizationServiceConfiguration(
            endpoints.authorize.toUri(),
            endpoints.token.toUri(),
            endpoints.register.toUri(),
        )
        AuthorizationRequest.Builder(configuration, clientId, ResponseTypeValues.CODE, redirectUri)
            .setScope(SCOPE)
            // For OpenID Connect's ID tokens, which AI Multi doesn't have.
            .setNonce(null)
            .build()
    }

    override suspend fun finishSignIn(response: AuthorizationResponse): Unit = change {
        val exchange = response.createTokenExchangeRequest()
        val tokens = server.token(exchange.configuration.tokenEndpoint.toString(), exchange.clientId, exchange.requestParameters)
        save(exchange.clientId, exchange.configuration.tokenEndpoint.toString(), tokens)
    }

    override suspend fun refresh(force: Boolean) = change {
        val account = load() ?: return@change
        if (!force && account.works()) return@change
        try {
            renew(account)
        } catch (e: AuthServerException) {
            // Not now. The connection stays as it was.
        }
    }

    override suspend fun accessToken(rejected: String?): String? = change {
        val account = load() ?: return@change null
        if (account.works() && account.accessToken != rejected) account.accessToken else renew(account)?.accessToken
    }

    private fun SavedAccount.works() = now() < expiresAt - EXPIRY_MARGIN_MS

    /** Trades the refresh token for new tokens. Null if AI Multi has ended the connection, which forgets it here too. */
    private fun renew(account: SavedAccount): SavedAccount? = try {
        val tokens = server.token(
            account.tokenEndpoint,
            account.clientId,
            mapOf("grant_type" to "refresh_token", "refresh_token" to account.refreshToken),
        )
        save(account.clientId, account.tokenEndpoint, tokens, account)
    } catch (e: AuthServerException) {
        if (e.problem != AuthProblem.Ended) throw e
        store.disconnect()
        _status.value = AccountStatus.Disconnected
        null
    }

    override suspend fun signOut(): Boolean = change {
        val account = load()
        store.clear()
        val told = try {
            if (account != null) server.revoke(account.clientId, account.refreshToken)
            true
        } catch (e: AuthServerException) {
            false
        }
        // Last, so the page says "Signing out…" until it's over.
        _status.value = AccountStatus.SignedOut
        told
    }

    /** Runs [block] to its end even if the screen that asked closes: a code or a refresh token can't be used again. */
    private suspend fun <T> change(block: () -> T): T = withContext(NonCancellable + io) { lock.withLock { block() } }

    private fun load(): SavedAccount? {
        val account = store.read()
        _status.value = when {
            account != null -> account.status()
            store.disconnected -> AccountStatus.Disconnected
            else -> AccountStatus.SignedOut
        }
        return account
    }

    private fun save(clientId: String, tokenEndpoint: String, tokens: Tokens, before: SavedAccount? = null): SavedAccount {
        val account = SavedAccount(
            clientId = clientId,
            tokenEndpoint = tokenEndpoint,
            accessToken = tokens.accessToken,
            refreshToken = tokens.refreshToken,
            expiresAt = now() + tokens.expiresInSeconds * 1000,
            scope = tokens.scope ?: before?.scope ?: SCOPE,
        )
        store.write(account)
        _status.value = account.status()
        return account
    }

    private fun SavedAccount.status() = AccountStatus.Connected(canWrite = "write" in scope.split(" "))

    private companion object {
        /**
         * The name the app registers with on AI Multi. AI Multi's sign-in and Connected apps pages show
         * their own name for it, the same one (SamuelPinoP/AI-Multi-Task-Management#731).
         */
        const val CLIENT_NAME = "AI Multi for Android"
        const val SCOPE = "read write offline_access"

        /** A token this close to its end counts as expired, so it doesn't end on its way to AI Multi. */
        const val EXPIRY_MARGIN_MS = 60_000L
    }
}

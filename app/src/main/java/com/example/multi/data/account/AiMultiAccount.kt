package com.example.multi.data.account

import android.net.Uri
import android.util.Base64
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
import org.json.JSONException
import org.json.JSONObject

/** Whether this phone is signed in to AI Multi. */
sealed interface AccountStatus {
    data object SignedOut : AccountStatus

    /** AI Multi ended the connection, for example from its Connected apps page. The tokens are gone. */
    data object Disconnected : AccountStatus

    /**
     * @param canWrite whether the person let the app change their work, or only see it.
     * @param email the account's address, or null while the app doesn't know it.
     * @param name what AI Multi calls the person (#895), or null while the app doesn't know it: their name, or their
     *   username or address when they have none.
     */
    data class Connected(val canWrite: Boolean, val email: String? = null, val name: String? = null) : AccountStatus
}

/** What Google's list of the phone's accounts needs, to answer for AI Multi and only this once. */
data class GoogleSignInRequest(val serverClientId: String, val nonce: String)

/**
 * The app's connection to the person's AI Multi account (#740), through AI
 * Multi's OAuth 2.1 sign-in. The person signs in on AI Multi's own page, or
 * picks a Google account of the phone's (#850), so the app gets tokens and
 * never sees a password.
 *
 * What starts and finishes signing in throws [AuthServerException] when it can't.
 */
interface AiMultiAccount {

    /** Where the person signs in, such as "ai-multi.example". */
    val address: String

    /** [address] as its pages' links start, such as "https://ai-multi.example". */
    val origin: String

    /** Null until the saved connection has been read, which [currentStatus], [refresh] and [accessToken] do. */
    val status: StateFlow<AccountStatus?>

    /**
     * Whether AI Multi ended the connection and the person hasn't been told, also when that was while the app was
     * closed (#895). It stays until [endTold], or until they sign in or out.
     */
    val endToTell: StateFlow<Boolean>

    /** The person has been told that AI Multi ended the connection. */
    fun endTold()

    /**
     * [status], read from the phone first if nobody has yet, such as in an app
     * that Android started for a push message. It asks AI Multi nothing.
     */
    suspend fun currentStatus(): AccountStatus

    /**
     * Registers the app with AI Multi and makes the request that opens the
     * sign-in page. With [newAccount], the page starts with signing up.
     */
    suspend fun startSignIn(newAccount: Boolean = false): AuthorizationRequest

    /** Trades the one-time code that the sign-in page came back with for tokens, and saves them. */
    suspend fun finishSignIn(response: AuthorizationResponse)

    /** Whether AI Multi lets people continue with Google now. False as well when it can't be asked. */
    suspend fun offersGoogle(): Boolean

    /** Asks AI Multi for what Google's list of accounts needs. */
    suspend fun startGoogleSignIn(): GoogleSignInRequest

    /** Trades [idToken], Google's word for who the person is, for tokens, and saves them. */
    suspend fun finishGoogleSignIn(idToken: String)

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

    /** When the person signed in, or null when they haven't, or when that was before the app kept it (#909). */
    suspend fun signedInAt(): Long?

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
 * @param onOtherAccount an account signs in after AI Multi ended the sign-in
 *   of another one, or of one that nobody can tell from it. What the phone
 *   still has for that one, which isn't theirs, has to go first (#909).
 */
class OAuthAiMultiAccount(
    private val server: AuthServer,
    private val store: AccountStore,
    private val redirectUri: Uri,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
    private val onOtherAccount: suspend () -> Unit = {},
) : AiMultiAccount {

    override val address: String = server.address
    override val origin: String = server.origin

    private val _status = MutableStateFlow<AccountStatus?>(null)
    override val status: StateFlow<AccountStatus?> = _status

    private val _endToTell = MutableStateFlow(false)
    override val endToTell: StateFlow<Boolean> = _endToTell

    private fun show(status: AccountStatus) {
        _status.value = status
        _endToTell.value = status == AccountStatus.Disconnected && !store.isEndTold
    }

    override fun endTold() {
        store.endTold()
        _endToTell.value = false
    }

    /** One change at a time: a refresh token works once, and using it twice makes AI Multi end the connection. */
    private val lock = Mutex()

    private class Found(val endpoints: AuthEndpoints, val at: Long)

    @Volatile
    private var found: Found? = null

    /** AI Multi's addresses. It lets them be kept for an hour, so looking for Google and then signing in asks once. */
    private fun endpoints(): AuthEndpoints {
        val at = now()
        found?.let { if (at - it.at in 0 until ENDPOINTS_WORK_MS) return it.endpoints }
        return server.discover().also { found = Found(it, at) }
    }

    // A new registration for every sign-in. AI Multi deletes the ones nobody finished after a while, and its sign-in
    // page can't tell the app that the one it kept is gone.
    private fun register(endpoints: AuthEndpoints): String =
        server.register(endpoints, CLIENT_NAME, redirectUri.toString(), SCOPE)

    override suspend fun startSignIn(newAccount: Boolean): AuthorizationRequest = withContext(io) {
        val endpoints = endpoints()
        val clientId = register(endpoints)
        val configuration = AuthorizationServiceConfiguration(
            endpoints.authorize.toUri(),
            endpoints.token.toUri(),
            endpoints.register.toUri(),
        )
        AuthorizationRequest.Builder(configuration, clientId, ResponseTypeValues.CODE, redirectUri)
            .setScope(SCOPE)
            .setPrompt(if (newAccount) "create" else null)
            // For OpenID Connect's ID tokens, which AI Multi doesn't have.
            .setNonce(null)
            .build()
    }

    override suspend fun finishSignIn(response: AuthorizationResponse): Unit = change {
        val exchange = response.createTokenExchangeRequest()
        val tokens = server.token(exchange.configuration.tokenEndpoint.toString(), exchange.clientId, exchange.requestParameters)
        signedIn(exchange.clientId, exchange.configuration.tokenEndpoint.toString(), tokens)
    }

    override suspend fun offersGoogle(): Boolean = withContext(io) {
        try {
            endpoints().google != null
        } catch (e: AuthServerException) {
            false
        }
    }

    override suspend fun startGoogleSignIn(): GoogleSignInRequest = withContext(io) {
        withGoogle { google, _ -> GoogleSignInRequest(google.serverClientId, server.googleNonce(google)) }
    }

    override suspend fun finishGoogleSignIn(idToken: String): Unit = change {
        withGoogle { google, endpoints ->
            val clientId = register(endpoints)
            val tokens = server.googleToken(google, clientId, idToken, SCOPE)
            signedIn(clientId, endpoints.token, tokens, email = emailIn(idToken))
        }
    }

    private suspend fun signedIn(clientId: String, tokenEndpoint: String, tokens: Tokens, email: String? = null) {
        if (store.disconnected) {
            val isSame = store.endedEmail?.equals(tokens.email ?: email, ignoreCase = true) == true
            if (!isSame) onOtherAccount()
        }
        save(clientId, tokenEndpoint, tokens, email = email)
    }

    private inline fun <T> withGoogle(block: (GoogleEndpoints, AuthEndpoints) -> T): T = try {
        val endpoints = endpoints()
        val google = endpoints.google ?: throw AuthServerException(AuthProblem.GoogleOff, "$address doesn't offer Google sign-in")
        block(google, endpoints)
    } catch (e: AuthServerException) {
        // Turned off since the app last looked.
        if (e.problem == AuthProblem.GoogleOff) found = null
        throw e
    }

    /** The email address in Google's [idToken], which AI Multi has checked. Null if there is none to read. */
    private fun emailIn(idToken: String): String? = try {
        val claims = idToken.split(".").getOrNull(1).orEmpty()
        JSONObject(Base64.decode(claims, Base64.URL_SAFE).decodeToString()).textOrNull("email")
    } catch (e: IllegalArgumentException) {
        null
    } catch (e: JSONException) {
        null
    }

    override suspend fun currentStatus(): AccountStatus = status.value ?: change {
        load()
        checkNotNull(status.value)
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
        save(account.clientId, account.tokenEndpoint, tokens, before = account)
    } catch (e: AuthServerException) {
        if (e.problem != AuthProblem.Ended) throw e
        store.disconnect(account.email)
        show(AccountStatus.Disconnected)
        null
    }

    override suspend fun signedInAt(): Long? = withContext(io) { store.read()?.signedInAt }

    override suspend fun signOut(): Boolean = change {
        val account = load()
        store.clear()
        val told = try {
            if (account != null) server.revoke(account.clientId, account.refreshToken)
            true
        } catch (e: AuthServerException) {
            false
        }
        // Last, so the sheet says "Logging out…" until it's over.
        show(AccountStatus.SignedOut)
        told
    }

    /** Runs [block] to its end even if the screen that asked closes: a code or a refresh token can't be used again. */
    private suspend fun <T> change(block: suspend () -> T): T = withContext(NonCancellable + io) { lock.withLock { block() } }

    private fun load(): SavedAccount? {
        val account = store.read()
        show(
            when {
                account != null -> account.status()
                store.disconnected -> AccountStatus.Disconnected
                else -> AccountStatus.SignedOut
            },
        )
        return account
    }

    /** [email] is Google's, for an AI Multi that doesn't say the account's own. */
    private fun save(
        clientId: String,
        tokenEndpoint: String,
        tokens: Tokens,
        before: SavedAccount? = null,
        email: String? = before?.email,
    ): SavedAccount {
        val account = SavedAccount(
            clientId = clientId,
            tokenEndpoint = tokenEndpoint,
            accessToken = tokens.accessToken,
            refreshToken = tokens.refreshToken,
            expiresAt = now() + tokens.expiresInSeconds * 1000,
            scope = tokens.scope ?: before?.scope ?: SCOPE,
            email = tokens.email ?: email,
            name = tokens.name ?: before?.name,
            signedInAt = if (before == null) now() else before.signedInAt,
        )
        store.write(account)
        show(account.status())
        return account
    }

    private fun SavedAccount.status() = AccountStatus.Connected(canWrite = "write" in scope.split(" "), email = email, name = name)

    private companion object {
        /**
         * The name the app registers with on AI Multi. AI Multi's sign-in and Connected apps pages show
         * their own name for it, the same one (SamuelPinoP/AI-Multi-Task-Management#731).
         */
        const val CLIENT_NAME = "AI Multi for Android"
        const val SCOPE = "read write offline_access"

        /** A token this close to its end counts as expired, so it doesn't end on its way to AI Multi. */
        const val EXPIRY_MARGIN_MS = 60_000L

        /** How long AI Multi lets its addresses be kept (its answer's max-age). */
        const val ENDPOINTS_WORK_MS = 3_600_000L
    }
}

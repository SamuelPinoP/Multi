package com.example.multi.data.account

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.multi.testutil.FakeAuthorizationServer
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLog
import javax.crypto.KeyGenerator

/** Signing in, staying signed in and signing out, against an OAuth server with AI Multi's rules. */
@RunWith(RobolectricTestRunner::class)
class OAuthAiMultiAccountTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val preferences = context.getSharedPreferences("ai_multi_account", Context.MODE_PRIVATE)
    private val server = FakeAuthorizationServer()
    private val key = newKey()
    private val store = EncryptedAccountStore(context, AesGcmCipher { key })
    private var time = 1_000_000L
    private val account = newAccount()

    private fun newKey() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    /** The account as a new run of the app has it: only what's saved. */
    private fun newAccount() = OAuthAiMultiAccount(
        server = AuthServer(server.origin),
        store = store,
        redirectUri = Uri.parse("com.example.multi:/oauth2redirect"),
        now = { time },
        onOtherAccount = { others += store.read()?.email },
    )

    /** Whom the phone was signed in to each time that it heard of another account. */
    private val others = mutableListOf<String?>()

    @After
    fun tearDown() = server.close()

    private fun AuthorizationRequest.answeredWith(redirect: String) =
        AuthorizationResponse.Builder(this).fromUri(Uri.parse(redirect)).build()

    private fun signIn(write: Boolean = true) = runBlocking {
        val request = account.startSignIn()
        account.finishSignIn(request.answeredWith(server.allow(request.toUri().toString(), write)))
    }

    /** The person picks their account in Google's list. */
    private fun continueWithGoogle(email: String = "ana@example.com") = runBlocking {
        account.finishGoogleSignIn(server.googleToken(account.startGoogleSignIn().nonce, email))
    }

    private fun problemOf(block: suspend () -> Unit): AuthProblem =
        assertThrows(AuthServerException::class.java) { runBlocking { block() } }.problem

    private fun oneHourLater() {
        time += 3_600_000
    }

    @Test
    fun theSignInPage_isAskedForWithPkceAndState() = runBlocking {
        val request = account.startSignIn()

        // The server's allow() checks the PKCE challenge, the scope and the registered address.
        server.allow(request.toUri().toString())
        assertTrue(request.state!!.length >= 16)
        assertEquals("S256", request.codeVerifierChallengeMethod)
        val registration = JSONObject(server.requestsTo("/api/oauth/register").single().body)
        assertEquals("AI Multi for Android", registration.getString("client_name"))
        assertEquals("com.example.multi:/oauth2redirect", registration.getJSONArray("redirect_uris").getString(0))
    }

    @Test
    fun theCode_becomesTokens_whichOutliveTheApp() = runBlocking {
        signIn()

        assertEquals(AccountStatus.Connected(canWrite = true), account.status.value)
        val saved = store.read()!!
        assertTrue(saved.accessToken.startsWith("aim_at_"))
        assertTrue(saved.refreshToken.startsWith("aim_rt_"))
        assertEquals(time + 3_600_000, saved.expiresAt)

        val reopened = newAccount()
        assertNull(reopened.status.value)
        reopened.refresh()
        assertEquals(AccountStatus.Connected(canWrite = true), reopened.status.value)
    }

    @Test
    fun creatingAnAccount_opensTheSamePage_onSignUp() = runBlocking {
        val request = account.startSignIn(newAccount = true)

        assertEquals("create", request.prompt)
        account.finishSignIn(request.answeredWith(server.allow(request.toUri().toString())))
        assertEquals(AccountStatus.Connected(canWrite = true), account.status.value)
        assertNull("Someone with an account gets the log-in page", account.startSignIn().prompt)
    }

    @Test
    fun google_isOfferedOnlyWhileAiMultiSaysSo() = runBlocking {
        assertTrue(account.offersGoogle())

        server.offersGoogle = false
        assertFalse(newAccount().offersGoogle())
        assertEquals(AuthProblem.GoogleOff, problemOf { newAccount().startGoogleSignIn() })

        // Out of reach, or an AI Multi that the app can't sign in to at all.
        server.isOn = false
        assertFalse(newAccount().offersGoogle())
        server.close()
        assertFalse(newAccount().offersGoogle())
    }

    @Test
    fun googlesWord_becomesTokens_whichOutliveTheApp_andRenew() = runBlocking {
        val request = account.startGoogleSignIn()
        assertEquals(FakeAuthorizationServer.SERVER_CLIENT_ID, request.serverClientId)
        assertTrue("Not before the person picked an account", server.requestsTo("/api/oauth/register").isEmpty())

        val idToken = server.googleToken(request.nonce)
        account.finishGoogleSignIn(idToken)

        val asked = server.requestsTo("/api/mobile/google").single()
        assertEquals("application/x-www-form-urlencoded", asked.headers["content-type"])
        assertEquals(idToken, asked.form["id_token"])
        assertEquals("read write offline_access", asked.form["scope"])
        val registration = JSONObject(server.requestsTo("/api/oauth/register").single().body)
        assertEquals("com.example.multi:/oauth2redirect", registration.getJSONArray("redirect_uris").getString(0))

        val connected = AccountStatus.Connected(canWrite = true, email = "ana@example.com")
        assertEquals(connected, account.status.value)
        val first = store.read()!!
        oneHourLater()
        val reopened = newAccount()
        reopened.refresh()
        assertEquals(connected, reopened.status.value)
        assertNotEquals(first.accessToken, store.read()!!.accessToken)
        assertEquals(1, server.connectedApps)
    }

    @Test
    fun lookingForGoogle_andSigningInWithinTheHour_readTheMetadataOnce() = runBlocking {
        val metadata = "/.well-known/oauth-authorization-server"
        account.offersGoogle()
        account.startSignIn()
        continueWithGoogle()
        assertEquals(1, server.requestsTo(metadata).size)

        oneHourLater()
        server.offersGoogle = false
        assertFalse(account.offersGoogle())
        assertEquals(2, server.requestsTo(metadata).size)
    }

    @Test
    fun googleTurnedOffMeanwhile_isNoLongerOffered() = runBlocking {
        assertTrue(account.offersGoogle())
        server.offersGoogle = false

        assertEquals(AuthProblem.GoogleOff, problemOf { account.startGoogleSignIn() })
        assertFalse(account.offersGoogle())
        // The other way in still works.
        signIn()
        assertEquals(AccountStatus.Connected(canWrite = true), account.status.value)
    }

    @Test
    fun aGooglePartTheAppCantUse_neverStopsTheOtherSignIn() = runBlocking {
        val google = JSONObject()
            .put("server_client_id", "id")
            .put("nonce_endpoint", "${server.origin}/api/mobile/google/nonce")
            .put("token_endpoint", "${server.origin}/api/mobile/google")
        val metadata = JSONObject()
            .put("issuer", server.origin)
            .put("authorization_endpoint", "${server.origin}/oauth/authorize")
            .put("token_endpoint", "${server.origin}/api/oauth/token")
            .put("registration_endpoint", "${server.origin}/api/oauth/register")
        listOf(
            JSONObject(google.toString()).put("token_endpoint", "https://elsewhere.example/google"),
            JSONObject(google.toString()).put("nonce_endpoint", "https://elsewhere.example/nonce"),
            JSONObject(google.toString()).apply { remove("server_client_id") },
        ).forEach { broken ->
            server.broken["/.well-known/oauth-authorization-server"] = 200 to metadata.put("google_sign_in", broken).toString()
            val account = newAccount()
            assertFalse("With $broken", account.offersGoogle())
            assertEquals(AuthProblem.GoogleOff, problemOf { account.startGoogleSignIn() })
            account.startSignIn()
        }
    }

    @Test
    fun eachRefusalOfGoogleSignIn_hasItsOwnReason_andLeavesNoTokens() {
        fun refusal(error: String) = """{"error":"$error","error_description":"Not this time"}"""
        val google = "/api/mobile/google"
        mapOf(
            (400 to refusal("invalid_grant")) to AuthProblem.GoogleFailed,
            (400 to refusal("unauthorized_client")) to AuthProblem.UnknownApp,
            (400 to refusal("invalid_nonce")) to AuthProblem.Ended,
            (400 to refusal("unverified_email")) to AuthProblem.UnconfirmedEmail,
            (400 to refusal("account_exists")) to AuthProblem.AccountExists,
            (400 to refusal("signup_disabled")) to AuthProblem.NoNewAccounts,
            (400 to refusal("invalid_scope")) to AuthProblem.GoogleFailed,
            (401 to refusal("invalid_client")) to AuthProblem.GoogleFailed,
            (429 to refusal("temporarily_unavailable")) to AuthProblem.Busy,
            (503 to refusal("server_error")) to AuthProblem.GoogleUnreachable,
            (503 to "<html>") to AuthProblem.Unreachable,
            (500 to "") to AuthProblem.GoogleFailed,
        ).forEach { (answer, problem) ->
            server.broken[google] = answer
            assertEquals("After $answer", problem, problemOf { continueWithGoogle() })
        }
        server.broken[google] = 404 to """{"error":"Not found"}"""
        assertEquals(AuthProblem.GoogleOff, problemOf { continueWithGoogle() })

        server.broken.clear()
        server.broken["/api/mobile/google/nonce"] = 429 to refusal("temporarily_unavailable")
        assertEquals(AuthProblem.Busy, problemOf { account.startGoogleSignIn() })
        assertNull(store.read())
        assertNotEquals(AccountStatus.Connected(canWrite = true), account.status.value)

        // Every try starts again with a nonce of its own.
        server.broken.clear()
        continueWithGoogle()
        assertEquals(AccountStatus.Connected(canWrite = true, email = "ana@example.com"), account.status.value)
    }

    @Test
    fun aNonceWorksOnce() = runBlocking {
        val idToken = server.googleToken(account.startGoogleSignIn().nonce)
        account.finishGoogleSignIn(idToken)
        assertEquals(AuthProblem.Ended, problemOf { account.finishGoogleSignIn(idToken) })
    }

    @Test
    fun theEmailAddress_isAiMultis_onceItsAnswersHaveIt() {
        continueWithGoogle(email = "ana@gmail.example")
        assertEquals("ana@gmail.example", (account.status.value as AccountStatus.Connected).email)

        // The person has another address there.
        server.email = "ana@example.com"
        oneHourLater()
        runBlocking { account.refresh() }
        assertEquals("ana@example.com", (account.status.value as AccountStatus.Connected).email)

        // And it stays after an answer without it.
        server.email = null
        oneHourLater()
        runBlocking { account.refresh() }
        assertEquals("ana@example.com", (account.status.value as AccountStatus.Connected).email)

        // The next person's sign-in doesn't show the last one's.
        runBlocking { account.signOut() }
        signIn()
        assertNull((account.status.value as AccountStatus.Connected).email)
    }

    /** What AI Multi calls them goes on the top bar's picture (#895). */
    @Test
    fun thePersonsName_isTheOneInAiMultisLastAnswer_andOutlivesTheApp() {
        fun name() = (account.status.value as AccountStatus.Connected).name
        server.email = "ana@example.com"
        server.name = "Ana Ruiz"
        signIn()
        val ana = AccountStatus.Connected(canWrite = true, email = "ana@example.com", name = "Ana Ruiz")
        assertEquals(ana, account.status.value)
        assertEquals(ana, runBlocking { newAccount().currentStatus() })

        server.name = "Ana Torres"
        oneHourLater()
        runBlocking { account.refresh() }
        assertEquals("Ana Torres", name())

        // It stays after an answer without it.
        server.name = null
        oneHourLater()
        runBlocking { account.refresh() }
        assertEquals("Ana Torres", name())

        // The next person's sign-in doesn't show the last one's.
        runBlocking { account.signOut() }
        signIn()
        assertNull(name())
    }

    @Test
    fun aConnectionFromBeforeTheAppKeptWhoItIs_stillWorks_andLearnsIt() {
        signIn()
        assertNull(store.read()!!.email)
        assertNull(store.read()!!.name)
        server.email = "ana@example.com"
        server.name = "Ana Ruiz"
        oneHourLater()
        runBlocking { account.refresh() }
        assertEquals(AccountStatus.Connected(canWrite = true, email = "ana@example.com", name = "Ana Ruiz"), account.status.value)
    }

    @Test
    fun aPersonWhoOnlyLetsTheAppLook_staysConnectedThatWay() {
        signIn(write = false)
        assertEquals(AccountStatus.Connected(canWrite = false), account.status.value)
        oneHourLater()
        runBlocking { account.refresh() }
        assertEquals(AccountStatus.Connected(canWrite = false), account.status.value)
    }

    @Test
    fun aCodeFromAnotherSignIn_doesNotWork() = runBlocking {
        val first = account.startSignIn()
        val redirect = server.allow(first.toUri().toString())
        val second = account.startSignIn()

        // Each request has its own PKCE secret.
        assertEquals(AuthProblem.Ended, problemOf { account.finishSignIn(second.answeredWith(redirect)) })
        assertNull(store.read())
    }

    @Test
    fun aCodeThatRanOut_meansSigningInAgain() = runBlocking {
        val request = account.startSignIn()
        val redirect = server.allow(request.toUri().toString())
        server.expireCodes()
        assertEquals(AuthProblem.Ended, problemOf { account.finishSignIn(request.answeredWith(redirect)) })
    }

    /** Android starts the app for a push message, and nothing has asked for a token yet. */
    @Test
    fun theSavedConnection_isReadWithoutAskingAiMulti_alsoOnceItsTokenExpired() = runBlocking {
        assertEquals(AccountStatus.SignedOut, newAccount().currentStatus())
        signIn(write = false)
        oneHourLater()
        val before = server.requests.size
        val reopened = newAccount()

        assertNull(reopened.status.value)
        assertEquals(AccountStatus.Connected(canWrite = false), reopened.currentStatus())
        assertEquals(AccountStatus.Connected(canWrite = false), reopened.status.value)

        assertEquals(before, server.requests.size)
    }

    @Test
    fun openingTheAppWithAGoodToken_sendsNothing() {
        signIn()
        val before = server.requests.size
        time += 3_600_000 - 61_000
        runBlocking { account.refresh() }
        assertEquals(before, server.requests.size)
    }

    @Test
    fun anExpiredToken_isReplacedByNewOnes() {
        signIn()
        val old = store.read()!!
        oneHourLater()
        runBlocking { account.refresh() }

        val new = store.read()!!
        assertNotEquals(old.accessToken, new.accessToken)
        assertNotEquals(old.refreshToken, new.refreshToken)
        assertEquals(time + 3_600_000, new.expiresAt)
        assertEquals(AccountStatus.Connected(canWrite = true), account.status.value)
    }

    @Test
    fun refreshesAtTheSameTime_useEachRefreshTokenOnce() {
        signIn()
        oneHourLater()
        runBlocking { List(5) { async { account.refresh() } }.awaitAll() }

        // The sign-in's request and one refresh: the other four found the new token.
        assertEquals(2, server.requestsTo("/api/oauth/token").size)
        assertEquals(1, server.connectedApps)
        assertEquals(AccountStatus.Connected(canWrite = true), account.status.value)
    }

    @Test
    fun aConnectionEndedOnAiMulti_signsThePhoneOut_andSaysSoUntilTheNextSignIn() {
        signIn()
        server.disconnectApps()
        runBlocking { account.refresh(force = true) }

        assertEquals(AccountStatus.Disconnected, account.status.value)
        assertNull(store.read())

        val reopened = newAccount()
        val before = server.requests.size
        runBlocking { reopened.refresh(force = true) }
        assertEquals(AccountStatus.Disconnected, reopened.status.value)
        assertEquals(before, server.requests.size)

        signIn()
        assertEquals(AccountStatus.Connected(canWrite = true), account.status.value)
        assertFalse(store.disconnected)
    }

    /** The phone still has work of the account that AI Multi signed out, which isn't the next one's (#909). */
    @Test
    fun anotherAccount_afterOneThatAiMultiEnded_isHeardOfBeforeItIsSignedIn() {
        fun endOnAiMulti() {
            server.disconnectApps()
            runBlocking { account.refresh(force = true) }
        }
        continueWithGoogle("ana@example.com")
        assertEquals("Nobody was here before", emptyList<String?>(), others)

        endOnAiMulti()
        continueWithGoogle("Ana@Example.com")
        assertEquals("The same one goes on", emptyList<String?>(), others)

        endOnAiMulti()
        continueWithGoogle("leo@example.com")
        assertEquals("Before the phone has its tokens", listOf<String?>(null), others)

        runBlocking { account.signOut() }
        continueWithGoogle("ana@example.com")
        assertEquals("Logging out has left nothing", 1, others.size)

        server.email = null
        endOnAiMulti()
        signIn()
        assertEquals("An AI Multi that doesn't say who it is", 2, others.size)
        endOnAiMulti()
        server.email = "ana@example.com"
        signIn()
        assertEquals("Nobody can tell whose that was", 3, others.size)
    }

    @Test
    fun whenThePersonSignedIn_isKept_andRenewingTheTokensIsntSigningIn() {
        assertNull(runBlocking { account.signedInAt() })
        signIn()
        val signedInAt = time
        oneHourLater()
        runBlocking { account.refresh(force = true) }

        assertEquals(signedInAt, runBlocking { newAccount().signedInAt() })

        runBlocking { account.signOut() }
        assertNull(runBlocking { account.signedInAt() })
    }

    /** The app says it on whatever page is in front (#895). */
    @Test
    fun thatAConnectionEnded_isToldOnce_alsoWhenItWasWhileTheAppWasClosed() {
        fun endOnAiMulti() {
            server.disconnectApps()
            runBlocking { account.refresh(force = true) }
        }
        fun openAgain() = newAccount().also { runBlocking { it.currentStatus() } }
        signIn()
        assertFalse(account.endToTell.value)
        endOnAiMulti()
        assertTrue(account.endToTell.value)

        val reopened = openAgain()
        assertTrue("Nobody has told them", reopened.endToTell.value)
        reopened.endTold()
        assertFalse(reopened.endToTell.value)
        assertFalse(openAgain().endToTell.value)
        assertEquals("Being told isn't signing in", AccountStatus.Disconnected, openAgain().status.value)

        signIn()
        assertFalse(account.endToTell.value)
        endOnAiMulti()
        assertTrue("Another one is news again", account.endToTell.value)
        signIn()
        assertFalse("They found the way back", account.endToTell.value)
        runBlocking { account.signOut() }
        assertFalse("They know, as they did it", openAgain().endToTell.value)
    }

    @Test
    fun aRefreshThatDoesNotGetThrough_keepsTheConnection() {
        signIn()
        val before = store.read()!!.refreshToken
        oneHourLater()
        listOf(500 to "", 503 to """{"error":"server_error"}""", 429 to """{"error":"temporarily_unavailable"}""", 404 to "<html>").forEach {
            server.broken["/api/oauth/token"] = it
            runBlocking { account.refresh() }
            assertEquals("after $it", AccountStatus.Connected(canWrite = true), account.status.value)
            assertEquals(before, store.read()!!.refreshToken)
        }
        server.close()
        runBlocking { account.refresh() }
        assertEquals(AccountStatus.Connected(canWrite = true), account.status.value)
    }

    @Test
    fun theAccessToken_isRenewedWhenItExpired_orWhenAiMultiRejectsIt() = runBlocking {
        assertNull("Nobody signed in", account.accessToken())
        signIn()
        val first = account.accessToken()
        assertEquals(store.read()!!.accessToken, first)
        assertEquals("It still works", first, account.accessToken())

        oneHourLater()
        val second = account.accessToken()
        assertNotEquals(first, second)

        val third = account.accessToken(rejected = second)
        assertNotEquals(second, third)
        assertEquals("It was renewed since that one", third, account.accessToken(rejected = second))
        assertEquals("The sign-in's and two more", 3, server.requestsTo("/api/oauth/token").size)
    }

    @Test
    fun anAccessTokenThatCantBeRenewed_isAProblem_andNoneOnceTheConnectionEnded() {
        signIn()
        oneHourLater()
        server.broken["/api/oauth/token"] = 503 to ""
        assertEquals(AuthProblem.Unreachable, problemOf { account.accessToken() })
        assertEquals(AccountStatus.Connected(canWrite = true), account.status.value)

        server.broken.clear()
        server.disconnectApps()
        assertNull(runBlocking { account.accessToken() })
        assertEquals(AccountStatus.Disconnected, account.status.value)
        assertNull(store.read())
    }

    @Test
    fun signingOut_deletesTheTokens_andTellsAiMulti() {
        signIn()
        assertEquals(1, server.connectedApps)

        assertTrue(runBlocking { account.signOut() })

        assertEquals(AccountStatus.SignedOut, account.status.value)
        assertEquals(0, server.connectedApps)
        assertTrue(preferences.all.isEmpty())
    }

    @Test
    fun signingOutOffline_stillDeletesTheTokens() {
        signIn()
        server.close()

        assertFalse(runBlocking { account.signOut() })

        assertEquals(AccountStatus.SignedOut, account.status.value)
        assertTrue(preferences.all.isEmpty())
    }

    @Test
    fun afterTooManyTries_itSaysHowLongToWait() {
        server.broken["/api/oauth/register"] = 429 to """{"error":"temporarily_unavailable"}"""
        fun wait() = assertThrows(AuthServerException::class.java) { runBlocking { account.startSignIn() } }.retryAfterSeconds
        assertNull(wait())
        server.retryAfter = 540
        assertEquals(540L, wait())
    }

    @Test
    fun whatGoesWrongBeforeTheSignInPage_hasAReason() {
        val metadata = "/.well-known/oauth-authorization-server"
        server.isOn = false
        assertEquals(AuthProblem.Off, problemOf { account.startSignIn() })
        server.isOn = true

        server.broken["/api/oauth/register"] = 429 to """{"error":"temporarily_unavailable"}"""
        assertEquals(AuthProblem.Busy, problemOf { account.startSignIn() })
        server.broken.clear()

        // The app that was just open still knows AI Multi's addresses, and one that starts now asks for them.
        server.broken[metadata] = 200 to "<html>Welcome to the hotel's Wi-Fi</html>"
        assertEquals(AuthProblem.Failed, problemOf { newAccount().startSignIn() })
        server.broken[metadata] = 302 to ""
        assertEquals(AuthProblem.Failed, problemOf { newAccount().startSignIn() })

        server.close()
        assertEquals(AuthProblem.Unreachable, problemOf { account.startSignIn() })
    }

    @Test
    fun anotherServersAddresses_areNeverUsed() {
        server.issuer = "https://elsewhere.example"
        assertEquals(AuthProblem.Failed, problemOf { account.startSignIn() })

        server.issuer = server.origin
        server.broken["/.well-known/oauth-authorization-server"] = 200 to
            """{"issuer":"${server.origin}","authorization_endpoint":"${server.origin}/oauth/authorize",""" +
            """"token_endpoint":"https://elsewhere.example/token","registration_endpoint":"${server.origin}/api/oauth/register"}"""
        assertEquals(AuthProblem.Failed, problemOf { account.startSignIn() })
        assertTrue(server.requestsTo("/api/oauth/register").isEmpty())
    }

    @Test
    fun tokens_areSavedEncrypted_andNeverLogged() {
        ShadowLog.clear()
        signIn()
        val first = store.read()!!
        oneHourLater()
        runBlocking { account.refresh() }
        // An answer the app can't use, with a token in it.
        server.broken["/api/oauth/token"] = 200 to """{"refresh_token":"aim_rt_broken"}"""
        runBlocking { account.refresh(force = true) }

        val saved = preferences.all.toString()
        val logged = ShadowLog.getLogs().joinToString("\n") { "${it.msg} ${it.throwable}" }
        listOf(first.accessToken, first.refreshToken, "aim_").forEach { secret ->
            assertFalse(secret in saved)
            assertFalse(secret in logged)
        }
    }

    @Test
    fun googlesWord_andTheEmailAddress_areNeverLogged_norKeptInTheOpen() {
        ShadowLog.clear()
        val idToken = server.googleToken(runBlocking { account.startGoogleSignIn() }.nonce)
        server.broken["/api/mobile/google"] = 400 to """{"error":"account_exists","error_description":"ana@example.com"}"""
        val refused = assertThrows(AuthServerException::class.java) { runBlocking { account.finishGoogleSignIn(idToken) } }
        server.broken.clear()
        continueWithGoogle()

        val saved = preferences.all.toString()
        val logged = ShadowLog.getLogs().joinToString("\n") { "${it.msg} ${it.throwable}" }
        listOf(idToken, "ana@example.com").forEach { secret ->
            assertFalse(secret in saved)
            assertFalse(secret in logged)
            assertFalse(secret in refused.toString())
        }
    }

    @Test
    fun tokensWhoseKeyIsGone_areLikeNone() {
        signIn()
        val otherKey = newKey()
        assertNull(EncryptedAccountStore(context, AesGcmCipher { otherKey }).read())
    }
}

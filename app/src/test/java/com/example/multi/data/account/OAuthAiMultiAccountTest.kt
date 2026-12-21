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
        redirectUri = Uri.parse("io.github.samuelpinop.aimulti:/oauth2redirect"),
        now = { time },
    )

    @After
    fun tearDown() = server.close()

    private fun AuthorizationRequest.answeredWith(redirect: String) =
        AuthorizationResponse.Builder(this).fromUri(Uri.parse(redirect)).build()

    private fun signIn(write: Boolean = true) = runBlocking {
        val request = account.startSignIn()
        account.finishSignIn(request.answeredWith(server.allow(request.toUri().toString(), write)))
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
        assertEquals("Multi for Android", registration.getString("client_name"))
        assertEquals("io.github.samuelpinop.aimulti:/oauth2redirect", registration.getJSONArray("redirect_uris").getString(0))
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
    fun whatGoesWrongBeforeTheSignInPage_hasAReason() {
        val metadata = "/.well-known/oauth-authorization-server"
        server.isOn = false
        assertEquals(AuthProblem.Off, problemOf { account.startSignIn() })
        server.isOn = true

        server.broken["/api/oauth/register"] = 429 to """{"error":"temporarily_unavailable"}"""
        assertEquals(AuthProblem.Busy, problemOf { account.startSignIn() })
        server.broken.clear()

        server.broken[metadata] = 200 to "<html>Welcome to the hotel's Wi-Fi</html>"
        assertEquals(AuthProblem.Failed, problemOf { account.startSignIn() })
        server.broken[metadata] = 302 to ""
        assertEquals(AuthProblem.Failed, problemOf { account.startSignIn() })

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
    fun tokensWhoseKeyIsGone_areLikeNone() {
        signIn()
        val otherKey = newKey()
        assertNull(EncryptedAccountStore(context, AesGcmCipher { otherKey }).read())
    }
}

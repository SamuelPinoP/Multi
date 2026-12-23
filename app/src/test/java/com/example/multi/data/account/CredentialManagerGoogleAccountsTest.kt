package com.example.multi.data.account

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.os.CancellationSignal
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CreateCredentialRequest
import androidx.credentials.CreateCredentialResponse
import androidx.credentials.Credential
import androidx.credentials.CredentialManager
import androidx.credentials.CredentialManagerCallback
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.PasswordCredential
import androidx.credentials.PrepareGetCredentialResponse
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.ClearCredentialProviderConfigurationException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialInterruptedException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLog
import java.util.concurrent.Executor

/** What Google's list of accounts is asked for, and what each of its answers means. */
@RunWith(RobolectricTestRunner::class)
class CredentialManagerGoogleAccountsTest {

    private val activity = Robolectric.buildActivity(Activity::class.java).get()
    private val request = GoogleSignInRequest(serverClientId = "ai-multi.apps.googleusercontent.com", nonce = "once")
    private val manager = FakeCredentialManager()
    private var hasPlayServices = true
    private val accounts = CredentialManagerGoogleAccounts(manager) { hasPlayServices }

    private fun pick() = runBlocking { accounts.pick(activity, request) }

    @Test
    fun theList_isGooglesOwn_forAiMulti_withItsNonce() {
        pick()

        val option = manager.asked!!.credentialOptions.single() as GetSignInWithGoogleOption
        assertEquals("ai-multi.apps.googleusercontent.com", option.serverClientId)
        assertEquals("once", option.nonce)
        // It opens over the activity, and Google's library may keep only the wrapper.
        assertNotSame(activity, manager.context)
        assertSame(activity, (manager.context as ContextWrapper).baseContext)
    }

    @Test
    fun thePickedAccount_givesGooglesWord() {
        val picked = pick() as GoogleAnswer.Picked
        assertEquals("the.id.token", picked.idToken)
        assertFalse("the.id.token" in picked.toString())
    }

    @Test
    fun eachWayItEnds_hasItsAnswer() {
        mapOf(
            GetCredentialCancellationException() to GoogleAnswer.Closed,
            NoCredentialException() to GoogleAnswer.NoAccount,
            GetCredentialProviderConfigurationException() to GoogleAnswer.NoPlayServices,
            GetCredentialInterruptedException() to GoogleAnswer.Failed,
            GetCredentialUnsupportedException() to GoogleAnswer.Failed,
            GetCredentialUnknownException("Developer console is not set up correctly.") to GoogleAnswer.Failed,
        ).forEach { (problem, answer) ->
            manager.problem = problem
            assertEquals("After $problem", answer, pick())
        }
        // For whoever sets up the sign-in.
        assertTrue(ShadowLog.getLogsForTag("GoogleAccounts").any { "Developer console" in it.msg })
    }

    @Test
    fun noAccount_onAPhoneWithoutPlayServices_isAboutThem() {
        hasPlayServices = false
        manager.problem = NoCredentialException()
        assertEquals(GoogleAnswer.NoPlayServices, pick())
    }

    @Test
    fun anAnswerThatIsntGoogles_fails() {
        manager.credential = PasswordCredential("ana", "secret")
        assertEquals(GoogleAnswer.Failed, pick())
        manager.credential = CustomCredential(GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL, Bundle())
        assertEquals(GoogleAnswer.Failed, pick())
    }

    @Test
    fun signingOut_forgetsTheAccount_andNeverFails() = runBlocking {
        accounts.forget()
        assertEquals(1, manager.forgotten)

        manager.forgetProblem = ClearCredentialProviderConfigurationException()
        accounts.forget()
    }

    private class FakeCredentialManager : CredentialManager {
        var context: Context? = null
        var asked: GetCredentialRequest? = null
        var credential: Credential = GoogleIdTokenCredential.Builder().setId("ana@example.com").setIdToken("the.id.token").build()
        var problem: GetCredentialException? = null
        var forgotten = 0
        var forgetProblem: ClearCredentialException? = null

        override fun getCredentialAsync(
            context: Context,
            request: GetCredentialRequest,
            cancellationSignal: CancellationSignal?,
            executor: Executor,
            callback: CredentialManagerCallback<GetCredentialResponse, GetCredentialException>,
        ) {
            this.context = context
            asked = request
            problem?.let { callback.onError(it) } ?: callback.onResult(GetCredentialResponse(credential))
        }

        override fun clearCredentialStateAsync(
            request: ClearCredentialStateRequest,
            cancellationSignal: CancellationSignal?,
            executor: Executor,
            callback: CredentialManagerCallback<Void?, ClearCredentialException>,
        ) {
            forgotten++
            forgetProblem?.let { callback.onError(it) } ?: callback.onResult(null)
        }

        override fun getCredentialAsync(
            context: Context,
            pendingGetCredentialHandle: PrepareGetCredentialResponse.PendingGetCredentialHandle,
            cancellationSignal: CancellationSignal?,
            executor: Executor,
            callback: CredentialManagerCallback<GetCredentialResponse, GetCredentialException>,
        ) = error("Not used")

        override fun prepareGetCredentialAsync(
            request: GetCredentialRequest,
            cancellationSignal: CancellationSignal?,
            executor: Executor,
            callback: CredentialManagerCallback<PrepareGetCredentialResponse, GetCredentialException>,
        ) = error("Not used")

        override fun createCredentialAsync(
            context: Context,
            request: CreateCredentialRequest,
            cancellationSignal: CancellationSignal?,
            executor: Executor,
            callback: CredentialManagerCallback<CreateCredentialResponse, CreateCredentialException>,
        ) = error("Not used")

        override fun createSettingsPendingIntent(): PendingIntent = error("Not used")
    }
}

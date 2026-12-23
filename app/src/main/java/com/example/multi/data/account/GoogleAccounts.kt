package com.example.multi.data.account

import android.app.Activity
import android.content.Context
import android.content.MutableContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailabilityLight
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException

/** How Google's list of the phone's accounts ended. */
sealed interface GoogleAnswer {
    /** The person picked an account. Not a data class, whose text would have [idToken], Google's word for who they are, in it. */
    class Picked(val idToken: String) : GoogleAnswer

    /** They closed the list. */
    data object Closed : GoogleAnswer

    /** The phone has no Google account to pick. */
    data object NoAccount : GoogleAnswer

    /** The phone has no Google Play services, or they're turned off or too old. */
    data object NoPlayServices : GoogleAnswer

    /** Anything else. */
    data object Failed : GoogleAnswer
}

/** Google's list of the phone's accounts, which the person picks one from to continue with it (#850). */
interface GoogleAccounts {

    /** Shows the list over [activity], and waits until the person picks an account or closes it. */
    suspend fun pick(activity: Activity, request: GoogleSignInRequest): GoogleAnswer

    /** Has the phone forget that an account was picked, once its person has signed out. */
    suspend fun forget()
}

/**
 * [GoogleAccounts] through Android's Credential Manager, which has Google Play
 * services show the list.
 *
 * @param hasPlayServices whether they're there and work. Without them, Android
 *   14 and newer only says that there's no account.
 */
class CredentialManagerGoogleAccounts(
    private val credentials: CredentialManager,
    private val hasPlayServices: () -> Boolean,
) : GoogleAccounts {

    constructor(context: Context) : this(
        credentials = CredentialManager.create(context),
        hasPlayServices = {
            GoogleApiAvailabilityLight.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
        },
    )

    override suspend fun pick(activity: Activity, request: GoogleSignInRequest): GoogleAnswer {
        val google = GetSignInWithGoogleOption.Builder(request.serverClientId).setNonce(request.nonce).build()
        return try {
            // The wrapper is what Google's library may keep once the activity is gone.
            val credential = credentials.getCredential(MutableContextWrapper(activity), GetCredentialRequest(listOf(google))).credential
            if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                GoogleAnswer.Picked(GoogleIdTokenCredential.createFrom(credential.data).idToken)
            } else {
                failed(credential.type)
            }
        } catch (e: GetCredentialCancellationException) {
            GoogleAnswer.Closed
        } catch (e: NoCredentialException) {
            if (hasPlayServices()) GoogleAnswer.NoAccount else GoogleAnswer.NoPlayServices
        } catch (e: GetCredentialProviderConfigurationException) {
            GoogleAnswer.NoPlayServices
        } catch (e: GetCredentialException) {
            // Its text says what Google's settings lack, such as this build's signing key, and nothing about the person.
            failed("${e.type}: ${e.errorMessage}")
        } catch (e: GoogleIdTokenParsingException) {
            failed(e.javaClass.name)
        }
    }

    private fun failed(why: String): GoogleAnswer {
        Log.w("GoogleAccounts", "Google sign-in failed: $why")
        return GoogleAnswer.Failed
    }

    override suspend fun forget() {
        try {
            credentials.clearCredentialState(ClearCredentialStateRequest())
        } catch (e: ClearCredentialException) {
            // Nothing to forget, such as on a phone without Play services. The list asks every time anyway.
        }
    }
}

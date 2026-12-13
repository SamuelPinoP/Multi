package com.example.multi.ui.account

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContract
import androidx.browser.customtabs.CustomTabsIntent
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationException.AuthorizationRequestErrors
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService

/** How AI Multi's sign-in page ended. */
sealed interface SignInResult {
    /** The person clicked Allow: [response] has the one-time code. */
    data class Allowed(val response: AuthorizationResponse) : SignInResult

    /** They clicked Cancel, or closed the page. */
    data object Cancelled : SignInResult

    /** The page sent back an error, or an answer to another request, whose `state` isn't this one's. */
    data object Failed : SignInResult
}

/**
 * Opens AI Multi's sign-in page in a Custom Tab, or in the whole browser when
 * it has no Custom Tabs, and never in a WebView: the app can't see what is
 * typed there. AppAuth takes the answer and checks its `state`.
 *
 * Launching it throws [ActivityNotFoundException] on a phone without a browser.
 */
class SignInPage : ActivityResultContract<AuthorizationRequest, SignInResult>() {

    override fun createIntent(context: Context, input: AuthorizationRequest): Intent {
        val service = AuthorizationService(context)
        try {
            return service.getAuthorizationRequestIntent(input, CustomTabsIntent.Builder().setShowTitle(true).build())
        } finally {
            service.dispose()
        }
    }

    override fun parseResult(resultCode: Int, intent: Intent?): SignInResult {
        val response = intent?.let(AuthorizationResponse::fromIntent)
        val error = intent?.let(AuthorizationException::fromIntent)
        return when {
            response?.authorizationCode != null -> SignInResult.Allowed(response)
            resultCode == Activity.RESULT_CANCELED || error == AuthorizationRequestErrors.ACCESS_DENIED -> SignInResult.Cancelled
            else -> SignInResult.Failed
        }
    }
}

package com.example.multi.ui.account

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import net.openid.appauth.AuthorizationManagementActivity
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.RedirectUriReceiverActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** The way to AI Multi's sign-in page and back, through AppAuth's own activities. */
@RunWith(RobolectricTestRunner::class)
class SignInPageTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val redirectUri = "${context.packageName}:/oauth2redirect"
    private val request = AuthorizationRequest.Builder(
        AuthorizationServiceConfiguration(Uri.parse("https://ai-multi.example/a"), Uri.parse("https://ai-multi.example/t")),
        "client",
        "code",
        Uri.parse(redirectUri),
    ).build()

    /** Opens the page for [request] and comes back with [redirect], or with nothing when the person closed it. */
    private fun comeBackWith(redirect: String?): SignInResult {
        val start = AuthorizationManagementActivity.createStartForResultIntent(context, request, Intent(Intent.ACTION_VIEW))
        val activity = Robolectric.buildActivity(AuthorizationManagementActivity::class.java, start).setup()
        activity.pause()
        if (redirect != null) activity.newIntent(takenBack(redirect))
        activity.resume()
        val result = shadowOf(activity.get())
        return SignInPage().parseResult(result.resultCode, result.resultIntent)
    }

    /** Opens [redirect] as the browser does, and returns what brings it to the activity that waits for it. */
    private fun takenBack(redirect: String): Intent {
        val fromBrowser = Intent(Intent.ACTION_VIEW, Uri.parse(redirect))
        val receiver = Robolectric.buildActivity(RedirectUriReceiverActivity::class.java, fromBrowser).setup()
        return shadowOf(receiver.get()).nextStartedActivity
    }

    @Test
    fun allow_bringsTheCode() {
        val result = comeBackWith("$redirectUri?code=secret&state=${request.state}&iss=https%3A%2F%2Fai-multi.example")
        val response = (result as SignInResult.Allowed).response
        assertEquals("secret", response.authorizationCode)
        // The PKCE secret comes along, so it doesn't matter if Android ended the app meanwhile.
        assertEquals(request.codeVerifier, response.createTokenExchangeRequest().codeVerifier)
    }

    @Test
    fun anAnswerWithAnotherState_isRefused() {
        assertEquals(SignInResult.Failed, comeBackWith("$redirectUri?code=planted&state=someone-elses"))
        assertEquals(SignInResult.Failed, comeBackWith("$redirectUri?code=planted"))
    }

    @Test
    fun cancelAndClosingThePage_areNotErrors() {
        assertEquals(SignInResult.Cancelled, comeBackWith("$redirectUri?error=access_denied&state=${request.state}"))
        assertEquals(SignInResult.Cancelled, comeBackWith(null))
    }

    @Test
    fun anotherError_isOne() {
        assertEquals(SignInResult.Failed, comeBackWith("$redirectUri?error=temporarily_unavailable&state=${request.state}"))
        assertEquals(SignInResult.Failed, comeBackWith("$redirectUri?state=${request.state}"))
    }

    @Test
    fun onlyTheAppsOwnScheme_comesBackToIt() {
        fun comesBack(uri: String) = context.packageManager
            .queryIntentActivities(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addCategory(Intent.CATEGORY_BROWSABLE), 0)
            .any { it.activityInfo.name == RedirectUriReceiverActivity::class.java.name }
        assertTrue(comesBack("$redirectUri?code=1"))
        assertFalse(comesBack("https://ai-multi.example/oauth2redirect?code=1"))
    }

    @Test
    fun withoutABrowser_openingIt_fails() {
        assertThrows(ActivityNotFoundException::class.java) { SignInPage().createIntent(context, request) }
    }
}

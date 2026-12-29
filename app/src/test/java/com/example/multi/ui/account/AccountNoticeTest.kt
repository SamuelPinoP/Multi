package com.example.multi.ui.account

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the person reads when signing in ends without an account (#740, #850, #910). */
class AccountNoticeTest {

    private val texts = AccountNotice.entries.associateWith { it.text() }

    @Test
    fun eachReason_hasItsOwnWords_withoutAnyCode() {
        assertEquals(texts.size, texts.values.toSet().size)
        texts.forEach { (notice, text) ->
            assertTrue("$notice: $text", text.endsWith("."))
            assertFalse("$notice: $text", text.contains(Regex("[_{}<>]|null|token|nonce|400")))
        }
    }

    /** From `GOOGLE_SIGN_IN_ERRORS` and `guest-login-form.tsx` in AI Multi's repository. */
    @Test
    fun whatTheWebSaysToo_isInTheWebsWords() {
        val web = mapOf(
            AccountNotice.Unreachable to "We couldn't reach AI Multi. Check your connection and try again.",
            AccountNotice.Failed to "We couldn't log you in just now. Try again in a moment.",
            AccountNotice.GoogleClosed to "Google sign-in was cancelled.",
            AccountNotice.GoogleFailed to "Google sign-in didn't work. Try again.",
            AccountNotice.GoogleOff to "Google sign-in isn't set up on this deployment.",
            AccountNotice.UnconfirmedEmail to "Google hasn't confirmed that email address, so it can't be used to sign in.",
            AccountNotice.AccountExists to "An account with this email already exists. Log in with your email or username and password.",
            AccountNotice.NoNewAccounts to "No account uses that Google address, and sign-up is closed on this deployment.",
        )
        assertEquals(web, texts.filterKeys { it in web })
    }

    /** As the web's `tooManyAttemptsMessage` counts them. */
    @Test
    fun afterTooManyTries_itSaysHowManyMinutesToWait() {
        mapOf(null to "1 minute", 0L to "1 minute", 1L to "1 minute", 60L to "1 minute", 61L to "2 minutes", 600L to "10 minutes")
            .forEach { (seconds, wait) ->
                assertEquals("Too many sign-in attempts. Try again in $wait.", AccountNotice.Busy.text(seconds))
            }
    }

    @Test
    fun whatOnlyStopsGoogleHere_leadsToEmail() {
        listOf(
            AccountNotice.NoGoogleAccount, AccountNotice.NoPlayServices, AccountNotice.GoogleUnreachable, AccountNotice.UnknownApp,
        ).forEach { assertTrue("$it: ${texts[it]}", texts.getValue(it).contains("sign in with email", ignoreCase = true)) }
    }
}

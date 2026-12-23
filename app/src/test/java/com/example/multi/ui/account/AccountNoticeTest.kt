package com.example.multi.ui.account

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the person reads when signing in ends without an account (#740, #850). */
class AccountNoticeTest {

    private val texts = AccountNotice.entries.associateWith { it.text("ai-multi.example") }

    @Test
    fun eachReason_hasItsOwnWords_withoutAnyCode() {
        assertEquals(texts.size, texts.values.toSet().size)
        texts.forEach { (notice, text) ->
            assertTrue("$notice: $text", text.endsWith("."))
            assertFalse("$notice: $text", text.contains(Regex("[_{}<>]|null|token|nonce|400")))
        }
    }

    @Test
    fun whatStopsGoogle_leadsToEmail() {
        listOf(
            AccountNotice.NoGoogleAccount, AccountNotice.NoPlayServices, AccountNotice.GoogleFailed, AccountNotice.GoogleOff,
            AccountNotice.GoogleUnreachable, AccountNotice.UnknownApp, AccountNotice.UnconfirmedEmail, AccountNotice.AccountExists,
            AccountNotice.NoNewAccounts,
        ).forEach { assertTrue("$it: ${texts[it]}", texts.getValue(it).contains("sign in with email", ignoreCase = true)) }
    }
}

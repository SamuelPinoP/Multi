package com.example.multi.data.account

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import java.security.GeneralSecurityException
import java.security.KeyStore

/** The key for AI Multi's tokens (#740) in the real Android Keystore, which the JVM tests don't have. */
@RunWith(AndroidJUnit4::class)
class KeystoreTokenCipherTest {

    private val alias = "test_ai_multi_account"
    private val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private val plain = "aim_rt_a-refresh-token".toByteArray()

    @After
    fun tearDown() = keyStore.deleteEntry(alias)

    @Test
    fun whatItEncrypts_aLaterRunCanRead() {
        val encrypted = KeystoreTokenCipher(alias).encrypt(plain)
        assertArrayEquals(plain, KeystoreTokenCipher(alias).decrypt(encrypted))
        // Each time differs, so the file doesn't show whether the tokens changed.
        assertFalse(encrypted.contentEquals(KeystoreTokenCipher(alias).encrypt(plain)))
    }

    @Test
    fun theKey_neverLeavesTheKeystore() {
        KeystoreTokenCipher(alias).encrypt(plain)
        assertNull(keyStore.getKey(alias, null).encoded)
    }

    @Test
    fun changedTokens_andALostKey_areRefused() {
        val cipher = KeystoreTokenCipher(alias)
        val encrypted = cipher.encrypt(plain)
        val changed = encrypted.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        assertThrows(GeneralSecurityException::class.java) { cipher.decrypt(changed) }

        keyStore.deleteEntry(alias)
        assertThrows(GeneralSecurityException::class.java) { cipher.decrypt(encrypted) }
    }
}

package com.example.multi.data.account

import android.content.Context
import android.util.Base64
import androidx.core.content.edit
import org.json.JSONException
import org.json.JSONObject
import java.security.GeneralSecurityException
import java.security.ProviderException

/** A connection to AI Multi, as it's kept on the phone. Not a data class, whose text would have the tokens in it. */
class SavedAccount(
    val clientId: String,
    val tokenEndpoint: String,
    val accessToken: String,
    val refreshToken: String,
    /** When [accessToken] ends, in milliseconds since 1970. */
    val expiresAt: Long,
    /** What the tokens allow, separated by spaces: "read", and "write" if the person chose it. */
    val scope: String,
    /** The account's email address, or null while the app doesn't know it. */
    val email: String?,
    /** What AI Multi calls the person, or null while the app doesn't know it. */
    val name: String?,
)

/** Keeps the connection to AI Multi between runs of the app. */
interface AccountStore {
    /** The saved connection, or null when there is none or it can't be read any more. */
    fun read(): SavedAccount?

    /** @throws AuthServerException if the phone can't keep it safely. */
    fun write(account: SavedAccount)

    /** Whether AI Multi ended the last connection and the person hasn't signed in or out since. */
    val disconnected: Boolean

    /** Deletes the connection, which AI Multi has ended. */
    fun disconnect()

    /** Whether the person knows that AI Multi ended it. */
    val isEndTold: Boolean

    /** The person knows now, until AI Multi ends another one. */
    fun endTold()

    /** Deletes everything. */
    fun clear()
}

/**
 * [AccountStore] in the app's SharedPreferences, encrypted with [cipher]. The
 * file stays out of backups (`backup_rules.xml`, `data_extraction_rules.xml`),
 * because the key never leaves the phone.
 */
class EncryptedAccountStore(context: Context, private val cipher: TokenCipher) : AccountStore {

    private val preferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override fun read(): SavedAccount? {
        val saved = preferences.getString(KEY_ACCOUNT, null) ?: return null
        return try {
            val json = JSONObject(cipher.decrypt(Base64.decode(saved, Base64.NO_WRAP)).decodeToString())
            SavedAccount(
                clientId = json.getString(CLIENT_ID),
                tokenEndpoint = json.getString(TOKEN_ENDPOINT),
                accessToken = json.getString(ACCESS_TOKEN),
                refreshToken = json.getString(REFRESH_TOKEN),
                expiresAt = json.getLong(EXPIRES_AT),
                scope = json.getString(SCOPE),
                email = json.textOrNull(EMAIL),
                name = json.textOrNull(NAME),
            )
        } catch (e: GeneralSecurityException) {
            null
        } catch (e: ProviderException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        } catch (e: JSONException) {
            null
        }
    }

    override fun write(account: SavedAccount) {
        val json = JSONObject()
            .put(CLIENT_ID, account.clientId)
            .put(TOKEN_ENDPOINT, account.tokenEndpoint)
            .put(ACCESS_TOKEN, account.accessToken)
            .put(REFRESH_TOKEN, account.refreshToken)
            .put(EXPIRES_AT, account.expiresAt)
            .put(SCOPE, account.scope)
            .put(EMAIL, account.email)
            .put(NAME, account.name)
        val encrypted = try {
            cipher.encrypt(json.toString().toByteArray())
        } catch (e: GeneralSecurityException) {
            throw notKept(e)
        } catch (e: ProviderException) {
            throw notKept(e)
        }
        // On disk before going on: the refresh token it replaces doesn't work any more.
        preferences.edit(commit = true) {
            clear()
            putString(KEY_ACCOUNT, Base64.encodeToString(encrypted, Base64.NO_WRAP))
        }
    }

    private fun notKept(cause: Exception) = AuthServerException(AuthProblem.Failed, "The phone couldn't encrypt the tokens", cause)

    override val disconnected: Boolean get() = preferences.getBoolean(KEY_DISCONNECTED, false)

    override fun disconnect() = preferences.edit(commit = true) {
        clear()
        putBoolean(KEY_DISCONNECTED, true)
    }

    override val isEndTold: Boolean get() = preferences.getBoolean(KEY_END_TOLD, false)

    override fun endTold() = preferences.edit { putBoolean(KEY_END_TOLD, true) }

    override fun clear() = preferences.edit(commit = true) { clear() }

    private companion object {
        const val FILE = "ai_multi_account"
        const val KEY_ACCOUNT = "account"
        const val KEY_DISCONNECTED = "disconnected"
        const val KEY_END_TOLD = "endTold"

        const val CLIENT_ID = "clientId"
        const val TOKEN_ENDPOINT = "tokenEndpoint"
        const val ACCESS_TOKEN = "accessToken"
        const val REFRESH_TOKEN = "refreshToken"
        const val EXPIRES_AT = "expiresAt"
        const val SCOPE = "scope"
        const val EMAIL = "email"
        const val NAME = "name"
    }
}

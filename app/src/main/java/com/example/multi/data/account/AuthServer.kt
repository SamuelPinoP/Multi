package com.example.multi.data.account

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.URL
import java.net.URLEncoder

/** Why AI Multi's sign-in didn't do what the app asked. */
enum class AuthProblem {
    /** No answer: the phone is offline, or AI Multi is. */
    Unreachable,

    /** This AI Multi doesn't let the app sign in, for example because its switch is off. */
    Off,

    /** Too many requests for now. */
    Busy,

    /** The code, Google's nonce or the refresh token doesn't work any more: the person has to sign in again. */
    Ended,

    /** Anything else. */
    Failed,

    // Only for Continue with Google (#850).

    /** AI Multi's Google sign-in is off. */
    GoogleOff,

    /** AI Multi couldn't check Google's word for now. */
    GoogleUnreachable,

    /** Google's word for who the person is doesn't work, or no longer does. */
    GoogleFailed,

    /** AI Multi doesn't take Google's word from this build of the app, whose ID and signing key it doesn't know. */
    UnknownApp,

    /** Google hasn't confirmed the email address. */
    UnconfirmedEmail,

    /** An account has the email address already, and Google can't vouch that it's the same person's. */
    AccountExists,

    /** Nobody has the email address, and AI Multi takes no new accounts. */
    NoNewAccounts,
}

/**
 * [message] never has a token or a code in it, so it can be logged.
 *
 * @param retryAfterSeconds how long to wait, if AI Multi said so with [AuthProblem.Busy].
 */
class AuthServerException(val problem: AuthProblem, message: String, cause: Throwable? = null, val retryAfterSeconds: Long? = null) :
    Exception(message, cause)

/** Where AI Multi's sign-in is (RFC 8414), and its Google sign-in, or null while that is off. */
data class AuthEndpoints(val authorize: String, val token: String, val register: String, val google: GoogleEndpoints?)

/**
 * AI Multi's sign-in with Google's word for who the person is, instead of its own page (#850).
 *
 * @param serverClientId AI Multi's client ID at Google, which that word has to be for.
 */
data class GoogleEndpoints(val serverClientId: String, val nonce: String, val token: String)

/**
 * An answer of the token endpoint. [email] is the account's address, and [name]
 * what AI Multi calls the person, or null from an AI Multi that doesn't say them.
 */
class Tokens(
    val accessToken: String,
    val refreshToken: String,
    val expiresInSeconds: Long,
    val scope: String?,
    val email: String?,
    val name: String?,
)

/**
 * AI Multi's OAuth server, as plain blocking requests. The sign-in page itself
 * opens in the browser, through AppAuth.
 *
 * @param origin AI Multi's address, such as `https://ai-multi.example`.
 */
class AuthServer(val origin: String) {

    val address: String = URL(origin).authority

    /** Reads where everything is from AI Multi's metadata. It must all be at [origin], so tokens go nowhere else. */
    fun discover(): AuthEndpoints {
        val metadata = request("$origin/.well-known/oauth-authorization-server").json()
        if (metadata.optString("issuer") != origin) {
            throw AuthServerException(AuthProblem.Failed, "The issuer isn't $origin")
        }
        return AuthEndpoints(
            authorize = metadata.endpoint("authorization_endpoint"),
            token = metadata.endpoint("token_endpoint"),
            register = metadata.endpoint("registration_endpoint"),
            google = metadata.optJSONObject("google_sign_in")?.googleEndpoints(),
        )
    }

    /** Null when the app can't use them, so that signing in on AI Multi's page still works. */
    private fun JSONObject.googleEndpoints(): GoogleEndpoints? = try {
        GoogleEndpoints(text("server_client_id"), endpoint("nonce_endpoint"), endpoint("token_endpoint"))
    } catch (e: AuthServerException) {
        null
    }

    private fun JSONObject.endpoint(name: String): String =
        optString(name).takeIf { it.startsWith("$origin/") }
            ?: throw AuthServerException(AuthProblem.Failed, "$name isn't at $origin")

    /** Registers the app as a public client, which has no secret (RFC 7591), and returns its client ID. */
    fun register(endpoints: AuthEndpoints, name: String, redirectUri: String, scope: String): String {
        val registration = JSONObject()
            .put("client_name", name)
            .put("redirect_uris", JSONArray().put(redirectUri))
            .put("grant_types", JSONArray().put("authorization_code").put("refresh_token"))
            .put("response_types", JSONArray().put("code"))
            .put("token_endpoint_auth_method", "none")
            .put("scope", scope)
        return request(endpoints.register, "application/json", registration.toString()).json().text("client_id")
    }

    /** Trades a code or a refresh token, in [parameters], for new tokens. */
    fun token(endpoint: String, clientId: String, parameters: Map<String, String>): Tokens =
        request(endpoint, FORM, form(parameters + ("client_id" to clientId))).tokens()

    /** A value for Google to put in its word for who the person is, which then works once, for the next few minutes. */
    fun googleNonce(endpoints: GoogleEndpoints): String =
        request(endpoints.nonce, FORM, "", problem = ::googleProblem).json().text("nonce")

    /** Trades [idToken], Google's word for who the person is, for tokens. AI Multi finds their account or makes it. */
    fun googleToken(endpoints: GoogleEndpoints, clientId: String, idToken: String, scope: String): Tokens =
        request(
            endpoints.token,
            FORM,
            form(mapOf("client_id" to clientId, "id_token" to idToken, "scope" to scope)),
            problem = ::googleProblem,
        ).tokens()

    private fun String.tokens(): Tokens {
        val answer = json()
        return Tokens(
            accessToken = answer.text("access_token"),
            refreshToken = answer.text("refresh_token"),
            expiresInSeconds = answer.optLong("expires_in"),
            scope = answer.optString("scope").ifEmpty { null },
            email = answer.textOrNull("email"),
            name = answer.textOrNull("name"),
        )
    }

    /** Ends this phone's connection (RFC 7009). */
    fun revoke(clientId: String, refreshToken: String) {
        val endpoint = request("$origin/.well-known/oauth-authorization-server").json().endpoint("revocation_endpoint")
        request(endpoint, FORM, form(mapOf("token" to refreshToken, "token_type_hint" to "refresh_token", "client_id" to clientId)))
    }

    private fun form(parameters: Map<String, String>) =
        parameters.entries.joinToString("&") { (name, value) -> "${encode(name)}=${encode(value)}" }

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")

    /** GETs [url], or POSTs [body] to it, and returns the answer's body. [problem] is what a refusal means there. */
    private fun request(
        url: String,
        contentType: String? = null,
        body: String? = null,
        problem: (status: Int, error: String) -> AuthProblem = ::signInProblem,
    ): String {
        val answer = try {
            askAiMulti(url, contentType, body)
        } catch (e: IOException) {
            throw AuthServerException(AuthProblem.Unreachable, "No answer from $address", e)
        }
        if (answer.isOk) return answer.body
        val error = try {
            JSONObject(answer.body).optString("error")
        } catch (e: JSONException) {
            ""
        }
        val message = "$address answered ${answer.status} $error".trim()
        throw AuthServerException(problem(answer.status, error), message, retryAfterSeconds = answer.retryAfterSeconds)
    }

    private fun signInProblem(status: Int, error: String): AuthProblem = when {
        // invalid_client: AI Multi has deleted the app's registration, which only happens once nothing uses it.
        error == "invalid_grant" || error == "invalid_client" -> AuthProblem.Ended
        status == 404 -> AuthProblem.Off
        status == 429 -> AuthProblem.Busy
        // Vercel and the sign-in itself answer these while AI Multi is down.
        status in 502..504 -> AuthProblem.Unreachable
        else -> AuthProblem.Failed
    }

    private fun googleProblem(status: Int, error: String): AuthProblem = when {
        // The nonce is too old, or was used: the person took too long to pick an account.
        error == "invalid_nonce" -> AuthProblem.Ended
        error == "unauthorized_client" -> AuthProblem.UnknownApp
        error == "unverified_email" -> AuthProblem.UnconfirmedEmail
        error == "account_exists" -> AuthProblem.AccountExists
        error == "signup_disabled" -> AuthProblem.NoNewAccounts
        // AI Multi is there, and Google's keys aren't.
        error == "server_error" -> AuthProblem.GoogleUnreachable
        status == 404 -> AuthProblem.GoogleOff
        status == 429 -> AuthProblem.Busy
        status in 502..504 -> AuthProblem.Unreachable
        else -> AuthProblem.GoogleFailed
    }

    private fun String.json(): JSONObject =
        try {
            JSONObject(this)
        } catch (e: JSONException) {
            // Not its cause, whose message has the answer in it.
            throw AuthServerException(AuthProblem.Failed, "$address didn't answer with JSON")
        }

    private fun JSONObject.text(name: String): String =
        optString(name).ifEmpty { throw AuthServerException(AuthProblem.Failed, "$address answered without $name") }

    private companion object {
        const val FORM = "application/x-www-form-urlencoded"
    }
}

/** The text [name], or null when it's missing, empty or null. `optString` gives "null" for a null one. */
internal fun JSONObject.textOrNull(name: String): String? = if (isNull(name)) null else optString(name).ifEmpty { null }

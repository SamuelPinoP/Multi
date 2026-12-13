package com.example.multi.data.account

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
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

    /** The code or the refresh token doesn't work any more: the person has to sign in again. */
    Ended,

    /** Anything else. */
    Failed,
}

/** [message] never has a token or a code in it, so it can be logged. */
class AuthServerException(val problem: AuthProblem, message: String, cause: Throwable? = null) : Exception(message, cause)

/** Where AI Multi's sign-in is (RFC 8414). */
data class AuthEndpoints(val authorize: String, val token: String, val register: String)

/** An answer of the token endpoint. */
class Tokens(val accessToken: String, val refreshToken: String, val expiresInSeconds: Long, val scope: String?)

/**
 * AI Multi's OAuth server, as plain blocking requests. The sign-in page itself
 * opens in the browser, through AppAuth.
 *
 * @param origin AI Multi's address, such as `https://ai-multi.example`.
 */
class AuthServer(private val origin: String) {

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
        )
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
    fun token(endpoint: String, clientId: String, parameters: Map<String, String>): Tokens {
        val answer = request(endpoint, FORM, form(parameters + ("client_id" to clientId))).json()
        return Tokens(
            accessToken = answer.text("access_token"),
            refreshToken = answer.text("refresh_token"),
            expiresInSeconds = answer.optLong("expires_in"),
            scope = answer.optString("scope").ifEmpty { null },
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

    /** GETs [url], or POSTs [body] to it, and returns the answer's body. */
    private fun request(url: String, contentType: String? = null, body: String? = null): String {
        val status: Int
        val answer: String
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            // A redirect would carry the tokens somewhere else.
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/json")
            if (body != null) {
                val bytes = body.toByteArray()
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", contentType)
                // Streamed, so Android never sends it a second time by itself: a refresh token works once.
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            status = connection.responseCode
            val stream = if (status < 400) connection.inputStream else connection.errorStream
            answer = stream?.use { it.readBytes().decodeToString() }.orEmpty()
        } catch (e: IOException) {
            throw AuthServerException(AuthProblem.Unreachable, "No answer from $address", e)
        } finally {
            connection.disconnect()
        }
        if (status in 200..299) return answer
        throw refusal(status, answer)
    }

    private fun refusal(status: Int, answer: String): AuthServerException {
        val error = try {
            JSONObject(answer).optString("error")
        } catch (e: JSONException) {
            ""
        }
        val problem = when {
            // invalid_client: AI Multi has deleted the app's registration, which only happens once nothing uses it.
            error == "invalid_grant" || error == "invalid_client" -> AuthProblem.Ended
            status == 404 -> AuthProblem.Off
            status == 429 -> AuthProblem.Busy
            // Vercel and the sign-in itself answer these while AI Multi is down.
            status in 502..504 -> AuthProblem.Unreachable
            else -> AuthProblem.Failed
        }
        return AuthServerException(problem, "$address answered $status $error".trim())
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
        const val CONNECT_TIMEOUT_MS = 10_000
        const val READ_TIMEOUT_MS = 15_000
    }
}

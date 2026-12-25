package com.example.multi.testutil

import org.json.JSONObject
import java.security.MessageDigest
import java.util.Base64

/**
 * AI Multi's OAuth server on this computer, for tests: the same addresses,
 * answers and checks as its `src/lib/mcp/oauth-server.ts`, over real HTTP.
 * [allow] stands for that button on its sign-in page, and [googleToken] for
 * Google, whose word AI Multi takes for who someone is (#850).
 */
class FakeAuthorizationServer : LocalServer() {

    private class Code(val clientId: String, val redirectUri: String, val challenge: String, val scope: String, var used: Boolean = false)

    private class Grant(val clientId: String, var refreshToken: String, val scope: String)

    /** Who the metadata says it's from. */
    @Volatile
    var issuer = origin

    /** Whether people can continue with Google. */
    @Volatile
    var offersGoogle = true

    /** The account's email address in the token answers. Null leaves it out, as before SamuelPinoP/AI-Multi-Task-Management#760. */
    @Volatile
    var email: String? = null

    /** What AI Multi calls the person, in the token answers too. */
    @Volatile
    var name: String? = null

    private val nonces = mutableSetOf<String>()
    private val clients = mutableMapOf<String, String>()
    private val codes = mutableMapOf<String, Code>()
    private val grants = mutableListOf<Grant>()
    private var made = 0

    val connectedApps: Int @Synchronized get() = grants.size

    /** The person clicks Allow on the page at [url]. Returns the address their browser goes back to. */
    @Synchronized
    fun allow(url: String, write: Boolean = true): String {
        check(url.startsWith("$origin/oauth/authorize?")) { "Not the sign-in page: $url" }
        val asked = parameters(url.substringAfter("?"))
        check(clients[asked["client_id"]] == asked["redirect_uri"]) { "Not the app's registered address" }
        check(asked["response_type"] == "code")
        check(asked["code_challenge_method"] == "S256")
        check(asked["code_challenge"].orEmpty().matches(Regex("[A-Za-z0-9_-]{43}")))
        check(asked["scope"] == "read write offline_access")

        val code = "aim_ac_${++made}"
        val scope = if (write) "read write offline_access" else "read offline_access"
        codes[code] = Code(asked.getValue("client_id"), asked.getValue("redirect_uri"), asked.getValue("code_challenge"), scope)
        return "${asked.getValue("redirect_uri")}?code=$code&state=${asked.getValue("state")}&iss=$origin"
    }

    /** What Google answers once the person picks the account [email] for the sign-in with [nonce]. Nobody signed it. */
    fun googleToken(nonce: String, email: String = "ana@example.com"): String {
        val claims = JSONObject().put("aud", SERVER_CLIENT_ID).put("nonce", nonce).put("email", email)
        return listOf("""{"alg":"RS256"}""", claims.toString(), "signature")
            .joinToString(".") { Base64.getUrlEncoder().withoutPadding().encodeToString(it.toByteArray()) }
    }

    /** The person disconnects the app on the Connected apps page. */
    @Synchronized
    fun disconnectApps() = grants.clear()

    /** Every code runs out before the app trades it. */
    @Synchronized
    fun expireCodes() = codes.clear()

    override fun answer(request: Request): Pair<Int, String> =
        when ("${request.method} ${request.path}") {
            "GET /.well-known/oauth-authorization-server" -> 200 to JSONObject()
                .put("issuer", issuer)
                .put("authorization_endpoint", "$origin/oauth/authorize")
                .put("token_endpoint", "$origin/api/oauth/token")
                .put("registration_endpoint", "$origin/api/oauth/register")
                .put("revocation_endpoint", "$origin/api/oauth/revoke")
                .apply {
                    if (!offersGoogle) return@apply
                    put(
                        "google_sign_in",
                        JSONObject()
                            .put("server_client_id", SERVER_CLIENT_ID)
                            .put("nonce_endpoint", "$origin/api/mobile/google/nonce")
                            .put("token_endpoint", "$origin/api/mobile/google"),
                    )
                }
                .toString()
            "POST /api/mobile/google/nonce" -> if (offersGoogle) nonce() else NOT_FOUND
            "POST /api/mobile/google" -> if (offersGoogle) google(request.form) else NOT_FOUND
            "POST /api/oauth/register" -> register(JSONObject(request.body))
            "POST /api/oauth/token" -> token(request.form)
            "POST /api/oauth/revoke" -> {
                grants.removeAll { it.clientId == request.form["client_id"] && it.refreshToken == request.form["token"] }
                200 to ""
            }
            else -> 404 to "<html>Not found</html>"
        }

    private fun register(app: JSONObject): Pair<Int, String> {
        if (app.optString("token_endpoint_auth_method") != "none") return refuse("invalid_client_metadata")
        val id = "aim_ci_${++made}"
        clients[id] = app.getJSONArray("redirect_uris").getString(0)
        return 201 to JSONObject().put("client_id", id).put("client_name", app.getString("client_name")).toString()
    }

    private fun nonce(): Pair<Int, String> {
        val nonce = "nonce-${++made}"
        nonces += nonce
        return 200 to JSONObject().put("nonce", nonce).put("expires_in", 300).toString()
    }

    private fun google(form: Map<String, String>): Pair<Int, String> {
        val clientId = form["client_id"]
        if (clientId == null || clientId !in clients) return refuse("invalid_client", 401)
        val claims = JSONObject(Base64.getUrlDecoder().decode(form.getValue("id_token").split(".")[1]).decodeToString())
        if (claims.getString("aud") != SERVER_CLIENT_ID) return refuse("invalid_grant")
        // It works once.
        if (!nonces.remove(claims.getString("nonce"))) return refuse("invalid_nonce")
        return Grant(clientId, "aim_rt_${++made}", form["scope"] ?: "read").also { grants += it }.tokens()
    }

    private fun token(form: Map<String, String>): Pair<Int, String> {
        val clientId = form["client_id"]
        if (clientId == null || clientId !in clients) return refuse("invalid_client", 401)
        return when (form["grant_type"]) {
            "authorization_code" -> {
                val code = codes[form["code"]]
                if (code == null || code.used || code.clientId != clientId || code.redirectUri != form["redirect_uri"]) {
                    return refuse("invalid_grant")
                }
                if (challenge(form["code_verifier"].orEmpty()) != code.challenge) return refuse("invalid_grant")
                code.used = true
                Grant(clientId, "aim_rt_${++made}", code.scope).also { grants += it }.tokens()
            }
            "refresh_token" -> {
                val grant = grants.firstOrNull { it.clientId == clientId } ?: return refuse("invalid_grant")
                if (grant.refreshToken != form["refresh_token"]) {
                    // An old refresh token came back, so neither copy may keep working.
                    grants.remove(grant)
                    return refuse("invalid_grant")
                }
                grant.refreshToken = "aim_rt_${++made}"
                grant.tokens()
            }
            else -> refuse("unsupported_grant_type")
        }
    }

    private fun Grant.tokens() = 200 to JSONObject()
        .put("access_token", "aim_at_${++made}")
        .put("token_type", "Bearer")
        .put("expires_in", 3600)
        .put("refresh_token", refreshToken)
        .put("scope", scope)
        .put("email", email)
        .put("name", name)
        .toString()

    private fun refuse(error: String, status: Int = 400) =
        status to JSONObject().put("error", error).put("error_description", "Refused by the test").toString()

    private fun challenge(verifier: String) = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))

    companion object {
        /** AI Multi's own client ID at Google, which Android's account list needs. */
        const val SERVER_CLIENT_ID = "ai-multi.apps.googleusercontent.com"

        private val NOT_FOUND = 404 to """{"error":"Not found"}"""
    }
}

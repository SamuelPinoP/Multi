package com.example.multi.testutil

import org.json.JSONObject
import java.io.BufferedReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * AI Multi's OAuth server on this computer, for tests: the same addresses,
 * answers and checks as its `src/lib/mcp/oauth-server.ts`, over real HTTP.
 * [allow] stands for that button on its sign-in page.
 */
class FakeAuthorizationServer : AutoCloseable {

    class Request(val method: String, val path: String, val body: String) {
        val form: Map<String, String> get() = parameters(body)
    }

    private class Code(val clientId: String, val redirectUri: String, val challenge: String, val scope: String, var used: Boolean = false)

    private class Grant(val clientId: String, var refreshToken: String, val scope: String)

    private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    val origin = "http://127.0.0.1:${socket.localPort}"

    /** Every request so far. */
    val requests = CopyOnWriteArrayList<Request>()

    /** False answers 404 to everything, as AI Multi does while its switch is off. */
    @Volatile
    var isOn = true

    /** Who the metadata says it's from. */
    @Volatile
    var issuer = origin

    /** A status and a body to answer a path with, instead of the real answer. */
    val broken = ConcurrentHashMap<String, Pair<Int, String>>()

    private val clients = mutableMapOf<String, String>()
    private val codes = mutableMapOf<String, Code>()
    private val grants = mutableListOf<Grant>()
    private var made = 0

    val connectedApps: Int @Synchronized get() = grants.size

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                val connection = try {
                    socket.accept()
                } catch (e: SocketException) {
                    break
                }
                thread(isDaemon = true) { connection.use(::serve) }
            }
        }
    }

    override fun close() = socket.close()

    fun requestsTo(path: String) = requests.filter { it.path == path }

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

    /** The person disconnects the app on the Connected apps page. */
    @Synchronized
    fun disconnectApps() = grants.clear()

    /** Every code runs out before the app trades it. */
    @Synchronized
    fun expireCodes() = codes.clear()

    private fun serve(connection: Socket) {
        val reader = connection.getInputStream().bufferedReader()
        val (method, path) = (reader.readLine() ?: return).split(" ")
        val length = generateSequence { reader.readLine()?.ifEmpty { null } }
            .firstOrNullAfterReadingAll { it.startsWith("Content-Length:", ignoreCase = true) }
            ?.substringAfter(":")?.trim()?.toInt() ?: 0
        val request = Request(method, path, reader.read(length))
        requests += request
        val (status, body) = synchronized(this) { answer(request) }
        val bytes = body.toByteArray()
        connection.getOutputStream().run {
            write("HTTP/1.1 $status Status\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
            write(bytes)
            flush()
        }
    }

    private fun Sequence<String>.firstOrNullAfterReadingAll(matches: (String) -> Boolean) = toList().firstOrNull(matches)

    private fun BufferedReader.read(length: Int): String {
        val characters = CharArray(length)
        var read = 0
        while (read < length) read += read(characters, read, length - read).also { check(it > 0) }
        return String(characters)
    }

    private fun answer(request: Request): Pair<Int, String> {
        broken[request.path]?.let { return it }
        if (!isOn) return 404 to "<html>Not found</html>"
        return when ("${request.method} ${request.path}") {
            "GET /.well-known/oauth-authorization-server" -> 200 to JSONObject()
                .put("issuer", issuer)
                .put("authorization_endpoint", "$origin/oauth/authorize")
                .put("token_endpoint", "$origin/api/oauth/token")
                .put("registration_endpoint", "$origin/api/oauth/register")
                .put("revocation_endpoint", "$origin/api/oauth/revoke")
                .toString()
            "POST /api/oauth/register" -> register(JSONObject(request.body))
            "POST /api/oauth/token" -> token(request.form)
            "POST /api/oauth/revoke" -> {
                grants.removeAll { it.clientId == request.form["client_id"] && it.refreshToken == request.form["token"] }
                200 to ""
            }
            else -> 404 to "<html>Not found</html>"
        }
    }

    private fun register(app: JSONObject): Pair<Int, String> {
        if (app.optString("token_endpoint_auth_method") != "none") return refuse("invalid_client_metadata")
        val id = "aim_ci_${++made}"
        clients[id] = app.getJSONArray("redirect_uris").getString(0)
        return 201 to JSONObject().put("client_id", id).put("client_name", app.getString("client_name")).toString()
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
        .toString()

    private fun refuse(error: String, status: Int = 400) =
        status to JSONObject().put("error", error).put("error_description", "Refused by the test").toString()

    private fun challenge(verifier: String) = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))

    private companion object {
        fun parameters(query: String): Map<String, String> =
            query.split("&").filter { it.isNotEmpty() }.associate {
                URLDecoder.decode(it.substringBefore("="), "UTF-8") to URLDecoder.decode(it.substringAfter("="), "UTF-8")
            }
    }
}

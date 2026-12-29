package com.example.multi.testutil

import java.util.concurrent.ConcurrentHashMap

/**
 * The cloud that attached files wait in, for tests: Cloudflare R2 with links
 * that AI Multi has signed, over real HTTP. It has an address of its own, and
 * refuses a request that brings a token too, as R2 does.
 */
class FakeFileStorage : LocalServer() {

    /** The files that wait here, by their IDs. */
    val files = ConcurrentHashMap<String, ByteArray>()

    /** Runs while a file is on its way here or from here, and gets its ID. */
    @Volatile
    var whileMoving: (id: String) -> Unit = {}

    /** Where AI Multi says that a file is, or goes. Each link is another one. */
    fun link(id: String): String = "$origin/waiting-files/$id?signature=${++links}"

    private var links = 0

    private val Request.id: String get() = path.substringAfterLast('/').substringBefore('?')

    override fun file(request: Request): ByteArray? {
        if (request.method != "GET" || "authorization" in request.headers) return null
        return files[request.id]?.also { whileMoving(request.id) }
    }

    override fun answer(request: Request): Pair<Int, String> = when {
        "authorization" in request.headers -> 400 to "<Error>Only one auth mechanism allowed</Error>"
        request.method == "GET" -> 404 to "<Error>NoSuchKey</Error>"
        request.method != "PUT" || request.headers["content-type"] != "application/octet-stream" -> 403 to "<Error>SignatureDoesNotMatch</Error>"
        "content-length" !in request.headers -> 411 to "<Error>MissingContentLength</Error>"
        else -> {
            whileMoving(request.id)
            files[request.id] = request.bytes
            200 to ""
        }
    }
}

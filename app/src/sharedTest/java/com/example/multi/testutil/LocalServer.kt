package com.example.multi.testutil

import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLDecoder
import java.time.Instant
import java.time.ZoneOffset.UTC
import java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** A web server on this computer, for tests that go over real HTTP. It answers one request at a time. */
abstract class LocalServer : AutoCloseable {

    class Request(val method: String, val path: String, val headers: Map<String, String>, val bytes: ByteArray) {
        val body: String by lazy { bytes.decodeToString() }
        val form: Map<String, String> get() = parameters(body)
    }

    private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    val origin = "http://127.0.0.1:${socket.localPort}"

    /** Every request so far. */
    val requests = CopyOnWriteArrayList<Request>()

    /** False answers 404 to everything, as AI Multi does while its switch is off. */
    @Volatile
    var isOn = true

    /** False breaks every connection before anything is read, as when the phone is offline. */
    @Volatile
    var isReachable = true

    /** A status and a body to answer a path with, instead of the real answer. */
    val broken = ConcurrentHashMap<String, Pair<Int, String>>()

    /** Whether the next answer gets lost on its way, after the server did what it was asked. */
    @Volatile
    var losesNextAnswer = false

    /** The server's clock, in epoch milliseconds, for its answers' `Date`. Without one, they have none. */
    @Volatile
    var clock: (() -> Long)? = null

    /** How many seconds its answers ask to wait, in their `Retry-After`. Without any, they have none. */
    @Volatile
    var retryAfter: Int? = null

    /** Whether the connection breaks in the middle of the next answer that is a file. */
    @Volatile
    var cutsNextFile = false

    /** Runs once a request's headers are there, and gets its path. Until then, the phone can't send much of its body. */
    @Volatile
    var beforeBody: (path: String) -> Unit = {}

    /** Runs between two lines of an answer, with the first one on its way. False cuts the answer off there. */
    @Volatile
    var betweenLines: () -> Boolean = { true }

    /** The thread that waits for requests. Each one is answered on a thread of its own. */
    private val waiting = thread(isDaemon = true) {
        while (!socket.isClosed) {
            val connection = try {
                socket.accept()
            } catch (e: SocketException) {
                break
            }
            thread(isDaemon = true) { connection.use { if (isReachable) serve(it) } }
        }
    }

    /**
     * Once this returns, nobody can reach the server any more. Closing the socket doesn't do that by itself: the thread
     * that waits for requests can still take one more until it stops (#884). A request that is under way may still get
     * its answer.
     */
    override fun close() {
        socket.close()
        waiting.join()
    }

    fun requestsTo(path: String) = requests.filter { it.path == path }

    /** A status and a body. */
    protected abstract fun answer(request: Request): Pair<Int, String>

    /** The file that a request gets, or null for one that [answer] answers. */
    protected open fun file(request: Request): ByteArray? = null

    private fun serve(connection: Socket) {
        val input = connection.getInputStream().buffered()
        val (method, target) = (input.readLine() ?: return).split(" ")
        // A phone that comes here through a proxy names the server too: "http://10.0.2.2:3000/api/mobile/sync".
        val path = if (target.startsWith("http://")) "/" + target.removePrefix("http://").substringAfter("/", "") else target
        val headers = generateSequence { input.readLine()?.ifEmpty { null } }
            .associate { it.substringBefore(":").lowercase() to it.substringAfter(":").trim() }
        beforeBody(path)
        val body = ByteArray(headers["content-length"]?.toInt() ?: 0)
        var read = 0
        while (read < body.size) {
            val count = input.read(body, read, body.size - read)
            // The phone doesn't send the rest.
            if (count < 0) return
            read += count
        }
        val request = Request(method, path, headers, body)
        requests += request
        val file = synchronized(this) { if (isOn && !broken.containsKey(path)) file(request) else null }
        if (file != null) {
            val sent = if (cutsNextFile) file.size / 2 else file.size
            cutsNextFile = false
            connection.getOutputStream().run {
                write("HTTP/1.1 200 OK\r\nContent-Length: ${file.size}\r\nConnection: close\r\n\r\n".toByteArray())
                write(file, 0, sent)
                flush()
            }
            return
        }
        val (status, answer) = synchronized(this) {
            broken[path] ?: if (isOn) answer(request) else 404 to "<html>Not found</html>"
        }
        if (losesNextAnswer) {
            losesNextAnswer = false
            return
        }
        val bytes = answer.toByteArray()
        val date = clock?.let { "Date: ${RFC_1123_DATE_TIME.format(Instant.ofEpochMilli(it()).atOffset(UTC))}\r\n" }.orEmpty()
        val wait = retryAfter?.let { "Retry-After: $it\r\n" }.orEmpty()
        connection.getOutputStream().run {
            write("HTTP/1.1 $status Status\r\n${date}${wait}Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
            answer.lineSequence().forEachIndexed { index, line ->
                if (index > 0) {
                    write('\n'.code)
                    flush()
                    if (!betweenLines()) return
                }
                write(line.toByteArray())
            }
            flush()
        }
    }

    private fun InputStream.readLine(): String? {
        val line = StringBuilder()
        while (true) {
            when (val byte = read()) {
                -1 -> return null
                '\n'.code -> return line.toString().removeSuffix("\r")
                else -> line.append(byte.toChar())
            }
        }
    }

    protected companion object {
        fun parameters(query: String): Map<String, String> =
            query.split("&").filter { it.isNotEmpty() }.associate {
                URLDecoder.decode(it.substringBefore("="), "UTF-8") to URLDecoder.decode(it.substringAfter("="), "UTF-8")
            }
    }
}

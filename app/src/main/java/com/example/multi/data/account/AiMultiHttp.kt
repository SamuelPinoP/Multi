package com.example.multi.data.account

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.HttpURLConnection
import java.net.ProtocolException
import java.net.URL

/**
 * An answer of AI Multi's, whatever its [status]. [time] is AI Multi's clock when it answered, and [retryAfterSeconds] how
 * long to wait after too many requests, or null if it didn't say.
 */
internal class HttpAnswer(val status: Int, val body: String, val time: Long? = null, val retryAfterSeconds: Long? = null) {
    val isOk: Boolean get() = status in 200..299
}

/**
 * GETs [url], or POSTs [body] to it, as a plain blocking request, for the app
 * that [accessToken] speaks for if there is one.
 *
 * @param method another method than those two, such as DELETE or PATCH.
 * @throws IOException when there is no answer, such as with the phone offline.
 */
internal fun askAiMulti(
    url: String,
    contentType: String? = null,
    body: String? = null,
    accessToken: String? = null,
    readTimeoutMs: Int = 15_000,
    method: String = if (body == null) "GET" else "POST",
): HttpAnswer {
    val connection = connectTo(url, accessToken, readTimeoutMs)
    try {
        connection.use(method)
        if (body != null) connection.send(body, contentType)
        return connection.answer()
    } finally {
        connection.disconnect()
    }
}

/**
 * POSTs the JSON in [body] to [url] for an answer that comes line by line, and
 * gives [onLine] each line as soon as it's there. A caller that is cancelled
 * closes the connection, so AI Multi stops too.
 *
 * @return the answer, whose body is empty when [onLine] got it.
 * @throws IOException when there is no answer, or only a part of it.
 */
internal suspend fun readLinesFromAiMulti(
    url: String,
    body: String,
    accessToken: String,
    readTimeoutMs: Int,
    io: CoroutineDispatcher,
    onLine: (String) -> Unit,
): HttpAnswer {
    val connection = connectTo(url, accessToken, readTimeoutMs)
    val lines = Channel<String>(Channel.UNLIMITED)
    // Not a part of the caller: one that is cancelled doesn't wait for the read under way.
    val reading = CoroutineScope(io).async {
        try {
            connection.requestMethod = "POST"
            // Not compressed: some servers hold back compressed lines until there are enough of them.
            connection.setRequestProperty("Accept-Encoding", "identity")
            connection.send(body, "application/json")
            if (connection.responseCode !in 200..299) return@async connection.answer()
            connection.inputStream.bufferedReader().useLines { read -> read.forEach { lines.trySend(it) } }
            HttpAnswer(connection.responseCode, "")
        } finally {
            lines.close()
            connection.disconnect()
        }
    }
    try {
        for (line in lines) onLine(line)
        return reading.await()
    } finally {
        // The caller was cancelled, or can't use a line.
        if (reading.isActive) {
            reading.cancel()
            // Not here: closing can wait for the read under way too.
            CoroutineScope(io).launch { connection.disconnect() }
        }
    }
}

private fun connectTo(url: String, accessToken: String?, readTimeoutMs: Int): HttpURLConnection {
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.connectTimeout = 10_000
    connection.readTimeout = readTimeoutMs
    // A redirect would carry the tokens somewhere else.
    connection.instanceFollowRedirects = false
    connection.useCaches = false
    connection.setRequestProperty("Accept", "application/json")
    if (accessToken != null) connection.setRequestProperty("Authorization", "Bearer $accessToken")
    return connection
}

/** Android's connections take every method that AI Multi does. Java's own, which the unit tests have, know no PATCH: their server finds it in a header. */
private fun HttpURLConnection.use(method: String) = try {
    requestMethod = method
} catch (_: ProtocolException) {
    requestMethod = "POST"
    setRequestProperty("X-HTTP-Method-Override", method)
}

private fun HttpURLConnection.send(body: String, contentType: String?) {
    val bytes = body.toByteArray()
    doOutput = true
    setRequestProperty("Content-Type", contentType)
    // Streamed, so Android never sends it a second time by itself: a refresh token works once.
    setFixedLengthStreamingMode(bytes.size)
    outputStream.use { it.write(bytes) }
}

private fun HttpURLConnection.answer(): HttpAnswer {
    val status = responseCode
    val stream = if (status < 400) inputStream else errorStream
    return HttpAnswer(
        status,
        stream?.use { it.readBytes().decodeToString() }.orEmpty(),
        time = date.takeIf { it > 0 },
        retryAfterSeconds = getHeaderField("Retry-After")?.toLongOrNull(),
    )
}

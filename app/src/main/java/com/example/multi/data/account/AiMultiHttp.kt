package com.example.multi.data.account

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** An answer of AI Multi's, whatever its [status]. */
internal class HttpAnswer(val status: Int, val body: String) {
    val isOk: Boolean get() = status in 200..299
}

/**
 * GETs [url], or POSTs [body] to it, as a plain blocking request, for the app
 * that [accessToken] speaks for if there is one.
 *
 * @throws IOException when there is no answer, such as with the phone offline.
 */
internal fun askAiMulti(
    url: String,
    contentType: String? = null,
    body: String? = null,
    accessToken: String? = null,
    readTimeoutMs: Int = 15_000,
): HttpAnswer {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 10_000
        connection.readTimeout = readTimeoutMs
        // A redirect would carry the tokens somewhere else.
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.setRequestProperty("Accept", "application/json")
        if (accessToken != null) connection.setRequestProperty("Authorization", "Bearer $accessToken")
        if (body != null) {
            val bytes = body.toByteArray()
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", contentType)
            // Streamed, so Android never sends it a second time by itself: a refresh token works once.
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
        }
        val status = connection.responseCode
        val stream = if (status < 400) connection.inputStream else connection.errorStream
        return HttpAnswer(status, stream?.use { it.readBytes().decodeToString() }.orEmpty())
    } finally {
        connection.disconnect()
    }
}

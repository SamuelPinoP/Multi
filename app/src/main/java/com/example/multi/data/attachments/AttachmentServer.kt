package com.example.multi.data.attachments

import com.example.multi.data.account.HttpAnswer
import com.example.multi.data.account.askAiMulti
import com.example.multi.data.sync.SyncProblem
import com.example.multi.data.sync.objects
import com.example.multi.data.sync.optText
import com.example.multi.data.sync.toIso
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Why something with files didn't work.
 *
 * @property words why AI Multi refused it, for the person to read as it is, or null when it didn't say no.
 * @param message has nothing in it that the person wrote, nor a link or a token, so it can be logged.
 */
class FilesException(
    val problem: SyncProblem,
    message: String,
    val status: Int = 0,
    val words: String? = null,
    cause: Throwable? = null,
) : Exception(message, cause)

/** The file that came isn't the one that was attached, or it isn't in the cloud any more. */
internal class DamagedFileException(message: String) : IOException(message)

/**
 * What the phone says when it checks in, all of it uuids.
 *
 * @property held every file that is here. AI Multi takes one that's missing for lost.
 * @property sent the files it finished sending.
 * @property wanted the files the person asked for that aren't here.
 * @property removed the files the person removes from this phone only.
 * @property damaged the files that weren't in the cloud as they were attached.
 */
internal class CheckIn(
    val held: Collection<String>,
    val sent: Collection<String>,
    val wanted: Collection<String>,
    val removed: Collection<String>,
    val damaged: Collection<String>,
) {
    fun toJson(): JSONObject {
        val json = JSONObject().put("held", JSONArray(held))
        for ((name, uuids) in listOf("sent" to sent, "wanted" to wanted, "removed" to removed, "damaged" to damaged)) {
            if (uuids.isNotEmpty()) json.put(name, JSONArray(uuids))
        }
        return json
    }

    companion object {
        /** The most uuids that AI Multi takes in one check-in, of [held] and of each of the others. */
        const val MAX_HELD = 20_000
        const val MAX_NEWS = 100
    }
}

/**
 * What AI Multi tells the phone to do.
 *
 * @property version the version of the files that this answers.
 * @property get the files to download.
 * @property send the files to send, for other devices that need them.
 * @property drop the files to delete here: they were deleted, or the person can't see them any more.
 * @property noRoom the files that other devices need and that AI Multi's cloud has no room for yet.
 * @property gone the wanted files that no device has any more.
 * @property last the files that stay here although the person removed them, since no other device has them.
 * @property againSeconds in how many seconds to check in again even if nothing changes, or null.
 */
internal class CheckInAnswer(
    val version: String,
    val get: List<FileToGet>,
    val send: List<FileToSend>,
    val drop: List<String>,
    val noRoom: List<String>,
    val gone: List<String>,
    val last: List<String>,
    val againSeconds: Long?,
)

/**
 * A file in the cloud, behind a [link] that works for some minutes. Its
 * [checksum] is null when AI Multi doesn't say it, as for one in a chat.
 */
internal class FileToGet(val uuid: String, val type: String, val size: Long, val checksum: String?, val link: String)

/** Where to send a file, with the [headers] to send along. It has to have this [checksum], unless that's null. */
internal class FileToSend(val uuid: String, val checksum: String?, val link: String, val headers: Map<String, String>)

/**
 * What attaching a file answers.
 *
 * @property name what AI Multi calls the file, and [type] what it takes it for.
 * @property send where to send it, or null when no other device needs it or there's [noRoom] for it yet.
 */
internal class AttachAnswer(val name: String, val type: String, val send: FileToSend?, val noRoom: Boolean)

/**
 * AI Multi's side of attached files (#864), as blocking requests. AI Multi
 * itself only knows which files there are and which device has them. The bytes
 * go straight between the phone and the cloud they wait in (Cloudflare R2),
 * over links that AI Multi signs for one file and some minutes: the app's
 * token never goes there. ARCHITECTURE.md describes it all.
 *
 * @param origin AI Multi's address, such as `https://ai-multi.example`.
 */
internal class AttachmentServer(private val origin: String) {

    private val address: String get() = URL(origin).authority

    /** Says which files the phone has, and gets everything it has to do. */
    fun checkIn(accessToken: String, said: CheckIn): CheckInAnswer =
        ask(DEVICE, accessToken, "POST", said.toJson()) { answer ->
            CheckInAnswer(
                version = answer.getString("version"),
                get = answer.objects("get").map {
                    FileToGet(it.getString("id"), it.getString("type"), it.getLong("size"), it.getString("checksum"), it.getString("url"))
                },
                send = answer.objects("send").map { it.toFileToSend() },
                drop = answer.texts("drop"),
                noRoom = answer.texts("noRoom"),
                gone = answer.texts("gone"),
                last = answer.texts("last"),
                againSeconds = if (answer.isNull("again")) null else answer.getLong("again"),
            )
        }

    /** The names of the files that no other device has. */
    fun namesOnlyHere(accessToken: String): List<String> =
        ask(DEVICE, accessToken, "GET") { answer -> answer.objects("files").map { it.getString("name") } }

    /**
     * Attaches [file], which is on this phone, to its task or note, and says of a recording how long it is and what became of
     * its words (#907). Asking again answers the same.
     */
    fun attach(accessToken: String, file: AttachmentEntity): AttachAnswer {
        val asked = JSONObject()
            .put("id", file.uuid)
            .put("parent", JSONObject().put("kind", file.kind).put("id", file.itemUuid))
            .put("name", file.name)
            .put("size", file.size)
            .put("checksum", file.checksum)
            .put("preview", file.preview ?: JSONObject.NULL)
        if (file.recordingSeconds != null) {
            asked.put("recordingSeconds", file.recordingSeconds)
                .put("recordingWords", (file.recordingWords ?: RecordingWords.PENDING).name)
                .put("createdAt", file.recordedAt?.toIso() ?: JSONObject.NULL)
        }
        return ask(FILES, accessToken, "POST", asked) { answer ->
            val attached = answer.getJSONObject("attachment")
            AttachAnswer(
                name = attached.getString("name"),
                type = attached.getString("type"),
                send = answer.optJSONObject("send")?.toFileToSend(),
                noRoom = answer.optBoolean("noRoom"),
            )
        }
    }

    /** Says what became of the words of the recording [uuid], which AI Multi has. Saying less than it knows changes nothing. */
    fun sayWords(accessToken: String, uuid: String, words: RecordingWords) =
        ask("$FILES/$uuid", accessToken, "PATCH", JSONObject().put("recordingWords", words.name)) { }

    /** Deletes the file [uuid] for everyone. */
    fun delete(accessToken: String, uuid: String) = ask("$FILES/$uuid", accessToken, "DELETE") { }

    private fun <T> ask(path: String, accessToken: String, method: String, body: JSONObject? = null, read: (JSONObject) -> T): T {
        val answer = try {
            askAiMulti(origin + path, "application/json", body?.toString(), accessToken, method = method)
        } catch (e: IOException) {
            throw FilesException(SyncProblem.Unreachable, "No answer from $address", cause = e)
        }
        if (!answer.isOk) throw answer.toProblem()
        return try {
            read(JSONObject(answer.body))
        } catch (e: JSONException) {
            // Not its cause, whose message has the answer in it.
            throw FilesException(SyncProblem.Failed, "$address answered something else")
        }
    }

    private fun HttpAnswer.toProblem(): FilesException {
        val words = try {
            JSONObject(body).optText("error")
        } catch (e: JSONException) {
            null
        }
        val problem = when (status) {
            401 -> SyncProblem.Unauthorized
            // An AI Multi that has no files for the app says no more than that.
            404 -> if (words == null) SyncProblem.Unavailable else SyncProblem.Failed
            429 -> SyncProblem.Busy
            in 502..504 -> SyncProblem.Unreachable
            else -> SyncProblem.Failed
        }
        return FilesException(problem, "$address answered $status", status, words = words.takeIf { status in REFUSALS })
    }

    /**
     * Downloads [file] into [to].
     *
     * @param onBytes gets how many bytes have come so far. What it throws ends the download.
     * @throws DamagedFileException when it isn't the file that was attached.
     * @throws IOException when it didn't all come.
     */
    fun download(file: FileToGet, to: File, onBytes: (Long) -> Unit) {
        val connection = connectTo(file.link)
        try {
            // Not compressed: the size and the checksum are the file's.
            connection.setRequestProperty("Accept-Encoding", "identity")
            when (val status = connection.responseCode) {
                200 -> Unit
                404 -> throw DamagedFileException("The file isn't in the cloud")
                else -> throw IOException("The cloud answered $status")
            }
            val digest = MessageDigest.getInstance("SHA-256")
            var size = 0L
            to.outputStream().use { output ->
                connection.inputStream.use { input ->
                    input.copyTo { buffer, count ->
                        size += count
                        if (size > file.size) throw DamagedFileException("The file is too big")
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                        onBytes(size)
                    }
                }
                // On the disk before it counts as being here, also if the phone turns off now.
                output.fd.sync()
            }
            if (size < connection.contentLength) throw IOException("Only a part of the file came")
            val isDamaged = file.checksum != null && digest.toHex() != file.checksum
            if (size < file.size || isDamaged) throw DamagedFileException("The file isn't as it was attached")
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Sends the file [from] to where [file] says.
     *
     * @param onBytes gets how many bytes have gone so far. What it throws ends the upload.
     * @throws IOException when it didn't all go.
     */
    fun upload(file: FileToSend, from: File, onBytes: (Long) -> Unit) {
        val connection = connectTo(file.link)
        try {
            connection.requestMethod = "PUT"
            connection.doOutput = true
            file.headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            connection.setFixedLengthStreamingMode(from.length())
            var size = 0L
            connection.outputStream.use { output ->
                from.inputStream().use { input ->
                    input.copyTo { buffer, count ->
                        output.write(buffer, 0, count)
                        size += count
                        onBytes(size)
                    }
                }
            }
            val status = connection.responseCode
            if (status !in 200..299) throw IOException("The cloud answered $status")
        } finally {
            connection.disconnect()
        }
    }

    /** Straight to the cloud, without the app's token. On a development server a link is a path of AI Multi's own. */
    private fun connectTo(link: String): HttpURLConnection {
        val connection = URL(URL(origin), link).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        // How long nothing may happen before the phone starts again later.
        connection.readTimeout = 30_000
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        return connection
    }

    private inline fun InputStream.copyTo(onChunk: (ByteArray, Int) -> Unit) {
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            val count = read(buffer)
            if (count < 0) return
            onChunk(buffer, count)
        }
    }

    private fun JSONObject.toFileToSend(): FileToSend {
        val headers = getJSONObject("headers")
        return FileToSend(
            uuid = getString("id"),
            checksum = getString("checksum"),
            link = getString("url"),
            headers = headers.keys().asSequence().associateWith { headers.getString(it) },
        )
    }

    private fun JSONObject.texts(name: String): List<String> =
        optJSONArray(name)?.let { array -> (0 until array.length()).map { array.getString(it) } }.orEmpty()

    private companion object {
        const val FILES = "/api/mobile/attachments"
        const val DEVICE = "$FILES/device"

        /** The answers that say no to one thing the person did, with the reason. */
        val REFUSALS = setOf(400, 403, 404, 409)
    }
}

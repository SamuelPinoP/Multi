package com.example.multi.data.chats

import com.example.multi.data.account.HttpAnswer
import com.example.multi.data.account.askAiMulti
import com.example.multi.data.attachments.FileToSend
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.net.URLEncoder

/** Why AI Multi didn't do what the phone asked about a chat. */
sealed interface ChatProblem {

    /** No answer from AI Multi: the phone is offline, or AI Multi is down. */
    data object Unreachable : ChatProblem

    /** AI Multi can't do it now, but may later. [message] is what it says, in its own words, if it says anything. */
    data class Busy(val message: String?) : ChatProblem

    /** This AI Multi has no chats for the app, or it ended the app's connection. */
    data object Missing : ChatProblem

    /** The person isn't in the project any more. */
    data object Gone : ChatProblem

    /** The message was deleted on AI Multi. */
    data object Deleted : ChatProblem

    /** A file of the message isn't on AI Multi any more, or not all of it, so it has to go again. */
    data object FilesLost : ChatProblem

    /** AI Multi says no, and [message] is why, in its own words. */
    data class Refused(val message: String) : ChatProblem

    /** AI Multi doesn't take the access token. */
    data object Unauthorized : ChatProblem
}

/** AI Multi didn't do it. Its message never has a token or anything that people wrote. */
class ChatException(val problem: ChatProblem, message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * The project chats of AI Multi at [origin] (see ARCHITECTURE.md for the API).
 * Each function makes one request, and none is made again by itself. They all
 * throw a [ChatException] when it doesn't work.
 *
 * @param isOnline whether the phone has a network. Without one, a request over a
 * connection from before would only wait for its time limit, and the person with it.
 */
internal class ChatServer(
    private val origin: String,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val isOnline: () -> Boolean = { true },
) {

    private val address: String = URI(origin).authority ?: origin

    /** The person's chats. */
    suspend fun chats(accessToken: String): ListedChats {
        val answer = request("", accessToken)
        return read { JSONObject(answer.body).toListedChats(answer.time) }
    }

    /**
     * What changed in a chat since [cursor], or its newest messages without
     * one. It marks the chat as read.
     */
    suspend fun open(projectId: String, cursor: String?, accessToken: String): OpenedChat {
        val since = cursor?.let { "&since=${encode(it)}" }.orEmpty()
        val answer = request("/${encode(projectId)}?read=1$since", accessToken)
        return read { JSONObject(answer.body).toOpenedChat(answer.time) }
    }

    /** The messages before the ones that [older] came with. */
    suspend fun before(projectId: String, older: String, accessToken: String): OlderMessages {
        val answer = request("/${encode(projectId)}?before=${encode(older)}", accessToken)
        return read { JSONObject(answer.body).toOlderMessages() }
    }

    /**
     * Sends a message, and returns it as AI Multi has it. With the same [id],
     * AI Multi takes it only once, however often it's sent.
     *
     * @param uploads what AI Multi calls its files, which are there: see [places].
     * @param read whether the person has read the chat so far.
     */
    suspend fun send(
        projectId: String, id: String, text: String, uploads: List<String>, read: Boolean, accessToken: String,
    ): ChatMessage {
        val body = JSONObject().put("id", id).put("text", text).put("uploads", JSONArray(uploads)).put("read", read)
        return toMessage(request("/${encode(projectId)}/messages", accessToken, body))
    }

    /** Gives a message of the person's another text, and returns it as AI Multi has it then. */
    suspend fun edit(projectId: String, id: String, text: String, accessToken: String): ChatMessage =
        toMessage(request("/${encode(projectId)}/messages/${encode(id)}", accessToken, JSONObject().put("text", text)))

    /** Deletes a message of the person's, also one that isn't there. */
    suspend fun delete(projectId: String, id: String, accessToken: String) {
        request("/${encode(projectId)}/messages/${encode(id)}", accessToken, method = "DELETE")
    }

    /** Asks where these files of a message go, before the message itself. It's one place for each, in their order, for some minutes. */
    suspend fun places(projectId: String, files: List<ChatFile>, accessToken: String): List<FileToSend> {
        val asked = JSONArray(files.map { JSONObject().put("name", it.name).put("size", it.size) })
        val answer = request("/${encode(projectId)}/uploads", accessToken, JSONObject().put("files", asked))
        return read { JSONObject(answer.body).toPlaces().also { if (it.size != files.size) throw JSONException("Not one for each") } }
    }

    /** Links to files, by their IDs, that work for some minutes. A file that's gone has none. */
    suspend fun links(projectId: String, ids: List<String>, accessToken: String): Map<String, String> {
        val answer = request("/${encode(projectId)}/files?ids=${ids.joinToString(",") { encode(it) }}", accessToken)
        return read { JSONObject(answer.body).toLinks() }
    }

    private fun toMessage(answer: HttpAnswer): ChatMessage = read { JSONObject(answer.body).getJSONObject("message").toMessage() }

    private suspend fun request(
        path: String,
        accessToken: String,
        body: JSONObject? = null,
        method: String = if (body == null) "GET" else "POST",
    ): HttpAnswer = withContext(io) {
        if (!isOnline()) throw ChatException(ChatProblem.Unreachable, "The phone is offline")
        val answer = try {
            askAiMulti("$origin$PATH$path", "application/json", body?.toString(), accessToken, READ_TIMEOUT_MS, method)
        } catch (e: IOException) {
            throw ChatException(ChatProblem.Unreachable, "No answer from $address", e)
        }
        if (answer.isOk) answer else throw refusal(answer)
    }

    private inline fun <T> read(answer: () -> T): T = try {
        answer()
    } catch (e: JSONException) {
        // Not its cause, whose message has the answer in it.
        throw ChatException(ChatProblem.Busy(message = null), "$address answered something else")
    }

    private fun refusal(answer: HttpAnswer): ChatException {
        val words = try {
            JSONObject(answer.body).optString("error")
        } catch (e: JSONException) {
            ""
        }
        val problem = when (answer.status) {
            401 -> ChatProblem.Unauthorized
            // AI Multi says that the person isn't in the project. Without its words, the address itself isn't there.
            404 -> if (words.isEmpty()) ChatProblem.Missing else ChatProblem.Gone
            410 -> ChatProblem.Deleted
            422 -> ChatProblem.FilesLost
            429, 500, 503 -> ChatProblem.Busy(words.ifEmpty { null })
            // Vercel answers these while AI Multi is down.
            502, 504 -> ChatProblem.Unreachable
            else -> if (words.isEmpty()) ChatProblem.Busy(message = null) else ChatProblem.Refused(words)
        }
        return ChatException(problem, "$address answered ${answer.status}")
    }

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")

    internal companion object {
        const val PATH = "/api/mobile/chats"
        private const val READ_TIMEOUT_MS = 30_000
    }
}

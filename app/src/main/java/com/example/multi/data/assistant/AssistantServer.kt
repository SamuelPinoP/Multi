package com.example.multi.data.assistant

import com.example.multi.data.account.HttpAnswer
import com.example.multi.data.account.askAiMulti
import com.example.multi.data.account.readLinesFromAiMulti
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.net.URLEncoder

/** Why the assistant didn't do what the person asked. */
sealed interface AssistantProblem {

    /** No answer from AI Multi: the phone is offline, or AI Multi is down. */
    data object Unreachable : AssistantProblem

    /** This AI Multi has no assistant for the app, or it ended the app's connection. */
    data object Missing : AssistantProblem

    /** The person has sent all the messages that this phone allows in a day. */
    data object UsedUp : AssistantProblem

    /** The person has to agree to [notice] before their first question. */
    data class NeedsYes(val notice: Notice) : AssistantProblem

    /** The chat, or the changes, aren't on AI Multi any more. */
    data object Gone : AssistantProblem

    /** AI Multi says no, and [message] is why, in its own words: the chat is full, for one. */
    data class Refused(val message: String) : AssistantProblem

    /** AI Multi doesn't take the access token. */
    data object Unauthorized : AssistantProblem

    data object Failed : AssistantProblem
}

/** The assistant didn't do it. Its message never has a token or anything the person wrote. */
class AssistantException(val problem: AssistantProblem, message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * AI Multi's assistant for the app, at [origin] (see ARCHITECTURE.md for the
 * API). Each function makes one request, and none is made again by itself.
 * They all throw an [AssistantException] when it doesn't work.
 */
class AssistantServer(private val origin: String, private val io: CoroutineDispatcher = Dispatchers.IO) {

    private val address: String = URI(origin).authority ?: origin

    /**
     * Sends a question, in the chat [chatId] or a new one, and gives [onEvent]
     * each piece of the answer as it arrives. Cancelling it stops the answer.
     *
     * @param timeZone the phone's, such as "America/New_York": AI Multi works out what "today" is with it.
     */
    suspend fun ask(question: String, chatId: String?, timeZone: String, accessToken: String, onEvent: (ChatEvent) -> Unit) {
        val body = JSONObject().put("message", question).put("chatId", chatId).put("timeZone", timeZone).toString()
        val answer = reach {
            readLinesFromAiMulti("$origin$PATH/chat", body, accessToken, ANSWER_TIMEOUT_MS, io) { line ->
                read { toChatEvent(line) }?.let(onEvent)
            }
        }
        if (!answer.isOk) throw refusal(answer)
    }

    /** The person's chats, the latest first: at most as many as AI Multi keeps. */
    suspend fun chats(accessToken: String): List<ChatSummary> {
        val answer = request("/chats", accessToken)
        return read { JSONObject(answer.body).getJSONArray("chats").objects().map { it.toChatSummary() } }
    }

    suspend fun chat(id: String, accessToken: String): Chat {
        val answer = request("/chats/${encode(id)}", accessToken)
        return read { JSONObject(answer.body).toChat() }
    }

    suspend fun rename(id: String, title: String, accessToken: String) {
        request("/chats/${encode(id)}", accessToken, JSONObject().put("title", title))
    }

    suspend fun delete(id: String, accessToken: String) {
        request("/chats/${encode(id)}", accessToken, method = "DELETE")
    }

    /** The person agrees to the notice of this [version]. */
    suspend fun agree(version: String, accessToken: String) {
        request("/notice", accessToken, JSONObject().put("version", version))
    }

    /** Applies these [steps] of a proposal, by index, and returns it as it is then. */
    suspend fun apply(proposalId: String, steps: List<Int>, accessToken: String): Proposal =
        decide("/proposals/${encode(proposalId)}/apply", JSONObject().put("steps", JSONArray(steps)), accessToken)

    /** Cancels a proposal, and returns it as it is then. */
    suspend fun cancel(proposalId: String, accessToken: String): Proposal =
        decide("/proposals/${encode(proposalId)}/cancel", JSONObject(), accessToken)

    private suspend fun decide(path: String, body: JSONObject, accessToken: String): Proposal {
        val answer = send(path, accessToken, body, "POST")
        val proposal = if (answer.isOk) {
            read { JSONObject(answer.body).getJSONObject("proposal").toProposal() }
        } else {
            answer.json()?.optJSONObject("proposal")?.let { read { it.toProposal() } }
        }
        // One that can't be applied any more isn't a problem: it says so itself.
        if (proposal == null || (!answer.isOk && proposal.state == ProposalState.PENDING)) throw refusal(answer)
        return proposal
    }

    private suspend fun request(path: String, accessToken: String, body: JSONObject? = null, method: String = if (body == null) "GET" else "POST") =
        send(path, accessToken, body, method).also { if (!it.isOk) throw refusal(it) }

    private suspend fun send(path: String, accessToken: String, body: JSONObject?, method: String): HttpAnswer = withContext(io) {
        reach { askAiMulti("$origin$PATH$path", "application/json", body?.toString(), accessToken, READ_TIMEOUT_MS, method) }
    }

    private inline fun <T> reach(request: () -> T): T = try {
        request()
    } catch (e: IOException) {
        throw AssistantException(AssistantProblem.Unreachable, "No answer from $address", e)
    }

    private inline fun <T> read(answer: () -> T): T = try {
        answer()
    } catch (e: JSONException) {
        // Not its cause, whose message has the answer in it.
        throw AssistantException(AssistantProblem.Failed, "$address answered something else")
    }

    private fun refusal(answer: HttpAnswer): AssistantException {
        val json = answer.json()
        val words = json?.optString("error").orEmpty()
        val notice = json?.let { read { it.toNotice() } }
        val problem = when {
            answer.status == 401 -> AssistantProblem.Unauthorized
            notice != null -> AssistantProblem.NeedsYes(notice)
            // AI Multi says what isn't there. Without its words, the address itself isn't.
            answer.status == 404 -> if (words.isEmpty()) AssistantProblem.Missing else AssistantProblem.Gone
            // Vercel and AI Multi itself answer these while it is down.
            answer.status in 502..504 -> AssistantProblem.Unreachable
            words.isNotEmpty() -> AssistantProblem.Refused(words)
            else -> AssistantProblem.Failed
        }
        return AssistantException(problem, "$address answered ${answer.status}")
    }

    private fun HttpAnswer.json(): JSONObject? = try {
        JSONObject(body)
    } catch (e: JSONException) {
        null
    }

    private fun encode(id: String) = URLEncoder.encode(id, "UTF-8")

    internal companion object {
        const val PATH = "/api/mobile/agent"

        /** AI Multi's own limit for an answer is a minute, with nothing sent for a while as the AI thinks. */
        private const val ANSWER_TIMEOUT_MS = 65_000
        private const val READ_TIMEOUT_MS = 30_000
    }
}

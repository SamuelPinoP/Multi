package com.example.multi.testutil

import org.json.JSONArray
import org.json.JSONObject

/**
 * AI Multi's assistant on this computer, for tests: the API that
 * ARCHITECTURE.md describes, over real HTTP. Tests choose what it [says].
 */
class FakeAssistantServer : LocalServer() {

    private class SavedChat(val id: String, var title: String, val messages: MutableList<JSONObject> = mutableListOf())

    var token = "token"

    /** The pieces of the answer to a question, without its start and its end. */
    var says: (question: String) -> List<JSONObject> = { listOf(words("You asked: $it")) }

    /** Why the planner answers instead of the AI, or null while the AI does. */
    var planner: String? = null

    /** Whether an answer gets to its end. */
    var finishes = true

    /** The version of the notice that the person has to agree to first, or null once they have. */
    var asksFor: String? = null

    /** Runs while a question is under way, before anything of its answer is sent. */
    var whileAnswering: () -> Unit = {}

    private val chats = linkedMapOf<String, SavedChat>()
    private val proposals = linkedMapOf<String, JSONObject>()

    /** What the phone asked, in order. */
    val questions: List<JSONObject> get() = requestsTo(CHAT).map { JSONObject(it.body) }

    /** Every chat's name, the latest first. */
    val titles: List<String> get() = chats.values.reversed().map { it.title }

    /** A proposal's steps that were applied. */
    fun applied(proposalId: String): JSONArray? = proposals[proposalId]?.optJSONArray("applied")

    /** The person decides about a proposal on the web. */
    fun settle(proposalId: String, state: String) {
        proposals.getValue(proposalId).put("state", state)
    }

    fun deleteChats() = chats.clear()

    fun words(text: String): JSONObject = JSONObject().put("type", "text").put("text", text)

    fun looks(label: String): JSONObject = JSONObject().put("type", "tool").put("name", "a_tool").put("label", label)

    fun used(vararg sources: Triple<String, String, String>): JSONObject = JSONObject().put("type", "sources").put(
        "items",
        JSONArray(
            sources.map { (kind, id, title) ->
                JSONObject().put("kind", kind).put("id", id).put("title", title).put("href", "/somewhere")
            },
        ),
    )

    /** A proposal of these [steps], each in AI Multi's JSON. */
    fun proposes(id: String, vararg steps: String): JSONObject {
        val proposal = JSONObject()
            .put("id", id)
            .put("state", "pending")
            .put("expiresAt", "2026-12-19T18:00:00.000Z")
            .put("steps", JSONArray(steps.map { JSONObject(it) }))
            .put("applied", JSONArray())
            .put("links", JSONArray())
            .put("error", JSONObject.NULL)
        proposals[id] = proposal
        return JSONObject().put("type", "proposal").put("proposal", proposal)
    }

    override fun answer(request: Request): Pair<Int, String> {
        val path = request.path.removePrefix(AGENT)
        val names = path.split("/").filter { it.isNotEmpty() }
        return when {
            request.headers["authorization"] != "Bearer $token" -> error(401, "Authentication required")
            path == "/chat" -> answer(JSONObject(request.body))
            path == "/notice" -> agree(JSONObject(request.body).getString("version"))
            path == "/chats" ->
                200 to JSONObject().put("chats", JSONArray(chats.values.reversed().map { it.summary() })).toString()
            names.firstOrNull() == "chats" -> chat(request, chats[names[1]] ?: return error(404, "Chat not found."))
            names.firstOrNull() == "proposals" -> decide(names[1], names[2], JSONObject(request.body))
            else -> 404 to "<html>Not found</html>"
        }
    }

    private fun answer(asked: JSONObject): Pair<Int, String> {
        asksFor?.let { return 403 to notice(it).put("error", "Agree first").put("code", "notice_required").toString() }
        val question = asked.getString("message")
        val known = if (asked.isNull("chatId")) null else asked.getString("chatId")
        val chat = if (known == null) SavedChat("chat-${chats.size + 1}", question) else chats[known] ?: return error(404, "Chat not found.")
        if (chat.messages.size >= MESSAGES_IN_A_CHAT) return error(409, "Start a new chat: one can hold up to 40 messages.")
        whileAnswering()
        val said = says(question)
        val start = JSONObject().put("type", "start").put("mode", if (planner == null) "agent" else "planner").put("message", planner)
        val lines = mutableListOf(start)
        lines += said
        if (finishes) {
            chats.remove(chat.id)
            chats[chat.id] = chat
            chat.messages += JSONObject().put("id", "q").put("role", "USER").put("content", question).put("sources", JSONArray())
            chat.messages += JSONObject()
                .put("id", "a")
                .put("role", if (planner == null) "ASSISTANT" else "PLANNER")
                .put("content", said.joinToString("") { it.optString("text") })
                .put("sources", said.firstOrNull { it.getString("type") == "sources" }?.getJSONArray("items") ?: JSONArray())
                .put("proposal", said.firstOrNull { it.getString("type") == "proposal" }?.getJSONObject("proposal"))
            lines += JSONObject().put("type", "done").put("outcome", "answered").put("chat", chat.summary())
        }
        return 200 to lines.joinToString("\n")
    }

    private fun agree(version: String): Pair<Int, String> {
        val asked = asksFor
        if (asked != null && asked != version) return 409 to notice(asked).put("error", "It changed").toString()
        asksFor = null
        return 200 to JSONObject().put("accepted", true).toString()
    }

    private fun notice(version: String) = JSONObject().put(
        "notice",
        JSONObject()
            .put("version", version)
            .put("title", "Before your first question")
            .put("paragraphs", JSONArray(listOf("Your question goes to the AI.")))
            .put("privacyUrl", "https://ai-multi.example/privacy"),
    )

    private fun chat(request: Request, chat: SavedChat): Pair<Int, String> = when (request.method) {
        "DELETE" -> 200 to JSONObject().put("deleted", chats.remove(chat.id) != null).toString()
        "POST" -> {
            chat.title = JSONObject(request.body).getString("title")
            200 to chat.summary().toString()
        }
        else -> 200 to chat.summary().put("messages", JSONArray(chat.messages)).toString()
    }

    private fun decide(id: String, what: String, body: JSONObject): Pair<Int, String> {
        val proposal = proposals[id] ?: return error(404, "These changes aren't there any more.")
        if (proposal.getString("state") != "pending") {
            return 409 to JSONObject().put("error", "These changes were already settled.").put("proposal", proposal).toString()
        }
        if (what == "apply") {
            proposal.put("state", "applied").put("applied", body.getJSONArray("steps"))
        } else {
            proposal.put("state", "cancelled")
        }
        return 200 to JSONObject().put("proposal", proposal).toString()
    }

    private fun SavedChat.summary() = JSONObject().put("id", id).put("title", title).put("updatedAt", "2026-12-19T17:00:00.000Z")

    private fun error(status: Int, message: String) = status to JSONObject().put("error", message).toString()

    companion object {
        const val AGENT = "/api/mobile/agent"
        const val CHAT = "$AGENT/chat"
        private const val MESSAGES_IN_A_CHAT = 40
    }
}

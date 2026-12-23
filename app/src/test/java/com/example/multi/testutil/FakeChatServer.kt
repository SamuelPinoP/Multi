package com.example.multi.testutil

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/**
 * AI Multi's project chats on this computer, for tests: the API that
 * ARCHITECTURE.md describes, over real HTTP. The phone's person is "Sam", and
 * tests write for the others with [post].
 */
class FakeChatServer : LocalServer() {

    class Message(val id: String, val author: String, var text: String, val files: Int, val at: Long) {
        var isEdited = false
        var isDeleted = false

        /** When it last changed, by the server's count of changes. */
        var change = 0L
    }

    class Chat(val id: String, var name: String) {
        val messages = mutableListOf<Message>()
        var readUpTo = 0L

        /** What the person can still see of it. */
        val shown get() = messages.filter { !it.isDeleted }
    }

    var token = "token"

    /** The server's time. Each message takes one second. */
    @Volatile
    var now = 1_800_000_000_000L

    /** Whether the connection may write. */
    var canWrite = true

    /** How many messages a page has. */
    var pageSize = 50

    /** Why the server doesn't take a message, by its text, as a status and its words. */
    var refuses: (text: String) -> Pair<Int, String>? = { null }

    /** Runs while a request is under way, before the server looks at its chats. */
    @Volatile
    var whileAnswering: (Request) -> Unit = {}

    val chats = linkedMapOf<String, Chat>()
    private var changes = 0L

    init {
        clock = { now }
    }

    fun add(id: String, name: String) = Chat(id, name).also { chats[id] = it }

    /** Someone else writes in a chat. */
    fun post(chatId: String, author: String, text: String, files: Int = 0): Message =
        write(chats.getValue(chatId), "m${++count}", author, text, files)

    fun edit(message: Message, text: String) {
        message.text = text
        message.isEdited = true
        message.change = ++changes
    }

    fun delete(message: Message) {
        message.isDeleted = true
        message.change = ++changes
    }

    /** The texts of a chat, the oldest first. */
    fun texts(chatId: String) = chats.getValue(chatId).shown.map { it.text }

    /** What the phone asked, as "GET", "POST" and so on with what comes after the API's own address. */
    val asked: List<String> get() = requests.map { "${it.method} ${it.path.removePrefix(PATH)}" }

    /** The messages that the phone sent, as it sent them. */
    val sent: List<JSONObject>
        get() = requests.filter { it.method == "POST" && it.path.endsWith("/messages") }.map { JSONObject(it.body) }

    private var count = 0

    private fun write(chat: Chat, id: String, author: String, text: String, files: Int = 0): Message {
        now += 1_000
        return Message(id, author, text, files, now).also {
            it.change = ++changes
            chat.messages += it
        }
    }

    override fun answer(request: Request): Pair<Int, String> {
        whileAnswering(request)
        if (request.headers["authorization"] != "Bearer $token") return 401 to """{"error":"Sign in again."}"""
        val path = request.path.substringBefore('?').removePrefix(PATH)
        val query = parameters(request.path.substringAfter('?', ""))
        val names = path.split("/").filter { it.isNotEmpty() }
        if (names.isEmpty()) return 200 to list()
        val chat = chats[names[0]] ?: return 404 to """{"error":"You're not in this project."}"""
        return when {
            names.size == 1 && "before" in query -> 200 to before(chat, query.getValue("before").toInt())
            names.size == 1 -> 200 to open(chat, query["since"]?.toLong(), marksRead = query["read"] == "1")
            !canWrite -> 403 to """{"error":"This connection can only read."}"""
            names.size == 2 && names[1] == "messages" -> send(chat, JSONObject(request.body))
            request.method == "DELETE" -> remove(chat, names[2])
            else -> change(chat, names[2], JSONObject(request.body).getString("text"))
        }
    }

    private fun list(): String {
        val listed = chats.values.map { chat ->
            val last = chat.shown.lastOrNull()
            JSONObject()
                .put("projectId", chat.id)
                .put("name", chat.name)
                .put("color", "blue")
                .put("people", 3)
                .put("unread", chat.shown.count { it.author != ME && it.at > chat.readUpTo })
                .put("lastMessage", last?.let { json(it).put("text", it.text.replace('\n', ' ')).put("files", it.files) } ?: JSONObject.NULL)
        }
        return JSONObject().put("chats", JSONArray(listed)).put("something", "new").toString()
    }

    private fun open(chat: Chat, since: Long?, marksRead: Boolean): String {
        val newSince = chat.readUpTo
        if (marksRead) chat.readUpTo = now
        val shown = if (since == null) chat.shown.takeLast(pageSize) else chat.shown.filter { it.change > since }
        val answer = JSONObject()
            .put("reset", since == null)
            .put("messages", JSONArray(shown.map(::json)))
            .put("deleted", JSONArray(if (since == null) emptyList() else chat.messages.filter { it.isDeleted && it.change > since }.map { it.id }))
            .put("cursor", changes.toString())
            .put("newSince", Instant.ofEpochMilli(newSince).toString())
        if (since == null) answer.put("older", older(chat, shown))
        return answer.toString()
    }

    private fun older(chat: Chat, page: List<Message>): Any {
        val first = chat.shown.indexOf(page.firstOrNull())
        return if (first > 0) first.toString() else JSONObject.NULL
    }

    private fun before(chat: Chat, end: Int): String {
        val page = chat.shown.take(end).takeLast(pageSize)
        return JSONObject().put("messages", JSONArray(page.map(::json))).put("older", older(chat, page)).toString()
    }

    private fun send(chat: Chat, body: JSONObject): Pair<Int, String> {
        val id = body.getString("id")
        val text = body.getString("text").trim()
        val known = chat.messages.find { it.id == id }
        if (known != null) {
            return if (known.isDeleted) 410 to """{"error":"It was deleted."}""" else 200 to message(known)
        }
        refuses(text)?.let { (status, words) -> return status to JSONObject().put("error", words).toString() }
        val message = write(chat, id, ME, text)
        if (body.optBoolean("read", true)) chat.readUpTo = now
        return 201 to message(message)
    }

    private fun change(chat: Chat, id: String, text: String): Pair<Int, String> {
        val message = chat.messages.find { it.id == id }?.takeIf { !it.isDeleted } ?: return 410 to """{"error":"It was deleted."}"""
        refuses(text)?.let { (status, words) -> return status to JSONObject().put("error", words).toString() }
        edit(message, text)
        return 200 to message(message)
    }

    private fun remove(chat: Chat, id: String): Pair<Int, String> {
        chat.messages.find { it.id == id }?.let(::delete)
        return 200 to """{"deleted":true}"""
    }

    private fun message(message: Message) = JSONObject().put("message", json(message)).toString()

    private fun json(message: Message) = JSONObject()
        .put("id", message.id)
        .put("author", JSONObject().put("id", "user-${message.author}").put("name", message.author))
        .put("mine", message.author == ME)
        .put("text", message.text)
        .put("pinned", false)
        .put("createdAt", Instant.ofEpochMilli(message.at).toString())
        .put("editedAt", if (message.isEdited) Instant.ofEpochMilli(message.at + 500).toString() else JSONObject.NULL)
        .put(
            "files",
            JSONArray(List(message.files) { JSONObject().put("id", "f$it").put("name", "$it.png").put("type", "image/png").put("size", 9) }),
        )

    companion object {
        const val PATH = "/api/mobile/chats"
        const val ME = "Sam"
    }
}

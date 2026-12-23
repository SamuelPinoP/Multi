package com.example.multi.testutil

import com.example.multi.data.attachments.fileType
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * AI Multi's project chats on this computer, for tests: the API that
 * ARCHITECTURE.md describes, over real HTTP. The phone's person is "Sam", and
 * tests write for the others with [post]. The files are in [storage], which
 * has an address of its own.
 */
class FakeChatServer : LocalServer() {

    class File(val id: String, val name: String, val size: Int)

    class Message(val id: String, val author: String, var text: String, val files: List<File>, val at: Long) {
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
    val storage = FakeFileStorage()

    /** The files that the phone has asked a place for, by the IDs that they have until a message has them. */
    private val places = mutableMapOf<String, File>()
    private var changes = 0L

    init {
        clock = { now }
    }

    fun add(id: String, name: String) = Chat(id, name).also { chats[id] = it }

    override fun close() {
        super.close()
        storage.close()
    }

    /** Someone else writes in a chat. The bytes of the [files] are their names. */
    fun post(chatId: String, author: String, text: String, files: List<String> = emptyList()): Message =
        write(chats.getValue(chatId), "m${++count}", author, text, files.map { keep(it, it.toByteArray()) })

    private fun keep(name: String, bytes: ByteArray) = File("f${++count}", name, bytes.size).also { storage.files[it.id] = bytes }

    fun edit(message: Message, text: String) {
        message.text = text
        message.isEdited = true
        message.change = ++changes
    }

    fun delete(message: Message) {
        message.files.forEach { storage.files.remove(it.id) }
        message.isDeleted = true
        message.change = ++changes
    }

    /** The texts of a chat, the oldest first. */
    fun texts(chatId: String) = chats.getValue(chatId).shown.map { it.text }

    private val names = ConcurrentHashMap<String, String>()

    /** The names of the files that the phone sent, as often as it did. */
    val filesSent: List<String>
        get() = storage.requests.filter { it.method == "PUT" }.map { names.getValue(it.path.substringAfterLast('/').substringBefore('?')) }

    /** How many files the phone got. */
    val filesGot: Int get() = storage.requests.count { it.method == "GET" }

    /** What the phone asked, as "GET", "POST" and so on with what comes after the API's own address. */
    val asked: List<String> get() = requests.map { "${it.method} ${it.path.removePrefix(PATH)}" }

    /** The messages that the phone sent, as it sent them. */
    val sent: List<JSONObject>
        get() = requests.filter { it.method == "POST" && it.path.endsWith("/messages") }.map { JSONObject(it.body) }

    private var count = 0

    private fun write(chat: Chat, id: String, author: String, text: String, files: List<File>): Message {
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
            names[1] == "files" -> 200 to links(chat, query.getValue("ids").split(","))
            !canWrite -> 403 to """{"error":"This connection can only read."}"""
            names[1] == "uploads" -> 200 to places(JSONObject(request.body).getJSONArray("files"))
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
                .put("lastMessage", last?.let(::preview) ?: JSONObject.NULL)
        }
        return JSONObject().put("chats", JSONArray(listed)).put("something", "new").toString()
    }

    /** A message as the list has it. */
    private fun preview(message: Message) = json(message).put("text", message.text.replace('\n', ' ')).put("files", message.files.size)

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

    /** Where these files go, one place for each. */
    private fun places(files: JSONArray): String {
        val answer = List(files.length()) { files.getJSONObject(it) }.map { file ->
            val id = "u${++count}"
            places[id] = File(id, file.getString("name"), file.getInt("size"))
            names[id] = file.getString("name")
            JSONObject()
                .put("id", id)
                .put("url", storage.link(id))
                .put("headers", JSONObject().put("Content-Type", "application/octet-stream"))
                .put("expiresAt", Instant.ofEpochMilli(now + 600_000).toString())
        }
        return JSONObject().put("uploads", JSONArray(answer)).toString()
    }

    /** Where files of a chat are. One that's gone is left out. */
    private fun links(chat: Chat, ids: List<String>): String {
        val there = chat.shown.flatMap { it.files }.filter { it.id in ids && storage.files.containsKey(it.id) }
        val answer = there.map { JSONObject().put("id", it.id).put("url", storage.link(it.id)).put("expiresAt", "") }
        return JSONObject().put("files", JSONArray(answer)).toString()
    }

    private fun send(chat: Chat, body: JSONObject): Pair<Int, String> {
        val id = body.getString("id")
        val text = body.getString("text").trim()
        val known = chat.messages.find { it.id == id }
        if (known != null) {
            return if (known.isDeleted) 410 to """{"error":"It was deleted."}""" else 200 to message(known)
        }
        refuses(text)?.let { (status, words) -> return status to JSONObject().put("error", words).toString() }
        val uploads = body.getJSONArray("uploads").let { ids -> List(ids.length()) { ids.getString(it) } }
        if (uploads.any { places[it] == null || storage.files[it]?.size != places[it]?.size }) {
            return 422 to """{"error":"A file didn't arrive. Add it again."}"""
        }
        if (text.isEmpty() && uploads.isEmpty()) return 400 to """{"error":"Write a message or attach a file."}"""
        val files = uploads.map { keep(places.remove(it)!!.name, storage.files.remove(it)!!) }
        val message = write(chat, id, ME, text, files)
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
            JSONArray(
                message.files.map { JSONObject().put("id", it.id).put("name", it.name).put("type", fileType(it.name)).put("size", it.size) }
            ),
        )

    companion object {
        const val PATH = "/api/mobile/chats"
        const val ME = "Sam"
    }
}

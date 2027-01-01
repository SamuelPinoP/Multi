package com.example.multi.testutil

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/**
 * AI Multi's side of sync on this computer, for tests: the API that
 * ARCHITECTURE.md describes, with AI Multi's own rules, over real HTTP. Tests
 * change things on AI Multi's side with [put], [trash], [restore] and [purge],
 * and the files on its tasks and notes with [attach] and [deleteFile].
 */
class FakeSyncServer : LocalServer() {

    /** An item as AI Multi has it. [fields] is null once it's gone for good. */
    class Item(val kind: String, val id: String) {
        var fields: Map<String, Any?>? = emptyMap()
        var deletedAt: String? = null
        var version = 0
        var updatedAt = 0L

        /** Where it is in the order in which everything changed. */
        var changed = 0

        val isInUse: Boolean get() = fields != null && deletedAt == null
        operator fun get(field: String): Any? = fields?.get(field)
    }

    var account = "person-1"

    /** The access token that works. One that goes on after it, as in "token-2", is another device's. */
    var token = "token"

    /** Where attached files wait (#864), and which device has them. */
    val storage = FakeFileStorage()
    val mailbox = FakeMailbox(storage)

    /** AI Multi's clock. */
    var now: () -> Long = { 1_800_000_000_000L }
    var pageSize = 100

    /** Why AI Multi can't have an item of a kind with these fields, or null if it can. */
    var refusal: (kind: String, fields: Map<String, Any?>) -> String? = { _, _ -> null }

    /** Where AI Multi sends the phone's messages: the last address that the phone told it. */
    var pushAddress: String? = null

    /** Whether this AI Multi can send messages at all. */
    var sendsMessages = true

    /** Whether the previews of files come with them. AI Multi leaves them out of an answer that gets too long. */
    var sendsPreviews = true

    /**
     * What this AI Multi syncs with an app that knows it too. One from before subtasks and assignees (#855) knows neither,
     * and one from before files (#864) doesn't know [ATTACHMENTS]. One that doesn't know [START_TIMES] says when its events
     * start (#769), but passes over what an app says about that. One that doesn't know [RECORDINGS] can't tell a voice note's
     * recording from another file, and takes none (#907).
     */
    var knows: Set<String> = setOf(SUBTASKS, ASSIGNEES)
        set(value) {
            field = value
            // A version is about all that AI Multi sends, so each is another one now, but nothing changed.
            items.values.forEach { it.version = ++versions }
        }

    /** Runs while a request is under way, once AI Multi has done what it asks. */
    var whileAnswering: () -> Unit = {}

    private val items = linkedMapOf<Pair<String, String>, Item>()
    private var changes = 0

    /** No two versions are the same, also when an item that was deleted for good comes back: AI Multi's are hashes of the item. */
    private var versions = 0

    /** The subtasks that the request under way has moved with their task, with the version and the fields they had before. */
    private val moved = mutableMapOf<String, Pair<String, Map<String, Any?>>>()

    /** Cursors that were given out before this many changes don't work any more. */
    private var oldestCursor = 0

    val syncs: List<JSONObject> get() = requestsTo("/api/mobile/sync").map { JSONObject(it.body) }

    @Synchronized
    fun item(kind: String, id: String): Item? = items[kind to id]?.takeIf { it.fields != null }

    /** Everything that isn't deleted. */
    @Synchronized
    fun inUse(kind: String): List<Item> = items.values.filter { it.kind == kind && it.isInUse }

    /** Makes the item on AI Multi, or changes these [fields] of it. */
    @Synchronized
    fun put(kind: String, id: String, vararg fields: Pair<String, Any?>): Item = save(kind, id, EMPTY.getValue(kind), fields.toMap())

    private fun save(kind: String, id: String, empty: Map<String, Any?>, fields: Map<String, Any?>): Item {
        val item = items.getOrPut(kind to id) { Item(kind, id) }
        item.fields = empty + item.fields.orEmpty() + fields
        item.touch()
        return item
    }

    /** Says who is in a project, as when someone joins or leaves it. The tasks of who left are assigned to nobody. */
    @Synchronized
    fun setMembers(project: String, vararg members: Pair<String, String>) {
        put("project", project, "members" to members.toList())
        items.values.filter { it.kind == "task" && it["projectId"] == project && it.isOfSomeoneElse() }.toList()
            .forEach { save("task", it.id, emptyMap(), mapOf("assigneeId" to null)) }
    }

    /** Whether it's assigned to someone who isn't in its project. */
    private fun Item.isOfSomeoneElse(): Boolean {
        val assignee = this["assigneeId"] ?: return false
        return members(this["projectId"] as String?).none { it.first == assignee }
    }

    /** Puts the task in another project, with its subtasks, or makes it there, as the web does. */
    @Synchronized
    fun moveTask(id: String, project: String?, labels: Set<String>, vararg fields: Pair<String, Any?>) {
        // A subtask stays in its parent's project.
        if (item("task", id)?.get("parentId") != null) {
            put("task", id, *fields)
            return
        }
        if (item("task", id)?.get("projectId") != project) moveSubtasks(id, project)
        put("task", id, "projectId" to project, "labelIds" to labels, *fields)
        if (items.getValue("task" to id).isOfSomeoneElse()) put("task", id, "assigneeId" to null)
    }

    private fun moveSubtasks(id: String, project: String?) = subtasks(id).forEach {
        save("task", it.id, emptyMap(), mapOf("projectId" to project, "assigneeId" to null, "labelIds" to emptySet<String>()))
    }

    @Synchronized
    @Suppress("UNCHECKED_CAST")
    fun members(project: String?): List<Pair<String, String>> =
        items["project" to project]?.takeIf { it.isInUse }?.get("members") as? List<Pair<String, String>> ?: emptyList()

    /** The subtasks of the task [id], in use or in the trash. */
    private fun subtasks(id: String): List<Item> = items.values.filter { it.fields != null && it.kind == "task" && it["parentId"] == id }

    private fun Item.touch() {
        version = ++versions
        updatedAt = now()
        changed = ++changes
    }

    @Synchronized
    fun trash(kind: String, id: String) = items.getValue(kind to id).run {
        deletedAt = Instant.ofEpochMilli(now()).toString()
        touch()
    }

    @Synchronized
    fun restore(kind: String, id: String) = items.getValue(kind to id).run {
        deletedAt = null
        touch()
    }

    /**
     * Deletes the item for good. A label goes off its tasks, a project's tasks stay without it, and a task's subtasks go
     * with it, as on AI Multi.
     */
    @Synchronized
    fun purge(kind: String, id: String) {
        val item = items.getValue(kind to id)
        deleteFilesOf(kind to id)
        item.fields = null
        item.deletedAt = Instant.ofEpochMilli(now()).toString()
        item.touch()
        for (other in items.values.filter { it.fields != null }) {
            if (kind == "project" && other["projectId"] == id) {
                if (other.kind == "label") {
                    purge("label", other.id)
                } else {
                    save(other.kind, other.id, emptyMap(), mapOf("projectId" to null, "assigneeId" to null))
                }
            }
            if (kind == "task" && other["parentId"] == id) purge("task", other.id)
            if (kind == "label" && id in other.labels()) {
                save(other.kind, other.id, emptyMap(), mapOf("labelIds" to other.labels() - id))
            }
        }
    }

    /** AI Multi forgets what was deleted for good, and with it how to answer an old cursor. */
    @Synchronized
    fun forgetOldChanges() {
        items.values.removeAll { it.fields == null }
        oldestCursor = changes
    }

    /** The person can't see the item any more, as when they leave its project: old cursors stop working. */
    @Synchronized
    fun hide(kind: String, id: String) {
        items.remove(kind to id)
        deleteFilesOf(kind to id)
        oldestCursor = ++changes
    }

    /** What the accounts have that the phone was connected to before. */
    private val others = mutableMapOf<String, Pair<Map<Pair<String, String>, Item>, Map<String, FakeMailbox.File>>>()

    /** The phone is now connected to another account: a new one, which has nothing yet, or one that it was connected to before. */
    @Synchronized
    fun signInAs(person: String) {
        others[account] = items.toMap() to mailbox.files.toMap()
        account = person
        items.clear()
        mailbox.files.clear()
        others[person]?.let { (kept, files) ->
            items += kept
            mailbox.files += files
        }
    }

    /** Attaches a file to the task or note, from the person's computer. */
    @Synchronized
    fun attach(kind: String, itemId: String, id: String, name: String, bytes: ByteArray, preview: String? = null) {
        mailbox.add(kind to itemId, id, name, bytes, preview)
        items.getValue(kind to itemId).touch()
    }

    /** Adds a recording to the note, as when the person makes a voice note in their computer's browser (#907). */
    @Synchronized
    fun record(noteId: String, id: String, name: String, bytes: ByteArray, recording: FakeMailbox.Recording) {
        mailbox.add("note" to noteId, id, name, bytes, recording = recording)
        items.getValue("note" to noteId).touch()
    }

    /** Another device of the person's says what became of the words of the recording [id]. Their text is a change of its own. */
    @Synchronized
    fun sayWords(id: String, words: String): Pair<Int, JSONObject> {
        val before = mailbox.files[id]?.recording?.words
        return mailbox.hearOfWords(id, words).also {
            val file = mailbox.files[id]
            if (file != null && file.recording?.words != before) items.getValue(file.item).touch()
        }
    }

    /** Deletes the file [id] for everyone. */
    @Synchronized
    fun deleteFile(id: String) {
        val item = mailbox.files.getValue(id).item
        mailbox.delete(id)
        items.getValue(item).touch()
    }

    private fun deleteFilesOf(item: Pair<String, String>) = mailbox.on(item).forEach { mailbox.delete(it.id) }

    override fun close() {
        super.close()
        storage.close()
    }

    @Suppress("UNCHECKED_CAST")
    private fun Item.labels(): Set<String> = this["labelIds"] as? Set<String> ?: emptySet()

    override fun answer(request: Request): Pair<Int, String> {
        val isAboutFiles = request.path.startsWith(FILES) && ATTACHMENTS in knows
        if (!isAboutFiles && (request.method != "POST" || request.path != "/api/mobile/sync")) return 404 to "<html>Not found</html>"
        val device = request.headers["authorization"]?.removePrefix("Bearer ")
        if (device != token && device?.startsWith("$token-") != true) return 401 to error("invalid_token")
        if (isAboutFiles) return answerAboutFiles(request, device).let { (status, answer) -> status to answer.toString() }
        val asked = JSONObject(request.body)
        if (!asked.isNull("account") && asked.getString("account") != account) return 409 to error("other_account")
        // How far the phone has read, and when AI Multi said so.
        val (cursor, given) = if (asked.isNull("cursor")) listOf(0, changes) else asked.getString("cursor").split("@").map { it.toInt() }
        if (given < oldestCursor) return 410 to error("cursor_expired")

        val known = asked.optJSONArray("knows")?.let { array -> knows.filter { it in (0 until array.length()).map(array::getString) } }.orEmpty().toSet()
        if (asked.has("push")) pushAddress = asked.getString("push")
        val before = changes
        moved.clear()
        val results = asked.getJSONArray("changes").objects().map { apply(it, known) }
        // What the phone has just sent isn't news to it, but what that changed in other items is.
        val saved = results.filter { it.getString("status") == "saved" }.map { it.getString("kind") to it.getString("id") }.toSet()
        val news = items.values.filter { it.changed > cursor && !(it.changed > before && (it.kind to it.id) in saved) }.sortedBy { it.changed }
        val page = news.take(pageSize)
        val more = news.size > page.size
        whileAnswering()
        return 200 to JSONObject()
            .put("account", account)
            .put("time", Instant.ofEpochMilli(now()).toString())
            .put("results", JSONArray(results))
            .put("items", JSONArray(page.sortedBy { KINDS.indexOf(it.kind) }.map { it.toJson(known) }))
            .put("cursor", "${if (more) page.last().changed else changes}@$changes")
            .put("more", more)
            .put("push", sendsMessages && pushAddress != null)
            .apply { if (knows.isNotEmpty()) put("knows", JSONArray(known)) }
            .apply { if (ATTACHMENTS in known) put("files", mailbox.version(device)) }
            .toString()
    }

    private fun answerAboutFiles(request: Request, device: String): Pair<Int, JSONObject> {
        val path = request.path.removePrefix(FILES)
        return when {
            path == "/device" && request.method == "POST" -> mailbox.checkIn(device, JSONObject(request.body))
            path == "/device" && request.method == "GET" -> 200 to mailbox.onlyOn(device)
            path == "" && request.method == "POST" -> {
                val asked = JSONObject(request.body)
                val isNew = asked.getString("id") !in mailbox.files
                mailbox.attach(device, asked) { items[it]?.isInUse == true }.also { (status, _) ->
                    if (status == 201 && isNew) items.getValue(mailbox.files.getValue(asked.getString("id")).item).touch()
                }
            }
            request.method == "DELETE" -> {
                val file = mailbox.files[path.removePrefix("/")]
                if (file == null || items[file.item]?.isInUse != true) return 404 to FakeMailbox.error("This file isn't there any more.")
                deleteFile(file.id)
                200 to JSONObject().put("id", file.id)
            }
            // Java's own connections, which the unit tests have, can't say PATCH.
            request.method == "PATCH" || request.headers["x-http-method-override"] == "PATCH" -> {
                val file = mailbox.files[path.removePrefix("/")]
                if (file != null && items[file.item]?.isInUse != true) return 404 to FakeMailbox.error("That recording isn't there any more.")
                sayWords(path.removePrefix("/"), JSONObject(request.body).getString("recordingWords"))
            }
            else -> 405 to JSONObject()
        }
    }

    private fun error(code: String) = JSONObject().put("error", code).toString()

    /** Does what one change of the phone's says, and returns its result, for an app that knows only what is [known]. */
    private fun apply(change: JSONObject, known: Set<String>): JSONObject {
        val kind = change.getString("kind")
        val id = change.getString("id")
        val version = if (change.isNull("version")) null else change.getString("version")
        val deletedAt = if (change.isNull("deletedAt")) null else change.getString("deletedAt")
        val asked = change.getJSONObject("fields").toMap()
        val fields = asked.filterKeys(::isKnown)
        val item = items[kind to id]?.takeIf { it.fields != null }
        val hadBeforeMove = moved[id]?.takeIf { (versionBefore) -> version == versionBefore }?.second
        val result = JSONObject().put("kind", kind).put("id", id)

        if (item == null) {
            // What is new can be in the trash already, if its kind has one.
            if (version != null || (deletedAt != null && kind in WITHOUT_TRASH)) return result.put("status", "gone")
        } else if (version != item.version.toString() && hadBeforeMove == null) {
            return result.put("status", "conflict").put("item", item.toJson(known))
        }

        val had = item?.fields.orEmpty()
        var merged = EMPTY.getValue(kind) + had + fields
        var moves = false
        if (kind == "task") {
            // The checks that the web makes. A subtask goes where its parent goes, whatever the phone says.
            if (item == null) {
                merged["parentId"]?.let { parentId ->
                    val parent = items["task" to parentId]?.takeIf { it.fields != null }
                        ?: return result.put("status", "refused").put("reason", "Its task isn't on AI Multi.")
                    if (parent["parentId"] != null) {
                        return result.put("status", "refused").put("reason", "Subtasks can't have their own subtasks.")
                    }
                    merged = merged + ("projectId" to parent["projectId"])
                }
            } else {
                // Only a new task gets a parent.
                merged = merged + ("parentId" to item["parentId"])
                if (item["parentId"] != null) merged = merged + ("projectId" to item["projectId"])
            }
            // One that can't go to a project stays where it was, assigned as it was.
            if (!isInUse(merged["projectId"])) merged = merged + ("projectId" to had["projectId"]) + ("assigneeId" to had["assigneeId"])
            moves = item != null && had["projectId"] != merged["projectId"]
            if (moves && "assigneeId" !in fields) merged = merged + ("assigneeId" to null)
            val assignee = merged["assigneeId"]
            if (assignee != null && members(merged["projectId"] as String?).none { it.first == assignee }) {
                return result.put("status", "refused").put("reason", "The person it's assigned to isn't in its project.")
            }
        }
        if (kind == "label" && deletedAt == null) {
            if (!isInUse(merged["projectId"])) {
                return result.put("status", "refused").put("reason", "Its project isn't on AI Multi.")
            }
            val taken = items.values.find {
                it.kind == "label" && it.isInUse && it.id != id && it["projectId"] == merged["projectId"] &&
                    (it["name"] as String).equals(merged["name"] as String, ignoreCase = true)
            }
            if (taken != null) return result.put("status", "refused").put("reason", "“${taken["name"]}” already exists.").put("item", taken.toJson(known))
        }
        if ((fields["startTime"] as String?)?.matches(TIME) == false) return result.put("status", "refused").put("reason", "That isn't a time.")
        refusal(kind, merged)?.let { return result.put("status", "refused").put("reason", it) }

        if (deletedAt != null && kind in WITHOUT_TRASH) {
            purge(kind, id)
            return result.put("status", "saved").put("version", "gone")
        }
        // What the change leads to counts too, such as a subtask's project and the labels that stay behind in the old one.
        val led = if (kind == "task") merged.filterKeys { it in PLACE && isKnown(it) } else emptyMap()
        val clean = (fields + led).mapValues { (field, value) -> clean(field, value, merged) }
        val now = save(kind, id, EMPTY.getValue(kind), clean)
        now.deletedAt = deletedAt
        if (moves) {
            // The phone can have changed them too in this request, as they were before the move.
            subtasks(id).forEach { moved[it.id] = it.version.toString() to it.fields.orEmpty() }
            moveSubtasks(id, now["projectId"] as String?)
        }
        return result.saved(now).apply {
            // What the phone would have wrong with what it sent on top of what it had.
            val copy = (hadBeforeMove ?: had) + fields
            val different = clean.filter { (field, value) -> value != copy[field] } +
                asked.filter { (field, value) -> field == "startTime" && value != now[field] }.mapValues { (field, _) -> now[field] }
            if (different.isNotEmpty()) put("fields", different.toJson())
        }
    }

    private fun isKnown(field: String): Boolean = when (field) {
        "parentId" -> SUBTASKS in knows
        "assigneeId" -> ASSIGNEES in knows
        "startTime" -> START_TIMES in knows
        else -> true
    }

    /** Whether a task or a label can be in the [project], or in none if it's null. */
    private fun isInUse(project: Any?): Boolean = project == null || items["project" to project]?.isInUse == true

    /** AI Multi trims texts, and leaves out a label it doesn't have. */
    private fun clean(field: String, value: Any?, fields: Map<String, Any?>): Any? = when (field) {
        "labelIds" -> (value as Set<*>).filterTo(LinkedHashSet()) { label ->
            items["label" to label]?.let { it.isInUse && it["projectId"] == fields["projectId"] } == true
        }
        else -> (value as? String)?.trim()
    }

    private fun JSONObject.saved(item: Item) = put("status", "saved").put("version", item.version.toString())

    /** The item for an app that knows only what is [known]: without subtasks, it hears that there is no such task. */
    private fun Item.toJson(known: Set<String>): JSONObject {
        val shown = fields?.takeIf { it["parentId"] == null || SUBTASKS in known }?.filterKeys { field ->
            when (field) {
                "parentId" -> SUBTASKS in known
                "assigneeId", "members" -> ASSIGNEES in known
                else -> true
            }
        }
        // In the order they were attached, or recorded.
        val attached = mailbox.on(kind to id).map { it.toJson(sendsPreviews, withRecording = RECORDINGS in known) }
        return JSONObject()
            .put("kind", kind)
            .put("id", id)
            .put("version", version.toString())
            .put("updatedAt", Instant.ofEpochMilli(updatedAt).toString())
            .put("deletedAt", deletedAt ?: JSONObject.NULL)
            .put(
                "fields",
                shown?.toJson()?.apply { if (ATTACHMENTS in known && kind in WITH_FILES) put(ATTACHMENTS, JSONArray(attached)) } ?: JSONObject.NULL,
            )
    }

    companion object {
        const val SUBTASKS = "subtasks"
        const val ASSIGNEES = "assignees"
        const val ATTACHMENTS = "attachments"
        const val RECORDINGS = "recordings"
        const val START_TIMES = "startTimes"

        private const val FILES = "/api/mobile/attachments"
        private val WITH_FILES = setOf("task", "note")

        private val KINDS = listOf("project", "label", "task", "note", "event")
        private val WITHOUT_TRASH = setOf("project", "label")

        /** HH:mm. */
        private val TIME = Regex("([01][0-9]|2[0-3]):[0-5][0-9]")

        /** The fields that say where a task is, and what only it can have there. */
        private val PLACE = setOf("projectId", "parentId", "labelIds", "assigneeId")

        /** Every field of each kind, as AI Multi starts it. */
        private val EMPTY: Map<String, Map<String, Any?>> = mapOf(
            "project" to mapOf(
                "name" to "", "description" to null, "color" to null, "status" to "ACTIVE", "priority" to "NONE",
                "members" to emptyList<Pair<String, String>>(), "createdAt" to CREATED,
            ),
            "label" to mapOf("name" to "", "color" to "#0f9488", "projectId" to null, "createdAt" to CREATED),
            "task" to mapOf(
                "title" to "", "description" to null, "status" to "TODO", "completedAt" to null, "priority" to "NONE", "dueDate" to null,
                "projectId" to null, "labelIds" to emptySet<String>(), "parentId" to null, "assigneeId" to null, "createdAt" to CREATED,
            ),
            "note" to mapOf("title" to "", "content" to null, "createdAt" to CREATED),
            "event" to mapOf(
                "title" to "", "description" to null, "location" to null, "date" to "2026-12-20", "startTime" to null, "endDate" to null,
                "repeats" to "NONE",
            ),
        )

        private const val CREATED = "2026-12-01T08:00:00.000Z"

        private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

        private fun JSONObject.toMap(): Map<String, Any?> = keys().asSequence().associateWith { field ->
            when (val value = get(field)) {
                JSONObject.NULL -> null
                is JSONArray -> (0 until value.length()).mapTo(LinkedHashSet()) { value.getString(it) }
                else -> value
            }
        }

        private fun Map<String, Any?>.toJson() = JSONObject().also { json ->
            forEach { (field, value) ->
                json.put(
                    field,
                    when (value) {
                        null -> JSONObject.NULL
                        is Set<*> -> JSONArray(value)
                        is List<*> -> JSONArray(value.map { it as Pair<*, *> }.map { (id, name) -> JSONObject().put("id", id).put("name", name) })
                        else -> value
                    },
                )
            }
        }
    }
}

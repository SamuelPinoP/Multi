package com.example.multi.testutil

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/**
 * AI Multi's side of sync on this computer, for tests: the API that
 * ARCHITECTURE.md describes, with AI Multi's own rules, over real HTTP. Tests
 * change things on AI Multi's side with [put], [trash], [restore] and [purge].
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
    var token = "token"

    /** AI Multi's clock. */
    var now: () -> Long = { 1_800_000_000_000L }
    var pageSize = 100

    /** Why AI Multi can't have an item of a kind with these fields, or null if it can. */
    var refusal: (kind: String, fields: Map<String, Any?>) -> String? = { _, _ -> null }

    /** Where AI Multi sends the phone's messages: the last address that the phone told it. */
    var pushAddress: String? = null

    /** Whether this AI Multi can send messages at all. */
    var sendsMessages = true

    /** Runs while a request is under way, once AI Multi has done what it asks. */
    var whileAnswering: () -> Unit = {}

    private val items = linkedMapOf<Pair<String, String>, Item>()
    private var changes = 0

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

    private fun Item.touch() {
        version++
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

    /** Deletes the item for good. A label goes off its tasks, and a project's tasks stay without it, as on AI Multi. */
    @Synchronized
    fun purge(kind: String, id: String) {
        val item = items.getValue(kind to id)
        item.fields = null
        item.deletedAt = Instant.ofEpochMilli(now()).toString()
        item.touch()
        for (other in items.values.filter { it.fields != null }) {
            if (kind == "project" && other["projectId"] == id) {
                if (other.kind == "label") purge("label", other.id) else save(other.kind, other.id, emptyMap(), mapOf("projectId" to null))
            }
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

    /** The phone is now connected to another account, which has nothing yet. */
    @Synchronized
    fun signInAs(person: String) {
        account = person
        items.clear()
    }

    @Suppress("UNCHECKED_CAST")
    private fun Item.labels(): Set<String> = this["labelIds"] as? Set<String> ?: emptySet()

    override fun answer(request: Request): Pair<Int, String> {
        if (request.method != "POST" || request.path != "/api/mobile/sync") return 404 to "<html>Not found</html>"
        if (request.headers["authorization"] != "Bearer $token") return 401 to error("invalid_token")
        val asked = JSONObject(request.body)
        if (!asked.isNull("account") && asked.getString("account") != account) return 409 to error("other_account")
        // How far the phone has read, and when AI Multi said so.
        val (cursor, given) = if (asked.isNull("cursor")) listOf(0, changes) else asked.getString("cursor").split("@").map { it.toInt() }
        if (given < oldestCursor) return 410 to error("cursor_expired")

        if (asked.has("push")) pushAddress = asked.getString("push")
        val before = changes
        val results = asked.getJSONArray("changes").objects().map(::apply)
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
            .put("items", JSONArray(page.sortedBy { KINDS.indexOf(it.kind) }.map { it.toJson() }))
            .put("cursor", "${if (more) page.last().changed else changes}@$changes")
            .put("more", more)
            .put("push", sendsMessages && pushAddress != null)
            .toString()
    }

    private fun error(code: String) = JSONObject().put("error", code).toString()

    /** Does what one change of the phone's says, and returns its result. */
    private fun apply(change: JSONObject): JSONObject {
        val kind = change.getString("kind")
        val id = change.getString("id")
        val version = if (change.isNull("version")) null else change.getString("version")
        val deletedAt = if (change.isNull("deletedAt")) null else change.getString("deletedAt")
        val fields = change.getJSONObject("fields").toMap()
        val item = items[kind to id]?.takeIf { it.fields != null }
        val result = JSONObject().put("kind", kind).put("id", id)

        if (item == null) {
            // What is new can be in the trash already, if its kind has one.
            if (version != null || (deletedAt != null && kind in WITHOUT_TRASH)) return result.put("status", "gone")
        } else if (version != item.version.toString()) {
            return result.put("status", "conflict").put("item", item.toJson())
        }

        val merged = EMPTY.getValue(kind) + item?.fields.orEmpty() + fields
        if (kind == "label" && deletedAt == null) {
            if (merged["projectId"]?.let { items["project" to it]?.isInUse } == false) {
                return result.put("status", "refused").put("reason", "Its project isn't on AI Multi.")
            }
            val taken = items.values.find {
                it.kind == "label" && it.isInUse && it.id != id && it["projectId"] == merged["projectId"] &&
                    (it["name"] as String).equals(merged["name"] as String, ignoreCase = true)
            }
            if (taken != null) return result.put("status", "refused").put("reason", "“${taken["name"]}” already exists.").put("item", taken.toJson())
        }
        refusal(kind, merged)?.let { return result.put("status", "refused").put("reason", it) }

        if (deletedAt != null && kind in WITHOUT_TRASH) {
            purge(kind, id)
            return result.put("status", "saved").put("version", "gone")
        }
        val clean = fields.mapValues { (field, value) -> clean(field, value, merged) }
        val now = save(kind, id, EMPTY.getValue(kind), clean)
        now.deletedAt = deletedAt
        return result.saved(now).apply {
            val different = clean.filter { (field, value) -> value != fields[field] }
            if (different.isNotEmpty()) put("fields", different.toJson())
        }
    }

    /** AI Multi trims texts, and leaves out a project or a label it doesn't have. */
    private fun clean(field: String, value: Any?, fields: Map<String, Any?>): Any? = when (field) {
        "projectId" -> value?.takeIf { items["project" to it]?.isInUse == true }
        "labelIds" -> (value as Set<*>).filterTo(LinkedHashSet()) { label ->
            items["label" to label]?.let { it.isInUse && it["projectId"] == fields["projectId"] } == true
        }
        else -> (value as? String)?.trim()
    }

    private fun JSONObject.saved(item: Item) = put("status", "saved").put("version", item.version.toString())

    private fun Item.toJson() = JSONObject()
        .put("kind", kind)
        .put("id", id)
        .put("version", version.toString())
        .put("updatedAt", Instant.ofEpochMilli(updatedAt).toString())
        .put("deletedAt", deletedAt ?: JSONObject.NULL)
        .put("fields", fields?.toJson() ?: JSONObject.NULL)

    private companion object {
        val KINDS = listOf("project", "label", "task", "note", "event")
        val WITHOUT_TRASH = setOf("project", "label")

        /** Every field of each kind, as AI Multi starts it. */
        val EMPTY: Map<String, Map<String, Any?>> = mapOf(
            "project" to mapOf("name" to "", "description" to null, "color" to null, "status" to "ACTIVE", "priority" to "NONE", "createdAt" to CREATED),
            "label" to mapOf("name" to "", "color" to "#0f9488", "projectId" to null, "createdAt" to CREATED),
            "task" to mapOf(
                "title" to "", "description" to null, "status" to "TODO", "completedAt" to null, "priority" to "NONE", "dueDate" to null,
                "projectId" to null, "labelIds" to emptySet<String>(), "createdAt" to CREATED,
            ),
            "note" to mapOf("title" to "", "content" to null, "createdAt" to CREATED),
            "event" to mapOf(
                "title" to "", "description" to null, "location" to null, "date" to "2026-12-20", "startTime" to null, "endDate" to null,
                "repeats" to "NONE",
            ),
        )

        const val CREATED = "2026-12-01T08:00:00.000Z"

        fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

        fun JSONObject.toMap(): Map<String, Any?> = keys().asSequence().associateWith { field ->
            when (val value = get(field)) {
                JSONObject.NULL -> null
                is JSONArray -> (0 until value.length()).mapTo(LinkedHashSet()) { value.getString(it) }
                else -> value
            }
        }

        fun Map<String, Any?>.toJson() = JSONObject().also { json ->
            forEach { (field, value) -> json.put(field, if (value is Set<*>) JSONArray(value) else value ?: JSONObject.NULL) }
        }
    }
}

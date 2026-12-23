package com.example.multi.testutil

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * AI Multi's side of attached files on this computer, for tests (#864): which
 * files there are, which device has them and which wait in the [storage], with
 * the rules of AI Multi's own mailbox. [FakeSyncServer] serves it. A device is
 * a sign-in, so it goes by its access token. Tests attach files as the web
 * does, from another device of the person's, with [add], and delete them with
 * [delete].
 */
class FakeMailbox(private val storage: FakeFileStorage) {

    /** A file on the task or note [item], a kind and an ID. */
    class File(
        val id: String,
        val item: Pair<String, String>,
        val name: String,
        val type: String,
        val size: Long,
        val checksum: String,
        val preview: String?,
    ) {
        /** The devices that have it. */
        val holders = mutableSetOf<String>()

        /** The devices that it was removed from. */
        val removedFrom = mutableSetOf<String>()

        /** Whether it waits in the storage, and whether a device needs it that nobody has sent it for yet. */
        var isWaiting = false
        var isAsked = false

        fun toJson(hasPreview: Boolean = true): JSONObject = JSONObject()
            .put("id", id)
            .put("name", name)
            .put("type", type)
            .put("size", size)
            .put("checksum", checksum)
            .put("previewType", if (preview == null) JSONObject.NULL else "image/jpeg")
            .put("preview", if (preview == null || !hasPreview) JSONObject.NULL else preview)
    }

    val files = linkedMapOf<String, File>()

    /** The devices that have checked in. One more has everything that [add] adds. */
    private val devices = linkedSetOf(WEB)

    /** What each check-in said, and what it was told. */
    val checkIns = mutableListOf<Pair<JSONObject, JSONObject>>()

    /** Runs once AI Multi knows what it answers to a check-in, and before the phone hears it. */
    @Volatile
    var beforeTelling: () -> Unit = {}

    /** Whether there's room in the storage for a file. */
    var hasRoom: (File) -> Boolean = { true }

    /** Why AI Multi can't have a file of this name, or null if it can. */
    var refusal: (name: String) -> String? = { null }

    /** In how many seconds the phone should check in again anyway. */
    var again: Long? = null

    /** Whether the person let the app change things. */
    var canWrite = true

    private var changes = 0

    /** Attaches a file from the person's computer to the task or note [item], which sends it for the other devices. */
    fun add(item: Pair<String, String>, id: String, name: String, bytes: ByteArray, preview: String? = null): File {
        val file = File(id, item, name, TYPES.getValue(name.substringAfterLast('.')), bytes.size.toLong(), checksum(bytes), preview)
        files[id] = file
        file.holders += WEB
        file.isWaiting = true
        storage.files[id] = bytes
        changes++
        return file
    }

    /** The person's computer sends the file [id] again, as when another device asks for it. */
    fun bring(id: String, bytes: ByteArray) {
        val file = files.getValue(id)
        file.isWaiting = true
        file.isAsked = false
        storage.files[id] = bytes
        changes++
    }

    /** The person's computer gets the files that wait for it. */
    fun catchUp() = files.values.filter { it.isWaiting }.forEach {
        it.holders += WEB
        clean(it)
    }

    /** Once every device has a file, it doesn't wait any more. */
    private fun clean(file: File) {
        if (!file.isWaiting || devices.any { it !in file.holders && it !in file.removedFrom }) return
        file.isWaiting = false
        storage.files.remove(file.id)
    }

    fun on(item: Pair<String, String>): List<File> = files.values.filter { it.item == item }

    fun delete(id: String) {
        files.remove(id)
        storage.files.remove(id)
        changes++
    }

    /** What the files are at now, for the device with this [token]. */
    fun version(token: String) = "$token.$changes"

    /** Attaches the [asked] file for the device with this [token]. [isInUse] says whether its task or note is there. */
    fun attach(token: String, asked: JSONObject, isInUse: (Pair<String, String>) -> Boolean): Pair<Int, JSONObject> {
        val id = asked.getString("id")
        val item = asked.getJSONObject("parent").run { getString("kind") to getString("id") }
        val name = asked.getString("name")
        if (!canWrite) return 403 to error("Connect the app again to let it change things.")
        if (!ID.matches(id)) return 400 to error("Invalid input.")
        val known = files[id]
        if (known != null && known.item != item) return 409 to error("That file is attached somewhere else already.")
        if (!isInUse(item)) return 404 to error("This ${item.first} isn't there any more.")
        refusal(name)?.let { return 400 to error(it) }
        if (known == null && on(item).size >= 20) return 400 to error("There's room for 20 files here.")
        val file = known ?: File(
            id, item, name, TYPES.getValue(name.substringAfterLast('.')), asked.getLong("size"), asked.getString("checksum"),
            if (asked.isNull("preview")) null else asked.getString("preview"),
        ).also {
            files[id] = it
            changes++
        }
        devices += token
        file.holders += token
        val isNeeded = !file.isWaiting && devices.any { it !in file.holders && it !in file.removedFrom }
        file.isAsked = isNeeded
        val send = if (isNeeded && hasRoom(file)) file.toSend() else null
        return 201 to JSONObject()
            .put("attachment", file.toJson())
            .put("send", send ?: JSONObject.NULL)
            .put("noRoom", isNeeded && send == null)
    }

    /** The files that only the device with this [token] has. */
    fun onlyOn(token: String): JSONObject = JSONObject().put(
        "files",
        JSONArray(files.values.filter { !it.isWaiting && it.holders == setOf(token) }.map { JSONObject().put("id", it.id).put("name", it.name) }),
    )

    /** Notes what the device with this [token] says, and tells it what to do. */
    fun checkIn(token: String, said: JSONObject): Pair<Int, JSONObject> {
        val (held, sent, wanted, removed, damaged) = listOf("held", "sent", "wanted", "removed", "damaged").map { said.ids(it) }
        if (listOf(held, sent, wanted, removed, damaged).any { ids -> ids.any { !ID.matches(it) } } || !said.has("held")) {
            return 400 to error("Invalid input.")
        }
        devices += token
        for (file in files.values) {
            if (file.id in held) file.holders += token else file.holders -= token
            if (file.id in wanted) file.removedFrom -= token
        }
        for (file in sent.mapNotNull(files::get)) {
            if (storage.files[file.id]?.size?.toLong() != file.size) continue
            file.isWaiting = true
            file.isAsked = false
            changes++
        }
        val last = removed.filter { id -> files[id]?.let { !it.isWaiting && (it.holders - token).isEmpty() } == true }
        for (file in (removed - last.toSet()).mapNotNull(files::get)) {
            file.holders -= token
            file.removedFrom += token
        }
        for (file in damaged.mapNotNull(files::get)) {
            file.isWaiting = false
            storage.files.remove(file.id)
        }
        // Whatever it doesn't have comes from the storage, or from a device that is asked for it.
        val missing = files.values.filter { token !in it.holders && token !in it.removedFrom }
        for (file in missing.filter { !it.isWaiting && !it.isAsked && it.holders.isNotEmpty() }) {
            file.isAsked = true
            changes++
        }
        val get = missing.filter { it.isWaiting }.sortedWith(compareBy({ it.id !in wanted }, { it.size })).take(20)
        val toSend = files.values.filter { it.isAsked && !it.isWaiting && token in it.holders }
        val (fits, noRoom) = toSend.partition { hasRoom(it) }
        files.values.forEach(::clean)
        val told = JSONObject()
            .put("version", version(token))
            .put(
                "get",
                JSONArray(
                    get.map {
                        JSONObject().put("id", it.id).put("type", it.type).put("size", it.size).put("checksum", it.checksum)
                            .put("url", storage.link(it.id))
                    }
                ),
            )
            .put("send", JSONArray(fits.take(5).map { it.toSend() }))
            .put("drop", JSONArray(held.filter { it !in files }))
            .put("noRoom", JSONArray(noRoom.map { it.id }))
            .put("gone", JSONArray(wanted.filter { id -> files[id]?.let { !it.isWaiting && it.holders.isEmpty() } != false }))
            .put("last", JSONArray(last))
            .put("again", again ?: if (noRoom.isEmpty()) JSONObject.NULL else 300)
        checkIns += said to told
        beforeTelling()
        return 200 to told
    }

    private fun File.toSend() = JSONObject()
        .put("id", id)
        .put("checksum", checksum)
        .put("url", storage.link(id))
        .put("headers", JSONObject().put("Content-Type", "application/octet-stream"))

    companion object {
        /** The person's computer, which has AI Multi open. */
        const val WEB = "web"

        private val ID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

        private val TYPES = mapOf(
            "jpg" to "image/jpeg", "png" to "image/png", "pdf" to "application/pdf", "mp4" to "video/mp4", "txt" to "text/plain",
        )

        fun checksum(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        fun error(words: String): JSONObject = JSONObject().put("error", words)

        fun JSONObject.ids(name: String): List<String> =
            optJSONArray(name)?.let { array -> (0 until array.length()).map { array.getString(it) } }.orEmpty()
    }
}

package com.example.multi.data.sync

import com.example.multi.ProjectMember
import com.example.multi.data.account.askAiMulti
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.URL

/** Why a sync stopped. */
enum class SyncProblem {
    /** No answer: the phone is offline, or AI Multi is. */
    Unreachable,

    /** This AI Multi doesn't sync with the app. */
    Unavailable,

    /** Too many requests for now. */
    Busy,

    /** The access token doesn't work: the app has to get a new one. */
    Unauthorized,

    /** The phone last synced with another account. */
    OtherAccount,

    /** AI Multi can't tell what changed since the phone's cursor any more: the phone has to read everything again. */
    Expired,

    /** Anything else. */
    Failed,
}

/** [message] never has a token or anything the person wrote in it, so it can be logged. */
class SyncException(val problem: SyncProblem, message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * What the phone did to one item.
 *
 * @property version the version the change was made to, or null for an item that AI Multi doesn't have.
 * @property deletedAt when the item was deleted, or null while it is in use.
 * @property fields only what changed, or everything for a new item.
 */
internal class Change(val kind: SyncKind, val uuid: String, val version: String?, val deletedAt: Long?, val fields: Fields) {

    fun toJson(): JSONObject = JSONObject()
        .put("kind", kind.key)
        .put("id", uuid)
        .put("version", version ?: JSONObject.NULL)
        .put("deletedAt", deletedAt?.toIso() ?: JSONObject.NULL)
        .put("fields", fields.toJson())
}

/**
 * An item as AI Multi has it.
 *
 * @property version which version this is, in AI Multi's own terms.
 * @property fields everything, or null when AI Multi doesn't have the item any more.
 * @property members the people in a project, none when it isn't shared, or null when AI Multi doesn't say.
 */
internal class ServerItem(
    val kind: SyncKind,
    val uuid: String,
    val version: String,
    val updatedAt: Long,
    val deletedAt: Long?,
    val fields: Fields?,
    val members: List<ProjectMember>?,
)

/** What AI Multi did with one [Change]. */
internal class ChangeResult(
    val kind: SyncKind,
    val uuid: String,
    val outcome: Outcome,
    /** The version it has now, when it was saved. */
    val version: String?,
    /** The fields it saved in another way than they were sent, such as a label it doesn't have. */
    val fields: Fields,
    /** The item as it is there, on a conflict, or the label that has the name already. */
    val item: ServerItem?,
    /** Why it was refused, for the person to read. */
    val reason: String?,
)

internal enum class Outcome(val key: String) {
    Saved("saved"),

    /** The item changed there since [Change.version]. */
    Conflict("conflict"),

    /** AI Multi doesn't have the item any more. */
    Gone("gone"),

    /** AI Multi can't have it like this. */
    Refused("refused"),
}

/**
 * What AI Multi answers.
 *
 * @property account the account's ID.
 * @property time when it answered, by its own clock.
 * @property items what changed there since the cursor that was sent, without what the phone just sent itself.
 * @property cursor where to go on from next time.
 * @property more whether there is more to read right away.
 * @property push whether AI Multi tells this phone when something changes there.
 * @property knows which of [SUBTASKS] and [ASSIGNEES] AI Multi syncs with this app.
 */
internal class SyncAnswer(
    val account: String,
    val time: Long?,
    val results: List<ChangeResult>,
    val items: List<ServerItem>,
    val cursor: String,
    val more: Boolean,
    val push: Boolean,
    val knows: Set<String>,
)

/**
 * AI Multi's side of sync, as one blocking request that sends what changed on
 * the phone and answers with what changed there. ARCHITECTURE.md describes it.
 *
 * @param origin AI Multi's address, such as `https://ai-multi.example`.
 */
internal class SyncServer(private val origin: String) {

    private val address = URL(origin).authority

    /**
     * @param push where AI Multi can send this phone's messages, or null if it gets none.
     * @throws SyncException when AI Multi doesn't answer with what it has.
     */
    fun sync(accessToken: String, account: String?, cursor: String?, changes: List<Change>, push: String?): SyncAnswer {
        val request = JSONObject()
            .put("account", account ?: JSONObject.NULL)
            .put("cursor", cursor ?: JSONObject.NULL)
            .put("changes", JSONArray(changes.map { it.toJson() }))
            .put("knows", JSONArray(KNOWS))
            .putOpt("push", push)
        val answer = try {
            askAiMulti(origin + PATH, "application/json", request.toString(), accessToken, READ_TIMEOUT_MS)
        } catch (e: IOException) {
            throw SyncException(SyncProblem.Unreachable, "No answer from $address", e)
        }
        if (!answer.isOk) throw SyncException(problem(answer.status), "$address answered ${answer.status}")
        return try {
            JSONObject(answer.body).toAnswer()
        } catch (e: JSONException) {
            // Not its cause, whose message has the answer in it.
            throw SyncException(SyncProblem.Failed, "$address answered something else")
        }
    }

    private fun problem(status: Int) = when (status) {
        401 -> SyncProblem.Unauthorized
        404 -> SyncProblem.Unavailable
        409 -> SyncProblem.OtherAccount
        410 -> SyncProblem.Expired
        429 -> SyncProblem.Busy
        // Vercel and AI Multi itself answer these while it is down.
        in 502..504 -> SyncProblem.Unreachable
        else -> SyncProblem.Failed
    }

    private fun JSONObject.toAnswer() = SyncAnswer(
        account = getString("account"),
        time = toEpochMillis(optText("time")),
        results = objects("results").mapNotNull { it.toResult() },
        items = objects("items").mapNotNull { it.toItem() },
        cursor = getString("cursor"),
        more = optBoolean("more"),
        push = optBoolean("push"),
        knows = optJSONArray("knows")?.let { array -> KNOWS.filterTo(LinkedHashSet()) { it in array.texts() } }.orEmpty(),
    )

    /** Null for a kind or an outcome that this version of the app doesn't know. */
    private fun JSONObject.toResult(): ChangeResult? {
        val kind = SyncKind.of(getString("kind")) ?: return null
        val outcome = Outcome.entries.find { it.key == getString("status") } ?: return null
        return ChangeResult(
            kind = kind,
            uuid = getString("id"),
            outcome = outcome,
            version = if (outcome == Outcome.Saved) getString("version") else null,
            fields = optJSONObject("fields")?.toFields().orEmpty(),
            item = optJSONObject("item")?.toItem(),
            reason = optText("reason"),
        )
    }

    private fun JSONObject.toItem(): ServerItem? {
        val kind = SyncKind.of(getString("kind")) ?: return null
        val fields = optJSONObject("fields")
        return ServerItem(
            kind = kind,
            uuid = getString("id"),
            version = if (fields == null) "" else getString("version"),
            updatedAt = toEpochMillis(optText("updatedAt")) ?: throw JSONException("No updatedAt"),
            deletedAt = toEpochMillis(optText("deletedAt")),
            fields = fields?.let { it.toFields() - MEMBERS },
            members = fields?.takeIf { it.has(MEMBERS) }?.objects(MEMBERS)?.map { ProjectMember(it.getString("id"), it.getString("name")) },
        )
    }

    private fun JSONObject.objects(name: String): List<JSONObject> =
        optJSONArray(name)?.let { array -> (0 until array.length()).map { array.getJSONObject(it) } }.orEmpty()

    private fun JSONArray.texts(): List<String> = (0 until length()).map { getString(it) }

    private fun JSONObject.optText(name: String): String? = if (isNull(name)) null else getString(name)

    internal companion object {
        const val PATH = "/api/mobile/sync"

        /** What this app knows besides what every version of sync does. */
        val KNOWS = listOf(SUBTASKS, ASSIGNEES)

        /** Longer than signing in gets: an answer can be a whole page of notes. */
        private const val READ_TIMEOUT_MS = 30_000
    }
}

package com.example.multi.data.sync

import com.example.multi.data.hasOnlyOldCapitals
import com.example.multi.data.noteTextKey
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * An item's fields by the names AI Multi's API gives them: a text, a set of
 * IDs, or null for an empty one. A field the phone doesn't have is missing.
 */
internal typealias Fields = Map<String, Any?>

internal fun Fields.text(field: String): String = this[field] as? String ?: ""

internal fun Fields.textOrNull(field: String): String? = text(field).ifEmpty { null }

@Suppress("UNCHECKED_CAST")
internal fun Fields.ids(field: String): Set<String> = this[field] as? Set<String> ?: emptySet()

/**
 * The kinds of item that sync, in the order they are sent, so a task never
 * arrives before its project and its labels.
 *
 * @property key the kind's name in AI Multi's API and in `sync_items`.
 * @property groups the fields that can change on both sides. The fields of a
 *   group change together, so a merge takes them all from the same side. The
 *   first one tells whether the group changed.
 * @property hasTrash whether a deleted one goes to the trash, from which it can come back.
 */
internal enum class SyncKind(val key: String, val hasTrash: Boolean, val groups: List<List<String>>) {
    PROJECT("project", hasTrash = false, listOf(listOf(NAME), listOf(DESCRIPTION), listOf(COLOR), listOf(STATUS), listOf(PRIORITY))),
    LABEL("label", hasTrash = false, listOf(listOf(NAME), listOf(COLOR))),
    TASK(
        "task", hasTrash = true,
        listOf(
            listOf(TITLE), listOf(DESCRIPTION), listOf(STATUS, COMPLETED_AT), listOf(PRIORITY), listOf(DUE_DATE),
            listOf(PROJECT_ID), listOf(LABEL_IDS), listOf(ASSIGNEE_ID),
        ),
    ),
    NOTE("note", hasTrash = true, listOf(listOf(TITLE), listOf(CONTENT))),
    EVENT(
        "event", hasTrash = true,
        listOf(
            listOf(TITLE), listOf(DESCRIPTION), listOf(LOCATION), listOf(DATE), listOf(START_TIME), listOf(END_DATE),
            listOf(REPEATS),
        ),
    ),
    ;

    /**
     * Whether two versions of an item have the same [group], to a person. AI
     * Multi trims every text, and the note editor changes more ([noteTextKey]).
     */
    fun same(group: List<String>, one: Fields, other: Fields): Boolean =
        comparable(group.first(), one) == comparable(group.first(), other)

    /**
     * Whether the [phone] still has the [group] as it is in [synced], AI Multi's version of the item: the [same], or a
     * note's title or text that was only opened before #1004 ([hasOnlyOldCapitals]).
     */
    fun isUnchanged(group: List<String>, synced: Fields, phone: Fields): Boolean {
        val field = group.first()
        return same(group, synced, phone) || (this == NOTE && hasOnlyOldCapitals(phone.text(field), from = synced.text(field)))
    }

    private fun comparable(field: String, fields: Fields): Any? = when (val value = fields[field]) {
        is String -> when {
            this == NOTE -> noteTextKey(value)
            field == COLOR -> value.trim().lowercase(Locale.ROOT)
            else -> value.trim()
        }.ifEmpty { null }
        is Set<*> -> value.ifEmpty { null }
        else -> value
    }

    companion object {
        fun of(key: String): SyncKind? = entries.find { it.key == key }
    }
}

internal const val NAME = "name"
internal const val TITLE = "title"
internal const val DESCRIPTION = "description"
internal const val CONTENT = "content"
internal const val COLOR = "color"
internal const val STATUS = "status"
internal const val PRIORITY = "priority"
internal const val CREATED_AT = "createdAt"
internal const val COMPLETED_AT = "completedAt"
internal const val DUE_DATE = "dueDate"
internal const val PROJECT_ID = "projectId"
internal const val LABEL_IDS = "labelIds"

/**
 * The task that a subtask is part of (#855). A task has the one it was made with for good, so it goes to AI Multi with a new
 * task only, and from then on what AI Multi says counts.
 */
internal const val PARENT_ID = "parentId"

/** The one of its project's [MEMBERS] that a task is assigned to (#855). */
internal const val ASSIGNEE_ID = "assigneeId"
internal const val LOCATION = "location"
internal const val DATE = "date"

/** When an event starts, as HH:mm, or null when it lasts all day (#769). See [START_TIMES]. */
internal const val START_TIME = "startTime"

/**
 * An event's last day on AI Multi, when that is another one than its first, and
 * how it repeats. The phone only reads them: its events don't have them.
 */
internal const val END_DATE = "endDate"
internal const val REPEATS = "repeats"

/** The people in a project. The phone only reads them, so they aren't among its [Fields]: see [ServerItem.members]. */
internal const val MEMBERS = "members"

/*
 * What the first version of sync didn't have, by the names the API gives it.
 * The phone says that it knows all of them, and leaves out whatever AI Multi
 * doesn't say it knows too: an AI Multi from before would take a subtask for a
 * task of its own.
 */

/** Subtasks sync, as tasks with a [PARENT_ID] (#855). */
internal const val SUBTASKS = "subtasks"

/** Projects have [MEMBERS], and tasks an [ASSIGNEE_ID] (#855). */
internal const val ASSIGNEES = "assignees"

/**
 * Tasks and notes have files (#864), under this name among their fields too. The phone only reads them, so they aren't
 * among its [Fields]: see [ServerItem.attachments].
 */
internal const val ATTACHMENTS = "attachments"

/**
 * AI Multi takes the [START_TIME] of the phone's events (#769). One from before says its own, which the phone takes, but
 * passes over the phone's: a time that was set here stays here until then.
 */
internal const val START_TIMES = "startTimes"

/**
 * The [ATTACHMENTS] of a note say which of them are a voice note's recordings, how long those are and what became of their
 * words (#907). An AI Multi from before would take a recording for any other file, so none goes there until it knows.
 */
internal const val RECORDINGS = "recordings"

/** An item as one side had it once, which `sync_items` keeps as JSON. */
internal data class ItemCopy(val fields: Fields, val deleted: Boolean) {

    fun toJson(): String = fields.toJson().put(DELETED, deleted).toString()

    companion object {
        /** No field has this name. */
        private const val DELETED = "deleted"

        fun of(json: String): ItemCopy {
            val saved = JSONObject(json)
            return ItemCopy(saved.toFields() - DELETED, saved.optBoolean(DELETED))
        }
    }
}

internal fun Fields.toJson(): JSONObject = JSONObject().also { json ->
    forEach { (field, value) ->
        json.put(field, if (value is Set<*>) JSONArray(value) else value ?: JSONObject.NULL)
    }
}

internal fun JSONObject.toFields(): Fields = keys().asSequence().associateWith { field ->
    when (val value = get(field)) {
        JSONObject.NULL -> null
        is JSONArray -> (0 until value.length()).mapTo(LinkedHashSet()) { value.getString(it) }
        else -> value.toString()
    }
}

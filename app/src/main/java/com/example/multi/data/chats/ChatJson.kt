package com.example.multi.data.chats

import com.example.multi.data.attachments.FileToSend
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.Instant
import java.time.format.DateTimeParseException

// AI Multi's JSON for the project chats (ARCHITECTURE.md has the API). What a reader doesn't know it skips, since AI Multi
// may add to it. What it needs and doesn't find is a JSONException.

/** The person's chats, as AI Multi lists them. [time] is its clock when it did, or null if it didn't say. */
internal class ListedChats(val chats: List<ProjectChat>, val time: Long?)

internal fun JSONObject.toListedChats(time: Long?) = ListedChats(getJSONArray("chats").objects().map { it.toChat() }, time)

private fun JSONObject.toChat() = ProjectChat(
    projectId = getString("projectId"),
    name = getString("name"),
    color = textOrNull("color"),
    unread = getInt("unread"),
    last = optJSONObject("lastMessage")?.let { last ->
        LastMessage(
            author = last.getJSONObject("author").getString("name"),
            isMine = last.getBoolean("mine"),
            text = last.getString("text"),
            files = last.getInt("files"),
            at = last.time("createdAt"),
        )
    },
)

/**
 * What AI Multi answers when a chat is opened.
 *
 * @property reset whether [messages] are the newest ones, in place of all that the phone has.
 * @property messages the new and changed ones, the oldest first.
 * @property deleted the IDs of the ones that are gone.
 * @property older where the messages before a [reset] one's are, or null when there are none.
 * @property cursor what to ask with the next time.
 * @property newSince up to when the person had read the chat before.
 * @property time AI Multi's clock when it answered, or null if it didn't say.
 */
internal class OpenedChat(
    val reset: Boolean,
    val messages: List<ChatMessage>,
    val deleted: List<String>,
    val older: String?,
    val cursor: String,
    val newSince: Long,
    val time: Long?,
)

internal fun JSONObject.toOpenedChat(time: Long?) = OpenedChat(
    reset = getBoolean("reset"),
    messages = getJSONArray("messages").objects().map { it.toMessage() },
    deleted = getJSONArray("deleted").let { ids -> List(ids.length()) { ids.getString(it) } },
    older = textOrNull("older"),
    cursor = getString("cursor"),
    newSince = time("newSince"),
    time = time,
)

/** A page of older messages, the oldest first, and where the ones before it are, or null when there are none. */
internal class OlderMessages(val messages: List<ChatMessage>, val older: String?)

internal fun JSONObject.toOlderMessages() =
    OlderMessages(getJSONArray("messages").objects().map { it.toMessage() }, textOrNull("older"))

internal fun JSONObject.toMessage(): ChatMessage {
    val author = getJSONObject("author")
    return ChatMessage(
        id = getString("id"),
        authorId = author.getString("id"),
        author = author.getString("name"),
        isMine = getBoolean("mine"),
        text = getString("text"),
        createdAt = time("createdAt"),
        isEdited = !isNull("editedAt"),
        files = optJSONArray("files")?.toFiles().orEmpty(),
    )
}

private fun JSONArray.toFiles(): List<ChatFile> = objects().map {
    ChatFile(
        id = it.getString("id"), name = it.getString("name"), type = it.optString("type"), size = it.optLong("size"),
        upload = it.textOrNull("upload"),
    )
}

/** The files as the phone keeps them. */
internal fun List<ChatFile>.toJson(): String = JSONArray(
    map { JSONObject().put("id", it.id).put("name", it.name).put("type", it.type).put("size", it.size).put("upload", it.upload) }
).toString()

/** What [toJson] kept. */
internal fun filesFromJson(json: String): List<ChatFile> = if (json == "[]") emptyList() else JSONArray(json).toFiles()

/** Where the files of a message go, in their order. */
internal fun JSONObject.toPlaces(): List<FileToSend> = getJSONArray("uploads").objects().map { place ->
    val headers = place.getJSONObject("headers")
    FileToSend(
        uuid = place.getString("id"), checksum = null, link = place.getString("url"),
        headers = headers.keys().asSequence().associateWith { headers.getString(it) },
    )
}

/** Where files are, by their IDs. */
internal fun JSONObject.toLinks(): Map<String, String> =
    getJSONArray("files").objects().associate { it.getString("id") to it.getString("url") }

private fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }

/** The words at [name], or null when there are none. */
private fun JSONObject.textOrNull(name: String): String? = if (isNull(name)) null else getString(name)

/** A time such as `2026-12-22T21:05:11.123Z`, in epoch milliseconds. */
private fun JSONObject.time(name: String): Long = try {
    Instant.parse(getString(name)).toEpochMilli()
} catch (e: DateTimeParseException) {
    throw JSONException("$name isn't a time")
}

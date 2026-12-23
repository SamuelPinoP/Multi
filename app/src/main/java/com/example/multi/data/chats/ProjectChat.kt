package com.example.multi.data.chats

/**
 * A project's chat on AI Multi, as the list shows it.
 *
 * @property projectId the project's ID on AI Multi, which is its `uuid` on the phone.
 * @property color the project's, as AI Multi has it.
 * @property unread how many messages from others the person hasn't seen.
 * @property last its last message, or null when it has none, or none that the phone knows of.
 * @property isOnPhone whether the phone has its messages, or at least the newest ones: from when it's first opened.
 * @property hasOlder whether AI Multi has older messages than the phone.
 */
data class ProjectChat(
    val projectId: String,
    val name: String,
    val color: String?,
    val unread: Int = 0,
    val last: LastMessage? = null,
    val isOnPhone: Boolean = false,
    val hasOlder: Boolean = false,
)

/**
 * A chat's last message. [text] is on one line, and empty when it only has
 * [files]. One with neither is a message that isn't on the phone yet.
 */
data class LastMessage(
    val author: String,
    val isMine: Boolean,
    val text: String,
    /** How many files it has. */
    val files: Int,
    /** When it was sent, in UTC epoch milliseconds. */
    val at: Long,
)

/** Whether [id] looks like a project's on AI Multi, for one that comes from outside the app. */
internal fun isChatId(id: String): Boolean = CHAT_ID.matches(id)

private val CHAT_ID = Regex("[A-Za-z0-9_-]{1,100}")

/** A message in a project's chat. */
data class ChatMessage(
    val id: String,
    /** AI Multi's ID of who wrote it, which tells two people with the same name apart. */
    val authorId: String,
    val author: String,
    /** Whether the person wrote it, on any device. */
    val isMine: Boolean,
    /** Plain text with its line breaks, or empty for a message that only has files. */
    val text: String,
    /** When it was sent, in UTC epoch milliseconds: by AI Multi's clock, or by the phone's while it isn't there yet. */
    val createdAt: Long,
    val isEdited: Boolean = false,
    val files: List<ChatFile> = emptyList(),
    val state: MessageState = MessageState.SENT,
    /** Why AI Multi doesn't take it, for the person to read. */
    val problem: String? = null,
)

/** A file of a message. */
data class ChatFile(
    /** AI Multi's ID of it, or the phone's own until AI Multi has the message. */
    val id: String,
    val name: String,
    /** Its media type, such as `image/png`. */
    val type: String,
    /** In bytes. */
    val size: Long,
    /** What AI Multi calls it while it's there and its message isn't, or null. */
    val upload: String? = null,
)

/** How far a message of the person's has come. */
enum class MessageState {
    /** On AI Multi, like everyone else's. */
    SENT,

    /** Just written, and on its way. */
    SENDING,

    /** It couldn't go yet, as without a connection. It goes by itself once it can. */
    WAITING,

    /** AI Multi doesn't take it. It stays here until the person tries again or deletes it. */
    REFUSED,

    /** Deleted before the phone knew whether AI Multi has it, so it's still to be deleted there. No screen shows it. */
    DELETED,
}

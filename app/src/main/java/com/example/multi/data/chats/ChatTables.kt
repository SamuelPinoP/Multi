package com.example.multi.data.chats

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/*
 * The phone's copy of the project chats (#858), so that a chat opens right
 * away, also offline. AI Multi has the chats, and they don't sync like notes
 * and tasks do, so these tables have no `uuid` and `updatedAt`. Signing out
 * empties both.
 */

/** A project's chat: see [ProjectChat]. */
@Entity(tableName = "chats")
data class ChatEntity(
    @PrimaryKey val projectId: String,
    val name: String,
    val color: String?,
    val unread: Int = 0,
    @Embedded(prefix = "last_") val last: LastMessage? = null,
    /** Up to which change the phone has read the chat, in AI Multi's own terms, or null before it was first opened. */
    val cursor: String? = null,
    /** Where the messages before the phone's oldest one are, in AI Multi's own terms, or null when there are none. */
    val older: String? = null,
    /**
     * Up to when the phone knows of every message in the chat, by AI Multi's
     * clock, or 0. A push message from before that brings no news.
     */
    val upToDateAt: Long = 0,
) {
    fun toChat() = ProjectChat(projectId, name, color, unread, last, isOnPhone = cursor != null, hasOlder = older != null)
}

/** A message of a project's chat: see [ChatMessage]. */
@Entity(tableName = "chat_messages", indices = [Index("projectId")])
data class ChatMessageEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val authorId: String,
    val author: String,
    val isMine: Boolean,
    val text: String,
    val createdAt: Long,
    @ColumnInfo(defaultValue = "0") val isEdited: Boolean = false,
    /** Its files as JSON, as AI Multi writes them. Until AI Multi has it, they're the phone's own: see [ChatFiles]. */
    @ColumnInfo(defaultValue = "[]") val files: String = "[]",
    val state: MessageState = MessageState.SENT,
    /** Whether the phone has sent it without getting an answer, so that AI Multi may have it. */
    @ColumnInfo(defaultValue = "0") val mayBeThere: Boolean = false,
    /** Why AI Multi doesn't take it, for the person to read. */
    val problem: String? = null,
) {
    /** Whether the phone still has something to tell AI Multi about it. */
    val isUnsent: Boolean get() = state == MessageState.SENDING || state == MessageState.WAITING || state == MessageState.DELETED

    fun toMessage() = ChatMessage(id, authorId, author, isMine, text, createdAt, isEdited, filesFromJson(files), state, problem)
}

/** The messages that AI Multi has come first, then the ones that aren't there yet: the phone's clock may be wrong. */
private const val IN_ORDER = "ORDER BY state <> 'SENT', createdAt, id"

@Dao
interface ChatDao {

    /** The chats, the latest first. The ones without messages come last, by name. */
    @Query("SELECT * FROM chats ORDER BY last_at IS NULL, last_at DESC, name COLLATE NOCASE, projectId")
    fun observeChats(): Flow<List<ChatEntity>>

    @Query("SELECT * FROM chats WHERE projectId = :projectId")
    fun observeChat(projectId: String): Flow<ChatEntity?>

    @Query("SELECT * FROM chats WHERE projectId = :projectId")
    suspend fun getChat(projectId: String): ChatEntity?

    @Query("SELECT * FROM chats")
    suspend fun getChats(): List<ChatEntity>

    /** Keeps [chat], in place of what the phone had of it. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveChat(chat: ChatEntity)

    /** Every message of a chat that a screen shows, the oldest first. */
    @Query("SELECT * FROM chat_messages WHERE projectId = :projectId AND state <> 'DELETED' $IN_ORDER")
    fun observeMessages(projectId: String): Flow<List<ChatMessageEntity>>

    /** The message at the end of the chat, as [observeMessages] has it. */
    @Query(
        "SELECT * FROM chat_messages WHERE projectId = :projectId AND state <> 'DELETED' " +
            "ORDER BY state <> 'SENT' DESC, createdAt DESC, id DESC LIMIT 1"
    )
    suspend fun getLastMessage(projectId: String): ChatMessageEntity?

    /** The oldest message of a chat that the phone has from AI Multi. */
    @Query("SELECT * FROM chat_messages WHERE projectId = :projectId AND state = 'SENT' ORDER BY createdAt, id LIMIT 1")
    suspend fun getOldestMessage(projectId: String): ChatMessageEntity?

    @Query("SELECT * FROM chat_messages WHERE id = :id")
    suspend fun getMessage(id: String): ChatMessageEntity?

    /** The chats in which the phone still has something to tell AI Multi. */
    @Query("SELECT DISTINCT projectId FROM chat_messages WHERE state IN ('SENDING', 'WAITING', 'DELETED')")
    suspend fun getChatsToSend(): List<String>

    /**
     * What the phone still has to tell AI Multi in a chat, the oldest first. A
     * message that takes the place of another goes after that one is deleted,
     * so that nobody sees both.
     */
    @Query(
        "SELECT id FROM chat_messages WHERE projectId = :projectId AND state IN ('SENDING', 'WAITING', 'DELETED') " +
            "ORDER BY createdAt, state = 'DELETED' DESC, id"
    )
    suspend fun getUnsent(projectId: String): List<String>

    /** How many messages AI Multi doesn't have as they are here. */
    @Query("SELECT COUNT(*) FROM chat_messages WHERE state <> 'SENT'")
    suspend fun countUnsent(): Int

    /** The files of the messages that AI Multi doesn't have yet. */
    @Query("SELECT files FROM chat_messages WHERE state <> 'SENT'")
    suspend fun getUnsentFiles(): List<String>

    /** Keeps [message], in place of what the phone had of it. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveMessage(message: ChatMessageEntity)

    @Query("DELETE FROM chat_messages WHERE id = :id")
    suspend fun removeMessage(id: String)

    /** Removes a chat's messages that are on AI Multi, but for [except], and leaves what the person wrote that isn't there yet. */
    @Query("DELETE FROM chat_messages WHERE projectId = :projectId AND state = 'SENT' AND id NOT IN (:except)")
    suspend fun removeSentMessages(projectId: String, except: List<String>)

    @Query("DELETE FROM chat_messages WHERE projectId = :projectId")
    suspend fun removeMessages(projectId: String)

    @Query("DELETE FROM chats WHERE projectId = :projectId")
    suspend fun removeChat(projectId: String)

    /** Removes a chat with all that is in it, as when the person isn't in its project any more. */
    @Transaction
    suspend fun remove(projectId: String) {
        removeMessages(projectId)
        removeChat(projectId)
    }

    @Query("DELETE FROM chat_messages")
    suspend fun clearMessages()

    @Query("DELETE FROM chats")
    suspend fun clearChats()

    /** The projects that AI Multi has, as far as sync knows. One made on the phone has no chat before that. */
    @Query("SELECT uuid FROM sync_items WHERE kind = 'project' AND version IS NOT NULL")
    fun observeProjectsWithChat(): Flow<List<String>>
}

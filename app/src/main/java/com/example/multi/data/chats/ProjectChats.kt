package com.example.multi.data.chats

import com.example.multi.data.attachments.Attachment
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Whether there are project chats to show. */
enum class ChatAvailability {
    /** The app has just started, and doesn't know yet whether it's connected. */
    UNKNOWN,

    /** The phone isn't connected to AI Multi. */
    NOT_CONNECTED,

    /** It's connected, to an AI Multi that has no chats for the app. */
    MISSING,
    ON,
}

/**
 * @property canWrite whether the app may change things on AI Multi, so whether the person can write in a chat.
 * @property isEnded whether AI Multi ended the connection. What the phone has of the chats waits for the person to be back (#909).
 */
data class ChatsState(
    val availability: ChatAvailability = ChatAvailability.UNKNOWN,
    val canWrite: Boolean = false,
    val isEnded: Boolean = false,
) {
    val isOn: Boolean get() = availability == ChatAvailability.ON
}

/**
 * The chat on the screen.
 *
 * @property isLoading whether the phone is asking AI Multi what's new in it.
 * @property problem why that didn't work the last time, or null if it did.
 * @property news when the messages were sent that were new to the person as they opened the chat, or an empty range.
 */
data class ShownChat(
    val projectId: String,
    val isLoading: Boolean = false,
    val problem: ChatProblem? = null,
    val news: LongRange = LongRange.EMPTY,
)

/** The name that a chat's box has in the app's drafts, which keep what's typed in it and isn't sent yet. */
internal fun chatDraftBox(projectId: String) = "chat:$projectId"

/**
 * The chats of the person's projects on AI Multi (#858), one of these for the
 * whole app. AI Multi has them, and the phone keeps a copy of what was opened,
 * so that a chat opens right away, also offline.
 *
 * It asks AI Multi only when the person opens the list or a chat or sends
 * something, and when a push message says that there's news in the chat on the
 * screen. It never asks on a timer.
 */
interface ProjectChats {

    val state: StateFlow<ChatsState>

    /** The chat on the screen, or null when none is. */
    val shown: StateFlow<ShownChat?>

    /** The person's chats, the latest first. */
    fun observeChats(): Flow<List<ProjectChat>>

    /** The projects that have a chat: none without a connection to an AI Multi that has chats. */
    fun observeProjectsWithChat(): Flow<Set<String>>

    /** A chat, or null while the phone knows nothing of it. */
    fun observeChat(projectId: String): Flow<ProjectChat?>

    /** The messages of a chat that the phone has, the oldest first, and at the end the ones that aren't on AI Multi yet. */
    fun observeMessages(projectId: String): Flow<List<ChatMessage>>

    /** What the phone has of the files of the messages. */
    fun observeFiles(): Flow<ChatFileStates>

    /**
     * Gets a file of a message to this phone, unless it's here already. Once
     * it has started to come, it comes to the end. If nobody waits for it any
     * more before that, it doesn't start.
     *
     * @return whether it's here now. If not, [observeFiles] says why.
     */
    suspend fun getFile(projectId: String, file: ChatFile): Boolean

    /** The person has opened a file, so the phone keeps it longer than others. */
    suspend fun onFileOpened(id: String)

    /**
     * A chat came on the screen: gets what's new in it and marks it as read,
     * without waiting. [shown] says how that goes. Until [hide], its new
     * messages come by themselves, without a notification.
     */
    fun show(projectId: String)

    /** The chat isn't on the screen any more. */
    fun hide(projectId: String)

    /** Asks for what's new in the chat on the screen once more, as after a problem. */
    fun retry()

    /** The files in a chat's box, which go with the next message, also the ones that are still being added. */
    fun observeBoxFiles(projectId: String): Flow<List<Attachment>>

    /**
     * Adds the files that the person picked, by their [uris], to a chat's box.
     * They show there at once, and go on being added if the page closes
     * meanwhile.
     *
     * @return why some of them weren't added, in words for the person.
     */
    suspend fun addFiles(projectId: String, uris: List<String>): List<String>

    /** Takes a file out of a chat's box. */
    suspend fun removeFile(projectId: String, id: String)

    /**
     * Keeps a message to send, with the files in the chat's box, which goes
     * without waiting, or else once there's a connection.
     */
    suspend fun send(projectId: String, text: String)

    /** Sends a message once more that AI Multi didn't take. */
    suspend fun sendAgain(messageId: String)

    /**
     * Sends what waits for a connection.
     *
     * @return false when some of it still has to wait, so another try later makes sense.
     */
    suspend fun sendWaiting(): Boolean

    /**
     * AI Multi says that someone else wrote in a chat, at [sentAt] by its
     * clock, or 0 if that isn't known. Returns once the phone has done what it
     * has to.
     */
    suspend fun onMessage(projectId: String, sentAt: Long)

    /** The account's chats leave the phone, with what isn't on AI Multi yet: the person logs out, or another account signs in (#909). */
    suspend fun forgetAccount()

    // These throw a ChatException when they don't work.

    /** Gets the person's chats from AI Multi. */
    suspend fun refreshChats()

    /** Gets the messages before the ones that the phone has, if there are any. */
    suspend fun loadOlder(projectId: String)

    /** Gives a message of the person's another text. */
    suspend fun edit(messageId: String, text: String)

    /** Deletes a message of the person's, for everyone. */
    suspend fun delete(messageId: String)
}

/** The notifications of new messages, one per chat. */
interface ChatNotifications {

    /** Gives the chats a switch of their own in Android's notification settings for the app. */
    fun addSwitch()

    /**
     * Says that there are new messages in a chat, in place of what its notification said before.
     *
     * @param name the project's, or null when the phone doesn't know it.
     * @param unread how many messages in it the person hasn't seen.
     */
    fun show(projectId: String, name: String?, unread: Int)

    fun cancel(projectId: String)

    fun cancelAll()
}

/** Has Android call [ProjectChats.sendWaiting] once there's a connection, also when the app is closed by then. */
interface ChatOutbox {
    fun sendWhenConnected()
    fun cancel()
}

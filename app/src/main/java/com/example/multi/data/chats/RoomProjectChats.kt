package com.example.multi.data.chats

import androidx.room.withTransaction
import com.example.multi.data.DraftStore
import com.example.multi.data.EventDatabase
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.AiMultiAccount
import com.example.multi.data.account.AuthProblem
import com.example.multi.data.account.AuthServerException
import com.example.multi.data.newUuid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.CopyOnWriteArrayList

/**
 * [ProjectChats] of the AI Multi that the phone is connected to, with the
 * phone's copy in [database]. All of it goes when the person signs out.
 *
 * @param scope outlives the screens, and runs on one thread, the one that everything here is called on.
 * @param now the time in epoch milliseconds, a fixed clock in tests.
 */
internal class RoomProjectChats(
    private val database: EventDatabase,
    private val account: AiMultiAccount,
    private val server: ChatServer,
    private val drafts: DraftStore,
    private val notifications: ChatNotifications,
    private val outbox: ChatOutbox,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
) : ProjectChats {

    /** One time that a chat is on the screen. */
    private class Visit(val projectId: String) {
        /** One request at a time. */
        val asking = Mutex()

        /** Whether another one waits for it already, which is enough for all that comes in meanwhile. */
        var asksOnceMore = false

        /** Whether AI Multi has answered. */
        var isOpened = false
    }

    /** A push message about a chat that wasn't on the screen. */
    private class Arrived(val projectId: String, val sentAt: Long)

    private val dao = database.chatDao()

    private val _state = MutableStateFlow(ChatsState())
    override val state: StateFlow<ChatsState> = _state

    private val _shown = MutableStateFlow<ShownChat?>(null)
    override val shown: StateFlow<ShownChat?> = _shown

    private var visit: Visit? = null

    /** One message at a time, so that they keep their order. */
    private val sending = Mutex()

    private val listing = Mutex()

    /** The push messages since the phone last asked for the list. */
    private val arrived = CopyOnWriteArrayList<Arrived>()

    /** Another one each time that the phone is disconnected: what it asked before that, it doesn't keep any more. */
    @Volatile
    private var connection = Any()

    init {
        scope.launch {
            account.status.collect { status ->
                when (status) {
                    null -> Unit
                    is AccountStatus.Connected -> {
                        notifications.addSwitch()
                        _state.update { state ->
                            val isMissing = state.availability == ChatAvailability.MISSING
                            ChatsState(if (isMissing) ChatAvailability.MISSING else ChatAvailability.ON, status.canWrite)
                        }
                    }
                    AccountStatus.SignedOut, AccountStatus.Disconnected -> {
                        _state.value = ChatsState(ChatAvailability.NOT_CONNECTED)
                        forgetEverything()
                    }
                }
            }
        }
    }

    override fun observeChats(): Flow<List<ProjectChat>> = dao.observeChats().map { chats -> chats.map { it.toChat() } }

    override fun observeUnreadChats(): Flow<Int> = dao.observeUnreadChats().distinctUntilChanged()

    override fun observeProjectsWithChat(): Flow<Set<String>> =
        combine(state, dao.observeProjectsWithChat()) { state, projects -> if (state.isOn) projects.toSet() else emptySet() }
            .distinctUntilChanged()

    override fun observeChat(projectId: String): Flow<ProjectChat?> =
        dao.observeChat(projectId).map { it?.toChat() }.distinctUntilChanged()

    override fun observeMessages(projectId: String): Flow<List<ChatMessage>> =
        dao.observeMessages(projectId).map { messages -> messages.map { it.toMessage() } }.distinctUntilChanged()

    // The chat on the screen

    override fun show(projectId: String) {
        visit = Visit(projectId)
        _shown.value = ShownChat(projectId, isLoading = true)
        notifications.cancel(projectId)
        retry()
    }

    override fun hide(projectId: String) {
        // Another chat may have come on the screen already.
        if (visit?.projectId != projectId) return
        visit = null
        _shown.value = null
    }

    override fun retry() {
        val visit = visit ?: return
        scope.launch { refresh(visit) }
        scope.launch { sendOrWait() }
    }

    /** Asks AI Multi what's new in the chat on the screen. */
    private suspend fun refresh(visit: Visit) {
        if (visit.asksOnceMore) return
        visit.asksOnceMore = true
        visit.asking.withLock {
            visit.asksOnceMore = false
            if (this.visit !== visit) return
            _shown.update { it?.copy(isLoading = true) }
            var problem: ChatProblem? = null
            var news = LongRange.EMPTY
            if (knownState().availability != ChatAvailability.NOT_CONNECTED) {
                try {
                    news = open(visit.projectId)
                } catch (e: ChatException) {
                    problem = e.problem
                }
            }
            if (this.visit !== visit) return
            _shown.update {
                // What was new as the chat opened stays marked. What comes after that, the person sees arrive.
                it?.copy(isLoading = false, problem = problem, news = if (visit.isOpened) it.news else news)
            }
            if (problem == null) visit.isOpened = true
        }
    }

    /** Gets what changed in a chat, and marks it as read. Returns when the messages were sent that the person hadn't seen. */
    private suspend fun open(projectId: String): LongRange {
        val connection = connection
        val cursor = database.withTransaction {
            // The phone keeps it from now on, answer or not, so that signing out finds what's typed in it, too.
            knownChat(projectId)?.also { dao.saveChat(it) }?.cursor
        }
        val askedAt = now()
        val answer = withToken(projectId) { server.open(projectId, cursor, it) }
        val took = now() - askedAt
        commit(connection) {
            val chat = knownChat(projectId) ?: ChatEntity(projectId, name = "", color = null)
            if (answer.reset) dao.removeSentMessages(projectId)
            val oldest = if (answer.reset || chat.older == null) null else dao.getOldestMessage(projectId)
            answer.messages.forEach { message ->
                // A change in one from before the phone's oldest comes with its page, if the person goes that far back.
                if (oldest == null || message.createdAt >= oldest.createdAt) keep(projectId, message)
            }
            answer.deleted.forEach { dao.removeMessage(it) }
            dao.saveChat(
                chat.copy(
                    unread = 0,
                    last = lastMessage(projectId),
                    cursor = answer.cursor,
                    older = if (answer.reset) answer.older else chat.older,
                    upToDateAt = answer.time?.minus(took) ?: 0,
                )
            )
        }
        val newest = answer.messages.maxOfOrNull { it.createdAt } ?: return LongRange.EMPTY
        return answer.newSince + 1..newest
    }

    override suspend fun loadOlder(projectId: String) {
        val connection = connection
        val older = dao.getChat(projectId)?.older ?: return
        val page = withToken(projectId) { server.before(projectId, older, it) }
        commit(connection) {
            val chat = dao.getChat(projectId)
            // Unless the phone has started over meanwhile, with the newest messages.
            if (chat?.older == older) {
                page.messages.forEach { keep(projectId, it) }
                dao.saveChat(chat.copy(older = page.older))
            }
        }
    }

    // The list

    override suspend fun refreshChats() = listing.withLock {
        // First what waits, so that the list has it.
        sendOrWait()
        val connection = connection
        arrived.clear()
        val askedAt = now()
        val answer = withToken { server.chats(it) }
        val upToDateAt = answer.time?.minus(now() - askedAt) ?: 0
        val gone = mutableSetOf<String>()
        commit(connection) {
            val known = dao.getChats().associateBy { it.projectId }
            gone += known.keys - answer.chats.map { it.projectId }.toSet()
            gone.forEach { dao.remove(it) }
            answer.chats.forEach { chat ->
                // AI Multi may not have counted what came in while it answered, and doesn't know what still waits here.
                val since = arrived.count { it.projectId == chat.projectId && it.sentAt > upToDateAt }
                val waiting = dao.getLastMessage(chat.projectId)?.takeIf { it.state != MessageState.SENT }
                dao.saveChat(
                    (known[chat.projectId] ?: ChatEntity(chat.projectId, chat.name, chat.color)).copy(
                        name = chat.name,
                        color = chat.color,
                        unread = chat.unread + since,
                        last = waiting?.toLastMessage() ?: chat.last,
                        upToDateAt = upToDateAt,
                    )
                )
            }
        }
        gone.forEach { forget(it) }
        // Read on another device.
        dao.getChats().filter { it.unread == 0 }.forEach { notifications.cancel(it.projectId) }
    }

    // Push messages

    override suspend fun onMessage(projectId: String, sentAt: Long) = scope.launch {
        if (knownState().availability == ChatAvailability.NOT_CONNECTED) return@launch
        // So this AI Multi has chats, whatever it said before.
        _state.update { it.copy(availability = ChatAvailability.ON) }
        val visit = visit
        if (visit?.projectId == projectId) refresh(visit) else announce(projectId, sentAt)
    }.join()

    /** Counts a message that the phone doesn't have, and shows its notification, unless the person has seen it by now. */
    private suspend fun announce(projectId: String, sentAt: Long) {
        arrived += Arrived(projectId, sentAt)
        var isNews = true
        val chat = database.withTransaction {
            val chat = knownChat(projectId) ?: return@withTransaction null
            isNews = sentAt == 0L || sentAt > chat.upToDateAt
            if (!isNews) return@withTransaction chat
            // All that the phone knows of it is when it was sent.
            val last = LastMessage(author = "", isMine = false, text = "", files = 0, at = maxOf(sentAt, chat.last?.at ?: 0))
            chat.copy(unread = chat.unread + 1, last = last).also { dao.saveChat(it) }
        }
        if (isNews) notifications.show(projectId, chat?.name?.ifBlank { null }, chat?.unread ?: 1)
    }

    // Sending

    override suspend fun send(projectId: String, text: String) = finish {
        val words = text.trim()
        if (words.isEmpty()) return@finish
        database.withTransaction {
            val before = dao.getUnsent().mapNotNull { dao.getMessage(it) }.maxOfOrNull { it.createdAt } ?: 0
            dao.saveMessage(
                ChatMessageEntity(
                    id = newUuid(),
                    projectId = projectId,
                    authorId = "",
                    author = "",
                    isMine = true,
                    text = words,
                    // After the ones that wait already, whatever the phone's clock says.
                    createdAt = maxOf(now(), before + 1),
                    state = MessageState.SENDING,
                )
            )
            keepLastMessage(projectId)
        }
        sendNow()
    }

    override suspend fun sendAgain(messageId: String) = finish {
        database.withTransaction {
            dao.getMessage(messageId)?.takeIf { it.state == MessageState.REFUSED }?.let { rewrite(it, it.text) }
        }
        sendNow()
    }

    /** Finishes [work], also when the screen that asked for it closes meanwhile. */
    private suspend fun finish(work: suspend () -> Unit) = scope.async { work() }.await()

    /** Sends without waiting. Android does it too, in case the app closes before that's done. */
    private fun sendNow() {
        outbox.sendWhenConnected()
        scope.launch { sendOrWait() }
    }

    private suspend fun sendOrWait() {
        if (!sendWaiting()) outbox.sendWhenConnected()
    }

    override suspend fun sendWaiting(): Boolean = sending.withLock {
        if (!knownState().isOn) return true
        var isReachable = true
        // The messages of a chat keep their order, so one that can't go now holds the ones after it.
        val held = mutableSetOf<String>()
        for (id in dao.getUnsent()) {
            val projectId = dao.getMessage(id)?.projectId ?: continue
            if (isReachable && projectId !in held) {
                val problem = deliver(id) ?: continue
                if (problem is ChatProblem.Busy) held += projectId else isReachable = false
            }
            database.withTransaction {
                val message = dao.getMessage(id)
                if (message?.state == MessageState.SENDING) dao.saveMessage(message.copy(state = MessageState.WAITING))
            }
        }
        (isReachable && held.isEmpty()) || !_state.value.isOn
    }

    /** Sends a message, or deletes it on AI Multi. Returns why it has to wait, or null when there's nothing left to do. */
    private suspend fun deliver(id: String): ChatProblem? {
        val connection = connection
        // Marked before it goes: from here on, AI Multi may have it.
        val message = database.withTransaction {
            dao.getMessage(id)?.takeIf { it.isUnsent }?.also { dao.saveMessage(it.copy(mayBeThere = true)) }
        } ?: return null
        val projectId = message.projectId
        try {
            if (message.state == MessageState.DELETED) {
                withToken(projectId) { server.delete(projectId, id, it) }
                commit(connection) { dao.removeMessage(id) }
            } else {
                // Someone who writes in an open chat has read it so far. Once a message had to wait, nobody knows.
                val hasRead = message.state == MessageState.SENDING && visit?.projectId == projectId
                val sent = withToken(projectId) { server.send(projectId, id, message.text, hasRead, it) }
                commit(connection) {
                    keep(projectId, sent)
                    keepLastMessage(projectId)
                }
                // The connection is back, so the chat can catch up.
                visit?.takeIf { it.projectId == projectId && _shown.value?.problem != null }?.let { scope.launch { refresh(it) } }
            }
        } catch (e: ChatException) {
            when (val problem = e.problem) {
                // The chat has left the phone, with this message.
                ChatProblem.Gone -> Unit
                ChatProblem.Deleted -> commit(connection) {
                    dao.removeMessage(id)
                    keepLastMessage(projectId)
                }
                is ChatProblem.Refused -> commit(connection) { refuse(id, problem.message) }
                else -> return problem
            }
        }
        return null
    }

    private suspend fun refuse(id: String, why: String) {
        val message = dao.getMessage(id) ?: return
        if (message.state == MessageState.DELETED) {
            dao.removeMessage(id)
        } else {
            dao.saveMessage(message.copy(state = MessageState.REFUSED, problem = why))
        }
    }

    // Changing messages

    override suspend fun edit(messageId: String, text: String) = finish {
        val words = text.trim()
        val isThere = changeHere(messageId) { if (it.text != words) rewrite(it, words) }
        if (isThere) changeThere(messageId) { projectId, token -> server.edit(projectId, messageId, words, token) }
    }

    override suspend fun delete(messageId: String) = finish {
        val isThere = changeHere(messageId) { takeBack(it) }
        if (isThere) {
            changeThere(messageId) { projectId, token ->
                server.delete(projectId, messageId, token)
                null
            }
        }
    }

    /**
     * Changes a message that AI Multi hasn't confirmed yet. Returns false once
     * it's done, or true if AI Multi has the message, which then stays as it is.
     */
    private suspend fun changeHere(messageId: String, change: suspend (ChatMessageEntity) -> Unit): Boolean {
        val isThere = database.withTransaction {
            val message = dao.getMessage(messageId) ?: return@withTransaction false
            if (message.state == MessageState.SENT) return@withTransaction true
            change(message)
            keepLastMessage(message.projectId)
            false
        }
        if (!isThere) sendNow()
        return isThere
    }

    /** Takes back a message that AI Multi hasn't confirmed. If it may be there, it's still to be deleted. */
    private suspend fun takeBack(message: ChatMessageEntity) {
        if (message.mayBeThere && message.state != MessageState.REFUSED) {
            dao.saveMessage(message.copy(state = MessageState.DELETED))
        } else {
            dao.removeMessage(message.id)
        }
    }

    /** Puts another message with this [text] in the place of one that AI Multi hasn't confirmed. */
    private suspend fun rewrite(message: ChatMessageEntity, text: String) {
        takeBack(message)
        dao.saveMessage(
            message.copy(id = newUuid(), text = text, state = MessageState.SENDING, mayBeThere = false, problem = null)
        )
    }

    /** Changes a message on AI Multi with [ask], which returns it as it is then, or null when it's gone. */
    private suspend fun changeThere(messageId: String, ask: suspend (projectId: String, token: String) -> ChatMessage?) {
        val connection = connection
        val projectId = dao.getMessage(messageId)?.projectId ?: return
        suspend fun take(message: ChatMessage?) = commit(connection) {
            if (message == null) dao.removeMessage(messageId) else keep(projectId, message)
            keepLastMessage(projectId)
        }
        try {
            take(withToken(projectId) { ask(projectId, it) })
        } catch (e: ChatException) {
            if (e.problem == ChatProblem.Deleted) take(null)
            throw e
        }
    }

    // The phone's copy

    /** Makes [changes] with what AI Multi answered, unless the phone doesn't have the [connection] any more that it asked with. */
    private suspend fun commit(connection: Any, changes: suspend () -> Unit) = database.withTransaction {
        if (connection === this.connection) changes()
    }

    /** Keeps a message as AI Multi has it, unless the person has deleted it here and AI Multi doesn't know yet. */
    private suspend fun keep(projectId: String, message: ChatMessage) {
        if (dao.getMessage(message.id)?.state == MessageState.DELETED) return
        dao.saveMessage(
            ChatMessageEntity(
                id = message.id,
                projectId = projectId,
                authorId = message.authorId,
                author = message.author,
                isMine = message.isMine,
                text = message.text,
                createdAt = message.createdAt,
                isEdited = message.isEdited,
                files = message.files.toJson(),
            )
        )
    }

    /** A chat as the phone knows it, if only from its project. */
    private suspend fun knownChat(projectId: String): ChatEntity? =
        dao.getChat(projectId) ?: database.projectDao().getProject(projectId)?.let { ChatEntity(projectId, it.name, it.color) }

    /** Has the list show the message at the end of the chat as its last one. */
    private suspend fun keepLastMessage(projectId: String) {
        knownChat(projectId)?.let { dao.saveChat(it.copy(last = lastMessage(projectId))) }
    }

    private suspend fun lastMessage(projectId: String): LastMessage? = dao.getLastMessage(projectId)?.toLastMessage()

    private fun ChatMessageEntity.toLastMessage() =
        LastMessage(author, isMine, text.replace(BLANKS, " ").take(PREVIEW_LENGTH), filesFromJson(files).size, createdAt)

    /** Removes what the phone has of a chat besides its messages. */
    private fun forget(projectId: String) {
        drafts.drop(chatDraftBox(projectId))
        notifications.cancel(projectId)
    }

    private suspend fun forgetEverything() {
        connection = Any()
        outbox.cancel()
        notifications.cancelAll()
        val chats = database.withTransaction {
            dao.getChats().also {
                dao.clearMessages()
                dao.clearChats()
            }
        }
        chats.forEach { forget(it.projectId) }
    }

    // AI Multi

    /** What the phone knows of its connection. In an app that Android started for a push message or a job, nobody has read it yet. */
    private suspend fun knownState(): ChatsState {
        account.currentStatus()
        return _state.first { it.availability != ChatAvailability.UNKNOWN }
    }

    /**
     * Runs [ask] with the access token, and once more with a new one if AI
     * Multi doesn't take it. Whatever the phone asks, it learns from the
     * answer whether there are chats, and whether the person can still open
     * the one of [projectId].
     */
    private suspend fun <T> withToken(projectId: String? = null, ask: suspend (token: String) -> T): T {
        val answer = try {
            val token = token()
            try {
                ask(token)
            } catch (e: ChatException) {
                if (e.problem != ChatProblem.Unauthorized) throw e
                ask(token(rejected = token))
            }
        } catch (e: ChatException) {
            // Without a connection, there are none for another reason.
            if (e.problem == ChatProblem.Missing) replaceAvailability(ChatAvailability.ON, ChatAvailability.MISSING)
            if (e.problem == ChatProblem.Gone && projectId != null) leave(projectId)
            throw e
        }
        replaceAvailability(ChatAvailability.MISSING, ChatAvailability.ON)
        return answer
    }

    private fun replaceAvailability(old: ChatAvailability, new: ChatAvailability) =
        _state.update { if (it.availability == old) it.copy(availability = new) else it }

    /** The person isn't in the project any more, so its chat leaves the phone. */
    private suspend fun leave(projectId: String) {
        dao.remove(projectId)
        forget(projectId)
        _shown.update { if (it?.projectId == projectId) it.copy(problem = ChatProblem.Gone) else it }
    }

    private suspend fun token(rejected: String? = null): String = try {
        account.accessToken(rejected)
    } catch (e: AuthServerException) {
        val problem = if (e.problem == AuthProblem.Unreachable) ChatProblem.Unreachable else ChatProblem.Busy(message = null)
        throw ChatException(problem, "No access token", e)
    } ?: throw ChatException(ChatProblem.Missing, "The phone isn't connected")

    private companion object {
        /** AI Multi's own limit for the last message in the list. */
        const val PREVIEW_LENGTH = 160
        val BLANKS = Regex("\\s+")
    }
}

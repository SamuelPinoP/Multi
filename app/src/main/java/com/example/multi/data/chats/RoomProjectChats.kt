package com.example.multi.data.chats

import android.util.Log
import androidx.room.withTransaction
import com.example.multi.data.DraftStore
import com.example.multi.data.EventDatabase
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.AiMultiAccount
import com.example.multi.data.account.AuthProblem
import com.example.multi.data.account.AuthServerException
import com.example.multi.data.attachments.Attachment
import com.example.multi.data.attachments.AttachmentServer
import com.example.multi.data.attachments.FileToSend
import com.example.multi.data.attachments.PickedFiles
import com.example.multi.data.newUuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * [ProjectChats] of the AI Multi that the phone is connected to, with the
 * phone's copy in [database], and [files] for the messages' files. All of it
 * goes when the person logs out, but not when AI Multi ends the connection
 * (#909).
 *
 * @param cloud takes the files to where AI Multi keeps them, and gets them from there.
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
    private val files: ChatFiles,
    picked: PickedFiles,
    private val cloud: AttachmentServer,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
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

    /** One message at a time in each chat, so that they keep their order. A big file in one chat doesn't hold the others. */
    private val sending = mutableMapOf<String, Mutex>()

    private val boxes = ChatBoxFiles(files, picked, drafts, io)
    private val downloads = ChatDownloads(
        files, scope, io,
        links = { projectId, ids -> withToken(projectId) { server.links(projectId, ids, it) } },
        download = cloud::download,
    )

    /** How much has gone of the files that are on their way to AI Multi, by their IDs. */
    private val going = MutableStateFlow<Map<String, Float>>(emptyMap())

    /** The messages that the person took back, whose files don't have to go any further. */
    private val takenBack = ConcurrentHashMap.newKeySet<String>()

    /** The messages that this phone has sent, edited or deleted on AI Multi, in that order. */
    private val changedThere = CopyOnWriteArrayList<String>()

    private val listing = Mutex()

    /** The push messages since the phone last asked for the list. */
    private val arrived = CopyOnWriteArrayList<Arrived>()

    /** Another one each time that the phone forgets an account: what it asked before that, it doesn't keep any more. */
    @Volatile
    private var connection = Any()

    init {
        scope.launch {
            account.status.collect { status ->
                when (status) {
                    null -> Unit
                    is AccountStatus.Connected -> {
                        val wasSignedOut = _state.value.availability == ChatAvailability.NOT_CONNECTED
                        notifications.addSwitch()
                        _state.update { state ->
                            val isMissing = state.availability == ChatAvailability.MISSING
                            ChatsState(if (isMissing) ChatAvailability.MISSING else ChatAvailability.ON, status.canWrite)
                        }
                        scope.launch { attempt("tidy up") { tidy() } }
                        if (wasSignedOut) {
                            // The person signed in over a chat, which had nobody to ask for until now (#902).
                            visit?.let { show(it.projectId) }
                            // What they wrote before AI Multi ended the connection.
                            scope.launch { sendOrWait() }
                        }
                    }
                    AccountStatus.SignedOut -> {
                        _state.value = ChatsState(ChatAvailability.NOT_CONNECTED)
                        // Nobody sees them meanwhile, and the next start tries again.
                        attempt("forget the chats") { forgetEverything() }
                    }
                    AccountStatus.Disconnected -> {
                        _state.value = ChatsState(ChatAvailability.NOT_CONNECTED, isEnded = true)
                        downloads.stop()
                    }
                }
            }
        }
        scope.launch {
            // Sync takes a chat's rows away with its project. What this misses, the next start tidies up.
            var known = emptySet<String>()
            attempt("see which chats leave") {
                dao.observeChats().map { chats -> chats.map { it.projectId }.toSet() }.distinctUntilChanged().collect { chats ->
                    (known - chats).forEach { forget(it) }
                    known = chats
                }
            }
        }
    }

    override fun observeChats(): Flow<List<ProjectChat>> = dao.observeChats().map { chats -> chats.map { it.toChat() } }

    override fun observeProjectsWithChat(): Flow<Set<String>> =
        combine(state, dao.observeProjectsWithChat()) { state, projects -> if (state.isOn) projects.toSet() else emptySet() }
            .distinctUntilChanged()

    override fun observeChat(projectId: String): Flow<ProjectChat?> =
        dao.observeChat(projectId).map { it?.toChat() }.distinctUntilChanged()

    override fun observeMessages(projectId: String): Flow<List<ChatMessage>> =
        dao.observeMessages(projectId).map { messages -> messages.map { it.toMessage() } }.distinctUntilChanged()

    override fun observeFiles(): Flow<ChatFileStates> =
        combine(files.here, going, downloads.coming, downloads.missing) { _, _, _, _ ->
            // In this order: a file is here, or it's known why not, just before it isn't on its way any more.
            val coming = downloads.coming.value
            ChatFileStates(coming = coming, missing = downloads.missing.value, going = going.value, here = files.here.value)
        }.onStart {
            // Reads the storage if nobody has yet.
            withContext(io) { files.list() }
        }.distinctUntilChanged()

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
                    news = orProblem { open(visit.projectId) }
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

    /**
     * Gets what changed in a chat, and marks it as read. Returns when the messages were sent that the person hadn't seen.
     *
     * The person can send, edit and delete messages while the answer is on its way (#892). It may be from before that, so
     * the phone leaves these messages as they are. If the answer has any of them, the next one has them again.
     */
    private suspend fun open(projectId: String): LongRange {
        val connection = connection
        val cursor = database.withTransaction {
            // The phone keeps it from now on, answer or not, so that signing out finds what's typed in it, too.
            knownChat(projectId)?.also { dao.saveChat(it) }?.cursor
        }
        val changesBefore = changedThere.size
        val askedAt = now()
        val answer = withToken(projectId) { server.open(projectId, cursor, it) }
        val took = now() - askedAt
        commit(connection) {
            val chat = knownChat(projectId) ?: ChatEntity(projectId, name = "", color = null)
            val changedMeanwhile = changedThere.drop(changesBefore).toSet()
            val (passedOver, taken) = answer.messages.partition { it.id in changedMeanwhile }
            if (answer.reset) {
                // Those from before the page go like the others, so that there's no gap between them and the page.
                val first = answer.messages.minOfOrNull { it.createdAt } ?: 0
                val staying = changedMeanwhile.mapNotNull { dao.getMessage(it) }.filter { it.createdAt >= first }
                dao.removeSentMessages(projectId, except = staying.map { it.id })
            }
            val oldest = if (answer.reset || chat.older == null) null else dao.getOldestMessage(projectId)
            taken.forEach { message ->
                // A change in one from before the phone's oldest comes with its page, if the person goes that far back.
                if (oldest == null || message.createdAt >= oldest.createdAt) keep(projectId, message)
            }
            answer.deleted.forEach { remove(it) }
            dao.saveChat(
                chat.copy(
                    unread = 0,
                    last = lastMessage(projectId),
                    // What was passed over may also be newer than what the phone has, if another device changed it too. So
                    // the next answer starts from the same place, unless this one was the chat's newest messages.
                    cursor = if (passedOver.isEmpty() || answer.reset) answer.cursor else cursor,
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

    override suspend fun refreshChats() = listing.withLock { orProblem { getChats() } }

    private suspend fun getChats() {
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
        var chat: ChatEntity? = null
        // Without the phone's database, the notification doesn't say which chat it is.
        attempt("count a message") {
            chat = database.withTransaction {
                val chat = knownChat(projectId) ?: return@withTransaction null
                isNews = sentAt == 0L || sentAt > chat.upToDateAt
                if (!isNews) return@withTransaction chat
                // All that the phone knows of it is when it was sent.
                val last = LastMessage(author = "", isMine = false, text = "", files = 0, at = maxOf(sentAt, chat.last?.at ?: 0))
                chat.copy(unread = chat.unread + 1, last = last).also { dao.saveChat(it) }
            }
        }
        if (isNews) notifications.show(projectId, chat?.name?.ifBlank { null }, chat?.unread ?: 1)
    }

    // Sending

    override fun observeBoxFiles(projectId: String): Flow<List<Attachment>> = boxes.observe(projectId)

    override suspend fun addFiles(projectId: String, uris: List<String>): List<String> {
        var refusals = emptyList<String>()
        finish { refusals = boxes.add(projectId, uris) }
        return refusals
    }

    override suspend fun removeFile(projectId: String, id: String) = finish { boxes.remove(projectId, id) }

    override suspend fun send(projectId: String, text: String) = finish {
        val words = text.trim()
        val added = boxes.take(projectId)
        if (words.isEmpty() && added.isEmpty()) return@finish
        database.withTransaction {
            val before = dao.getUnsent(projectId).mapNotNull { dao.getMessage(it) }.maxOfOrNull { it.createdAt } ?: 0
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
                    files = added.toJson(),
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

    override suspend fun sendWaiting(): Boolean {
        if (!knownState().isOn) return true
        var isDone = false
        attempt("send what waits") {
            isDone = coroutineScope { dao.getChatsToSend().map { async { sendWaiting(it) } }.awaitAll() }.all { it }
        }
        return isDone || !_state.value.isOn
    }

    private suspend fun sendWaiting(projectId: String): Boolean = sending.getOrPut(projectId) { Mutex() }.withLock {
        val unsent = dao.getUnsent(projectId)
        val held = unsent.indexOfFirst { deliver(it) != null }
        if (held < 0) return true
        // The messages of a chat keep their order, so one that can't go now holds the ones after it.
        database.withTransaction {
            unsent.drop(held).mapNotNull { dao.getMessage(it) }.filter { it.state == MessageState.SENDING }
                .forEach { dao.saveMessage(it.copy(state = MessageState.WAITING)) }
        }
        return false
    }

    /**
     * Sends a message with its files, or deletes it on AI Multi. Returns why
     * it has to wait, or null when there's nothing left to do.
     *
     * @param isRetry whether its files have just been lost once.
     */
    private suspend fun deliver(id: String, isRetry: Boolean = false): ChatProblem? {
        val connection = connection
        val projectId = dao.getMessage(id)?.projectId ?: return null
        try {
            if (!sendFiles(id, connection)) return null
            // Marked before it goes: from here on, AI Multi may have it.
            val message = database.withTransaction {
                dao.getMessage(id)?.takeIf { it.isUnsent }?.also { dao.saveMessage(it.copy(mayBeThere = true)) }
            } ?: return null
            if (message.state == MessageState.DELETED) {
                withToken(projectId) { server.delete(projectId, id, it) }
                commit(connection) { takeOver(projectId, id, null) }
            } else {
                // Someone who writes in an open chat has read it so far. Once a message had to wait, nobody knows.
                val hasRead = message.state == MessageState.SENDING && visit?.projectId == projectId
                val uploads = filesFromJson(message.files).mapNotNull { it.upload }
                val sent = withToken(projectId) { server.send(projectId, id, message.text, uploads, hasRead, it) }
                commit(connection) {
                    takeOver(projectId, id, sent)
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
                    takeOver(projectId, id, null)
                    keepLastMessage(projectId)
                }
                ChatProblem.FilesLost -> {
                    commit(connection) { changeFiles(id) { it.copy(upload = null) } }
                    return if (isRetry) problem else deliver(id, isRetry = true)
                }
                is ChatProblem.Refused -> commit(connection) { refuse(id, problem.message) }
                else -> return problem
            }
        }
        return null
    }

    /**
     * Sends the files of a message to where AI Multi keeps them, but for the
     * ones that are there already. Returns false when the person has taken the
     * message back meanwhile.
     */
    private suspend fun sendFiles(id: String, connection: Any): Boolean {
        while (true) {
            val message = dao.getMessage(id)?.takeIf { it.isUnsent && it.state != MessageState.DELETED } ?: return true
            val left = filesFromJson(message.files).filter { it.upload == null }
            if (left.isEmpty()) return true
            val here = withContext(io) { left.map { files.find(it.id) } }
            val lost = left.zip(here).find { (_, stored) -> stored == null }?.first
            if (lost != null) {
                val words = "“${lost.name}” isn’t on this phone any more, so this message can’t go."
                throw ChatException(ChatProblem.Refused(words), "A file of the message is gone")
            }
            val askedAt = now()
            val places = withToken(message.projectId) { server.places(message.projectId, left, it) }
            going.update { going -> going + left.associate { it.id to 0f } }
            try {
                for ((index, file) in left.withIndex()) {
                    // The links may not work any more, so the next ones need others.
                    if (now() - askedAt > LINKS_LAST_MS) break
                    if (!sendFile(id, file, checkNotNull(here[index]), places[index], connection)) return false
                    // Kept at once, so that it doesn't go twice.
                    commit(connection) { changeFiles(id) { if (it.id == file.id) it.copy(upload = places[index].uuid) else it } }
                }
            } finally {
                going.update { going -> going - left.map { it.id }.toSet() }
            }
        }
    }

    /** Sends a file of a message. Returns false when the person has taken the message back meanwhile, or has signed out. */
    private suspend fun sendFile(messageId: String, file: ChatFile, from: File, place: FileToSend, connection: Any): Boolean = try {
        withContext(io) {
            cloud.upload(place, from) { bytes ->
                ensureActive()
                if (messageId in takenBack || connection !== this@RoomProjectChats.connection) throw TakenBackException()
                going.update { it + (file.id to progress(bytes, file.size)) }
            }
        }
        true
    } catch (e: TakenBackException) {
        false
    } catch (e: IOException) {
        throw ChatException(ChatProblem.Unreachable, "A file didn't go", e)
    }

    private suspend fun changeFiles(messageId: String, change: (ChatFile) -> ChatFile) {
        val message = dao.getMessage(messageId) ?: return
        dao.saveMessage(message.copy(files = filesFromJson(message.files).map(change).toJson()))
    }

    private suspend fun refuse(id: String, why: String) {
        val message = dao.getMessage(id) ?: return
        if (message.state == MessageState.DELETED) {
            remove(id)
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
        val isThere = changeHere(messageId) { message ->
            takeBack(message)
            files.delete(filesFromJson(message.files).map { it.id })
        }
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

    /** Takes back a message that AI Multi hasn't confirmed, but not its files. If it may be there, it's still to be deleted. */
    private suspend fun takeBack(message: ChatMessageEntity) {
        takenBack += message.id
        if (message.mayBeThere && message.state != MessageState.REFUSED) {
            dao.saveMessage(message.copy(state = MessageState.DELETED, files = emptyList<ChatFile>().toJson()))
        } else {
            dao.removeMessage(message.id)
        }
    }

    /** Gives a message that AI Multi hasn't confirmed this [text]. If it may be there, another one takes its place. */
    private suspend fun rewrite(message: ChatMessageEntity, text: String) {
        // Its files may be on their way, and go on.
        if (!message.mayBeThere) return dao.saveMessage(message.copy(text = text, state = MessageState.SENDING, problem = null))
        takeBack(message)
        // If AI Multi has it, what was sent of its files is in it, so they go again. One that it refused took none.
        val files = filesFromJson(message.files)
        val left = if (message.state == MessageState.REFUSED) files else files.map { it.copy(upload = null) }
        dao.saveMessage(
            message.copy(
                id = newUuid(), text = text, files = left.toJson(), state = MessageState.SENDING, mayBeThere = false, problem = null,
            )
        )
    }

    /** Changes a message on AI Multi with [ask], which returns it as it is then, or null when it's gone. */
    private suspend fun changeThere(messageId: String, ask: suspend (projectId: String, token: String) -> ChatMessage?) {
        val connection = connection
        val projectId = dao.getMessage(messageId)?.projectId ?: return
        suspend fun take(message: ChatMessage?) = commit(connection) {
            takeOver(projectId, messageId, message)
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

    /** Does what can wait, or go without: [work] fails when the phone's database can't be read or written now (#1018). */
    private suspend fun attempt(what: String, work: suspend () -> Unit) {
        try {
            work()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Can't $what: ${e.javaClass.name}")
        }
    }

    /** Does what someone waits for: [work] throws a [ChatException] when the phone's database can't be read or written now, too. */
    private suspend fun <T> orProblem(work: suspend () -> T): T = try {
        work()
    } catch (e: CancellationException) {
        throw e
    } catch (e: ChatException) {
        throw e
    } catch (e: Exception) {
        throw ChatException(ChatProblem.Busy(message = null), "The phone's database doesn't work", e)
    }

    /** Makes [changes] with what AI Multi answered, unless the phone doesn't have the [connection] any more that it asked with. */
    private suspend fun commit(connection: Any, changes: suspend () -> Unit) = database.withTransaction {
        if (connection === this.connection) changes()
    }

    /**
     * Takes over a message that the phone has just sent, edited or deleted on AI Multi: [message] is how it is there now, or
     * null when it's gone. If it has left the phone meanwhile, as when it was deleted right after an edit, it stays away.
     */
    private suspend fun takeOver(projectId: String, id: String, message: ChatMessage?) {
        changedThere += id
        when {
            message == null -> remove(id)
            dao.getMessage(id) != null -> keep(projectId, message)
        }
    }

    /** Keeps a message as AI Multi has it, unless the person has deleted it here and AI Multi doesn't know yet. */
    private suspend fun keep(projectId: String, message: ChatMessage) {
        val before = dao.getMessage(message.id)
        if (before?.state == MessageState.DELETED) return
        if (before != null && before.state != MessageState.SENT) handOver(projectId, filesFromJson(before.files), message.files)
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

    /** The files that the phone has [sent] with a message become its copies of the ones that AI Multi has there now. */
    private fun handOver(projectId: String, sent: List<ChatFile>, there: List<ChatFile>) {
        val left = there.toMutableList()
        sent.forEach { file ->
            val same = left.find { it.name == file.name && it.size == file.size }
            if (same == null) return@forEach files.delete(listOf(file.id))
            left -= same
            files.move(projectId, file, same)
        }
    }

    /** Removes a message from the phone, with its files. */
    private suspend fun remove(messageId: String) {
        val message = dao.getMessage(messageId) ?: return
        dao.removeMessage(messageId)
        files.delete(filesFromJson(message.files).map { it.id })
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
    private suspend fun forget(projectId: String) {
        drafts.drop(chatDraftBox(projectId))
        boxes.forget(projectId)
        notifications.cancel(projectId)
        downloads.stop(projectId)
        withContext(io) { files.forget(projectId) }
    }

    /** Deletes the files of chats that have left the phone while nobody looked here, and those that no message or box has. */
    private suspend fun tidy() {
        // First the files, then the chats: one that opens meanwhile keeps its own.
        val withFiles = withContext(io) { files.chats() }
        val chats = dao.getChats().map { it.projectId }.toSet()
        (withFiles - chats).forEach { forget(it) }
        val unsent = dao.getUnsentFiles().flatMap(::filesFromJson).map { it.id }.toSet() + boxes.keptIds(chats)
        withContext(io) { files.keepUnsent(unsent) }
    }

    override suspend fun forgetAccount() = finish { forgetEverything() }

    private suspend fun forgetEverything() {
        connection = Any()
        outbox.cancel()
        downloads.stop()
        notifications.cancelAll()
        val chats = database.withTransaction {
            dao.getChats().also {
                dao.clearMessages()
                dao.clearChats()
            }
        }
        chats.forEach { forget(it.projectId) }
        withContext(io) { files.clear() }
    }

    // Opening files

    override suspend fun getFile(projectId: String, file: ChatFile) = downloads.get(projectId, file)

    override suspend fun onFileOpened(id: String) = withContext(io) { files.touch(id) }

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

    /** The person has taken a message back while its files were on their way. */
    private class TakenBackException : IOException()

    private companion object {
        const val TAG = "ProjectChats"

        /** How long after asking for it the phone starts to send a file: a link lasts 10 minutes. */
        const val LINKS_LAST_MS = 9 * 60 * 1000L

        /** AI Multi's own limit for the last message in the list. */
        const val PREVIEW_LENGTH = 160
        val BLANKS = Regex("\\s+")
    }
}

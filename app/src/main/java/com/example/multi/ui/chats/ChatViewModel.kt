package com.example.multi.ui.chats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.data.DraftStore
import com.example.multi.data.attachments.Attachment
import com.example.multi.data.attachments.FileState
import com.example.multi.data.chats.ChatAvailability
import com.example.multi.data.chats.ChatException
import com.example.multi.data.chats.ChatFile
import com.example.multi.data.chats.ChatFileStates
import com.example.multi.data.chats.ChatMessage
import com.example.multi.data.chats.ChatProblem
import com.example.multi.data.chats.ChatsState
import com.example.multi.data.chats.ProjectChat
import com.example.multi.data.chats.ProjectChats
import com.example.multi.data.chats.chatDraftBox
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.Reading
import com.example.multi.ui.attachments.refusalMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Immutable snapshot that a chat's page renders from, but for its box. */
data class ChatUiState(
    val chats: ChatsState = ChatsState(),
    val chat: ProjectChat? = null,
    /** The messages that the phone has, the oldest first, or null until it has looked. */
    val messages: List<ChatMessage>? = null,
    /** Whether the phone is asking AI Multi what's new. */
    val isLoading: Boolean = true,
    /** Why that didn't work, or null if it did. */
    val problem: ChatProblem? = null,
    /** When the messages were sent that were new as the chat opened. */
    val news: LongRange = LongRange.EMPTY,
    val isLoadingOlder: Boolean = false,
    /** Why the older messages didn't come, or null. */
    val olderProblem: ChatProblem? = null,
    /** What the phone has of the messages' files. */
    val files: ChatFileStates = ChatFileStates(),
    /** Something to say once. */
    val message: String? = null,
    /** Whether the phone couldn't read what it has of the chat. */
    val loadFailed: Boolean = false,
) {
    /** Whether the person can't open this chat any more. */
    val isGone: Boolean get() = problem == ChatProblem.Gone

    /** Whether the page has something to show, and not only that it's loading. */
    val isWhole: Boolean
        get() = when (chats.availability) {
            ChatAvailability.UNKNOWN -> false
            ChatAvailability.ON ->
                loadFailed || (messages != null && (messages.isNotEmpty() || problem != null || chat?.isOnPhone == true))
            else -> true
        }
}

/**
 * What's in a chat's box: a new message, or the new text of one that is there.
 * The new message waits while the person edits another one.
 *
 * @property files the new message's, some of which may still be on their way into the app.
 */
data class ChatBox(val newText: String = "", val edit: Edit? = null, val files: List<Attachment> = emptyList()) {

    /** @property hasFiles whether the message has files, so that its text can be left out. */
    data class Edit(val messageId: String, val text: String, val hasFiles: Boolean, val isSaving: Boolean = false)

    val text: String get() = edit?.text ?: newText

    val canSend: Boolean
        get() = if (edit == null) {
            (newText.isNotBlank() || files.isNotEmpty()) && files.all { it.state is FileState.Here }
        } else {
            !edit.isSaving && (edit.hasFiles || edit.text.isNotBlank())
        }
}

/**
 * The page of one project's chat (#858), which [ProjectChats] has. What's
 * typed in its box and isn't sent yet stays on the phone in [drafts], also
 * when the app closes.
 *
 * @param chats null in a build without AI Multi's address, which has no chats.
 */
class ChatViewModel(
    private val projectId: String,
    private val chats: ProjectChats?,
    private val drafts: DraftStore,
    private val reading: Reading = Reading(),
) : ViewModel() {

    private data class Page(
        val isLoadingOlder: Boolean = false,
        val olderProblem: ChatProblem? = null,
        /** The oldest message on the phone when it last asked for older ones. */
        val askedBefore: String? = null,
        val message: String? = null,
    )

    private val page = MutableStateFlow(Page())

    val uiState: StateFlow<ChatUiState> = if (chats == null) {
        MutableStateFlow(ChatUiState(ChatsState(ChatAvailability.NOT_CONNECTED)))
    } else {
        combine(
            chats.state,
            reading.of { combine(chats.observeChat(projectId), chats.observeMessages(projectId), ::Pair) },
            chats.shown,
            page,
        ) { state, read, shown, page ->
            val visit = shown?.takeIf { it.projectId == projectId }
            ChatUiState(
                chats = state,
                chat = read.getOrNull()?.first,
                messages = read.getOrNull()?.second,
                isLoading = visit?.isLoading ?: true,
                problem = visit?.problem,
                news = visit?.news ?: LongRange.EMPTY,
                isLoadingOlder = page.isLoadingOlder,
                olderProblem = page.olderProblem,
                message = page.message,
                loadFailed = read.isFailure,
            )
        }.combine(chats.observeFiles()) { state, files ->
            state.copy(files = files)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ChatUiState(chats.state.value))
    }

    private val draftBox = chatDraftBox(projectId)
    private val _box = MutableStateFlow(keptBox())

    /** Apart from [uiState], since typing can't wait for the phone's database. */
    val box: StateFlow<ChatBox> = _box.asStateFlow()

    init {
        if (chats != null) {
            viewModelScope.launch {
                combine(chats.state, chats.shown) { state, shown ->
                    (state.availability == ChatAvailability.NOT_CONNECTED && !state.isEnded) ||
                        (shown?.projectId == projectId && shown.problem == ChatProblem.Gone)
                }.collect { isOver -> if (isOver) changeBox { ChatBox() } }
            }
            viewModelScope.launch {
                chats.observeBoxFiles(projectId).collect { files -> _box.update { it.copy(files = files) } }
            }
        }
    }

    private fun keptBox(): ChatBox {
        val fields = drafts.draft(draftBox).orEmpty()
        return ChatBox(
            newText = fields[NEW_TEXT].orEmpty(),
            edit = fields[EDITED]?.let { ChatBox.Edit(it, fields[EDITED_TEXT].orEmpty(), hasFiles = HAS_FILES in fields) },
        )
    }

    /** Changes the box, and keeps on the phone what's in it. */
    private fun changeBox(change: (ChatBox) -> ChatBox) {
        _box.update(change)
        val box = _box.value
        drafts.keep(
            draftBox,
            buildMap {
                if (box.newText.isNotEmpty()) put(NEW_TEXT, box.newText)
                box.edit?.let { edit ->
                    put(EDITED, edit.messageId)
                    put(EDITED_TEXT, edit.text)
                    if (edit.hasFiles) put(HAS_FILES, true.toString())
                }
            },
        )
    }

    /** The page is on the screen, so what's new in the chat comes by itself. */
    fun show() {
        chats?.show(projectId)
    }

    fun hide() {
        chats?.hide(projectId)
    }

    /** Asks once more, after a problem. Reads what the phone has again too, if that couldn't be. */
    fun retry() {
        reading.again()
        chats?.retry()
    }

    /** Gets the messages before the oldest one here, once for each: the ones that came may not be on the page yet. */
    fun loadOlder() {
        val oldest = uiState.value.messages?.firstOrNull()?.id
        val now = page.value
        if (chats == null || now.isLoadingOlder || (now.askedBefore == oldest && now.olderProblem == null)) return
        page.update { it.copy(isLoadingOlder = true, olderProblem = null, askedBefore = oldest) }
        viewModelScope.launch {
            val problem = problemOf { chats.loadOlder(projectId) }
            page.update { it.copy(isLoadingOlder = false, olderProblem = problem) }
        }
    }

    fun type(text: String) = changeBox { box ->
        when {
            box.edit == null -> box.copy(newText = text)
            box.edit.isSaving -> box
            else -> box.copy(edit = box.edit.copy(text = text))
        }
    }

    /** Sends the new message, or saves the one that's being edited. */
    fun send() {
        val box = _box.value
        if (chats == null || !box.canSend) return
        if (box.edit != null) return save(chats, box.edit)
        changeBox { it.copy(newText = "") }
        viewModelScope.launch { chats.send(projectId, box.newText) }
    }

    private fun save(chats: ProjectChats, edit: ChatBox.Edit) {
        changeBox { it.copy(edit = edit.copy(isSaving = true)) }
        viewModelScope.launch {
            val problem = problemOf { chats.edit(edit.messageId, edit.text) }
            val isOver = problem == null || problem == ChatProblem.Deleted || problem == ChatProblem.Gone
            changeBox { box -> if (box.edit?.messageId == edit.messageId) box.copy(edit = edit.takeIf { !isOver }) else box }
            say(problem)
        }
    }

    /** Puts the files that the person picked in the box, by their [uris]. */
    fun addFiles(uris: List<String>) {
        if (chats == null || uris.isEmpty()) return
        viewModelScope.launch {
            val refusal = refusalMessage(chats.addFiles(projectId, uris)) ?: return@launch
            page.update { it.copy(message = refusal) }
        }
    }

    /** Takes a file out of the box. */
    fun removeFile(file: Attachment) {
        viewModelScope.launch { chats?.removeFile(projectId, file.uuid) }
    }

    /** Gets a file of a message to this phone, unless it's here. Returns whether it is then. */
    suspend fun getFile(file: ChatFile): Boolean = chats?.getFile(projectId, file) ?: false

    fun onFileOpened(file: Attachment) {
        viewModelScope.launch { chats?.onFileOpened(file.uuid) }
    }

    /** Puts a message of the person's in the box, to change its text. */
    fun edit(message: ChatMessage) =
        changeBox { it.copy(edit = ChatBox.Edit(message.id, message.text, hasFiles = message.files.isNotEmpty())) }

    /** Leaves the message as it is. */
    fun cancelEdit() = changeBox { it.copy(edit = null) }

    fun delete(message: ChatMessage) {
        if (chats == null) return
        changeBox { box -> if (box.edit?.messageId == message.id) box.copy(edit = null) else box }
        viewModelScope.launch { say(problemOf { chats.delete(message.id) }) }
    }

    fun sendAgain(message: ChatMessage) {
        viewModelScope.launch { chats?.sendAgain(message.id) }
    }

    private suspend fun problemOf(work: suspend () -> Unit): ChatProblem? = try {
        work()
        null
    } catch (e: ChatException) {
        e.problem
    }

    /** The page itself says that the chat is gone. */
    private fun say(problem: ChatProblem?) {
        if (problem != null && problem != ChatProblem.Gone) page.update { it.copy(message = problem.words()) }
    }

    fun consumeMessage() = page.update { it.copy(message = null) }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        // What the draft store keeps of the box.
        private const val NEW_TEXT = "text"
        private const val EDITED = "edited"
        private const val EDITED_TEXT = "editedText"
        private const val HAS_FILES = "hasFiles"

        /** Factory so the page can hand in what the [com.example.multi.di.ServiceLocator] provides. */
        fun factory(projectId: String, chats: ProjectChats?, drafts: DraftStore): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(ChatViewModel::class.java)) { "Unknown ViewModel class: ${modelClass.name}" }
                    return ChatViewModel(projectId, chats, drafts, ServiceLocator.reading) as T
                }
            }
    }
}

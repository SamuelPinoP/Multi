package com.example.multi.testutil

import com.example.multi.data.attachments.Attachment
import com.example.multi.data.chats.ChatAvailability
import com.example.multi.data.chats.ChatException
import com.example.multi.data.chats.ChatFile
import com.example.multi.data.chats.ChatFileStates
import com.example.multi.data.chats.ChatMessage
import com.example.multi.data.chats.ChatProblem
import com.example.multi.data.chats.ChatsState
import com.example.multi.data.chats.MessageState
import com.example.multi.data.chats.ProjectChat
import com.example.multi.data.chats.ProjectChats
import com.example.multi.data.chats.ShownChat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** [ProjectChats] that have what the test gives them, and note what they're asked. */
class FakeProjectChats : ProjectChats {

    override val state = MutableStateFlow(ChatsState(ChatAvailability.ON, canWrite = true))
    override val shown = MutableStateFlow<ShownChat?>(null)
    val chats = MutableStateFlow<List<ProjectChat>>(emptyList())
    val messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val projectsWithChat = MutableStateFlow<Set<String>>(emptySet())

    /** What the phone has of the messages' files, and what's in the boxes. */
    val files = MutableStateFlow(ChatFileStates(here = emptyMap()))
    val boxFiles = MutableStateFlow<List<Attachment>>(emptyList())

    /** Why the files that are added next aren't. */
    var refusals = emptyList<String>()

    val asked = mutableListOf<String>()

    /** What the next requests fail with. */
    var problem: ChatProblem? = null

    /** Holds the requests until it completes. */
    var gate: CompletableDeferred<Unit>? = null

    private suspend fun ask(what: String) {
        asked += what
        gate?.await()
        problem?.let { throw ChatException(it, "The test's problem") }
    }

    override fun observeChats() = chats
    override fun observeUnreadChats() = chats.map { chats -> chats.count { it.unread > 0 } }
    override fun observeProjectsWithChat() = projectsWithChat
    override fun observeChat(projectId: String) = chats.map { chats -> chats.find { it.projectId == projectId } }
    override fun observeMessages(projectId: String) = messages
    override fun observeFiles() = files
    override fun observeBoxFiles(projectId: String) = boxFiles

    override fun show(projectId: String) {
        asked += "show $projectId"
        shown.value = ShownChat(projectId)
    }

    override fun hide(projectId: String) {
        asked += "hide $projectId"
        shown.value = null
    }

    override fun retry() {
        asked += "retry"
    }

    override suspend fun send(projectId: String, text: String) {
        asked += "send $text"
        messages.update { it + ChatMessage("new-${it.size}", "", "", true, text, it.size.toLong(), state = MessageState.SENDING) }
    }

    override suspend fun addFiles(projectId: String, uris: List<String>): List<String> {
        asked += "add ${uris.joinToString()}"
        return refusals
    }

    override suspend fun removeFile(projectId: String, id: String) {
        asked += "remove $id"
        boxFiles.update { files -> files.filter { it.uuid != id } }
    }

    override suspend fun getFile(projectId: String, file: ChatFile): Boolean {
        ask("get ${file.id}")
        return file.id in files.value.here.orEmpty()
    }

    override suspend fun onFileOpened(id: String) {
        asked += "opened $id"
    }

    override suspend fun sendAgain(messageId: String) = ask("send $messageId again")

    override suspend fun sendWaiting(): Boolean {
        asked += "send waiting"
        gate?.await()
        return problem == null
    }

    override suspend fun onMessage(projectId: String, sentAt: Long) {
        asked += "message in $projectId at $sentAt"
    }

    override suspend fun refreshChats() = ask("chats")
    override suspend fun loadOlder(projectId: String) = ask("older")
    override suspend fun edit(messageId: String, text: String) = ask("edit $messageId to $text")
    override suspend fun delete(messageId: String) = ask("delete $messageId")
}

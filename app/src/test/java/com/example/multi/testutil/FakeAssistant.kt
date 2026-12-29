package com.example.multi.testutil

import com.example.multi.data.assistant.Assistant
import com.example.multi.data.assistant.AssistantException
import com.example.multi.data.assistant.AssistantProblem
import com.example.multi.data.assistant.AssistantState
import com.example.multi.data.assistant.Availability
import com.example.multi.data.assistant.Chat
import com.example.multi.data.assistant.ChatSummary
import com.example.multi.data.assistant.Notice
import com.example.multi.data.assistant.Proposal
import com.example.multi.data.assistant.Sent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** An [Assistant] that does what the test says, with no server. */
class FakeAssistant : Assistant {

    override val state = MutableStateFlow(AssistantState(Availability.ON, canWrite = true))

    /** What was asked of it, in order. */
    val asked = mutableListOf<String>()

    /** How a message goes. */
    var sent = Sent.ANSWERED

    /** Holds what is asked of it until it completes. */
    var gate: CompletableDeferred<Unit>? = null

    /** What a message leaves in [state] besides the answer: a problem, or the planner's answer, for one. */
    var leaves: (state: AssistantState, question: String, agreesTo: Notice?) -> AssistantState = { state, _, _ -> state }

    /** What the next things asked of AI Multi fail with, but for a message. */
    var problem: AssistantProblem? = null

    var chats = emptyList<ChatSummary>()

    override suspend fun send(question: String, agreesTo: Notice?): Sent {
        asked += if (agreesTo == null) "send: $question" else "agree to ${agreesTo.version}, send: $question"
        state.update { it.copy(isAnswering = true) }
        gate?.await()
        state.update { leaves(it.copy(isAnswering = false), question, agreesTo) }
        return sent
    }

    override fun dismissProblem() = state.update { it.copy(problem = null) }

    override fun startNewChat() {
        asked += "new chat"
        state.update { it.copy(chat = Chat()) }
    }

    override suspend fun forgetAccount() {
        asked += "forget the account"
    }

    override suspend fun chats(): List<ChatSummary> {
        answer("chats")
        return chats
    }

    override suspend fun open(chatId: String) {
        answer("open $chatId")
        state.update { it.copy(chat = Chat(chatId, chats.first { chat -> chat.id == chatId }.title)) }
    }

    override suspend fun rename(title: String) = answer("rename to $title")

    override suspend fun delete() = answer("delete")

    override suspend fun apply(proposal: Proposal, steps: List<Int>) = answer("apply $steps of ${proposal.id}")

    override suspend fun cancel(proposal: Proposal) = answer("cancel ${proposal.id}")

    private suspend fun answer(what: String) {
        asked += what
        gate?.await()
        problem?.let { throw AssistantException(it, "The test says so") }
    }
}

package com.example.multi

import com.example.multi.data.assistant.Assistant
import com.example.multi.data.assistant.AssistantState
import com.example.multi.data.assistant.Availability
import com.example.multi.data.assistant.ChatSummary
import com.example.multi.data.assistant.Notice
import com.example.multi.data.assistant.Proposal
import com.example.multi.data.assistant.Sent
import kotlinx.coroutines.flow.MutableStateFlow

/** An assistant that nobody asks anything, so that the app has the AI page with its box. */
internal class QuietAssistant : Assistant {
    override val state = MutableStateFlow(AssistantState(Availability.ON, canWrite = true))
    override suspend fun send(question: String, agreesTo: Notice?) = Sent.NOT_ANSWERED
    override fun dismissProblem() = Unit
    override fun startNewChat() = Unit
    override suspend fun forgetAccount() = Unit
    override suspend fun chats() = emptyList<ChatSummary>()
    override suspend fun open(chatId: String) = Unit
    override suspend fun rename(title: String) = Unit
    override suspend fun delete() = Unit
    override suspend fun apply(proposal: Proposal, steps: List<Int>) = Unit
    override suspend fun cancel(proposal: Proposal) = Unit
}

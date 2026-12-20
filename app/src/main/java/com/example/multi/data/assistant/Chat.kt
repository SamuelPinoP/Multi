package com.example.multi.data.assistant

/** What something that an answer used is, with AI Multi's name for it. */
enum class SourceKind(val key: String) {
    TASK("task"),
    EVENT("event"),
    PROJECT("project"),
    NOTE("note"),
    GOAL("goal"),
}

/** An item that an answer used or a change made. [id] is AI Multi's, which is the `uuid` of the phone's own copy. */
data class Source(val kind: SourceKind, val id: String, val title: String)

/**
 * The assistant's answer to one question, filled in as it arrives.
 *
 * @property steps what it looked at, in order, as it says it while it looks: "Checking your open tasks".
 * @property notice why AI Multi's planner answered instead of the AI, such as a limit, or null when the AI did.
 * @property proposal the changes it proposes, which only the person applies.
 * @property sources the items it used.
 * @property error what went wrong on the way, or null.
 * @property isDone whether it has all arrived.
 */
data class Answer(
    val steps: List<String> = emptyList(),
    val text: String = "",
    val notice: String? = null,
    val proposal: Proposal? = null,
    val sources: List<Source> = emptyList(),
    val error: String? = null,
    val isDone: Boolean = false,
) {
    /** Whether the AI answered, and not only the planner, and nothing went wrong. */
    val isFromAi: Boolean get() = isDone && notice == null && error == null

    /** The answer with one more [event] of it. */
    operator fun plus(event: ChatEvent): Answer = when (event) {
        is ChatEvent.Looking -> if (event.step in steps) this else copy(steps = steps + event.step)
        is ChatEvent.Used -> copy(sources = (sources + event.sources).distinctBy { it.kind to it.id })
        is ChatEvent.Words -> copy(text = text + event.text)
        // What the AI had said so far makes way for the planner's answer.
        is ChatEvent.PlannerAnswers -> copy(notice = event.why, text = "", sources = emptyList())
        is ChatEvent.Proposed -> copy(proposal = event.proposal)
        is ChatEvent.WentWrong -> copy(error = event.message)
        is ChatEvent.Done -> copy(isDone = true)
    }
}

/** A question and its answer. */
data class Turn(val question: String, val answer: Answer = Answer())

/** A chat with the assistant. A new one has no [id] and no [title] until AI Multi has its first answer. */
data class Chat(val id: String? = null, val title: String? = null, val turns: List<Turn> = emptyList()) {

    /** The chat without a last question that got no whole answer: AI Multi doesn't have it. */
    fun withoutFailure(): Chat = if (turns.lastOrNull()?.answer?.error == null) this else copy(turns = turns.dropLast(1))

    /** The chat with [change] made to its last answer. */
    fun changeLast(change: (Answer) -> Answer): Chat {
        val last = turns.lastOrNull() ?: return this
        return copy(turns = turns.dropLast(1) + last.copy(answer = change(last.answer)))
    }

    /** The chat with [proposal] as it is now, in the answer that made it. */
    fun withProposal(proposal: Proposal): Chat = copy(
        turns = turns.map { turn ->
            if (turn.answer.proposal?.id == proposal.id) turn.copy(answer = turn.answer.copy(proposal = proposal)) else turn
        },
    )
}

/** One of the person's chats in their list. [updatedAt] is when its last answer was saved. */
data class ChatSummary(val id: String, val title: String, val updatedAt: Long)

/** One piece of an answer, in the order in which they arrive. */
sealed interface ChatEvent {

    /** The assistant looks something up. */
    data class Looking(val step: String) : ChatEvent

    /** What it found and used. */
    data class Used(val sources: List<Source>) : ChatEvent

    /** More of the answer's text. */
    data class Words(val text: String) : ChatEvent

    /** AI Multi's planner answers instead of the AI, and why. */
    data class PlannerAnswers(val why: String) : ChatEvent

    data class Proposed(val proposal: Proposal) : ChatEvent

    /** Something failed on AI Multi. */
    data class WentWrong(val message: String) : ChatEvent

    /** The last one, with the chat that AI Multi saved the question and answer in, or null if it didn't. */
    data class Done(val chat: ChatSummary?) : ChatEvent
}

/** What AI Multi asks the person to agree to before their first question, in its own words. */
data class Notice(val version: String, val title: String, val paragraphs: List<String>, val privacyUrl: String?)

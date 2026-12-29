package com.example.multi.data.assistant

import com.example.multi.data.DraftStore
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.AiMultiAccount
import com.example.multi.data.account.AuthProblem
import com.example.multi.data.account.AuthServerException
import com.example.multi.data.sync.AiMultiSync
import com.example.multi.data.sync.SyncProblem
import com.example.multi.util.toDayOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * How many messages this phone sends to the assistant in a day. It's less than
 * AI Multi's own limit, which is about 20, since each one costs AI Multi some of
 * its free plan on Vercel.
 */
const val MESSAGES_A_DAY = 15

/** Whether there is an assistant to write to. */
enum class Availability {
    /** The app has just started, and doesn't know yet whether it's connected. */
    UNKNOWN,

    /** The phone isn't connected to AI Multi. */
    NOT_CONNECTED,

    /** It's connected, to an AI Multi that has no assistant for the app. */
    MISSING,
    ON,
}

/**
 * The chat with AI Multi's assistant.
 *
 * @property canWrite whether the app may change things on AI Multi, so whether a proposal can be applied.
 * @property isAnswering whether the last question waits for its answer, or for the rest of it.
 * @property problem why the last message got no answer. The person still has its text.
 * @property decision the proposal that is being applied or cancelled, or that couldn't be.
 * @property sentOn the day of the last message, and [sent] how many it had.
 */
data class AssistantState(
    val availability: Availability = Availability.UNKNOWN,
    val canWrite: Boolean = false,
    val chat: Chat = Chat(),
    val isAnswering: Boolean = false,
    val problem: AssistantProblem? = null,
    val decision: Decision? = null,
    private val sentOn: LocalDate? = null,
    private val sent: Int = 0,
) {
    val isOn: Boolean get() = availability == Availability.ON

    /** How many messages the phone may still send [today]. */
    fun left(today: LocalDate): Int = if (sentOn == today) (MESSAGES_A_DAY - sent).coerceAtLeast(0) else MESSAGES_A_DAY

    internal fun sentOneMore(today: LocalDate) = copy(sentOn = today, sent = MESSAGES_A_DAY - left(today) + 1)
}

/** What the person decided about a proposal, while AI Multi does it, or the [problem] that it had with it. */
data class Decision(val proposalId: String, val isApplying: Boolean, val problem: AssistantProblem? = null) {
    val isRunning: Boolean get() = problem == null
}

/** How a message went. */
enum class Sent {
    /** The AI answered it. */
    ANSWERED,

    /** It didn't, or not all of it, so the person keeps the text. [AssistantState] says why. */
    NOT_ANSWERED,

    /** There is no assistant, so the phone does what it can with the text by itself (#759). */
    NO_ASSISTANT,
}

/**
 * The person's chat with AI Multi's assistant (#766), one for the whole app:
 * the AI bar and the AI page show the same one. Nothing goes to AI Multi
 * unless the person asks for it with a tap.
 */
interface Assistant {

    val state: StateFlow<AssistantState>

    /**
     * Sends [question], and returns once its answer is over. One at a time.
     *
     * @param agreesTo what AI Multi asks before the first question, when the person has just agreed to it.
     */
    suspend fun send(question: String, agreesTo: Notice? = null): Sent

    /** The person has seen why their message got no answer. */
    fun dismissProblem()

    /** Leaves the open chat for a new one, and stops an answer that is on its way. */
    fun startNewChat()

    /** The account's chat leaves the phone: the person logs out, or another account signs in (#909). AI Multi keeps it. */
    suspend fun forgetAccount()

    // These throw an AssistantException when they don't work.

    /** The person's chats, the latest first. */
    suspend fun chats(): List<ChatSummary>

    /** Opens one of the person's chats. */
    suspend fun open(chatId: String)

    /** Gives the open chat another name. */
    suspend fun rename(title: String)

    /** Deletes the open chat for good. */
    suspend fun delete()

    // These don't: AssistantState.decision says what went wrong.

    /** Applies these [steps] of [proposal] on AI Multi, from where they reach the phone with a sync. */
    suspend fun apply(proposal: Proposal, steps: List<Int>)

    suspend fun cancel(proposal: Proposal)
}

/**
 * [Assistant] of the AI Multi that the phone is connected to.
 *
 * The chats are on AI Multi. The phone only keeps the open one, in [store], so
 * that it's still there when Android closes the app, without asking AI Multi.
 * It goes when the person logs out, but not when AI Multi ends the connection
 * (#909).
 *
 * @param scope outlives the screens, for the sync after a change.
 * @param now the time and the time zone, fixed in tests.
 */
class AiMultiAssistant(
    private val account: AiMultiAccount,
    private val server: AssistantServer,
    private val sync: AiMultiSync,
    private val store: DraftStore,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> ZonedDateTime = ZonedDateTime::now,
) : Assistant {

    private val _state = MutableStateFlow(AssistantState())
    override val state: StateFlow<AssistantState> = _state

    private var answering: Deferred<Sent>? = null

    init {
        scope.launch {
            account.status.collect { status ->
                when (status) {
                    null -> Unit
                    is AccountStatus.Connected -> {
                        val state = if (_state.value.isOn) _state.value else kept()
                        _state.value = state.copy(availability = Availability.ON, canWrite = status.canWrite)
                    }
                    AccountStatus.SignedOut -> {
                        startNewChat()
                        _state.update { it.copy(availability = Availability.NOT_CONNECTED) }
                    }
                    AccountStatus.Disconnected -> {
                        stopAnswering()
                        // The chat waits in [store] for the person to be back.
                        _state.value = AssistantState(Availability.NOT_CONNECTED)
                    }
                }
            }
        }
    }

    /** The chat and today's messages as the phone kept them. */
    private suspend fun kept(): AssistantState = withContext(io) {
        val today = store.draft(TODAY)
        val state = AssistantState(sentOn = today?.get(DAY)?.toDayOrNull(), sent = today?.get(SENT)?.toIntOrNull() ?: 0)
        try {
            store.draft(CHAT)?.get(JSON)?.let { state.copy(chat = JSONObject(it).toChat()) } ?: state
        } catch (e: JSONException) {
            state
        }
    }

    override suspend fun send(question: String, agreesTo: Notice?): Sent {
        if (answering?.isActive == true) return Sent.NOT_ANSWERED
        if (!_state.value.isOn) return Sent.NO_ASSISTANT
        val before = _state.value.chat.withoutFailure()
        val sending = scope.async { ask(question, before, agreesTo) }
        answering = sending
        return try {
            sending.await()
        } catch (e: CancellationException) {
            sending.cancel()
            // The screen that asked is gone. The person still has the text, so the question goes too.
            if (answering === sending) _state.update { it.copy(chat = before, isAnswering = false) }
            currentCoroutineContext().ensureActive()
            // It was the person, who went to another chat.
            Sent.NOT_ANSWERED
        }
    }

    private suspend fun ask(question: String, before: Chat, agreesTo: Notice?): Sent {
        val now = now()
        val today = now.toLocalDate()
        if (_state.value.left(today) == 0) {
            _state.update { it.copy(chat = before, problem = AssistantProblem.UsedUp) }
            return Sent.NOT_ANSWERED
        }
        _state.update { it.copy(chat = before.copy(turns = before.turns + Turn(question)), isAnswering = true, problem = null) }
        var isTaken = false
        try {
            if (agreesTo != null) withToken { server.agree(agreesTo.version, it) }
            // The assistant reads what AI Multi has, so it has to have what the person has just written here.
            if (sync.sendChanges() == SyncProblem.Unreachable) {
                throw AssistantException(AssistantProblem.Unreachable, "The sync before it got no answer")
            }
            withToken { token ->
                server.ask(question, before.id, now.zone.id, token) { event ->
                    if (!isTaken) {
                        isTaken = true
                        countMessage(today)
                    }
                    take(event)
                }
            }
        } catch (e: AssistantException) {
            if (!isTaken) return fail(before, e.problem)
        }
        if (!lastAnswer().isDone) change { it.copy(error = CUT_SHORT, isDone = true) }
        val answer = lastAnswer()
        _state.update { it.copy(isAnswering = false) }
        keepChat()
        return if (answer.isFromAi) Sent.ANSWERED else Sent.NOT_ANSWERED
    }

    private fun fail(before: Chat, problem: AssistantProblem): Sent {
        _state.update { it.copy(chat = before, isAnswering = false) }
        if (problem == AssistantProblem.Missing) {
            // Unless the phone isn't even connected any more, which it knows by itself.
            _state.update { if (it.isOn) it.copy(availability = Availability.MISSING) else it }
            return Sent.NO_ASSISTANT
        }
        _state.update { it.copy(problem = problem) }
        return Sent.NOT_ANSWERED
    }

    private fun take(event: ChatEvent) {
        change { it + event }
        if (event is ChatEvent.Done && event.chat != null) {
            _state.update { it.copy(chat = it.chat.copy(id = event.chat.id, title = event.chat.title)) }
        }
    }

    private fun lastAnswer(): Answer = _state.value.chat.turns.last().answer

    /** Changes the last answer. */
    private fun change(change: (Answer) -> Answer) = _state.update { it.copy(chat = it.chat.changeLast(change)) }

    private fun countMessage(today: LocalDate) {
        _state.update { it.sentOneMore(today) }
        val sent = MESSAGES_A_DAY - _state.value.left(today)
        store.keep(TODAY, mapOf(DAY to today.toString(), SENT to sent.toString()))
    }

    override fun startNewChat() = show(Chat())

    override suspend fun forgetAccount() = scope.async { startNewChat() }.await()

    private fun stopAnswering() {
        answering?.cancel()
        answering = null
    }

    /** Shows [chat] in place of the open one, and stops an answer in that. */
    private fun show(chat: Chat) {
        stopAnswering()
        _state.update { it.copy(chat = chat, isAnswering = false, problem = null, decision = null) }
        if (chat == Chat()) store.drop(CHAT)
    }

    override fun dismissProblem() = _state.update { it.copy(problem = null) }

    override suspend fun chats(): List<ChatSummary> = withToken { server.chats(it) }

    override suspend fun open(chatId: String) {
        show(withToken { server.chat(chatId, it) })
        keepChat()
    }

    override suspend fun rename(title: String) {
        val id = _state.value.chat.id ?: return
        withToken { server.rename(id, title, it) }
        _state.update { if (it.chat.id == id) it.copy(chat = it.chat.copy(title = title)) else it }
        keepChat()
    }

    override suspend fun delete() {
        val id = _state.value.chat.id ?: return
        try {
            withToken { server.delete(id, it) }
        } catch (e: AssistantException) {
            // Deleted on the web already.
            if (e.problem != AssistantProblem.Gone) throw e
        }
        if (_state.value.chat.id == id) startNewChat()
    }

    override suspend fun apply(proposal: Proposal, steps: List<Int>) = decide(Decision(proposal.id, isApplying = true)) { token ->
        server.apply(proposal.id, steps, token).also {
            // What changed there comes to the phone right away, also when the screen is gone by then.
            if (it.state == ProposalState.APPLIED) scope.launch { sync.sync() }
        }
    }

    override suspend fun cancel(proposal: Proposal) =
        decide(Decision(proposal.id, isApplying = false)) { token -> server.cancel(proposal.id, token) }

    private suspend fun decide(decision: Decision, ask: suspend (token: String) -> Proposal) {
        if (_state.value.decision?.isRunning == true) return
        _state.update { it.copy(decision = decision) }
        var after: Decision? = null
        try {
            val proposal = withToken(ask)
            _state.update { it.copy(chat = it.chat.withProposal(proposal)) }
        } catch (e: AssistantException) {
            after = decision.copy(problem = e.problem)
        } finally {
            _state.update { if (it.decision == decision) it.copy(decision = after) else it }
        }
        keepChat()
    }

    /** Keeps the open chat as it is now, without an answer that isn't whole. */
    private suspend fun keepChat() {
        val chat = _state.value.chat
        if (chat.turns.isNotEmpty()) withContext(io) { store.keep(CHAT, mapOf(JSON to chat.toJson().toString())) }
    }

    /** Runs [ask] with the access token, and once more with a new one if AI Multi doesn't take it. */
    private suspend fun <T> withToken(ask: suspend (token: String) -> T): T {
        val token = token()
        return try {
            ask(token)
        } catch (e: AssistantException) {
            if (e.problem != AssistantProblem.Unauthorized) throw e
            ask(token(rejected = token))
        }
    }

    private suspend fun token(rejected: String? = null): String = try {
        account.accessToken(rejected)
    } catch (e: AuthServerException) {
        val problem = if (e.problem == AuthProblem.Unreachable) AssistantProblem.Unreachable else AssistantProblem.Failed
        throw AssistantException(problem, "No access token", e)
    } ?: throw AssistantException(AssistantProblem.Missing, "The phone isn't connected")

    internal companion object {
        const val CUT_SHORT = "The answer stopped partway. Try again."

        const val CHAT = "chat"
        private const val JSON = "json"
        const val TODAY = "today"
        private const val DAY = "day"
        private const val SENT = "sent"
    }
}

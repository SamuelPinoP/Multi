package com.example.multi.data.assistant

import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.AuthProblem
import com.example.multi.data.sync.SyncProblem
import com.example.multi.testutil.FakeAiMultiAccount
import com.example.multi.testutil.FakeAiMultiSync
import com.example.multi.testutil.FakeAssistantServer
import com.example.multi.testutil.FakeDraftStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The chat with AI Multi's assistant (#766), over real HTTP, with an assistant that says what each test wants. */
@RunWith(RobolectricTestRunner::class)
class AiMultiAssistantTest {

    private val server = FakeAssistantServer()
    private val account = FakeAiMultiAccount().apply { status.value = AccountStatus.Connected(canWrite = true) }
    private val sync = FakeAiMultiSync()
    private val store = FakeDraftStore()
    private var now = ZonedDateTime.of(2026, 12, 19, 9, 0, 0, 0, ZoneId.of("America/New_York"))

    /** One thread for all of it, as the app's main thread is. */
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + main)

    @After
    fun tearDown() {
        scope.cancel()
        main.close()
        server.close()
    }

    /** The assistant as the app makes it, with what the phone kept: also when the app starts again. */
    private suspend fun assistant(): AiMultiAssistant {
        val assistant = AiMultiAssistant(account, AssistantServer(server.origin), sync, store, scope) { now }
        withTimeout(WAIT_MS) { assistant.state.first { it.availability != Availability.UNKNOWN } }
        return assistant
    }

    private fun test(block: suspend CoroutineScope.(AiMultiAssistant) -> Unit) = runBlocking(main) { block(assistant()) }

    private val Assistant.chat: Chat get() = state.value.chat
    private val Assistant.answer: Answer get() = chat.turns.last().answer
    private val Assistant.left: Int get() = state.value.left(now.toLocalDate())

    private val buyMilk = """{"kind":"create_task","ref":"new-1","title":"Buy milk","description":null,"dueDate":"2026-12-20",""" +
        """"priority":"HIGH","project":null,"parent":null}"""
    private val callMom = """{"kind":"create_task","ref":"new-2","title":"Call Mom","description":null,"dueDate":null,""" +
        """"priority":"NONE","project":null,"parent":null}"""

    @Test
    fun aQuestion_getsItsAnswer_withWhatItLookedAt_andWhatItUsed() = test { assistant ->
        server.says = {
            listOf(
                server.looks("Checking your open tasks"),
                server.looks("Checking your open tasks"),
                server.used(Triple("task", "t1", "Pay the rent"), Triple("robot", "r1", "Something new")),
                server.words("**1 task** is "),
                server.words("overdue."),
            )
        }

        assertEquals(Sent.ANSWERED, assistant.send("What's overdue?"))

        val (question, answer) = assistant.chat.turns.single()
        assertEquals("What's overdue?", question)
        assertEquals("**1 task** is overdue.", answer.text)
        assertEquals(listOf("Checking your open tasks"), answer.steps)
        assertEquals(listOf(Source(SourceKind.TASK, "t1", "Pay the rent")), answer.sources)
        assertTrue(answer.isFromAi)
        assertFalse(assistant.state.value.isAnswering)
        val sent = server.questions.single()
        assertEquals("What's overdue?" to "America/New_York", sent.getString("message") to sent.getString("timeZone"))
        assertFalse("The first question starts a chat", sent.has("chatId"))
    }

    @Test
    fun theNextQuestion_goesInTheSameChat_untilANewOneStarts() = test { assistant ->
        assistant.send("What's overdue?")
        assistant.send("And tomorrow?")
        assertEquals("chat-1" to "What's overdue?", assistant.chat.id to assistant.chat.title)
        assertEquals("chat-1", server.questions.last().getString("chatId"))

        assistant.startNewChat()
        assertEquals(Chat(), assistant.chat)
        assistant.send("Plan my day")

        assertFalse(server.questions.last().has("chatId"))
        assertEquals(listOf("Plan my day", "What's overdue?"), server.titles)
    }

    @Test
    fun anAnswer_showsAsItArrives() = test { assistant ->
        server.says = { listOf(server.words("First."), server.words(" Second.")) }
        val halfway = CountDownLatch(1)
        var lines = 0
        server.betweenLines = { if (++lines == 2) halfway.await(WAIT_MS, TimeUnit.MILLISECONDS) else true }

        val sending = async { assistant.send("Go on") }
        withTimeout(WAIT_MS) { assistant.state.first { it.chat.turns.lastOrNull()?.answer?.text == "First." } }

        assertTrue(assistant.state.value.isAnswering)
        assertEquals("One question at a time", Sent.NOT_ANSWERED, assistant.send("Another one"))
        halfway.countDown()
        assertEquals(Sent.ANSWERED, sending.await())
        assertEquals("First. Second.", assistant.answer.text)
        assertEquals(1, server.questions.size)
    }

    /** The assistant reads what AI Multi has, so what was just written on the phone goes there first. */
    @Test
    fun whatChangedOnThePhone_goesToAiMultiBeforeTheQuestion() = test { assistant ->
        server.whileAnswering = { assertEquals(listOf("send changes"), sync.asked) }

        assertEquals(Sent.ANSWERED, assistant.send("What's due today?"))
    }

    @Test
    fun withoutAConnection_nothingIsLost_andItSaysWhy() = test { assistant ->
        assistant.send("What's overdue?")
        sync.problem = SyncProblem.Unreachable

        assertEquals(Sent.NOT_ANSWERED, assistant.send("And tomorrow?"))

        assertEquals(AssistantProblem.Unreachable, assistant.state.value.problem)
        assertEquals("The person still has the text", listOf("What's overdue?"), assistant.chat.turns.map { it.question })
        assertEquals("It isn't tried twice", 1, server.questions.size)
        sync.problem = null
        server.losesNextAnswer = true
        assertEquals(Sent.NOT_ANSWERED, assistant.send("And tomorrow?"))
        assertEquals(AssistantProblem.Unreachable, assistant.state.value.problem)
        assertEquals("Nothing is sent again by itself", 2, server.questions.size)
        assertEquals("Only an answered one counts", MESSAGES_A_DAY - 1, assistant.left)

        assertEquals(Sent.ANSWERED, assistant.send("And tomorrow?"))
        assertNull(assistant.state.value.problem)
    }

    @Test
    fun anAnswerThatStopsPartway_saysSo_andTheNextTryTakesItsPlace() = test { assistant ->
        server.says = { listOf(server.words("One"), server.words(" two")) }
        server.finishes = false
        assertEquals(Sent.NOT_ANSWERED, assistant.send("Count"))
        assertEquals("One two" to AiMultiAssistant.CUT_SHORT, assistant.answer.text to assistant.answer.error)

        var lines = 0
        server.finishes = true
        server.betweenLines = { ++lines < 2 }
        assertEquals(Sent.NOT_ANSWERED, assistant.send("Count"))
        assertEquals("One" to AiMultiAssistant.CUT_SHORT, assistant.answer.text to assistant.answer.error)

        server.betweenLines = { true }
        assertEquals(Sent.ANSWERED, assistant.send("Count"))
        assertEquals("One two" to null, assistant.answer.text to assistant.answer.error)
        assertEquals(1, assistant.chat.turns.size)
    }

    @Test
    fun whenThePlannerAnswers_theTextStays_andItSaysWhy() = test { assistant ->
        server.planner = "You've asked your 40 questions for today."

        assertEquals(Sent.NOT_ANSWERED, assistant.send("Create a task to buy milk"))

        assertEquals("You've asked your 40 questions for today.", assistant.answer.notice)
        assertEquals("You asked: Create a task to buy milk", assistant.answer.text)
        assertNull(assistant.answer.error)
    }

    /** The AI can give up halfway: what it said so far makes way for the planner's answer. */
    @Test
    fun whenThePlannerTakesOver_itsAnswerReplacesTheAis() = test { assistant ->
        server.says = {
            listOf(
                server.words("You have"),
                server.words("x").put("type", "notice").put("message", "The AI is busy."),
                server.words("3 tasks are due today."),
            )
        }

        assertEquals(Sent.NOT_ANSWERED, assistant.send("What's due?"))

        assertEquals("The AI is busy." to "3 tasks are due today.", assistant.answer.notice to assistant.answer.text)
    }

    @Test
    fun beforeTheFirstQuestion_thePersonAgrees_toWhatAiMultiAsks() = test { assistant ->
        server.asksFor = "2026-11-16"

        assertEquals(Sent.NOT_ANSWERED, assistant.send("What's overdue?"))

        val notice = (assistant.state.value.problem as AssistantProblem.NeedsYes).notice
        assertEquals("Before your first question" to listOf("Your question goes to the AI."), notice.title to notice.paragraphs)
        assertTrue(assistant.chat.turns.isEmpty())

        // It changed since the person saw it, so they're asked again.
        server.asksFor = "2026-12-20"
        assertEquals(Sent.NOT_ANSWERED, assistant.send("What's overdue?", agreesTo = notice))
        val newer = (assistant.state.value.problem as AssistantProblem.NeedsYes).notice
        assertEquals("2026-12-20", newer.version)

        assertEquals(Sent.ANSWERED, assistant.send("What's overdue?", agreesTo = newer))
        assertNull(assistant.state.value.problem)
    }

    @Test
    fun aDayHasSoManyMessages_alsoWhenTheAppStartsAgain() = test { first ->
        repeat(MESSAGES_A_DAY - 1) { assertEquals(Sent.ANSWERED, first.send("Question $it")) }
        assertEquals(1, first.left)
        val again = assistant()
        assertEquals(1, again.left)
        assertEquals(Sent.ANSWERED, again.send("The last one"))

        assertEquals(Sent.NOT_ANSWERED, again.send("One too many"))

        assertEquals(AssistantProblem.UsedUp to 0, again.state.value.problem to again.left)
        assertEquals("AI Multi isn't even asked", MESSAGES_A_DAY, server.questions.size)
        now = now.plusDays(1)
        assertEquals(MESSAGES_A_DAY, again.left)
        assertEquals(Sent.ANSWERED, again.send("The next day"))
        assertEquals(MESSAGES_A_DAY - 1, again.left)
    }

    @Test
    fun anAiMultiWithoutAnAssistant_isAskedOnce() = test { assistant ->
        server.isOn = false

        assertEquals(Sent.NO_ASSISTANT, assistant.send("Buy milk"))
        assertEquals(Sent.NO_ASSISTANT, assistant.send("Buy milk"))

        assertEquals(Availability.MISSING, assistant.state.value.availability)
        assertNull(assistant.state.value.problem)
        assertTrue(assistant.chat.turns.isEmpty())
        assertEquals(1, server.requests.size)
    }

    @Test
    fun anAccessTokenThatStopsWorking_isRenewedOnce() = test { assistant ->
        server.token = "token-2"
        account.nextAccessToken = "token-2"
        assertEquals(Sent.ANSWERED, assistant.send("What's overdue?"))
        assertEquals(2, server.questions.size)

        server.token = "token-3"
        assertEquals(Sent.NOT_ANSWERED, assistant.send("And tomorrow?"))
        assertEquals(AssistantProblem.Unauthorized, assistant.state.value.problem)
        assertEquals(4, server.questions.size)

        account.problem = AuthProblem.Unreachable
        assertEquals(Sent.NOT_ANSWERED, assistant.send("And tomorrow?"))
        assertEquals(AssistantProblem.Unreachable, assistant.state.value.problem)
    }

    @Test
    fun whatThePersonPicks_isApplied_andThePhoneSyncs() = test { assistant ->
        server.says = { listOf(server.words("Here they are."), server.proposes("p1", buyMilk, callMom)) }
        assistant.send("Add milk and Mom")
        val proposal = checkNotNull(assistant.answer.proposal)
        assertEquals(ProposalState.PENDING to listOf("Buy milk", "Call Mom"), proposal.state to proposal.steps.map { (it as ProposalStep.NewTask).title })
        assertNull("Nothing is applied before the person says so", server.applied("p1")?.optString(0)?.ifEmpty { null })

        assistant.apply(proposal, listOf(1))

        assertEquals("[1]", server.applied("p1").toString())
        val applied = checkNotNull(assistant.answer.proposal)
        assertEquals(ProposalState.APPLIED to listOf(1), applied.state to applied.applied)
        assertNull(assistant.state.value.decision)
        // Apply starts the sync on the app's scope, which runs on this thread once it's free. Saving the chat
        // usually gives it that moment, but not when the save is done before this thread pauses.
        withTimeout(WAIT_MS) { while ("sync" !in sync.asked) yield() }
        assertEquals(listOf("send changes", "sync"), sync.asked)
        assertEquals("It's kept as it is now", applied, assistant().chat.turns.last().answer.proposal)
    }

    @Test
    fun cancelledChanges_changeNothing_andDontSync() = test { assistant ->
        server.says = { listOf(server.proposes("p1", buyMilk)) }
        assistant.send("Add milk")

        assistant.cancel(checkNotNull(assistant.answer.proposal))

        assertEquals(ProposalState.CANCELLED, assistant.answer.proposal?.state)
        assertEquals(listOf("send changes"), sync.asked)
    }

    /** The answer to Apply got lost, or the person applied it on the web: the card shows what became of it. */
    @Test
    fun changesThatAreSettledAlready_showWhatBecameOfThem() = test { assistant ->
        server.says = { listOf(server.proposes("p1", buyMilk)) }
        assistant.send("Add milk")
        val proposal = checkNotNull(assistant.answer.proposal)
        server.losesNextAnswer = true

        assistant.apply(proposal, listOf(0))
        assertEquals(AssistantProblem.Unreachable, assistant.state.value.decision?.problem)
        assertEquals(ProposalState.PENDING, assistant.answer.proposal?.state)

        assistant.apply(proposal, listOf(0))
        assertNull(assistant.state.value.decision)
        assertEquals(ProposalState.APPLIED, assistant.answer.proposal?.state)
        assertEquals("[0]", server.applied("p1").toString())
    }

    @Test
    fun changesThatExpired_sayIt() = test { assistant ->
        server.says = { listOf(server.proposes("p1", buyMilk)) }
        assistant.send("Add milk")
        server.settle("p1", "expired")

        assistant.apply(checkNotNull(assistant.answer.proposal), listOf(0))

        assertEquals(ProposalState.EXPIRED, assistant.answer.proposal?.state)
    }

    @Test
    fun theOpenChat_isThereWhenTheAppStartsAgain_withoutAskingAiMulti() = test { assistant ->
        server.says = { listOf(server.used(Triple("note", "n1", "Groceries")), server.words("Here."), server.proposes("p1", buyMilk)) }
        assistant.send("Add milk")
        server.planner = "The AI is busy."
        server.says = { listOf(server.words("Nothing is overdue.")) }
        assistant.send("What's overdue?")
        server.finishes = false
        assistant.send("This one fails")
        val asked = server.requests.size

        val again = assistant()

        assertEquals(listOf("Add milk", "What's overdue?"), again.chat.turns.map { it.question })
        assertEquals(assistant.chat.id to assistant.chat.title, again.chat.id to again.chat.title)
        val (first, second) = again.chat.turns.map { it.answer }
        assertEquals(assistant.chat.turns.first().answer, first)
        assertTrue(second.isDone && second.notice != null)
        assertEquals(asked, server.requests.size)
    }

    @Test
    fun signingOut_takesTheChatOffThePhone() = test { assistant ->
        assistant.send("What's overdue?")

        account.status.value = AccountStatus.SignedOut
        withTimeout(WAIT_MS) { assistant.state.first { !it.isOn } }

        assertEquals(Availability.NOT_CONNECTED to Chat(), assistant.state.value.availability to assistant.chat)
        assertNull(store.draft(AiMultiAssistant.CHAT))
        assertEquals(Sent.NO_ASSISTANT, assistant.send("Buy milk"))
        assertEquals(1, server.questions.size)
        account.status.value = AccountStatus.Connected(canWrite = false)
        withTimeout(WAIT_MS) { assistant.state.first { it.isOn } }
        assertFalse(assistant.state.value.canWrite)
        assertEquals("The day's messages still count", MESSAGES_A_DAY - 1, assistant.left)
    }

    @Test
    fun loggingOut_takesTheChatOffThePhone_beforeThePhoneIsSignedOut() = test { assistant ->
        assistant.send("What's overdue?")

        assistant.forgetAccount()

        assertEquals(Chat(), assistant.chat)
        assertNull(store.draft(AiMultiAssistant.CHAT))
    }

    /** It isn't the person who logs out, so their chat goes on once they're back (#909). */
    @Test
    fun whenAiMultiEndsTheSignIn_theChatWaitsForThePersonToBeBack() = test { assistant ->
        assistant.send("What's overdue?")
        val chat = assistant.chat

        account.status.value = AccountStatus.Disconnected
        withTimeout(WAIT_MS) { assistant.state.first { !it.isOn } }
        assertEquals("Nobody's chat shows", Availability.NOT_CONNECTED to Chat(), assistant.state.value.availability to assistant.chat)
        assertEquals(Sent.NO_ASSISTANT, assistant.send("Buy milk"))

        account.status.value = AccountStatus.Connected(canWrite = true)
        withTimeout(WAIT_MS) { assistant.state.first { it.isOn } }
        assertEquals(chat.id to chat.turns.map { it.question }, assistant.chat.id to assistant.chat.turns.map { it.question })
    }

    @Test
    fun aNewChat_stopsAnAnswerOnItsWay() = test { assistant ->
        val answers = CountDownLatch(1)
        server.whileAnswering = { answers.await(WAIT_MS, TimeUnit.MILLISECONDS) }
        val sending = async { assistant.send("Tell me everything") }
        withTimeout(WAIT_MS) { assistant.state.first { it.isAnswering } }
        while (server.questions.isEmpty()) kotlinx.coroutines.delay(5)

        assistant.startNewChat()

        assertEquals(Sent.NOT_ANSWERED, sending.await())
        answers.countDown()
        assertEquals(Chat() to false, assistant.chat to assistant.state.value.isAnswering)
        server.whileAnswering = {}
        assertEquals(Sent.ANSWERED, assistant.send("Something else"))
        assertEquals(listOf("Something else"), assistant.chat.turns.map { it.question })
    }

    @Test
    fun aScreenThatGoesAway_stopsItsAnswer_andLeavesNoQuestionWithoutOne() = test { assistant ->
        val answers = CountDownLatch(1)
        server.whileAnswering = { answers.await(WAIT_MS, TimeUnit.MILLISECONDS) }
        val sending = async { assistant.send("Tell me everything") }
        withTimeout(WAIT_MS) { assistant.state.first { it.isAnswering } }

        sending.cancel()
        sending.join()
        answers.countDown()

        assertEquals(Chat() to false, assistant.chat to assistant.state.value.isAnswering)
    }

    @Test
    fun pastChats_open_getAnotherName_andGoForGood() = test { assistant ->
        server.says = { listOf(server.words("Here."), server.proposes("p1", buyMilk)) }
        assistant.send("Add milk")
        assistant.startNewChat()
        server.says = { listOf(server.words("Nothing.")) }
        assistant.send("What's overdue?")

        val chats = assistant.chats()
        assertEquals(listOf("What's overdue?", "Add milk"), chats.map { it.title })
        assistant.open(chats.last().id)
        assertEquals("chat-1" to listOf("Add milk"), assistant.chat.id to assistant.chat.turns.map { it.question })
        assertEquals(ProposalState.PENDING, assistant.answer.proposal?.state)

        assistant.rename("Groceries")
        assertEquals("Groceries", assistant.chat.title)
        assertEquals(listOf("What's overdue?", "Groceries"), server.titles)

        assistant.delete()
        assertEquals(Chat(), assistant.chat)
        assertEquals(listOf("What's overdue?"), server.titles)
        assertEquals("It's gone from the phone too", Chat(), assistant().chat)
    }

    @Test
    fun aChatDeletedOnTheWeb_saysSo_andKeepsTheText() = test { assistant ->
        assistant.send("What's overdue?")
        server.deleteChats()

        assertEquals(Sent.NOT_ANSWERED, assistant.send("And tomorrow?"))

        assertEquals(AssistantProblem.Gone, assistant.state.value.problem)
        assistant.dismissProblem()
        assertNull(assistant.state.value.problem)
        assistant.delete()
        assertEquals("Deleting it here too is fine", Chat(), assistant.chat)
    }

    @Test
    fun aFullChat_saysItInAiMultisWords() = test { assistant ->
        repeat(MESSAGES_A_DAY) { assistant.send("Question $it") }
        now = now.plusDays(1)
        repeat(5) { assistant.send("Question $it") }

        assertEquals(Sent.NOT_ANSWERED, assistant.send("One more"))

        val words = "Start a new chat: one can hold up to 40 messages."
        assertEquals(AssistantProblem.Refused(words), assistant.state.value.problem)
    }

    @Test
    fun whatAiMultiShouldNeverSay_failsWithoutItsWords() = test { assistant ->
        server.broken[FakeAssistantServer.CHAT] = 200 to "Our secret plans"
        assertEquals(Sent.NOT_ANSWERED, assistant.send("What's overdue?"))
        assertEquals(AssistantProblem.Failed, assistant.state.value.problem)

        server.broken[FakeAssistantServer.CHAT] = 503 to "<html>Down</html>"
        assistant.send("What's overdue?")
        assertEquals(AssistantProblem.Unreachable, assistant.state.value.problem)

        server.broken[FakeAssistantServer.CHAT] = 500 to ""
        assistant.send("What's overdue?")
        assertEquals(AssistantProblem.Failed, assistant.state.value.problem)
    }

    private companion object {
        const val WAIT_MS = 10_000L
    }
}

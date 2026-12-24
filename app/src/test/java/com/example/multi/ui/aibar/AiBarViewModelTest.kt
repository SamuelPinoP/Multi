package com.example.multi.ui.aibar

import com.example.multi.TaskPriority
import com.example.multi.data.assistant.Answer
import com.example.multi.data.assistant.AssistantProblem
import com.example.multi.data.assistant.AssistantState
import com.example.multi.data.assistant.Availability
import com.example.multi.data.assistant.Chat
import com.example.multi.data.assistant.MESSAGES_A_DAY
import com.example.multi.data.assistant.Notice
import com.example.multi.data.assistant.Proposal
import com.example.multi.data.assistant.ProposalState
import com.example.multi.data.assistant.Sent
import com.example.multi.data.assistant.Turn
import com.example.multi.ui.voice.EnglishVoiceWords
import com.example.multi.ui.voice.ReturnedRequest
import com.example.multi.ui.voice.ReturnedWhy
import com.example.multi.ui.voice.VoiceTarget
import com.example.multi.testutil.FakeAssistant
import com.example.multi.testutil.FakeDraftStore
import com.example.multi.testutil.FakeEventReminders
import com.example.multi.testutil.FakeEventsRepository
import com.example.multi.testutil.FakeNotesRepository
import com.example.multi.testutil.FakeTasksRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * The AI bar (#759): one text for the whole app, kept on the phone as it's
 * typed, with whether the bar was open; Send shows what it will make, and the
 * text goes only once that is saved, or once Edit has handed it to its editor.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AiBarViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val store = FakeDraftStore()
    private val tasks = FakeTasksRepository()
    private val notes = FakeNotesRepository()
    private val events = FakeEventsRepository()
    private val reminders = FakeEventReminders()

    /** AI Multi's (#766), in the tests that have it. */
    private var assistant: FakeAssistant? = null

    private val tuesday = LocalDate.of(2026, 12, 8)

    private fun clockOn(day: LocalDate): Clock =
        Clock.fixed(day.atTime(10, 0).toInstant(ZoneOffset.UTC), ZoneId.of("UTC"))

    /** The bar as the app makes it, with what the phone kept: also when it starts again, as after Multi was closed. */
    private fun bar(day: LocalDate = tuesday) =
        AiBarViewModel(store, tasks, notes, events, reminders, assistant, clockOn(day)) { EnglishVoiceWords }

    private lateinit var viewModel: AiBarViewModel
    private val state get() = viewModel.uiState.value

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        viewModel = bar()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** Opens the bar, types [text] and sends it. */
    private fun send(text: String) {
        viewModel.open()
        viewModel.type(text)
        viewModel.send()
    }

    @Test
    fun theBar_startsClosedAndEmpty() {
        assertEquals("", state.text)
        assertFalse(state.isOpen)
        assertNull(state.item)
        assertFalse(state.canSend)
    }

    @Test
    fun whatIsTyped_andThatTheBarIsOpen_areKeptOnThePhoneAtOnce() {
        viewModel.open()
        viewModel.type("Buy flowers for Lisa's birthd")

        val again = bar().uiState.value
        assertEquals("Buy flowers for Lisa's birthd", again.text)
        assertTrue(again.isOpen)
    }

    @Test
    fun closing_keepsTheText_forTheBarAndForNextTime() {
        viewModel.open()
        viewModel.type("Buy flowers")
        viewModel.close()

        assertEquals("Buy flowers", state.text)
        assertFalse(state.isOpen)
        assertEquals("Buy flowers" to false, bar().uiState.value.let { it.text to it.isOpen })
    }

    @Test
    fun whatTheKeyboardSendsOnceTheBarIsClosed_changesNothing() {
        viewModel.open()
        viewModel.type("Buy flowers")
        viewModel.close()

        viewModel.type("Buy flowe") // The keyboard letting go of the word it was composing, late (#818).

        assertEquals("Buy flowers", state.text)
        assertEquals("Buy flowers", bar().uiState.value.text)
    }

    @Test
    fun emptyText_cannotBeSent() {
        viewModel.open()
        viewModel.type("   ")
        assertFalse(state.canSend)

        viewModel.send()

        assertNull(state.item)
    }

    @Test
    fun send_showsTheTask_withTheTextAsItsTitle_andSavesNothing() = runTest(dispatcher) {
        send("buy flowers for Lisa's birthday")
        advanceUntilIdle()

        assertEquals(AiBarItem(VoiceTarget.TASK, "Buy flowers for Lisa's birthday"), state.item)
        assertEquals("buy flowers for Lisa's birthday", state.text)
        assertTrue(state.isOpen)
        assertFalse(state.canSend)
        assertTrue(tasks.currentTasks.isEmpty())
    }

    @Test
    fun whatWasSent_isKept_withTheDaySaidOnTheDayItWasSent() {
        send("pay the rent tomorrow")

        val nextWeek = bar(day = tuesday.plusDays(7)).uiState.value

        assertEquals(AiBarItem(VoiceTarget.TASK, "Pay the rent", date = tuesday.plusDays(1)), nextWeek.item)
        assertEquals("pay the rent tomorrow", nextWeek.text)
        assertTrue(nextWeek.isOpen)
    }

    @Test
    fun whileWhatWasSentShows_typingChangesNothing() {
        send("Buy flowers")

        viewModel.type("Buy flowe")

        assertEquals("Buy flowers", state.text)
    }

    @Test
    fun theDayAndPriorityPickedOnTheCard_areKept() {
        send("call Ana on Friday the 12th")
        val friday = LocalDate.of(2026, 12, 11)

        viewModel.pickDate(friday)
        viewModel.pickPriority(TaskPriority.HIGH)

        val expected = AiBarItem(VoiceTarget.TASK, "Call Ana", date = friday, priority = TaskPriority.HIGH)
        assertEquals(expected, state.item)
        assertEquals(expected, bar().uiState.value.item)
    }

    @Test
    fun save_makesTheTask_andOnlyThenDropsTheText() = runTest(dispatcher) {
        send("pay the rent tomorrow")
        viewModel.pickPriority(TaskPriority.HIGH)

        viewModel.save()

        // The sheet closes at once, while what was typed stays on the phone until the task is saved.
        assertFalse(state.isOpen)
        assertEquals("pay the rent tomorrow", bar().uiState.value.text)

        advanceUntilIdle()

        val task = tasks.currentTasks.single()
        assertEquals(listOf("Pay the rent", tuesday.plusDays(1), TaskPriority.HIGH), listOf(task.title, task.dueDate, task.priority))
        assertEquals("", state.text)
        assertNull(state.item)
        assertFalse(state.isOpen)
        assertEquals(AiBarMessage.Saved(VoiceTarget.TASK), state.message)
        assertEquals("" to null, bar().uiState.value.let { it.text to it.item })
    }

    @Test
    fun whileItIsSaved_theBarShowsNoText_andASecondTapSavesNothingMore() = runTest(dispatcher) {
        send("Buy flowers")

        viewModel.save()
        assertEquals("", state.shownText)
        viewModel.open()
        viewModel.save()
        advanceUntilIdle()

        assertEquals(1, tasks.currentTasks.size)
    }

    @Test
    fun aTaskThatCannotBeSaved_keepsEverything_andSaysSo() = runTest(dispatcher) {
        tasks.failWrites = true
        send("Buy flowers")

        viewModel.save()
        advanceUntilIdle()

        assertEquals(AiBarMessage.Error("Couldn't save the task"), state.message)
        assertEquals(AiBarItem(VoiceTarget.TASK, "Buy flowers"), state.item)
        assertEquals("Buy flowers", state.shownText)
        assertTrue(state.isOpen)
        assertEquals("Buy flowers", bar().uiState.value.text)
    }

    @Test
    fun aNote_isSaved() = runTest(dispatcher) {
        send("Create a note saying the wifi password is on the router")

        viewModel.save()
        advanceUntilIdle()

        assertEquals("The wifi password is on the router", notes.currentNotes.single().content)
        assertEquals(AiBarMessage.Saved(VoiceTarget.NOTE), state.message)
        assertEquals("", state.text)
    }

    @Test
    fun anEvent_isSavedOnItsDay_startingAtTheTimeSaid_withItsReminderThen() = runTest(dispatcher) {
        send("Schedule dentist on December 12 at 5 pm")

        viewModel.save()
        advanceUntilIdle()

        val event = events.currentEvents.single()
        assertEquals(listOf("Dentist", "2026-12-12", 17, 0), listOf(event.title, event.date, event.notificationHour, event.notificationMinute))
        assertEquals(LocalTime.of(17, 0), event.startTime)
        assertEquals(event, reminders.scheduled[event.id])
        assertEquals(AiBarMessage.Saved(VoiceTarget.EVENT), state.message)
        assertEquals("", state.text)
    }

    @Test
    fun anEventWithAReminder_waitsForAndroidToAllowReminders() = runTest(dispatcher) {
        reminders.exactAlarmsAllowed = false
        send("Schedule dentist on December 12 at 5 pm")

        viewModel.save()
        advanceUntilIdle()

        assertTrue(events.currentEvents.isEmpty())
        assertEquals(AiBarMessage.AlarmPermissionNeeded, state.message)
        assertTrue(state.isOpen)
        assertEquals("Dentist", state.item?.title)
    }

    @Test
    fun anEventWhoseReminderCannotBeSet_isNotKept_andTheTextStays() = runTest(dispatcher) {
        reminders.scheduleSucceeds = false
        send("Schedule dentist on December 12 at 5 pm")

        viewModel.save()
        advanceUntilIdle()

        assertTrue(events.currentEvents.isEmpty())
        assertEquals(AiBarMessage.Error("Couldn't set the event's reminder, so it wasn't saved"), state.message)
        assertEquals("Schedule dentist on December 12 at 5 pm", state.text)
    }

    @Test
    fun edit_handsATaskToItsSheet_andKeepsItOnThePhoneUntilTheSheetCloses() {
        send("pay the rent tomorrow")
        viewModel.pickPriority(TaskPriority.HIGH)

        val handed = viewModel.edit()

        assertEquals(AiBarItem(VoiceTarget.TASK, "Pay the rent", date = tuesday.plusDays(1), priority = TaskPriority.HIGH), handed)
        assertEquals("", state.shownText)
        assertNull(state.item)
        assertFalse(state.isOpen)
        // The sheet keeps it only while the app runs (#816): if Android ends the app meanwhile, the bar has it again.
        val afterTheAppEnded = bar().uiState.value
        assertEquals("pay the rent tomorrow", afterTheAppEnded.text)
        assertEquals("Pay the rent", afterTheAppEnded.item?.title)
        assertFalse(afterTheAppEnded.isOpen)

        viewModel.taskSheetClosed()

        assertEquals("" to null, bar().uiState.value.let { it.text to it.item })
    }

    @Test
    fun edit_handsAnEventOrANoteToItsEditor_whichKeepsItFromThere() {
        send("Schedule dentist on December 12 at 5 pm")

        val handed = viewModel.edit()

        assertEquals(AiBarItem(VoiceTarget.EVENT, "Dentist", date = LocalDate.of(2026, 12, 12), time = LocalTime.of(17, 0)), handed)
        assertEquals("" to null, bar().uiState.value.let { it.text to it.item })

        send("Create a note saying the wifi password is on the router")

        assertEquals(AiBarItem(VoiceTarget.NOTE, "", "The wifi password is on the router"), viewModel.edit())
        assertEquals("", bar().uiState.value.text)
    }

    @Test
    fun theTaskSheetClosing_whenNothingWasHandedToIt_changesNothing() {
        viewModel.open()
        viewModel.type("Buy flowers")

        viewModel.taskSheetClosed()

        assertEquals("Buy flowers", bar().uiState.value.text)
    }

    // With AI Multi's assistant (#766).

    private fun withAssistant(): FakeAssistant {
        val assistant = FakeAssistant()
        this.assistant = assistant
        viewModel = bar()
        return assistant
    }

    @Test
    fun withTheAssistant_sendAsksIt_andTheTextGoesOnceItHasAnswered() = runTest(dispatcher) {
        val assistant = withAssistant()
        val answers = CompletableDeferred<Unit>()
        assistant.gate = answers
        send("What's overdue?")
        advanceUntilIdle()

        viewModel.type("What's overdue? And then")
        assertEquals("What's overdue?", state.text)
        assertEquals("It's still there if Android ends the app now", "What's overdue?", bar().uiState.value.text)
        answers.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf("send: What's overdue?"), assistant.asked)
        assertEquals("", state.text)
        assertEquals("", bar().uiState.value.text)
        assertTrue(state.isOpen)
        assertNull("The phone makes nothing of it", state.item)
    }

    @Test
    fun aMessageWithoutAnAnswer_stays_andIsntSentAgainByItself() = runTest(dispatcher) {
        val assistant = withAssistant()
        assistant.sent = Sent.NOT_ANSWERED
        send("What's overdue?")
        advanceUntilIdle()

        assertEquals("What's overdue?", state.text)
        assertTrue(state.canSend)
        assertEquals(1, assistant.asked.size)
    }

    @Test
    fun agreeingToTheNotice_sendsTheTextThatWaits() = runTest(dispatcher) {
        val assistant = withAssistant()
        assistant.sent = Sent.NOT_ANSWERED
        send("What's overdue?")
        advanceUntilIdle()

        viewModel.send(agreesTo = Notice("2026-11-16", "Before your first question", emptyList(), null))
        advanceUntilIdle()

        assertEquals(listOf("send: What's overdue?", "agree to 2026-11-16, send: What's overdue?"), assistant.asked)
    }

    @Test
    fun withoutAnAssistantForTheApp_sendMakesATaskOnThePhone() = runTest(dispatcher) {
        withAssistant().sent = Sent.NO_ASSISTANT
        send("Pay the rent tomorrow")
        advanceUntilIdle()

        assertEquals("Pay the rent" to tuesday.plusDays(1), state.item?.let { it.title to it.date })
    }

    @Test
    fun addedOnThePhoneInstead_nothingIsAsked() = runTest(dispatcher) {
        val assistant = withAssistant()
        viewModel.open()
        viewModel.type("Pay the rent tomorrow")

        viewModel.addOnPhone()
        viewModel.save()
        advanceUntilIdle()

        assertEquals(listOf("Pay the rent"), tasks.observeTasks().first().map { it.title })
        assertEquals("", state.text)
        assertEquals(emptyList<String>(), assistant.asked)
    }

    @Test
    fun theAiPage_hasTheSameText_withTheBarClosed() = runTest(dispatcher) {
        withAssistant()
        viewModel.typeOnPage("Pay the rent")
        assertEquals("Pay the rent", state.text)
        viewModel.addOnPhone()
        tasks.failWrites = true

        viewModel.save()
        advanceUntilIdle()

        assertEquals(AiBarMessage.Error("Couldn't save the task"), state.message)
        assertEquals("Pay the rent" to "Pay the rent", state.text to state.item?.title)
        assertFalse("The bar doesn't come up over the page", state.isOpen)
    }

    @Test
    fun theBarsWords_sayWhatSendDoes() {
        assertEquals(AiBarWords.ASSISTANT, AiBarWords.of(Availability.ON))
        assertEquals(AiBarWords.PHONE, AiBarWords.of(Availability.NOT_CONNECTED))
        assertEquals(AiBarWords.PHONE, AiBarWords.of(Availability.MISSING))
        assertEquals("It doesn't change its mind in front of the person", "", AiBarWords.of(Availability.UNKNOWN).placeholder)
    }

    @Test
    fun aMessageShown_goes() = runTest(dispatcher) {
        send("Buy flowers")
        viewModel.save()
        advanceUntilIdle()

        viewModel.consumeMessage()

        assertNull(state.message)
    }

    // Spoken requests from Home (#744).

    private val dentist = "Remind me to call the dentist tomorrow at 9"

    @Test
    fun aSpokenRequest_goesToTheAssistant_inTheSheet_andWhatIsTypedStays() = runTest(dispatcher) {
        val assistant = withAssistant()
        viewModel.open()
        viewModel.type("Half a thought")
        viewModel.close()

        assertTrue(viewModel.ask(dentist))
        assertTrue("The sheet shows the answer, even while the bar rests hidden", state.isOpen && state.isSpoken)
        advanceUntilIdle()

        assertEquals(listOf("send: $dentist"), assistant.asked)
        assertTrue("What it proposes waits there for Apply", state.isOpen)
        assertEquals("Half a thought", state.text)
        assertNull(viewModel.returned.value)
        viewModel.close()
        assertFalse(state.isSpoken)
    }

    @Test
    fun withoutAnAssistant_aSpokenRequestIsTheParsers() = runTest(dispatcher) {
        assertFalse("A build without AI Multi's address", viewModel.ask(dentist))
        val assistant = withAssistant()
        for (availability in listOf(Availability.UNKNOWN, Availability.NOT_CONNECTED, Availability.MISSING)) {
            assistant.state.update { it.copy(availability = availability) }
            assertFalse(availability.name, viewModel.ask(dentist))
        }

        assertEquals(emptyList<String>(), assistant.asked)
        assertFalse(state.isOpen)
    }

    @Test
    fun offline_theRequestComesBack_withWhy_andTheSheetCloses() = runTest(dispatcher) {
        val assistant = withAssistant()
        assistant.sent = Sent.NOT_ANSWERED
        assistant.leaves = { state, _, _ -> state.copy(problem = AssistantProblem.Unreachable) }

        assertTrue(viewModel.ask(dentist))
        advanceUntilIdle()

        assertEquals(ReturnedRequest(dentist, ReturnedWhy.OFFLINE), viewModel.returned.value)
        assertFalse(state.isOpen || state.isSpoken)
        assertNull("The page says it, not the chat", assistant.state.value.problem)
        viewModel.consumeReturned()
        assertNull(viewModel.returned.value)
    }

    @Test
    fun withTodaysMessagesUsedUp_theRequestComesBack_withoutAsking() = runTest(dispatcher) {
        val assistant = withAssistant()
        assistant.state.value = AssistantState(Availability.ON, canWrite = true, sentOn = tuesday, sent = MESSAGES_A_DAY)

        assertTrue(viewModel.ask(dentist))

        assertEquals(ReturnedRequest(dentist, ReturnedWhy.USED_UP), viewModel.returned.value)
        assertEquals(emptyList<String>(), assistant.asked)
        assertFalse(state.isOpen)
    }

    @Test
    fun whenThePlannerAnswersForTheAi_theRequestComesBack() = runTest(dispatcher) {
        val assistant = withAssistant()
        assistant.sent = Sent.NOT_ANSWERED
        // AI Multi's own limit for the day: its planner answers, and has nothing to propose.
        val planner = Answer(notice = "You've used today's AI messages", text = "Here are your tasks", isDone = true)
        assistant.leaves = { state, question, _ -> state.copy(chat = Chat(turns = listOf(Turn(question, planner)))) }

        viewModel.ask(dentist)
        advanceUntilIdle()

        assertEquals(ReturnedRequest(dentist, ReturnedWhy.NO_AI), viewModel.returned.value)
        assertFalse(state.isOpen)
    }

    @Test
    fun anAnswerThatBrokeOffAfterItsProposal_staysForThePersonToDecide() = runTest(dispatcher) {
        val assistant = withAssistant()
        assistant.sent = Sent.NOT_ANSWERED
        val proposal = Proposal("proposal-1", ProposalState.PENDING, emptyList(), json = "{}")
        val cut = Answer(proposal = proposal, error = "The answer stopped partway", isDone = true)
        assistant.leaves = { state, question, _ -> state.copy(chat = Chat(turns = listOf(Turn(question, cut)))) }

        viewModel.ask(dentist)
        advanceUntilIdle()

        assertNull(viewModel.returned.value)
        assertTrue(state.isOpen)
    }

    @Test
    fun aSpokenRequest_whileAnotherQuestionIsOnItsWay_comesBack() = runTest(dispatcher) {
        val assistant = withAssistant()
        assistant.state.update { it.copy(isAnswering = true) }

        assertTrue(viewModel.ask(dentist))

        assertEquals(ReturnedRequest(dentist, ReturnedWhy.BUSY), viewModel.returned.value)
        assertEquals(emptyList<String>(), assistant.asked)
    }

    @Test
    fun withoutAnAssistantForTheApp_theRequestComesBack_withNothingToSay() = runTest(dispatcher) {
        withAssistant().sent = Sent.NO_ASSISTANT

        viewModel.ask(dentist)
        advanceUntilIdle()

        assertEquals(ReturnedRequest(dentist, why = null), viewModel.returned.value)
    }

    @Test
    fun theNotice_waitsForAgreeAndSend_whichSendsWhatWasHeard() = runTest(dispatcher) {
        val assistant = withAssistant()
        val notice = Notice("2026-11-16", "Before your first question", emptyList(), null)
        assistant.sent = Sent.NOT_ANSWERED
        assistant.leaves = { state, _, agreesTo -> state.copy(problem = AssistantProblem.NeedsYes(notice).takeIf { agreesTo == null }) }
        viewModel.ask(dentist)
        advanceUntilIdle()
        assertTrue("The sheet shows the notice", state.isOpen)
        assertNull(viewModel.returned.value)
        viewModel.type("Half a thought")

        assistant.sent = Sent.ANSWERED
        viewModel.send(agreesTo = notice)
        advanceUntilIdle()

        assertEquals(listOf("send: $dentist", "agree to 2026-11-16, send: $dentist"), assistant.asked)
        assertEquals("Half a thought", state.text)
        viewModel.send(agreesTo = notice)
        advanceUntilIdle()
        assertEquals("Once agreed, the next one is the box's", "agree to 2026-11-16, send: Half a thought", assistant.asked.last())
    }
}

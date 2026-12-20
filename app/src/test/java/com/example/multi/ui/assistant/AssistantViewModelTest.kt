package com.example.multi.ui.assistant

import com.example.multi.TaskPriority
import com.example.multi.data.assistant.AssistantProblem
import com.example.multi.data.assistant.Availability
import com.example.multi.data.assistant.ChatSummary
import com.example.multi.data.assistant.ItemRef
import com.example.multi.data.assistant.Proposal
import com.example.multi.data.assistant.ProposalState
import com.example.multi.data.assistant.ProposalStep
import com.example.multi.testutil.FakeAssistant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What the person does in the chat (#766), and that nothing is asked of AI Multi unless they do. */
@OptIn(ExperimentalCoroutinesApi::class)
class AssistantViewModelTest {

    private val assistant = FakeAssistant()
    private lateinit var viewModel: AssistantViewModel
    private val state get() = viewModel.uiState.value

    private fun task(title: String, project: ItemRef? = null, isSuggested: Boolean = false) =
        ProposalStep.NewTask(title, title, null, null, TaskPriority.NONE, project, null, isSuggested)

    private fun proposal(id: String = "p1") = Proposal(
        id = id,
        state = ProposalState.PENDING,
        steps = listOf(
            ProposalStep.NewProject("garden", "Garden", null),
            task("Fence", ItemRef("Garden", madeBy = "garden")),
            task("Paint", ItemRef("Garden", madeBy = "garden"), isSuggested = true),
            task("Rent"),
        ),
        applied = emptyList(),
        error = null,
        json = "{}",
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        viewModel = AssistantViewModel(assistant)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun openingTheChat_asksNothing() {
        assertTrue(viewModel.isOffered)
        assertTrue(state.assistant.isOn)
        assertEquals(emptyList<String>(), assistant.asked)
    }

    @Test
    fun aBuildWithoutAiMulti_doesntOfferIt() {
        val viewModel = AssistantViewModel(null)

        assertFalse(viewModel.isOffered)
        assertEquals(Availability.NOT_CONNECTED, viewModel.uiState.value.assistant.availability)
    }

    @Test
    fun apply_appliesWhatIsPicked_andSuggestedOnesOnlyIfThePersonPicksThem() {
        viewModel.apply(proposal())
        viewModel.toggle(proposal(), 2)
        viewModel.apply(proposal())
        // The fence and the paint go in the garden.
        viewModel.toggle(proposal(), 0)
        viewModel.apply(proposal())

        assertEquals(listOf("apply [0, 1, 3] of p1", "apply [0, 1, 2, 3] of p1", "apply [3] of p1"), assistant.asked)
    }

    @Test
    fun withNothingPicked_nothingIsApplied() {
        viewModel.toggle(proposal(), 0)
        viewModel.toggle(proposal(), 3)

        viewModel.apply(proposal())

        assertEquals(emptyList<String>(), assistant.asked)
        assertEquals("Each proposal has its own choices", setOf(2), state.leftOutOf(proposal("p2")))
    }

    @Test
    fun cancel_cancelsIt() {
        viewModel.cancel(proposal())

        assertEquals(listOf("cancel p1"), assistant.asked)
    }

    @Test
    fun theChats_loadWhenTheListOpens_andTheOnePickedTakesItsPlace() {
        val garden = ChatSummary("c1", "Plan my garden", updatedAt = 1)
        assistant.chats = listOf(garden, ChatSummary("c2", "What's overdue?", updatedAt = 0))
        assistant.gate = CompletableDeferred()
        viewModel.openChats()
        assertEquals(ChatList.Loading, state.chats)
        assistant.gate?.complete(Unit)
        assertEquals(ChatList.Loaded(assistant.chats), state.chats)

        assistant.gate = CompletableDeferred()
        viewModel.open(garden)
        assertEquals(ChatList.Loaded(assistant.chats, opening = "c1"), state.chats)
        assistant.gate?.complete(Unit)

        assertNull(state.chats)
        assertEquals("Plan my garden", state.assistant.chat.title)
        assertEquals(listOf("chats", "open c1"), assistant.asked)
    }

    @Test
    fun aListThatClosesWhileItLoads_staysClosed() {
        val gate = CompletableDeferred<Unit>()
        assistant.gate = gate
        viewModel.openChats()

        viewModel.closeChats()
        gate.complete(Unit)

        assertNull(state.chats)
    }

    @Test
    fun chatsThatDontLoad_sayWhy_andOneThatDoesntOpenLeavesTheList() {
        assistant.problem = AssistantProblem.Unreachable
        viewModel.openChats()
        assertEquals(ChatList.Failed(AssistantProblem.Unreachable.words()), state.chats)

        assistant.problem = null
        assistant.chats = listOf(ChatSummary("c1", "Plan my garden", updatedAt = 1))
        viewModel.openChats()
        assistant.problem = AssistantProblem.Gone
        viewModel.open(assistant.chats.single())

        assertEquals(ChatList.Loaded(assistant.chats), state.chats)
        assertEquals(AssistantProblem.Gone.words(), state.message)
        viewModel.consumeMessage()
        assertNull(state.message)
    }

    @Test
    fun aName_losesItsExtraSpaces_andAnEmptyOneChangesNothing() {
        viewModel.rename("  My \n garden ")
        viewModel.rename("  ")

        assertEquals(listOf("rename to My garden"), assistant.asked)
    }

    @Test
    fun whatDoesntWork_saysWhy_inAiMultisWordsWhenItHasSome() {
        assistant.problem = AssistantProblem.Refused("Use a shorter name.")
        viewModel.rename("My garden")
        assertEquals("Use a shorter name.", state.message)

        assistant.problem = AssistantProblem.Unreachable
        viewModel.delete()
        assertEquals("Couldn’t reach AI Multi. Check your connection and try again.", state.message)
    }
}

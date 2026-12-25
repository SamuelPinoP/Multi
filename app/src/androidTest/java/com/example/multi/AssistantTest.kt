package com.example.multi

import android.Manifest
import android.os.Build
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.example.multi.data.EventDatabase
import com.example.multi.data.RoomEventsRepository
import com.example.multi.data.RoomTasksRepository
import com.example.multi.data.RoomWeeklyGoalsRepository
import com.example.multi.data.SharedDraftStore
import com.example.multi.data.SpeechEvent
import com.example.multi.data.assistant.Answer
import com.example.multi.data.assistant.Assistant
import com.example.multi.data.assistant.AssistantProblem
import com.example.multi.data.assistant.AssistantState
import com.example.multi.data.assistant.Availability
import com.example.multi.data.assistant.Chat
import com.example.multi.data.assistant.ChatSummary
import com.example.multi.data.assistant.Notice
import com.example.multi.data.assistant.Proposal
import com.example.multi.data.assistant.ProposalState
import com.example.multi.data.assistant.ProposalStep
import com.example.multi.data.assistant.Sent
import com.example.multi.data.assistant.Turn
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.aibar.AiBarPlace
import com.example.multi.ui.aibar.AiBarPreferences
import com.example.multi.util.LastVisitedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The chat with AI Multi's assistant (#766), in the AI bar and on the AI page:
 * only Send sends, a proposal changes nothing before Apply, and a message
 * without an answer stays, for the phone to use by itself. The assistant is a
 * fake one, so nothing leaves the phone.
 */
@RunWith(AndroidJUnit4::class)
class AssistantTest {

    /** Answers at once with what the test gives it, and keeps the chat as the app's own does. */
    private class FakeAssistant : Assistant {
        override val state = MutableStateFlow(AssistantState(Availability.ON, canWrite = true))
        val asked = mutableListOf<String>()
        val applied = mutableListOf<List<Int>>()
        var answer = Answer(text = "Nothing is overdue.", isDone = true)
        var problem: AssistantProblem? = null
        private val plan = Chat("c1", "Plan my garden", listOf(Turn("Plan my garden", Answer(text = "Start with the fence.", isDone = true))))

        override suspend fun send(question: String, agreesTo: Notice?): Sent {
            asked += question
            problem?.let { problem ->
                state.update { it.copy(problem = problem) }
                return Sent.NOT_ANSWERED
            }
            state.update { it.copy(chat = Chat("c2", question, it.chat.turns + Turn(question, answer))) }
            return Sent.ANSWERED
        }

        override fun dismissProblem() = state.update { it.copy(problem = null) }
        override fun startNewChat() = state.update { it.copy(chat = Chat()) }
        override suspend fun chats() = listOf(ChatSummary("c1", "Plan my garden", updatedAt = 0))
        override suspend fun open(chatId: String) = state.update { it.copy(chat = plan) }
        override suspend fun rename(title: String) = Unit
        override suspend fun delete() = Unit

        override suspend fun apply(proposal: Proposal, steps: List<Int>) {
            applied += steps
            state.update { it.copy(chat = it.chat.withProposal(proposal.copy(state = ProposalState.APPLIED, applied = steps))) }
        }

        override suspend fun cancel(proposal: Proposal) = Unit
    }

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val assistant = FakeAssistant()
    private val speech = ScriptedSpeech()
    private lateinit var database: EventDatabase
    private lateinit var tasks: RoomTasksRepository

    /** Where the phone has the bar, which the test puts back. */
    private val placeBefore = AiBarPreferences.place(context)

    private val bar = hasContentDescription("Ask AI Multi") and hasClickAction() and !hasSetTextAction()
    private val box = hasContentDescription("Ask AI Multi") and hasSetTextAction()
    private val send = hasContentDescription("Send") and hasClickAction()
    private val microphone = hasContentDescription("Speak") and hasClickAction()
    private val intro = hasText("What do you want to get done?")
    private val home = hasText("Good ", substring = true)

    private fun SemanticsMatcher.containing(text: String) = this and hasText(text)

    @Before
    fun setUp() {
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context)
        AiBarPreferences.setPlace(context, AiBarPlace.BAR)
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        tasks = RoomTasksRepository(database, ServiceLocator.provideAttachedFiles(context))
        ServiceLocator.setTasksRepository(tasks)
        ServiceLocator.setEventsRepository(RoomEventsRepository(database))
        ServiceLocator.setWeeklyGoalsRepository(RoomWeeklyGoalsRepository(database))
        context.getSharedPreferences(DRAFTS_FILE, 0).edit().clear().commit()
        ServiceLocator.setDraftStore(SharedDraftStore(context, DRAFTS_FILE))
        ServiceLocator.setAssistant(assistant)
        ServiceLocator.setSpeechToText(speech)
    }

    @After
    fun tearDown() {
        instrumentation.runOnMainSync {
            val monitor = ActivityLifecycleMonitorRegistry.getInstance()
            Stage.entries.flatMap { monitor.getActivitiesInStage(it) }.forEach { it.finish() }
        }
        ServiceLocator.setTasksRepository(null)
        ServiceLocator.setEventsRepository(null)
        ServiceLocator.setWeeklyGoalsRepository(null)
        ServiceLocator.setDraftStore(null)
        ServiceLocator.setAssistant(null)
        ServiceLocator.setSpeechToText(null)
        AiBarPreferences.setPlace(context, placeBefore)
        database.close()
    }

    private fun waitFor(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) {
        try {
            composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty()
        } catch (e: IllegalStateException) {
            false // One activity has closed and the next hasn't drawn yet.
        }
    }

    private fun waitUntilGone(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) {
        composeRule.onAllNodes(node).fetchSemanticsNodes().isEmpty()
    }

    private fun tap(node: SemanticsMatcher) {
        waitFor(node)
        composeRule.onNode(node).tap()
    }

    private fun tap(text: String) = tap(hasText(text) and hasClickAction())

    private fun closeKeyboard() {
        composeRule.waitForIdle()
        val window = activityInFront().window
        instrumentation.runOnMainSync { WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.ime()) }
    }

    private fun openApp() {
        ActivityScenario.launch(MainActivity::class.java)
    }

    /** Closes the app for good, as swiping it away from Recents does. */
    private fun closeApp() {
        composeRule.waitForTheKeyboard()
        val activity = activityInFront()
        instrumentation.runOnMainSync { activity.finishAndRemoveTask() }
        composeRule.waitUntil(TIMEOUT_MS) { activity.isDestroyed }
    }

    /** Opens the app, and the AI page from the menu. */
    private fun openPage() {
        openApp()
        waitFor(home)
        tap(hasContentDescription("Open the menu"))
        tap(hasText("AI") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected))
        waitFor(box)
    }

    private fun write(text: String) {
        composeRule.onNode(box).performTextInput(text)
        waitFor(box.containing(text))
    }

    @Test
    fun theBar_asksTheAssistant_onlyOnSend_andKeepsTheChat() {
        openApp()
        tap(bar)
        waitFor(intro)
        write("What's overdue?")
        assertEquals(emptyList<String>(), assistant.asked)

        tap(send)

        waitFor(hasContentDescription("You: What's overdue?"))
        waitFor(hasText("Nothing is overdue."))
        waitUntilGone(box.containing("What's overdue?"))
        assertEquals(listOf("What's overdue?"), assistant.asked)
        composeRule.pressBackIn(box)
        waitUntilGone(box)
        tap(bar)
        waitFor(hasText("Nothing is overdue."))
    }

    /** Says [question] into the microphone in front. */
    private fun ask(question: String) {
        tap(microphone)
        composeRule.waitUntil(TIMEOUT_MS) { speech.isListening }
        speech.hear(SpeechEvent.Ready)
        waitFor(hasText("Listening"))
        speech.hear(SpeechEvent.Final(question))
        waitUntilGone(hasText("Listening"))
    }

    @Test
    fun aSpokenQuestion_waitsInTheBox_andOnlySendAsksIt_fromTheBarAndOnTheAiPage() {
        openApp()
        waitFor(bar)
        ask("what's overdue")
        waitFor(hasContentDescription("Ask AI Multi: What's overdue"))
        assertEquals("Nothing is sent without a tap", emptyList<String>(), assistant.asked)
        tap(hasContentDescription("Ask AI Multi: What's overdue"))
        waitFor(box.containing("What's overdue"))
        tap(send)
        waitFor(hasText("Nothing is overdue."))
        composeRule.pressBackIn(box)
        waitUntilGone(box)

        tap(hasContentDescription("Open the menu"))
        tap(hasText("AI") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected))
        waitFor(box)
        ask("plan my garden")
        waitFor(box.containing("Plan my garden"))
        composeRule.onNode(microphone).assertDoesNotExist()
        assertEquals(listOf("What's overdue"), assistant.asked)
        tap(send)
        waitFor(hasContentDescription("You: Plan my garden"))
        assertEquals(listOf("What's overdue", "Plan my garden"), assistant.asked)
        waitFor(microphone) // The box is empty again.
    }

    @Test
    fun theAiPage_hasNoBar_andAProposalChangesNothingBeforeApply() {
        fun task(title: String) = ProposalStep.NewTask(title, title, null, null, TaskPriority.NONE, null, null, false)
        assistant.answer = Answer(
            text = "Here they are.",
            proposal = Proposal("p1", ProposalState.PENDING, listOf(task("Buy milk"), task("Call Mom")), emptyList(), null, "{}"),
            isDone = true,
        )
        openPage()
        waitFor(intro)
        composeRule.onNode(bar).assertDoesNotExist()
        write("Add milk and Mom")
        tap(send)
        waitFor(hasText("Choose what to apply"))
        closeKeyboard()
        val mom = hasText("Call Mom") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)
        composeRule.onNode(mom).performScrollTo().assertIsOn().tap()
        waitFor(hasText("1 of 2 selected"))
        composeRule.onNode(mom).assertIsOff()
        assertEquals(emptyList<List<Int>>(), assistant.applied)

        composeRule.onNode(hasText("Apply 1 of 2")).performScrollTo().tap()

        waitFor(hasText("Applied 1 of 2 changes"))
        assertEquals(listOf(listOf(0)), assistant.applied)
        assertTrue("They come with a sync, not from here", savedTasks().isEmpty())
        tap(hasText("Home") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
        waitFor(bar)
    }

    /**
     * A keyboard tells the box which word it underlines a moment after the last
     * letter, also once that text was sent. On CI's emulator that came after the
     * answer and before the box showed that it was empty, and the text came back
     * in the bar (#845), which shows the box's text. The test does it at that
     * moment.
     */
    @Test
    fun theWordTheKeyboardUnderlines_afterSend_bringsNoTextBack() {
        openPage()
        write("Add milk and Mom")
        val keyboard = connectKeyboard()

        composeRule.onNode(send).tap()
        // The page draws again only while the test waits, so the box still has the text.
        instrumentation.runOnMainSync { keyboard.setComposingRegion(13, 16) }

        waitFor(hasText("Nothing is overdue."))
        waitUntilGone(box.containing("Add milk and Mom"))
    }

    /** What a keyboard gets to talk to the box that has the focus. */
    private fun connectKeyboard(): InputConnection {
        composeRule.waitForIdle()
        val field = checkNotNull(activityInFront().currentFocus)
        lateinit var connection: InputConnection
        instrumentation.runOnMainSync { connection = checkNotNull(field.onCreateInputConnection(EditorInfo())) }
        return connection
    }

    @Test
    fun withoutAConnection_theTextStays_andThePhoneCanAddItByItself() {
        assistant.problem = AssistantProblem.Unreachable
        openApp()
        tap(bar)
        waitFor(box)
        write("Pay the rent tomorrow")
        tap(send)
        waitFor(hasText("Couldn’t reach AI Multi", substring = true))
        composeRule.onNode(box.containing("Pay the rent tomorrow")).assertExists()

        tap("Add it on this phone instead")
        closeKeyboard()
        waitFor(hasText("Save task"))
        composeRule.onNode(hasText("Save task")).performScrollTo().tap()

        waitFor(hasText("Task saved"))
        assertEquals(listOf("Pay the rent"), savedTasks().map { it.title })
        assertEquals("It's asked once", 1, assistant.asked.size)
    }

    @Test
    fun theAiPage_opensAgain_withItsHalfSentence() {
        openPage()
        write("Plan my")

        closeApp()
        openApp()

        waitFor(box.containing("Plan my"))
        composeRule.onNode(bar).assertDoesNotExist()
        assertEquals(emptyList<String>(), assistant.asked)
    }

    @Test
    fun chatHistory_opensAPastChat_andNewChatLeavesIt() {
        openPage()
        tap(hasContentDescription("Chat history"))
        tap("Plan my garden")

        waitFor(hasText("Start with the fence."))
        waitUntilGone(hasText("AI Multi keeps your last 20 chats."))
        tap(hasContentDescription("New chat"))
        waitFor(intro)
    }

    private fun savedTasks() = runBlocking { tasks.observeTasks().first() }

    private companion object {
        const val DRAFTS_FILE = "assistant-test"
    }
}

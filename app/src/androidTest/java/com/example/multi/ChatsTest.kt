package com.example.multi

import android.Manifest
import android.os.Build
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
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
import com.example.multi.data.chats.ChatAvailability
import com.example.multi.data.chats.ChatMessage
import com.example.multi.data.chats.ChatsState
import com.example.multi.data.chats.LastMessage
import com.example.multi.data.chats.ProjectChat
import com.example.multi.data.chats.ProjectChats
import com.example.multi.data.chats.ShownChat
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.navigation.Screen
import com.example.multi.util.LastVisitedPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The project chats (#858), from the menu, from Projects and from a
 * notification: what the others wrote shows, and what the person writes goes
 * out once and stays in the box until then. The chats are fake ones, so
 * nothing leaves the phone.
 */
@RunWith(AndroidJUnit4::class)
class ChatsTest {

    /** One project's chat, which takes at once what the person does with it. */
    private class FakeChats(private val projectId: String) : ProjectChats {
        override val state = MutableStateFlow(ChatsState(ChatAvailability.ON, canWrite = true))
        override val shown = MutableStateFlow<ShownChat?>(null)
        val sent = mutableListOf<String>()
        private val messages = MutableStateFlow(List(30) { message(it, "Message $it") } + message(30, "Copy is ready"))
        private val unread = MutableStateFlow(1)
        private val hasOlder = MutableStateFlow(true)

        private fun message(number: Int, text: String, isMine: Boolean = false) =
            ChatMessage("m$number", if (isMine) "sam" else "ana", if (isMine) "Sam" else "Ana Ruiz", isMine, text, FIRST_SENT_AT + number * 60_000L)

        /** Someone else writes while the chat is on the screen. */
        fun receive(text: String) = messages.update { it + message(it.size, text) }

        private val chat: Flow<ProjectChat> = combine(messages, unread, hasOlder) { messages, unread, hasOlder ->
            val last = messages.last()
            val preview = LastMessage(last.author, last.isMine, last.text, files = 0, at = last.createdAt)
            ProjectChat(projectId, "Website redesign", null, unread, preview, isOnPhone = true, hasOlder)
        }

        override fun observeChats() = chat.map { listOf(it) }
        override fun observeUnreadChats() = unread
        override fun observeProjectsWithChat() = state.map { if (it.isOn) setOf(projectId) else emptySet() }
        override fun observeChat(projectId: String) = chat
        override fun observeMessages(projectId: String) = messages

        override fun show(projectId: String) {
            unread.value = 0
            shown.value = ShownChat(projectId)
        }

        override fun hide(projectId: String) {
            shown.value = null
        }

        override fun retry() = Unit

        override suspend fun send(projectId: String, text: String) {
            sent += text
            messages.update { it + message(it.size, text, isMine = true) }
        }

        override suspend fun loadOlder(projectId: String) {
            hasOlder.value = false
            messages.update { listOf(message(-1, "The very first one")) + it }
        }

        override suspend fun edit(messageId: String, text: String) =
            messages.update { all -> all.map { if (it.id == messageId) it.copy(text = text, isEdited = true) else it } }

        override suspend fun delete(messageId: String) = messages.update { all -> all.filter { it.id != messageId } }
        override suspend fun sendAgain(messageId: String) = Unit
        override suspend fun sendWaiting() = true
        override suspend fun onMessage(projectId: String, sentAt: Long) = Unit
        override suspend fun refreshChats() = Unit
    }

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var database: EventDatabase
    private lateinit var project: String
    private lateinit var chats: FakeChats

    private val home = hasText("Good ", substring = true)
    private val aiBar = hasContentDescription("Ask AI Multi")
    private val box = hasContentDescription("Message") and hasSetTextAction()
    private val send = hasContentDescription("Send") and hasClickAction()

    /** A message in the chat, by what TalkBack says of it. */
    private fun message(text: String) = hasContentDescription(text, substring = true) and !hasSetTextAction()

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context)
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        val tasks = RoomTasksRepository(database, ServiceLocator.provideAttachedFiles(context))
        project = runBlocking {
            tasks.insertProject(Project(uuid = "", name = "Website redesign", color = null))
            tasks.observeProjects().first().single().uuid
        }
        chats = FakeChats(project)
        ServiceLocator.setTasksRepository(tasks)
        ServiceLocator.setEventsRepository(RoomEventsRepository(database))
        ServiceLocator.setWeeklyGoalsRepository(RoomWeeklyGoalsRepository(database))
        context.getSharedPreferences(DRAFTS_FILE, 0).edit().clear().commit()
        ServiceLocator.setDraftStore(SharedDraftStore(context, DRAFTS_FILE))
        ServiceLocator.setProjectChats(chats)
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
        ServiceLocator.setProjectChats(null)
        LastVisitedPreferences.forget(context)
        database.close()
    }

    private fun shows(node: SemanticsMatcher) = try {
        composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty()
    } catch (e: IllegalStateException) {
        false // One activity has closed and the next hasn't drawn yet.
    }

    private fun waitFor(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) { shows(node) }

    private fun waitUntilGone(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) {
        composeRule.onAllNodes(node).fetchSemanticsNodes().isEmpty()
    }

    private fun tap(node: SemanticsMatcher) {
        waitFor(node)
        composeRule.onNode(node).tap()
    }

    private fun tap(text: String) = tap(hasText(text) and hasClickAction())

    private fun onMain(change: () -> Unit) = instrumentation.runOnMainSync(change)

    private fun openApp() {
        ActivityScenario.launch(MainActivity::class.java)
    }

    /** Opens the app on the chat, as a tap on its notification does. */
    private fun openChat() {
        openApp()
        waitFor(home)
        composeRule.openLink(Screen.Chat(project))
        waitFor(message("Copy is ready"))
    }

    /** Closes the app for good, as swiping it away from Recents does. */
    private fun closeApp() {
        composeRule.waitForTheKeyboard()
        val activity = activityInFront()
        onMain { activity.finishAndRemoveTask() }
        composeRule.waitUntil(TIMEOUT_MS) { activity.isDestroyed }
    }

    @Test
    fun fromTheMenu_aChatIsRead_andAMessageSent() {
        openApp()
        waitFor(home)
        tap(hasContentDescription("Open the menu"))
        tap(hasContentDescription("Chats, 1 with new messages"))
        tap(hasText("Website redesign") and hasText("Ana: Copy is ready") or hasContentDescription("Ana: Copy is ready, 1 new"))

        waitFor(message("Copy is ready"))
        composeRule.onNode(aiBar).assertDoesNotExist()
        composeRule.onNode(box).performTextInput("On my way")
        waitFor(box and hasText("On my way"))
        assertEquals("Only Send sends", emptyList<String>(), chats.sent)
        tap(send)

        waitFor(message("You, "))
        waitUntilGone(box and hasText("On my way"))
        assertEquals(listOf("On my way"), chats.sent)
        tap(hasContentDescription("Back"))
        waitFor(hasText("You: On my way"))
        tap(hasContentDescription("Open the menu"))
        waitFor(hasContentDescription("Chats, nothing new"))
    }

    @Test
    fun aNotification_opensItsChat_whereTheNextMessageComesByItself() {
        openChat()

        onMain { chats.receive("Can we launch on Friday?") }

        waitFor(message("Can we launch on Friday?"))
        // Back goes to where the person was.
        tap(hasContentDescription("Back"))
        waitUntilGone(box)
    }

    @Test
    fun whatIsTyped_isThereAgain_afterTheAppCloses() {
        openChat()
        composeRule.onNode(box).performTextInput("Half a mess")
        waitFor(box and hasText("Half a mess"))

        closeApp()
        openApp()

        waitFor(box and hasText("Half a mess"))
        assertEquals(emptyList<String>(), chats.sent)
    }

    @Test
    fun aMessageOfOnesOwn_isEdited_andDeleted() {
        openChat()
        composeRule.onNode(box).performTextInput("On my wya")
        tap(send)
        waitFor(message("On my wya"))
        composeRule.waitForTheKeyboard()

        composeRule.onNode(message("On my wya")).performTouchInput { longClick() }
        tap("Edit")
        val editBox = hasContentDescription("Your message") and hasSetTextAction()
        waitFor(editBox and hasText("On my wya"))
        composeRule.onNode(editBox).performTextReplacement("On my way")
        tap(hasContentDescription("Save") and hasClickAction())
        waitFor(message("edited, On my way"))
        waitFor(box)

        composeRule.onNode(message("On my way")).performTouchInput { longClick() }
        tap("Delete")
        waitFor(hasText("Delete message?"))
        composeRule.onNode(message("On my way")).assertExists("It asks first")
        tap("Delete message")
        waitUntilGone(message("On my way"))
        composeRule.onNode(message("Copy is ready")).assertExists()
    }

    @Test
    fun olderMessages_comeWhileScrollingUp() {
        openChat()
        composeRule.onNode(message("The very first one")).assertDoesNotExist()

        composeRule.waitUntil(TIMEOUT_MS) {
            composeRule.onNode(hasScrollToIndexAction()).performTouchInput { swipeDown() }
            shows(message("The very first one"))
        }

        tap(hasContentDescription("Go to the newest message"))
        waitFor(message("Copy is ready"))
    }

    @Test
    fun fromProjects_aChatOpens_andSigningOutTakesItAway() {
        openApp()
        waitFor(home)
        tap(hasContentDescription("Open the menu"))
        tap(hasText("Projects") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected))
        tap(hasContentDescription("Open the chat of Website redesign"))
        waitFor(message("Copy is ready"))

        onMain { chats.state.value = ChatsState(ChatAvailability.NOT_CONNECTED) }

        waitFor(hasText("Sign in to AI Multi"))
        composeRule.onNode(box).assertDoesNotExist()
        tap(hasContentDescription("Back"))
        waitFor(hasText("Website redesign"))
        composeRule.onNode(hasContentDescription("Open the chat of Website redesign")).assertDoesNotExist()
        tap(hasContentDescription("Open the menu"))
        waitFor(hasText("Weekly Goals") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected))
        composeRule.onNode(hasText("Chats") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).assertDoesNotExist()
        composeRule.onNode(hasContentDescription("Chats, nothing new")).assertDoesNotExist()
    }

    private companion object {
        const val DRAFTS_FILE = "chats-test"

        /** December 21, 2026, noon in UTC. */
        const val FIRST_SENT_AT = 1_797_854_400_000L
    }
}

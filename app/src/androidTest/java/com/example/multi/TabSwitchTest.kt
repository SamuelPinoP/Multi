package com.example.multi

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.multi.data.EventDatabase
import com.example.multi.data.RoomEventsRepository
import com.example.multi.data.RoomNotesRepository
import com.example.multi.data.RoomTasksRepository
import com.example.multi.data.RoomWeeklyGoalsRepository
import com.example.multi.data.SharedDraftStore
import com.example.multi.data.assistant.Assistant
import com.example.multi.data.assistant.AssistantState
import com.example.multi.data.assistant.Availability
import com.example.multi.data.assistant.ChatSummary
import com.example.multi.data.assistant.Notice
import com.example.multi.data.assistant.Proposal
import com.example.multi.data.assistant.Sent
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.calendar.CalendarView
import com.example.multi.ui.navigation.Screen
import com.example.multi.util.LastCalendarPreferences
import com.example.multi.util.LastVisitedPreferences
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * A tap on a tab, or on a page in the menu, goes from one whole page to the next in one step (#959). These tests look
 * at the frames of a switch one by one, and fail when one shows a fade, two pages at once, a page without its list, the
 * AI bar of the other page, or anything on a tab besides that it's lit. The database is held back while a page opens,
 * and then gives one answer per frame, so a page that shows itself before it has them all is always seen.
 */
@RunWith(AndroidJUnit4::class)
class TabSwitchTest {

    /**
     * Does the app's work on its data, but while it's closed only when the test says so, one thing at a time. The test's
     * clock doesn't wait for that work: on CI, the second that the page before stays at most was over before it was done.
     */
    private class Gate : Executor {
        private val waiting = LinkedBlockingQueue<Runnable>()
        private var isClosed = false

        /** Whether the test's own data is in. Until then nothing waits for the threads that [SlowBackgroundWork] makes late. */
        @Volatile
        var isForTheApp = false

        override fun execute(work: Runnable): Unit = synchronized(this) {
            when {
                isClosed -> waiting += work
                isForTheApp -> ArchTaskExecutor.getInstance().executeOnDiskIO(work)
                else -> thread { work.run() }
            }
        }

        fun close() = synchronized(this) { isClosed = true }

        /** Does the first thing that waits. If nothing does, the app gets a moment to ask for something. */
        fun answerOne() {
            waiting.poll(MOMENT_MS, TimeUnit.MILLISECONDS)?.run()
        }

        fun open() = synchronized(this) {
            isClosed = false
            while (true) execute(waiting.poll() ?: break)
        }
    }

    /** An assistant that nobody asks anything, so that the menu has the AI page. */
    private class QuietAssistant : Assistant {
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

    /** A page by its name, with something that's only there once the page has its list, and a way to [open] it. */
    private class Page(val name: String, val inList: SemanticsMatcher, val isTab: Boolean = false, val open: () -> Unit)

    /** What the app shows: the page with the AI bar, down to the [end] of it, and the tabs under it. */
    private class Shown(val screen: Bitmap, end: Int) {
        val page: Bitmap = Bitmap.createBitmap(screen, 0, 0, screen.width, end)
        val tabs: Bitmap = Bitmap.createBitmap(screen, 0, end, screen.width, screen.height - end)
    }

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val gate = Gate()
    private lateinit var database: EventDatabase

    private var topOfTabs = 0

    /** What the app shows between two switches, once nothing on it changes any more. */
    private lateinit var still: Shown

    private val home = Page("Home", hasText("All tasks"), isTab = true) { tapTab("Home") }

    @Before
    fun setUp() {
        LastVisitedPreferences.forget(context)
        LastCalendarPreferences.setLastView(context, CalendarView.AGENDA) // The Calendar tab opens on the view used last.
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java)
            .setQueryExecutor(gate).setTransactionExecutor(gate).build()
        val files = ServiceLocator.provideAttachedFiles(context)
        val behindTheGate = gate.asCoroutineDispatcher()
        val notes = RoomNotesRepository(database, ServiceLocator.provideAudioFiles(context), files, behindTheGate)
        val events = RoomEventsRepository(database, behindTheGate)
        val goals = RoomWeeklyGoalsRepository(database, behindTheGate)
        val tasks = RoomTasksRepository(database, files, behindTheGate)
        runBlocking {
            repeat(30) { tasks.insert(Task(title = "Task ${it + 1}")) }
            tasks.insertProject(Project(uuid = "", name = "Website redesign", color = null))
            events.insert(Event(title = "Dentist", description = "", date = "${LocalDate.now().plusDays(1)}"))
            notes.insert(Note(header = "Groceries", content = "Milk"))
            notes.moveToTrash(listOf(checkNotNull(notes.getNote(notes.insert(Note(header = "Old packing list", content = "Socks"))))))
            goals.insert(WeeklyGoal(header = "Read a chapter", frequency = 3))
        }
        gate.isForTheApp = true
        ServiceLocator.setNotesRepository(notes)
        ServiceLocator.setEventsRepository(events)
        ServiceLocator.setWeeklyGoalsRepository(goals)
        ServiceLocator.setTasksRepository(tasks)
        ServiceLocator.setAssistant(QuietAssistant())
        context.getSharedPreferences(DRAFTS_FILE, 0).edit().clear().commit()
        ServiceLocator.setDraftStore(SharedDraftStore(context, DRAFTS_FILE))
        ActivityScenario.launch(MainActivity::class.java)
        waitFor(home.inList)
        topOfTabs = composeRule.onNode(tab("Home")).fetchSemanticsNode().boundsInRoot.top.toInt()
        still = shownForGood()
    }

    @After
    fun tearDown() {
        gate.open()
        composeRule.mainClock.autoAdvance = true
        val activity = activityInFront()
        instrumentation.runOnMainSync { activity.finish() }
        composeRule.waitUntil(TIMEOUT_MS) { activity.isDestroyed }
        ServiceLocator.setNotesRepository(null)
        ServiceLocator.setEventsRepository(null)
        ServiceLocator.setWeeklyGoalsRepository(null)
        ServiceLocator.setTasksRepository(null)
        ServiceLocator.setAssistant(null)
        ServiceLocator.setDraftStore(null)
        LastVisitedPreferences.forget(context)
        database.close()
    }

    @Test
    fun aTab_showsItsWholePageInOneStep_whereItWasLeft() {
        val tabs = listOf(
            Page("Tasks", hasContentDescription("Task ", substring = true), isTab = true) { tapTab("Tasks") },
            Page("Calendar", hasContentDescription("Dentist", substring = true), isTab = true) { tapTab("Calendar") },
            Page("Projects", hasText("Website redesign"), isTab = true) { tapTab("Projects") },
        )
        val left = tabs.associateWith { tab ->
            assertOneStep(tab, isNew = true)
            scrollDown()
            still = shownForGood()
            still.page
        }
        assertOneStep(home, isNew = false)
        tabs.forEach { tab ->
            assertOneStep(tab, isNew = false)
            assertTrue("${tab.name} isn't where it was left", still.page.sameAs(left[tab]))
        }
        assertOneStep(Page("Home, with Back", home.inList) { pressBack() }, isNew = false)
    }

    /** The AI page has a box of its own instead of the AI bar, which goes and comes back with the page. */
    @Test
    fun aPageInTheMenu_showsWholeInOneStep() {
        val notes = Page("Notes", hasText("Groceries")) { openFromMenu("Notes") }
        listOf(
            notes,
            Page("AI", hasText("What do you want to get done?")) { openFromMenu("AI") },
            Page("Trash", hasText("Old packing list")) { openFromMenu("Trash") },
            Page("Weekly Goals", hasText("Read a chapter")) { openFromMenu("Goals") },
            Page("Settings", settingsPage) { openSettings() },
        ).forEach { assertOneStep(it, isNew = true) }
        assertOneStep(notes, isNew = false)
    }

    /** The recording page has the screen to itself (#905). It's opened with a link here, as from its notification. */
    @Test
    fun theTabs_goAndComeBack_withTheirPage() {
        assertOneStep(Page("The recording page", hasText("Voice note")) { openLink(Screen.AudioNote()) }, isNew = true, withTabs = true)
        assertOneStep(Page("Weekly Goals", hasText("Read a chapter")) { openLink(Screen.WeeklyGoals()) }, isNew = true, withTabs = true)
    }

    @Test
    fun aPageThatTakesLong_showsWhatItHas_afterASecond() {
        openLink(Screen.Notes)
        composeRule.mainClock.advanceTimeByFrame()
        assertTrue("Home went at once", shown().page.sameAs(still.page))
        composeRule.mainClock.advanceTimeBy(900)
        assertTrue("Home went before the notes were there", shown().page.sameAs(still.page))
        composeRule.mainClock.advanceTimeBy(200)
        assertFalse("Home stays although the notes don't come", shown().page.sameAs(still.page))
    }

    /**
     * Opens [page], and checks that each frame from then on shows either the page before or all of the new one. For a
     * page that [isNew], what it reads comes some frames later, bit by bit. One that was open before has it from the
     * first frame. The tabs show which one is lit at once or, [withTabs], go or come back in the same frame as the page.
     */
    private fun assertOneStep(page: Page, isNew: Boolean, withTabs: Boolean = false) {
        val before = still
        val frames = mutableListOf<Shown>()
        fun nextFrame() {
            composeRule.mainClock.advanceTimeByFrame()
            frames += shown()
        }
        fun nextFrameWithAnAnswer() {
            gate.answerOne()
            composeRule.waitForIdle()
            nextFrame()
        }
        page.open()
        nextFrame()
        if (page.isTab) composeRule.onNode(tab(page.name)).assertIsSelected()
        repeat(HELD_FRAMES) { nextFrame() }
        val end = SystemClock.uptimeMillis() + TIMEOUT_MS
        while (frames.last().page.sameAs(before.page)) {
            assertTrue("${page.name} never came", SystemClock.uptimeMillis() < end)
            nextFrameWithAnAnswer()
        }
        repeat(FRAMES_AFTER) { nextFrameWithAnAnswer() }
        gate.open()
        composeRule.mainClock.autoAdvance = true
        waitFor(page.inList)
        still = shownForGood()

        // A new page can be whole at once too: the app had the tasks already, for the + and the task sheet.
        if (withTabs) return assertOneStep(page.name, frames.map { it.screen }, before.screen, still.screen, isAtOnce = !isNew)
        assertOneStep(page.name, frames.map { it.page }, before.page, still.page, isAtOnce = !isNew)
        assertOneStep("The tabs, for ${page.name}", frames.map { it.tabs }, before.tabs, still.tabs, isAtOnce = page.isTab)
    }

    /** Checks that [frames] go from the picture [before] to the one [after] in one step, or show only that one. */
    private fun assertOneStep(what: String, frames: List<Bitmap>, before: Bitmap, after: Bitmap, isAtOnce: Boolean) {
        val seen = frames.map { if (it.sameAs(after)) AFTER else if (it.sameAs(before)) BEFORE else NEITHER }
        val steps = seen.filterIndexed { index, now -> index == 0 || now != seen[index - 1] }
        val oneStep = if (!isAtOnce && seen.first() == BEFORE) listOf(BEFORE, AFTER) else listOf(AFTER)
        assertEquals("$what, frame by frame: $seen", oneStep, steps)
    }

    /** From here on, nothing moves but frame by frame, and nothing comes from the database. */
    private fun hold() {
        composeRule.mainClock.autoAdvance = false
        gate.close()
    }

    private fun tapTab(name: String) {
        hold()
        composeRule.onNode(tab(name)).tap()
    }

    private fun openLink(screen: Screen) {
        hold()
        composeRule.openLink(screen)
    }

    private fun openFromMenu(section: String) {
        composeRule.onNodeWithContentDescription("Open the menu").tap()
        openWith(menuRow(section))
    }

    /** The account sheet has Settings (#901), and the menu's last row opens it. */
    private fun openSettings() {
        composeRule.onNodeWithContentDescription("Open the menu").tap()
        waitFor(menuAccount)
        composeRule.waitForIdle()
        composeRule.onNode(menuAccount).tap()
        openWith(hasText("Settings") and hasClickAction())
    }

    /** Taps the [row] of a page, and waits until what it's in, which slides away over that page, is gone. */
    private fun openWith(row: SemanticsMatcher) {
        waitFor(row)
        composeRule.waitForIdle()
        hold()
        composeRule.onNode(row).tap()
        while (composeRule.onAllNodes(row).fetchSemanticsNodes().isNotEmpty()) composeRule.mainClock.advanceTimeByFrame()
    }

    private fun pressBack() {
        hold()
        val activity = activityInFront()
        instrumentation.runOnMainSync { activity.onBackPressedDispatcher.onBackPressed() }
    }

    private fun tab(name: String) = hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    /** Scrolls the page a little, if it's longer than the screen. */
    private fun scrollDown() {
        val lists = composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
        if (lists.fetchSemanticsNodes().isNotEmpty()) lists.onFirst().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 300f) }
    }

    private fun waitFor(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) {
        try {
            composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty()
        } catch (e: IllegalStateException) {
            false // The app hasn't drawn yet.
        }
    }

    private fun shown() = Shown(composeRule.onRoot().captureToImage().asAndroidBitmap(), end = topOfTabs)

    /** What the app shows once nothing on it has changed for a moment. */
    private fun shownForGood(): Shown {
        val end = SystemClock.uptimeMillis() + TIMEOUT_MS
        var shown = shown()
        var since = SystemClock.uptimeMillis()
        while (SystemClock.uptimeMillis() - since < STILL_MS) {
            assertTrue("The page goes on changing", SystemClock.uptimeMillis() < end)
            SystemClock.sleep(STILL_MS / 3)
            composeRule.waitForIdle()
            val next = shown()
            if (!next.screen.sameAs(shown.screen)) {
                shown = next
                since = SystemClock.uptimeMillis()
            }
        }
        return shown
    }

    private companion object {
        const val DRAFTS_FILE = "tab-switch-test"

        /** What a frame shows. */
        const val BEFORE = "the one before"
        const val AFTER = "the new one"
        const val NEITHER = "NEITHER"

        /** How many frames to look at before what the page reads can come. */
        const val HELD_FRAMES = 3

        /** How many frames to look at once the page has changed: more than the 120 ms that the fade took (#959). */
        const val FRAMES_AFTER = 10

        /** How long the app has to ask its database for something before the next frame. */
        const val MOMENT_MS = 20L

        /** Longer than the app takes to read something, also while [SlowBackgroundWork] slows it. */
        const val STILL_MS = 750L
    }
}

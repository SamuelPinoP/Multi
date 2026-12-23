package com.example.multi.ui.navigation

import com.example.multi.Event
import com.example.multi.Task
import com.example.multi.ThemeChoice
import com.example.multi.TrashedEvent
import com.example.multi.TrashedNote
import com.example.multi.TrashedTask
import com.example.multi.data.chats.ChatAvailability
import com.example.multi.data.chats.ChatsState
import com.example.multi.data.chats.ProjectChat
import com.example.multi.data.chats.ProjectChats
import com.example.multi.testutil.FakeEventsRepository
import com.example.multi.testutil.FakeNotesRepository
import com.example.multi.testutil.FakeProjectChats
import com.example.multi.testutil.FakeTasksRepository
import com.example.multi.ui.aibar.AiBarPlace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** The shell around every screen (#758): the theme, and the number of items in the menu's Trash. */
@OptIn(ExperimentalCoroutinesApi::class)
class ShellViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val notes = FakeNotesRepository(
        initialTrash = listOf(
            TrashedNote(id = 1, header = "Old", content = "", created = 1, deleted = 2),
            TrashedNote(id = 2, header = "Older", content = "", created = 1, deleted = 1),
        ),
    )
    private val dentist = Event(id = 3, title = "Dentist", description = "", date = null)
    private val events = FakeEventsRepository(
        initialEvents = listOf(dentist),
        initialTrash = listOf(TrashedEvent(id = 4, title = "Party", description = "", date = null, deleted = 1)),
    )
    private val tasks = FakeTasksRepository(
        initial = listOf(Task(id = 5, title = "Book the hotel")),
        initialTrash = listOf(TrashedTask(Task(id = 6, title = "Buy milk"), deleted = 1)),
    )

    /** The themes kept, in order. */
    private val saved = mutableListOf<ThemeChoice>()

    /** Where the AI bar was put, in order. */
    private val placed = mutableListOf<AiBarPlace>()

    /** Whether the calendar was to show tasks, in order. */
    private val calendarTasks = mutableListOf<Boolean>()

    private fun shell(
        theme: ThemeChoice = ThemeChoice.SYSTEM,
        aiBar: AiBarPlace = AiBarPlace.BAR,
        showsCalendarTasks: Boolean = true,
        chats: ProjectChats? = null,
    ) = ShellViewModel(
        { theme }, { saved += it }, notes, events, tasks, { aiBar }, { placed += it }, { showsCalendarTasks },
        { calendarTasks += it }, chats,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun theTheme_isTheOneKept() {
        assertEquals(ThemeChoice.DARK, shell(ThemeChoice.DARK).theme.value)
        assertEquals(ThemeChoice.SYSTEM, shell().theme.value)
    }

    @Test
    fun aThemeChosen_showsAtOnce_andIsKept() {
        val shell = shell()
        shell.choose(ThemeChoice.LIGHT)

        assertEquals(ThemeChoice.LIGHT, shell.theme.value)
        assertEquals(listOf(ThemeChoice.LIGHT), saved)
    }

    @Test
    fun theMenusSwitch_picksTheThemeThatIsNotShowing() {
        val shell = shell()
        shell.switchTheme(isDark = false)
        assertEquals(ThemeChoice.DARK, shell.theme.value)

        shell.switchTheme(isDark = true)
        assertEquals(ThemeChoice.LIGHT, shell.theme.value)
        assertEquals(listOf(ThemeChoice.DARK, ThemeChoice.LIGHT), saved)
    }

    /** The menu has Chats only while there are some, with how many have news (#858). */
    @Test
    fun theChatsWithNews_areCounted_whileThereAreChats() = runTest(dispatcher) {
        val chats = FakeProjectChats()
        val unread = shell(chats = chats).unreadChats
        unread.launchIn(backgroundScope)
        advanceUntilIdle()
        assertEquals(0, unread.value)

        chats.chats.value = listOf(ProjectChat("site", "Website", null, unread = 3), ProjectChat("trip", "Trip", null))
        advanceUntilIdle()
        assertEquals(1, unread.value)

        listOf(ChatAvailability.NOT_CONNECTED, ChatAvailability.MISSING, ChatAvailability.UNKNOWN).forEach {
            chats.state.value = ChatsState(it)
            advanceUntilIdle()
            assertNull("$it", unread.value)
        }
    }

    @Test
    fun theAiBar_isWhereThePersonPutIt() {
        assertEquals(AiBarPlace.BUTTON, shell(aiBar = AiBarPlace.BUTTON).aiBar.value)
        assertEquals(AiBarPlace.BAR, shell().aiBar.value)
    }

    @Test
    fun theAiBarPut_showsAtOnce_andIsKept() {
        val shell = shell()

        shell.placeAiBar(AiBarPlace.HIDDEN)
        shell.placeAiBar(AiBarPlace.BUTTON)

        assertEquals(AiBarPlace.BUTTON, shell.aiBar.value)
        assertEquals(listOf(AiBarPlace.HIDDEN, AiBarPlace.BUTTON), placed)
    }

    @Test
    fun theCalendarsTasks_showOrNot_asThePersonChose_andThatIsKept() {
        assertEquals(false, shell(showsCalendarTasks = false).calendarTasks.value)
        val shell = shell()
        assertEquals(true, shell.calendarTasks.value)

        shell.showCalendarTasks(false)

        assertEquals(false, shell.calendarTasks.value)
        assertEquals(listOf(false), calendarTasks)
    }

    @Test
    fun theTrash_countsTheDeletedNotesEventsAndTasks_asTheyChange() = runTest(dispatcher) {
        val shell = shell()
        shell.trashCount.launchIn(backgroundScope)
        advanceUntilIdle()
        assertEquals(4, shell.trashCount.value)

        events.moveToTrash(dentist)
        advanceUntilIdle()
        assertEquals(5, shell.trashCount.value)

        tasks.moveToTrash(5)
        advanceUntilIdle()
        assertEquals(6, shell.trashCount.value)
    }

    @Test
    fun aKindThatCannotBeRead_countsNothing_andTheOthersStill() = runTest(dispatcher) {
        notes.failObserve = true
        val shell = shell()
        shell.trashCount.launchIn(backgroundScope)
        advanceUntilIdle()

        assertEquals(2, shell.trashCount.value)
    }
}

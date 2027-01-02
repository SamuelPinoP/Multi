package com.example.multi.ui.calendar

import androidx.lifecycle.SavedStateHandle
import com.example.multi.Event
import com.example.multi.Note
import com.example.multi.Task
import com.example.multi.TaskStatus
import com.example.multi.testutil.FakeEventsRepository
import com.example.multi.testutil.FakeNotesRepository
import com.example.multi.testutil.FakeTasksRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** The Calendar tab (#761): its views, the day selected and what is on each day. Today is Monday, December 7, 2026. */
@OptIn(ExperimentalCoroutinesApi::class)
class CalendarViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val monday = LocalDate.of(2026, 12, 7)

    /** A clock that the test moves on. */
    private class TestClock(var today: LocalDate) : Clock() {
        override fun instant(): Instant = today.atTime(12, 0).toInstant(ZoneOffset.UTC)
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
    }

    private val clock = TestClock(monday)
    private val minutes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val showsTasks = MutableStateFlow(true)

    private val standup = Event(id = 1, title = "Standup", description = "", date = "Every Monday")
    private val dentist = Event(id = 2, title = "Dentist", description = "", date = "2026-12-09")
    private val someday = Event(id = 3, title = "Someday", description = "", date = null)
    private val rent = Task(id = 1, title = "Pay the rent", dueDate = monday)

    private val events = FakeEventsRepository(listOf(standup, dentist, someday))
    private val tasks = FakeTasksRepository(listOf(rent))
    private val notes = FakeNotesRepository()

    private fun viewModel(
        state: SavedStateHandle = SavedStateHandle(),
        view: CalendarView = CalendarView.AGENDA,
        day: LocalDate? = null,
        events: FakeEventsRepository = this.events,
    ) = CalendarViewModel(events, tasks, notes, showsTasks, state, view, day, clock, minutes, DayOfWeek.SUNDAY)

    /** A calendar that's on screen, with its events read. */
    private fun TestScope.shownViewModel(
        state: SavedStateHandle = SavedStateHandle(),
        view: CalendarView = CalendarView.AGENDA,
        day: LocalDate? = null,
        events: FakeEventsRepository = this@CalendarViewModelTest.events,
    ): CalendarViewModel = viewModel(state, view, day, events).also {
        it.uiState.launchIn(backgroundScope)
        advanceUntilIdle()
    }

    private val CalendarViewModel.state: CalendarUiState get() = uiState.value

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // Opening it

    @Test
    fun itOpensOnToday_andShowsWhatIsOnIt_onceThatsRead() = runTest(dispatcher) {
        val viewModel = viewModel()
        assertTrue(viewModel.state.isLoading)
        assertEquals(CalendarView.AGENDA to monday, viewModel.state.view to viewModel.state.selected)

        viewModel.uiState.launchIn(backgroundScope)
        advanceUntilIdle()

        val state = viewModel.state
        assertFalse(state.isLoading)
        assertEquals(monday, state.selected)
        assertEquals(DayItems(listOf(standup), listOf(rent)), state.days.on(monday))
        assertEquals(listOf(monday, dentist.day, monday.plusDays(7)), state.agenda.days.take(3).map { it.date })
        assertEquals(listOf(someday), state.days.undated)
        assertEquals("1 event today · 2 this week", state.summary)
    }

    @Test
    fun itOpensOnTheViewAndTheDayItIsAskedFor() = runTest(dispatcher) {
        val state = shownViewModel(view = CalendarView.MONTH, day = dentist.day).state

        assertEquals(CalendarView.MONTH to dentist.day, state.view to state.selected)
        assertEquals(dentist.day, state.agenda.days.first().date)
    }

    @Test
    fun theViewAndTheDay_comeBack_afterAndroidEndsTheApp() = runTest(dispatcher) {
        val saved = SavedStateHandle()
        shownViewModel(saved).apply {
            show(CalendarView.GOALS)
            select(dentist.day)
        }
        advanceUntilIdle()

        // The app opens the screen again as it was asked for the first time.
        val state = shownViewModel(saved, view = CalendarView.AGENDA, day = monday.plusDays(20)).state

        assertEquals(CalendarView.GOALS to dentist.day, state.view to state.selected)
    }

    @Test
    fun aDayFarOutsideTheCalendar_opensItsLastOne() = runTest(dispatcher) {
        val viewModel = shownViewModel(day = LocalDate.of(2300, 1, 1))

        assertEquals(LocalDate.of(2076, 12, 31), viewModel.state.selected)
        assertEquals(viewModel.range.endInclusive, viewModel.state.selected)
    }

    // The days

    @Test
    fun whatChangesAnywhereInTheApp_showsAtOnce() = runTest(dispatcher) {
        val viewModel = shownViewModel()

        events.update(dentist.copy(date = "2026-12-10"), from = dentist)
        tasks.setStatus(rent.id, TaskStatus.DONE)
        advanceUntilIdle()

        assertTrue(viewModel.state.days.on(dentist.day).isEmpty)
        assertEquals(listOf("Dentist"), viewModel.state.days.on(LocalDate.of(2026, 12, 10)).events.map { it.title })
        assertTrue(viewModel.state.days.on(monday).tasks.single().isDone)
    }

    @Test
    fun tasks_showOnTheirDueDay_whileSettingsSaysSo() = runTest(dispatcher) {
        val viewModel = shownViewModel()
        assertEquals(listOf(rent), viewModel.state.days.on(monday).tasks)

        showsTasks.value = false
        advanceUntilIdle()
        assertEquals(DayItems(listOf(standup)), viewModel.state.days.on(monday))

        showsTasks.value = true
        advanceUntilIdle()
        assertEquals(listOf(rent), viewModel.state.days.on(monday).tasks)
    }

    @Test
    fun anEventsNote_hasItsTitle_orItsFirstWords() = runTest(dispatcher) {
        fun note(id: Long, header: String, content: String, event: Long) =
            Note(id = id, header = header, content = content, created = id, lastOpened = id, attachmentUri = "event:$event")
        val viewModel = shownViewModel()

        notes.insert(note(1, "Dentist", "Ask about the crown", event = 2))
        notes.insert(note(2, " ", "\nAgenda\nBudget", event = 1))
        notes.insert(note(3, "Empty", " ", event = 3))
        advanceUntilIdle()

        assertEquals(mapOf(2L to "Dentist", 1L to "Agenda"), viewModel.state.noteTitles)
    }

    @Test
    fun theAgenda_showsThirtyDays_andThirtyMoreEachTime_untilAnotherDayIsSelected() = runTest(dispatcher) {
        val daily = List(100) { Event(id = it + 1L, title = "Day $it", description = "", date = monday.plusDays(it.toLong()).toString()) }
        val viewModel = shownViewModel(events = FakeEventsRepository(daily))
        assertEquals(1 + 30, viewModel.state.agenda.days.size)
        assertTrue(viewModel.state.agenda.hasLater)

        viewModel.showLaterDays()
        advanceUntilIdle()
        assertEquals(1 + 60, viewModel.state.agenda.days.size)

        viewModel.select(monday.plusDays(1))
        advanceUntilIdle()
        assertEquals(1 + 30, viewModel.state.agenda.days.size)
    }

    // Today

    @Test
    fun aCalendarLeftOnToday_showsTheNewDay_afterMidnight() = runTest(dispatcher) {
        val viewModel = shownViewModel()

        clock.today = monday.plusDays(1)
        minutes.emit(Unit)
        advanceUntilIdle()

        assertEquals(monday.plusDays(1) to monday.plusDays(1), viewModel.state.today to viewModel.state.selected)
        assertEquals("No events today · 2 this week", viewModel.state.summary)
    }

    @Test
    fun aDaySelected_staysSelected_afterMidnight() = runTest(dispatcher) {
        val viewModel = shownViewModel()
        viewModel.select(dentist.day)

        clock.today = monday.plusDays(1)
        viewModel.shown()
        advanceUntilIdle()

        assertEquals(monday.plusDays(1) to dentist.day, viewModel.state.today to viewModel.state.selected)
    }

    @Test
    fun todaySelectedAgain_followsTheClockAgain() = runTest(dispatcher) {
        val viewModel = shownViewModel(day = dentist.day)
        viewModel.select(monday)

        clock.today = monday.plusDays(1)
        viewModel.shown()
        advanceUntilIdle()

        assertEquals(monday.plusDays(1), viewModel.state.selected)
    }

    // The day of an event

    @Test
    fun anEventOnAnotherDay_showsOnItsOwn() = runTest(dispatcher) {
        val viewModel = shownViewModel()

        viewModel.showDayOf(dentist)
        advanceUntilIdle()
        assertEquals(dentist.day, viewModel.state.selected)

        viewModel.showDayOf(standup) // Today, though it's on many days.
        advanceUntilIdle()
        assertEquals(monday, viewModel.state.selected)
    }

    @Test
    fun anEventOnTheDaySelected_orOnNone_leavesTheDayAsItIs() = runTest(dispatcher) {
        val nextMonday = monday.plusDays(7)
        val viewModel = shownViewModel(day = nextMonday)

        viewModel.showDayOf(standup)
        viewModel.showDayOf(someday)
        advanceUntilIdle()

        assertEquals(nextMonday, viewModel.state.selected)
    }

    // Errors

    @Test
    fun eventsThatCannotBeRead_areReported_andTheTasksStillShow_untilTryingAgainReadsThem() = runTest(dispatcher) {
        val events = FakeEventsRepository(listOf(standup)).apply { failObserve = true }
        val viewModel = shownViewModel(events = events)

        assertTrue(viewModel.state.loadFailed)
        assertFalse(viewModel.state.isLoading)
        assertEquals("It doesn't count events that it doesn't have", "", viewModel.state.summary)
        assertEquals(DayItems(tasks = listOf(rent)), viewModel.state.days.on(monday))

        events.failObserve = false
        viewModel.retry()
        advanceUntilIdle()

        assertFalse(viewModel.state.loadFailed)
        assertEquals(DayItems(listOf(standup), listOf(rent)), viewModel.state.days.on(monday))
    }

    @Test
    fun tasksAndNotesThatCannotBeRead_leaveTheEvents() = runTest(dispatcher) {
        tasks.failObserve = true
        notes.failObserve = true

        val state = shownViewModel().state

        assertFalse(state.isLoading)
        assertEquals(DayItems(listOf(standup)), state.days.on(monday))
    }

    private val Event.day: LocalDate get() = LocalDate.parse(date)
}

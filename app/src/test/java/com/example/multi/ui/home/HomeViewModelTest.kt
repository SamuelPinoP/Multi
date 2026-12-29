package com.example.multi.ui.home

import com.example.multi.Event
import com.example.multi.Note
import com.example.multi.Project
import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.TaskStatus
import com.example.multi.WeeklyGoal
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.AiMultiAccount
import com.example.multi.data.chats.LastMessage
import com.example.multi.data.chats.ProjectChat
import com.example.multi.data.chats.ProjectChats
import com.example.multi.testutil.FakeAiMultiAccount
import com.example.multi.testutil.FakeDraftStore
import com.example.multi.testutil.FakeEventsRepository
import com.example.multi.testutil.FakeNotesRepository
import com.example.multi.testutil.FakeProjectChats
import com.example.multi.testutil.FakeTasksRepository
import com.example.multi.testutil.FakeWeeklyGoalsPreferences
import com.example.multi.testutil.FakeWeeklyGoalsRepository
import com.example.multi.ui.voice.EnglishVoiceWords
import com.example.multi.weekNumber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {

    /** A clock the test moves, in UTC. */
    private class MovableClock(var time: LocalDateTime) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = throw UnsupportedOperationException()
        override fun instant(): Instant = time.toInstant(ZoneOffset.UTC)
    }

    private val dispatcher = StandardTestDispatcher()

    /** Monday, December 7, 2026, as in DESIGN.md's screens. The last seven days start on Tuesday the 1st. */
    private val today = LocalDate.of(2026, 12, 7)
    private val clock = MovableClock(today.atTime(9, 30))

    /** The start of each minute, which the test says when it is. */
    private val minutes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val drafts = FakeDraftStore()
    private val preferences = FakeWeeklyGoalsPreferences()

    /** What the phone keeps of the card that says that the work is only on this phone (#902). */
    private var isCardPutAway = false

    /** [date] at [hour] o'clock, in UTC, as a task's completion time. */
    private fun at(date: LocalDate, hour: Int) = date.atTime(hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun task(id: Long, due: LocalDate? = null, priority: TaskPriority = TaskPriority.NONE, doneAt: Long? = null) = Task(
        id = id,
        title = "Task $id",
        status = if (doneAt == null) TaskStatus.TODO else TaskStatus.DONE,
        priority = priority,
        dueDate = due,
        createdAt = id,
        completedAt = doneAt,
    )

    private fun goal(id: Long, name: String, frequency: Int, dayStates: String, week: LocalDate = today) =
        WeeklyGoal(id = id, header = name, frequency = frequency, weekNumber = weekNumber(week), dayStates = dayStates)

    private fun tasks(vararg tasks: Task) = FakeTasksRepository(tasks.toList(), now = clock::millis)

    private fun event(title: String, date: String, startTime: LocalTime?) =
        Event(id = title.hashCode().toLong(), title = title, description = "", date = date, startTime = startTime)

    private val standup = event("Team standup", "Every Monday", LocalTime.of(10, 30))
    private val dentist = event("Dentist", "2026-12-07", LocalTime.of(16, 30))

    /** Home as it opens, before it has read anything. */
    private fun TestScope.opening(
        tasks: FakeTasksRepository = tasks(),
        goals: FakeWeeklyGoalsRepository = FakeWeeklyGoalsRepository(),
        events: FakeEventsRepository = FakeEventsRepository(),
        notes: FakeNotesRepository = FakeNotesRepository(),
        chats: ProjectChats? = FakeProjectChats(),
        account: AiMultiAccount? = null,
    ) = HomeViewModel(
        tasks, events, notes, chats, goals, preferences, drafts, account, isCardPutAway, { isCardPutAway = true }, clock, minutes,
        words = { EnglishVoiceWords },
    ).also { it.uiState.launchIn(backgroundScope) }

    /** Home once it has read everything. */
    private fun TestScope.home(
        tasks: FakeTasksRepository = tasks(),
        goals: FakeWeeklyGoalsRepository = FakeWeeklyGoalsRepository(),
        events: FakeEventsRepository = FakeEventsRepository(),
        notes: FakeNotesRepository = FakeNotesRepository(),
        chats: ProjectChats? = FakeProjectChats(),
        account: AiMultiAccount? = null,
    ) = opening(tasks, goals, events, notes, chats, account).also { advanceUntilIdle() }

    /** Someone's account, which the phone has looked up already, unless [status] is null. */
    private fun account(status: AccountStatus?) = FakeAiMultiAccount().apply { this.status.value = status }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun uiState_countsTheTasksDueToday_theOverdueOnes_andThoseDoneInTheLastSevenDays() = runTest(dispatcher) {
        val sunday = today.minusDays(1)
        val tasks = tasks(
            task(1, due = today),
            task(2, due = today),
            task(3, due = today, doneAt = at(today, 8)),
            task(4, due = today.minusDays(2)),
            task(5, due = today.plusDays(1)),
            task(6),
            task(7, doneAt = at(sunday, 18)),
            task(8, doneAt = at(sunday, 20)),
            task(9, doneAt = at(today.minusDays(6), 0)), // the first of the seven days
            task(10, doneAt = at(today.minusDays(7), 23)), // the day before it
        )

        val state = home(tasks).uiState.value

        assertFalse(state.isLoading)
        assertEquals(today, state.today)
        assertEquals(2, state.dueToday)
        assertEquals(1, state.overdue)
        assertEquals(4, state.doneThisWeek)
        // Each over its bars for Tuesday the 1st to today.
        assertEquals(listOf(0, 0, 0, 0, 1, 0, 3), state.dueByDay)
        assertEquals(listOf(0, 0, 0, 0, 0, 1, 1), state.overdueByDay)
        assertEquals(listOf(1, 0, 0, 0, 0, 2, 1), state.doneByDay)
    }

    /** The app counted from Sunday on, so on a Sunday it said 0 where AI Multi said 1 (#903). */
    @Test
    fun doneThisWeek_onASunday_stillCountsWhatWasDoneOnSaturday() = runTest(dispatcher) {
        val saturday = LocalDate.of(2026, 12, 5)
        clock.time = saturday.plusDays(1).atTime(9, 0)

        val state = home(tasks(task(1, doneAt = at(saturday, 12)))).uiState.value

        assertEquals(1, state.doneThisWeek)
        assertEquals(listOf(0, 0, 0, 0, 0, 1, 0), state.doneByDay)
    }

    @Test
    fun focus_listsTheOpenTasks_overdueFirst_thenTodays_laterOnes_andThoseWithoutADate_sixAtMost() = runTest(dispatcher) {
        val tasks = tasks(
            task(1),
            task(2, priority = TaskPriority.HIGH),
            task(3, due = today.plusDays(9), priority = TaskPriority.URGENT),
            task(4, due = today.plusDays(1)),
            task(5, due = today),
            task(6, due = today, priority = TaskPriority.HIGH),
            task(7, due = today.minusDays(3), priority = TaskPriority.LOW),
            task(8, due = today.minusDays(3), doneAt = at(today, 8)),
        )

        assertEquals(listOf(7L, 6L, 5L, 4L, 3L, 2L), home(tasks).uiState.value.focus.map { it.id })
    }

    /** Home said "All clear" while tasks were open, when none was due by today (#903). */
    @Test
    fun focus_isEmpty_onlyOnceNoTaskIsOpen() = runTest(dispatcher) {
        val tasks = tasks(task(1), task(2, due = today.plusDays(30)))
        val viewModel = home(tasks)
        assertEquals(listOf(2L, 1L), viewModel.uiState.value.focus.map { it.id })

        tasks.setStatus(2, TaskStatus.DONE)
        advanceUntilIdle()
        assertEquals(listOf(1L), viewModel.uiState.value.focus.map { it.id })

        tasks.setStatus(1, TaskStatus.DONE)
        advanceUntilIdle()
        assertEquals(emptyList<Task>(), viewModel.uiState.value.focus)
    }

    @Test
    fun focus_listsASubtaskByItself_andSaysWhatItsPartOf_andHowManySubtasksAreDone() = runTest(dispatcher) {
        val trip = task(1, due = today.plusDays(9)).copy(uuid = "t1", title = "Plan the trip")
        val hotel = task(2, due = today).copy(uuid = "t2", parentUuid = "t1")
        val bags = task(3, doneAt = at(today, 8)).copy(uuid = "t3", parentUuid = "t1")

        val state = home(tasks(trip, hotel, bags)).uiState.value

        assertEquals(listOf(2L, 1L), state.focus.map { it.id })
        assertEquals(1, state.dueToday)
        assertEquals("Plan the trip", state.family.parentOf(hotel)?.title)
        assertEquals(1 to 2, state.family.progressOf(trip)!!.let { it.done to it.total })
    }

    @Test
    fun goals_showThisWeeksDaysDone_cappedAtTheirTarget_inTheOrderOfWeeklyGoals() = runTest(dispatcher) {
        preferences.savedOrder = listOf("M:1", "G:3", "G:1")
        val goals = FakeWeeklyGoalsRepository(
            listOf(
                goal(1, "Run 3× a week", 3, "CC-X---"),
                goal(2, "Read 20 pages", 7, "CC-----"),
                goal(3, "Meditate", 2, "CCC----"),
                // Its week is over, and Weekly Goals hasn't started the new one yet: nothing is done this week.
                goal(4, "Gym 2× a week", 2, "CC-----", week = today.minusWeeks(1)),
            ),
        )

        val state = home(goals = goals).uiState.value

        assertEquals(
            listOf(
                GoalProgress(3, "Meditate", done = 2, target = 2),
                GoalProgress(1, "Run 3× a week", done = 2, target = 3),
                GoalProgress(2, "Read 20 pages", done = 2, target = 7),
                GoalProgress(4, "Gym 2× a week", done = 0, target = 2),
            ),
            state.goals,
        )
    }

    @Test
    fun goals_followTheOrderSetInWeeklyGoals_whenHomeIsShownAgain() = runTest(dispatcher) {
        val goals = FakeWeeklyGoalsRepository(listOf(goal(1, "Run", 3, "-------"), goal(2, "Read", 7, "-------")))
        val viewModel = home(goals = goals)
        assertEquals(listOf(1L, 2L), viewModel.uiState.value.goals.map { it.id })

        preferences.savedOrder = listOf("G:2", "G:1")
        viewModel.shown()
        advanceUntilIdle()

        assertEquals(listOf(2L, 1L), viewModel.uiState.value.goals.map { it.id })
    }

    @Test
    fun uiState_followsWhatChangesElsewhereInTheApp() = runTest(dispatcher) {
        val tasks = tasks(task(1, due = today))
        val goals = FakeWeeklyGoalsRepository(listOf(goal(1, "Run", 3, "-------")))
        val viewModel = home(tasks, goals)

        tasks.insert(task(0, due = today.minusDays(1)))
        tasks.setStatus(1, TaskStatus.DONE)
        goals.update(goal(1, "Run", 3, "-C-----"))
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(0, state.dueToday)
        assertEquals(1, state.overdue)
        assertEquals(listOf(0, 0, 0, 0, 0, 0, 1), state.doneByDay)
        assertEquals(listOf(2L), state.focus.map { it.id })
        assertEquals(listOf(GoalProgress(1, "Run", done = 1, target = 3)), state.goals)
    }

    @Test
    fun next_isTheEventTodayThatStartsNext_andTheOneAfterIt() = runTest(dispatcher) {
        val events = FakeEventsRepository(
            listOf(
                event("Dinner", "2026-12-07", LocalTime.of(19, 0)),
                dentist,
                event("Holiday", "2026-12-07", null),
                event("Breakfast", "2026-12-07", LocalTime.of(8, 0)),
                event("Yoga", "2026-12-08", LocalTime.of(9, 45)),
                event("Choir", "Every Tuesday", LocalTime.of(9, 45)),
                event("Someday", "", LocalTime.of(9, 45)),
                standup,
            ),
        )

        val band = home(events = events).uiState.value.band

        assertEquals(NextEvent(standup, minutes = 60, later = dentist), band.next)
        // Breakfast has started, but the phone doesn't know until when it is.
        assertNull(band.current)
    }

    @Test
    fun next_followsTheClock_whileHomeIsOpen_untilNoEventIsLeftToday() = runTest(dispatcher) {
        val home = home(events = FakeEventsRepository(listOf(standup, dentist)))
        fun nextAt(time: LocalDateTime): NextEvent? {
            clock.time = time
            minutes.tryEmit(Unit)
            advanceUntilIdle()
            return home.uiState.value.band.next
        }

        assertEquals(NextEvent(standup, 15, dentist), nextAt(today.atTime(10, 15)))
        assertEquals(NextEvent(standup, 1, dentist), nextAt(today.atTime(10, 29)))
        assertEquals("It has started", NextEvent(dentist, 360), nextAt(today.atTime(10, 30)))
        assertEquals(NextEvent(dentist, 1), nextAt(today.atTime(16, 29)))
        assertNull(nextAt(today.atTime(16, 30)))
        assertTrue("It had events", home.uiState.value.band.hasEvents)
        assertNull(nextAt(today.plusDays(1).atStartOfDay()))
        assertFalse(home.uiState.value.band.hasEvents)
        assertEquals("Next Monday", NextEvent(standup, 630), nextAt(today.plusDays(7).atStartOfDay()))
    }

    @Test
    fun next_followsTheEvents_alsoForAPersonWithNoTaskAndNoGoal() = runTest(dispatcher) {
        val events = FakeEventsRepository(listOf(standup))
        val home = home(events = events)
        assertEquals(NextEvent(standup, 60), home.uiState.value.band.next)
        assertTrue(home.uiState.value.isNew)

        events.insert(dentist)
        advanceUntilIdle()
        assertEquals("Dentist", home.uiState.value.band.next?.later?.title)

        val moved = standup.copy(startTime = LocalTime.of(17, 0))
        events.update(moved, from = standup)
        advanceUntilIdle()
        assertEquals(listOf("Dentist", "Team standup"), home.uiState.value.band.next?.let { listOf(it.event.title, it.later?.title) })

        events.moveToTrash(moved)
        advanceUntilIdle()
        assertEquals("Dentist" to null, home.uiState.value.band.next?.let { it.event.title to it.later })
    }

    @Test
    fun now_isTheTopTaskOfFocus_andSuggestedNextIsWhatThePlannerSaysAfterIt() = runTest(dispatcher) {
        val tasks = tasks(task(1, due = today), task(2, due = today.plusDays(4)), task(3, due = today.minusDays(1)))
        val home = home(tasks)
        fun band() = home.uiState.value.band.let { band -> band.task?.id to band.suggestion?.let { it.title to it.reason } }

        assertEquals(3L to ("Task 1" to "Due today; schedule it before flexible work."), band())

        tasks.setStatus(3, TaskStatus.DONE)
        advanceUntilIdle()
        assertEquals(1L to ("Task 2" to "Due in 4 days."), band())

        // At midnight Task 1 is late, and Task 2 a day closer.
        clock.time = today.plusDays(1).atStartOfDay()
        minutes.tryEmit(Unit)
        advanceUntilIdle()
        assertEquals(1L to ("Task 2" to "Due in 3 days."), band())
    }

    @Test
    fun suggestedNext_isANote_thenAProject_thenAChat_onceNowShowsTheOnlyTask() = runTest(dispatcher) {
        fun daysAgo(days: Long) = today.minusDays(days).atTime(9, 30).toInstant(ZoneOffset.UTC).toEpochMilli()
        val note = Note(id = 5, header = "Ideas for the trip", content = "", updatedAt = daysAgo(1))
        val tasks = FakeTasksRepository(listOf(task(1)), projects = listOf(Project("garden", "Garden", null, updatedAt = daysAgo(6))))
        val chats = FakeProjectChats()
        chats.chats.value = listOf(ProjectChat("site", "Website", null, last = LastMessage("Ana", false, "Hello", 0, at = daysAgo(2))))
        val notes = FakeNotesRepository(listOf(note))
        val home = home(tasks, notes = notes, chats = chats)
        fun suggested() = home.uiState.value.band.suggestion?.title

        assertEquals("Turn note into action: Ideas for the trip", suggested())

        notes.moveToTrash(listOf(note))
        advanceUntilIdle()
        assertEquals("Review Garden", suggested())

        tasks.syncProject("garden") { null }
        advanceUntilIdle()
        assertEquals("Respond or act on Website discussion", suggested())

        chats.chats.value = emptyList()
        advanceUntilIdle()
        assertNull(suggested())
    }

    @Test
    fun theBand_isEmpty_untilThereIsAnEventTodayOrAnOpenTask() = runTest(dispatcher) {
        val tasks = tasks(task(1, doneAt = at(today, 8)))
        val home = home(tasks, chats = null)
        assertEquals(NowAndNext(), home.uiState.value.band)
        assertTrue(home.uiState.value.band.isEmpty)

        tasks.insert(Task(title = "Call the bank"))
        advanceUntilIdle()
        assertEquals("Call the bank", home.uiState.value.band.task?.title)
        assertFalse(home.uiState.value.band.isEmpty)
    }

    @Test
    fun aNewPerson_isWelcomed_untilTheyHaveATaskOrAGoal() = runTest(dispatcher) {
        val goals = FakeWeeklyGoalsRepository()
        val viewModel = home(goals = goals)
        assertTrue(viewModel.uiState.value.isNew)

        goals.insert(goal(0, "Run", 3, "-------"))
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isNew)

        // A task done long ago is enough too.
        assertFalse(home(tasks(task(1, doneAt = at(today.minusMonths(2), 9)))).uiState.value.isNew)
    }

    @Test
    fun theDayAndTheCounts_followTheClock_whileHomeIsOpen() = runTest(dispatcher) {
        clock.time = today.atTime(23, 59)
        val viewModel = home(tasks(task(1, due = today), task(2, due = today.plusDays(1))))
        assertEquals(today, viewModel.uiState.value.today)

        clock.time = today.plusDays(1).atStartOfDay()
        minutes.tryEmit(Unit)
        advanceUntilIdle()
        val tuesday = viewModel.uiState.value
        assertEquals(today.plusDays(1), tuesday.today)
        assertEquals(1, tuesday.dueToday)
        assertEquals(1, tuesday.overdue)
        assertEquals(listOf(1L, 2L), tuesday.focus.map { it.id })
    }

    @Test
    fun aSliceThatCannotBeRead_showsItsEmptyValue_andTheOthersTheirs() = runTest(dispatcher) {
        val tasks = tasks(task(1, due = today)).apply { failObserve = true }
        val goals = FakeWeeklyGoalsRepository(listOf(goal(1, "Run", 3, "C------")))
        val events = FakeEventsRepository(listOf(standup)).apply { failObserve = true }
        val notes = FakeNotesRepository(listOf(Note(id = 1, content = "Ideas", updatedAt = at(today, 8)))).apply { failObserve = true }

        val state = home(tasks, goals, events, notes).uiState.value

        assertFalse(state.isLoading)
        assertEquals(0, state.dueToday)
        assertEquals(NowAndNext(), state.band)
        assertEquals(listOf(GoalProgress(1, "Run", done = 1, target = 3)), state.goals)
        // Nobody is welcomed as new while their tasks can't be read: they may have some.
        val withoutGoals = home(tasks(task(2)).apply { failObserve = true }).uiState.value
        assertFalse(withoutGoals.isNew)
    }

    @Test
    fun notSignedIn_homeSaysThatTheWorkIsOnlyHere_untilThePersonPutsThatAway_forGood() = runTest(dispatcher) {
        val account = account(AccountStatus.SignedOut)
        val viewModel = home(account = account)
        assertTrue(viewModel.uiState.value.isOnlyHere)

        viewModel.putCardAway()
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isOnlyHere)
        assertTrue("Kept for the next start", isCardPutAway)
        assertFalse(home(account = account).uiState.value.isOnlyHere)

        account.status.value = AccountStatus.Connected(canWrite = true)
        advanceUntilIdle()
        account.status.value = AccountStatus.SignedOut
        advanceUntilIdle()
        assertFalse("Nor after signing in and out", viewModel.uiState.value.isOnlyHere)
    }

    @Test
    fun theWorkIsOnlyHere_forNobodyWhoIsSignedIn_orWasUntilAiMultiEndedIt() = runTest(dispatcher) {
        val account = account(AccountStatus.Connected(canWrite = true))
        val viewModel = home(account = account)
        fun isOnlyHere(): Boolean {
            advanceUntilIdle()
            return viewModel.uiState.value.isOnlyHere
        }
        assertFalse(isOnlyHere())

        account.status.value = AccountStatus.Disconnected
        assertFalse("AI Multi has the work too", isOnlyHere())

        account.status.value = AccountStatus.SignedOut
        assertTrue("They logged out, and never put it away", isOnlyHere())

        account.status.value = AccountStatus.Connected(canWrite = true)
        assertFalse("They signed in from it", isOnlyHere())

        assertFalse("A build without AI Multi's address", home(account = null).uiState.value.isOnlyHere)
    }

    /** What Home says of it comes with the cards that it pushes down, not after them. */
    @Test
    fun whetherTheWorkIsOnlyHere_isKnownWhenHomeShows_butNeverHoldsItUpForLong() = runTest(dispatcher) {
        val account = account(null)
        val slow = opening(account = account)
        runCurrent()
        assertTrue("It waits a moment", slow.uiState.value.isLoading)
        account.status.value = AccountStatus.SignedOut
        runCurrent()
        assertFalse(slow.uiState.value.isLoading)
        assertTrue(slow.uiState.value.isOnlyHere)

        val unknown = account(null)
        val never = opening(account = unknown)
        advanceTimeBy(1_001)
        assertFalse("It doesn't wait longer", never.uiState.value.isLoading)
        assertFalse(never.uiState.value.isOnlyHere)
        unknown.status.value = AccountStatus.SignedOut
        advanceUntilIdle()
        assertTrue(never.uiState.value.isOnlyHere)

        isCardPutAway = true
        val putAway = opening(account = account(null))
        runCurrent()
        assertFalse("Nothing to wait for once it's put away", putAway.uiState.value.isLoading)
    }

    @Test
    fun quickAdd_readsTheDueDayInWhatIsTyped_andAddsTheTask() = runTest(dispatcher) {
        val tasks = tasks()
        val viewModel = home(tasks)

        assertTrue(viewModel.typeQuickAdd("Call the bank tomorrow"))
        advanceUntilIdle()
        assertEquals(QuickAddUiState(title = "Call the bank", dueDate = today.plusDays(1)), viewModel.uiState.value.quickAdd)
        assertTrue(viewModel.uiState.value.quickAdd.canAdd)

        assertTrue(viewModel.addQuickTask())
        // The line is empty at once, ready for the next task.
        assertEquals("", viewModel.quickAddText.value)
        advanceUntilIdle()

        val added = tasks.currentTasks.single()
        assertEquals("Call the bank", added.title)
        assertEquals(today.plusDays(1), added.dueDate)
        assertEquals(HomeMessage.Added(added), viewModel.uiState.value.message)
        assertEquals(QuickAddUiState(), viewModel.uiState.value.quickAdd)
        assertNull(drafts.draft(QUICK_ADD_BOX))

        viewModel.consumeMessage()
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.message)
    }

    @Test
    fun quickAdd_typing_doesNotSortTheTasksAgain() = runTest(dispatcher) {
        val viewModel = home(tasks(task(1), task(2, due = today)))
        val before = viewModel.uiState.value.focus

        viewModel.typeQuickAdd("Call the bank")
        advanceUntilIdle()

        assertEquals("Call the bank", viewModel.uiState.value.quickAdd.title)
        assertSame(before, viewModel.uiState.value.focus)
    }

    @Test
    fun quickAdd_aPickedDayAndPriority_winOverWhatIsTyped() = runTest(dispatcher) {
        val tasks = tasks()
        val viewModel = home(tasks)
        // The 12th is a Saturday: the day of the month wins, with a note to check it.
        viewModel.typeQuickAdd("Pay rent Friday the 12th")
        advanceUntilIdle()
        assertEquals(LocalDate.of(2026, 12, 12), viewModel.uiState.value.quickAdd.dueDate)
        assertNotNull(viewModel.uiState.value.quickAdd.dateNote)

        viewModel.pickQuickAddDate(LocalDate.of(2026, 12, 11))
        viewModel.pickQuickAddPriority(TaskPriority.HIGH)
        advanceUntilIdle()
        assertEquals(
            QuickAddUiState(title = "Pay rent", dueDate = LocalDate.of(2026, 12, 11), priority = TaskPriority.HIGH),
            viewModel.uiState.value.quickAdd,
        )

        // No date, picked, wins over the day typed too.
        viewModel.pickQuickAddDate(null)
        assertTrue(viewModel.addQuickTask())
        advanceUntilIdle()
        assertEquals(
            Task(id = 1, title = "Pay rent", priority = TaskPriority.HIGH, uuid = "task-1"),
            tasks.currentTasks.single().copy(createdAt = 0, updatedAt = 0),
        )
    }

    @Test
    fun quickAdd_keepsWhatIsTypedAndPicked_forAHomeMadeAgain() = runTest(dispatcher) {
        val first = home()
        first.typeQuickAdd("Water the plants")
        first.pickQuickAddDate(today.plusDays(3))
        first.pickQuickAddPriority(TaskPriority.LOW)

        val again = home()

        assertEquals("Water the plants", again.quickAddText.value)
        assertEquals(
            QuickAddUiState(title = "Water the plants", dueDate = today.plusDays(3), priority = TaskPriority.LOW),
            again.uiState.value.quickAdd,
        )

        // "No date", picked over a day typed, is kept as well.
        again.typeQuickAdd("Water the plants tomorrow")
        again.pickQuickAddDate(null)
        assertEquals(null, home().uiState.value.quickAdd.dueDate)
    }

    @Test
    fun quickAdd_withoutATitle_addsNothing_andKeepsTheText() = runTest(dispatcher) {
        val tasks = tasks()
        val viewModel = home(tasks)

        viewModel.typeQuickAdd("tomorrow")
        assertFalse(viewModel.addQuickTask())
        viewModel.typeQuickAdd("   ")
        assertFalse(viewModel.addQuickTask())
        advanceUntilIdle()

        assertEquals(emptyList<Task>(), tasks.currentTasks)
        assertEquals("   ", viewModel.quickAddText.value)
        assertFalse(viewModel.uiState.value.quickAdd.canAdd)
    }

    @Test
    fun quickAdd_thatCannotBeSaved_keepsEverything_andSaysWhy() = runTest(dispatcher) {
        val tasks = tasks().apply { failWrites = true }
        val viewModel = home(tasks)
        viewModel.typeQuickAdd("Buy milk")
        viewModel.pickQuickAddPriority(TaskPriority.MEDIUM)

        assertTrue(viewModel.addQuickTask())
        advanceUntilIdle()

        assertEquals("Buy milk", viewModel.quickAddText.value)
        assertEquals(TaskPriority.MEDIUM, viewModel.uiState.value.quickAdd.priority)
        assertEquals(HomeMessage.Error("Couldn't add the task"), viewModel.uiState.value.message)
        assertEquals("Buy milk", drafts.draft(QUICK_ADD_BOX)?.get("text"))
    }

    @Test
    fun quickAdd_ignoresTheKeyboardLettingGoOfWhatWasJustAdded() = runTest(dispatcher) {
        val viewModel = home()
        viewModel.typeQuickAdd("Buy milk")
        viewModel.addQuickTask()

        // The keyboard reports the word it was still composing after the line was emptied (#818).
        assertFalse(viewModel.typeQuickAdd("Buy milk"))
        assertEquals("", viewModel.quickAddText.value)
        assertTrue(viewModel.typeQuickAdd("B"))
        assertEquals("B", viewModel.quickAddText.value)
    }

    @Test
    fun everyMinute_ticksWhenTheMinuteChanges() = runTest(dispatcher) {
        clock.time = today.atTime(9, 30, 15)
        val ticks = mutableListOf<Long>()

        everyMinute(clock).take(2).collect {
            ticks += currentTime
            clock.time = today.atTime(9, 31)
        }

        assertEquals(listOf(45_000L, 105_000L), ticks)
    }

    @Test
    fun taskSummary_saysWhatIsDueToday_andWhatIsOverdue_asAiMultiDoes() {
        assertEquals("Nothing is due today.", taskSummary(0, 0).text)
        assertEquals("1 task due today.", taskSummary(1, 0).text)
        assertEquals("3 tasks due today.", taskSummary(3, 0).text)
        assertEquals("1 task overdue.", taskSummary(0, 1).text)
        assertEquals("2 tasks overdue.", taskSummary(0, 2).text)
        assertEquals("3 tasks due today and 1 overdue.", taskSummary(3, 1).text)
        // The overdue part stands out.
        assertEquals("1 overdue", taskSummary(3, 1).overdue)
        assertEquals("2 tasks overdue", taskSummary(0, 2).overdue)
        assertEquals("", taskSummary(3, 0).overdue)
    }

    @Test
    fun goalProgress_readsTheDaysDoneThisWeek() {
        assertEquals("Run 3× a week, 1 of 3 days done this week", GoalProgress(1, "Run 3× a week", 1, 3).description)
        assertEquals("Read, 1 of 1 day done this week", GoalProgress(2, "Read", 1, 1).description)
    }
}

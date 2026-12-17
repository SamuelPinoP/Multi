package com.example.multi.ui.goals

import com.example.multi.DailyCompletion
import com.example.multi.WeeklyGoal
import com.example.multi.WeeklyGoalRecord
import com.example.multi.dailyCompletion
import com.example.multi.testutil.FakeWeeklyGoalsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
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
import java.time.ZoneOffset

/**
 * Today is Wednesday, December 9, 2026: day 3 of week 50, which runs from
 * Sunday, December 6 to Saturday, December 12.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GoalsCalendarViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val wednesday = LocalDate.of(2026, 12, 9)

    private fun clockOn(date: LocalDate): Clock =
        Clock.fixed(date.atTime(12, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC)

    private fun goal(id: Long, days: String, week: Int = 50) = WeeklyGoal(
        id = id,
        header = "Goal $id",
        frequency = 3,
        remaining = 3,
        weekNumber = week,
        dayStates = days,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.subscribedViewModel(
        repository: FakeWeeklyGoalsRepository,
        today: LocalDate = wednesday,
    ): GoalsCalendarViewModel {
        val viewModel = GoalsCalendarViewModel(repository, clockOn(today))
        viewModel.uiState.launchIn(backgroundScope)
        advanceUntilIdle()
        return viewModel
    }

    // Opening the calendar

    @Test
    fun opening_startsTheNewWeek_thenMarksThisWeeksEarlierDaysMissed() = runTest(dispatcher) {
        val lastWeeks = goal(1, days = "CC-C---", week = 49)
        val thisWeeks = goal(2, days = "-C-----")
        val addedOnWeeklyGoals = goal(3, days = ".......")
        val repository = FakeWeeklyGoalsRepository(initialGoals = listOf(lastWeeks, thisWeeks, addedOnWeeklyGoals))

        subscribedViewModel(repository)

        assertEquals(
            listOf(WeeklyGoalRecord(1, "Goal 1", 3, 3, "2026-11-29", "2026-12-05", "CC-C---", 0)),
            repository.currentRecords,
        )
        assertEquals(
            listOf(
                lastWeeks.copy(weekNumber = 50, dayStates = "MMM----"),
                thisWeeks.copy(dayStates = "MCM----"),
                addedOnWeeklyGoals,
            ),
            repository.currentGoals,
        )
    }

    @Test
    fun opening_runsOnce_evenWhenTheScreenComesBack() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository(initialGoals = listOf(goal(1, days = "-------")))
        val viewModel = GoalsCalendarViewModel(repository, clockOn(wednesday))
        val firstVisit = viewModel.uiState.launchIn(backgroundScope)
        advanceUntilIdle()

        firstVisit.cancel()
        advanceTimeBy(60_000)
        viewModel.uiState.launchIn(backgroundScope)
        advanceUntilIdle()

        assertEquals(1, repository.closeCallCount)
    }

    // The days goals were done

    @Test
    fun uiState_groupsTheDaysGoalsWereDone_byDate() = runTest(dispatcher) {
        val runMonday = dailyCompletion(1, "Run", LocalDate.of(2026, 12, 7))
        val readMonday = dailyCompletion(2, "Read", LocalDate.of(2026, 12, 7))
        val runToday = dailyCompletion(1, "Run", wednesday)
        val repository = FakeWeeklyGoalsRepository(initialCompletions = listOf(runMonday, runToday, readMonday))

        val state = subscribedViewModel(repository).uiState.value

        assertFalse(state.isLoading)
        assertEquals(listOf(runMonday, readMonday), state.completionsOn(LocalDate.of(2026, 12, 7)))
        assertEquals(listOf(runToday), state.completionsOn(wednesday))
        assertEquals(emptyList<DailyCompletion>(), state.completionsOn(LocalDate.of(2026, 12, 8)))
    }

    @Test
    fun uiState_showsTheDaysAsFarAsTheCalendarGoes() = runTest(dispatcher) {
        val days = listOf(
            LocalDate.of(1976, 11, 30),
            LocalDate.of(1976, 12, 1),
            LocalDate.of(2025, 12, 8),
            LocalDate.of(2076, 12, 31),
            LocalDate.of(2077, 1, 1),
        )
        val repository = FakeWeeklyGoalsRepository(initialCompletions = days.map { dailyCompletion(1, "Run", it) })

        val state = subscribedViewModel(repository).uiState.value

        assertEquals(
            setOf(LocalDate.of(1976, 12, 1), LocalDate.of(2025, 12, 8), LocalDate.of(2076, 12, 31)),
            state.completionsByDate.keys,
        )
    }

    @Test
    fun aDayMarkedDoneElsewhere_showsWithoutReopening() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository()
        val viewModel = subscribedViewModel(repository)

        repository.addCompletion(1, "Run", wednesday)
        advanceUntilIdle()

        assertEquals(listOf(dailyCompletion(1, "Run", wednesday)), viewModel.uiState.value.completionsOn(wednesday))
    }

    @Test
    fun uiState_isLoading_untilTheDaysLoad() = runTest(dispatcher) {
        val viewModel = GoalsCalendarViewModel(FakeWeeklyGoalsRepository(), clockOn(wednesday))
        assertTrue(viewModel.uiState.value.isLoading)

        viewModel.uiState.launchIn(backgroundScope)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isLoading)
    }

    // The goals done on a day

    @Test
    fun aDay_hasTheGoalsDoneOnIt_withHowFarEachIsThatWeek() = runTest(dispatcher) {
        val monday = LocalDate.of(2026, 12, 7)
        val repository = FakeWeeklyGoalsRepository(
            initialGoals = listOf(goal(1, days = "-C-----"), goal(2, days = "CC-----").copy(frequency = 7)),
            initialCompletions = listOf(
                dailyCompletion(1, "Run", LocalDate.of(2026, 12, 5)), // The week before.
                dailyCompletion(2, "Read", LocalDate.of(2026, 12, 6)),
                dailyCompletion(1, "Run", monday),
                dailyCompletion(2, "Read", monday),
                dailyCompletion(3, "Swim", monday), // A goal deleted since.
            ),
        )

        val state = subscribedViewModel(repository).uiState.value

        assertEquals(
            listOf(GoalDone(1, "Run", 1, target = 3), GoalDone(2, "Read", 2, target = 7), GoalDone(3, "Swim", 1, target = null)),
            state.goalsDoneOn(monday),
        )
        assertEquals(listOf(GoalDone(1, "Run", 1, target = 3)), state.goalsDoneOn(LocalDate.of(2026, 12, 5)))
        assertEquals(emptyList<GoalDone>(), state.goalsDoneOn(wednesday))
    }

    @Test
    fun aGoalsWeek_saysItsTarget_onlyForThisWeek() {
        // A target can have changed since an earlier week.
        val run = GoalDone(1, "Run", daysDone = 1, target = 3)

        assertEquals("1 of 3 this week", run.weekText(isThisWeek = true))
        assertEquals("3 of 3 this week", run.copy(daysDone = 4).weekText(isThisWeek = true))
        assertEquals("1 day this week", run.copy(target = null).weekText(isThisWeek = true))
        assertEquals("1 day that week", run.weekText(isThisWeek = false))
        assertEquals("4 days that week", run.copy(daysDone = 4).weekText(isThisWeek = false))
    }

    @Test
    fun anError_goesOnceItsShown() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository(initialGoals = listOf(goal(1, days = "-------"))).apply { failWrites = true }
        val viewModel = subscribedViewModel(repository)
        assertEquals("disk full", viewModel.uiState.value.errorMessage)

        viewModel.consumeError()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.errorMessage)
    }

    // Errors

    @Test
    fun aNewWeekThatCannotBeSaved_stillShowsTheDays_andSaysSo() = runTest(dispatcher) {
        val done = dailyCompletion(1, "Run", wednesday)
        val repository = FakeWeeklyGoalsRepository(
            initialGoals = listOf(goal(1, days = "C------", week = 49)),
            initialCompletions = listOf(done),
        )
        repository.failWrites = true

        val state = subscribedViewModel(repository).uiState.value

        assertEquals("disk full", state.errorMessage)
        assertEquals(listOf(done), state.completionsOn(wednesday))
    }

    @Test
    fun daysThatCannotBeLoaded_showNothing_andSaySo() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository(initialCompletions = listOf(dailyCompletion(1, "Run", wednesday)))
        repository.failObserve = true

        val state = subscribedViewModel(repository).uiState.value

        assertFalse(state.isLoading)
        assertEquals("boom", state.errorMessage)
        assertTrue(state.completionsByDate.isEmpty())
    }

    // completionsByDate

    @Test
    fun completionsByDate_keepsEachDayApart_acrossWeekMonthAndYearBoundaries() {
        val saturday = dailyCompletion(1, "Run", LocalDate.of(2026, 12, 12))
        val sunday = dailyCompletion(1, "Run", LocalDate.of(2026, 12, 13))
        val endOfNovember = dailyCompletion(1, "Run", LocalDate.of(2026, 11, 30))
        val startOfDecember = dailyCompletion(1, "Run", LocalDate.of(2026, 12, 1))
        val newYearsEve = dailyCompletion(1, "Run", LocalDate.of(2026, 12, 31))
        val newYearsDay = dailyCompletion(1, "Run", LocalDate.of(2027, 1, 1))
        val readOnNewYearsDay = dailyCompletion(2, "Read", LocalDate.of(2027, 1, 1))

        val byDate = completionsByDate(
            listOf(newYearsDay, saturday, endOfNovember, newYearsEve, sunday, readOnNewYearsDay, startOfDecember)
        )

        assertEquals(
            mapOf(
                LocalDate.of(2027, 1, 1) to listOf(newYearsDay, readOnNewYearsDay),
                LocalDate.of(2026, 12, 12) to listOf(saturday),
                LocalDate.of(2026, 11, 30) to listOf(endOfNovember),
                LocalDate.of(2026, 12, 31) to listOf(newYearsEve),
                LocalDate.of(2026, 12, 13) to listOf(sunday),
                LocalDate.of(2026, 12, 1) to listOf(startOfDecember),
            ),
            byDate,
        )
    }

    @Test
    fun completionsByDate_leavesOutDatesThatAreNotIsoDates() {
        val good = dailyCompletion(1, "Run", wednesday)
        val unpadded = good.copy(completionDate = "2026-12-9")
        val notADate = good.copy(completionDate = "someday")

        assertEquals(mapOf(wednesday to listOf(good)), completionsByDate(listOf(unpadded, good, notADate)))
    }

    @Test
    fun completionsByDate_ofNothing_isEmpty() {
        assertTrue(completionsByDate(emptyList()).isEmpty())
    }

    // markEarlierDaysMissed

    @Test
    fun markEarlierDaysMissed_marksOnlyUnmarkedDaysBeforeToday() {
        val unmarked = goal(1, days = "-------")
        val mixed = goal(2, days = "C-M-C--")
        val dots = goal(3, days = ".......")
        val nothingToMark = goal(4, days = "CMC----")

        assertEquals(
            listOf(unmarked.copy(dayStates = "MMM----"), mixed.copy(dayStates = "CMM-C--")),
            markEarlierDaysMissed(listOf(unmarked, mixed, dots, nothingToMark), wednesday),
        )
    }

    @Test
    fun markEarlierDaysMissed_onSunday_marksNothing_andOnSaturday_marksTheWeekSoFar() {
        val unmarked = goal(1, days = "-------")

        assertEquals(emptyList<WeeklyGoal>(), markEarlierDaysMissed(listOf(unmarked), LocalDate.of(2026, 12, 6)))
        assertEquals(
            listOf(unmarked.copy(dayStates = "MMMMMM-")),
            markEarlierDaysMissed(listOf(unmarked), LocalDate.of(2026, 12, 12)),
        )
    }

    @Test
    fun markEarlierDaysMissed_inAWeekAcrossTheNewYear_countsFromItsSunday() {
        // Friday, January 1, 2027 is in the week of Sunday, December 27, 2026.
        val unmarked = goal(1, days = "-------", week = 1)

        assertEquals(
            listOf(unmarked.copy(dayStates = "MMMMM--")),
            markEarlierDaysMissed(listOf(unmarked), LocalDate.of(2027, 1, 1)),
        )
    }

    @Test
    fun markEarlierDaysMissed_leavesShortDayStatesAlone_beyondTheirEnd() {
        val short = goal(1, days = "--")

        assertEquals(listOf(short.copy(dayStates = "MM")), markEarlierDaysMissed(listOf(short), wednesday))
    }
}

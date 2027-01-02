package com.example.multi.ui.goals

import com.example.multi.WeeklyGoal
import com.example.multi.WeeklyGoalRecord
import com.example.multi.testutil.FakeWeeklyGoalsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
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

@OptIn(ExperimentalCoroutinesApi::class)
class RecordViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    private fun record(id: Long, weekStart: String, weekEnd: String) = WeeklyGoalRecord(
        id = id,
        header = "Goal $id",
        completed = 2,
        frequency = 3,
        weekStart = weekStart,
        weekEnd = weekEnd,
        dayStates = "C-C-M--",
    )

    private val lastWeekRun = record(1, "2026-11-29", "2026-12-05")
    private val lastWeekRead = record(2, "2026-11-29", "2026-12-05")
    private val weekBefore = record(3, "2026-11-22", "2026-11-28")
    private val allRecords = listOf(weekBefore, lastWeekRun, lastWeekRead)

    private val wednesday = LocalDate.of(2026, 12, 9)
    private val clock = Clock.fixed(wednesday.atTime(12, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.subscribedViewModel(repository: FakeWeeklyGoalsRepository): RecordViewModel {
        val viewModel = RecordViewModel(repository, clock)
        viewModel.uiState.launchIn(backgroundScope)
        advanceUntilIdle()
        return viewModel
    }

    @Test
    fun uiState_groupsThePastWeeks_newestFirst() = runTest(dispatcher) {
        val viewModel = subscribedViewModel(FakeWeeklyGoalsRepository(initialRecords = allRecords))

        val expected = listOf(
            PastWeek("2026-11-29", "2026-12-05", listOf(lastWeekRun, lastWeekRead)),
            PastWeek("2026-11-22", "2026-11-28", listOf(weekBefore)),
        )
        assertEquals(expected, viewModel.uiState.value.weeks)
        assertFalse(viewModel.uiState.value.isEmpty)
    }

    /** The app can open here before any other screen of the goals (#756), in a new week. */
    @Test
    fun theWeekThatEnded_isAmongThePastWeeks_fromTheStart() = runTest(dispatcher) {
        val lastWeek = WeeklyGoal(id = 1, header = "Run", frequency = 3, dayStates = "C-C----", weekNumber = 49)
        val repository = FakeWeeklyGoalsRepository(initialGoals = listOf(lastWeek), initialRecords = listOf(weekBefore))
        val shown = mutableListOf<RecordUiState>()
        val viewModel = RecordViewModel(repository, clock)
        viewModel.uiState.onEach { shown += it }.launchIn(backgroundScope)
        advanceUntilIdle()
        runCurrent()

        assertEquals(listOf("2026-11-29", "2026-11-22"), viewModel.uiState.value.weeks.map { it.weekStart })
        assertEquals(listOf(0, 2), shown.map { it.weeks.size }) // Loading, and then both at once.
        assertEquals("-------", repository.currentGoals.single().dayStates)
    }

    @Test
    fun aNewWeekThatCannotStart_showsAnError_andThePastWeeks() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository(initialRecords = allRecords)
        repository.failWrites = true

        val viewModel = subscribedViewModel(repository)

        assertEquals("disk full", viewModel.uiState.value.errorMessage)
        assertEquals(2, viewModel.uiState.value.weeks.size)
    }

    @Test
    fun uiState_isEmpty_onlyOnceLoaded() = runTest(dispatcher) {
        val viewModel = RecordViewModel(FakeWeeklyGoalsRepository(), clock)
        assertTrue(viewModel.uiState.value.isLoading)
        assertFalse(viewModel.uiState.value.isEmpty)

        viewModel.uiState.launchIn(backgroundScope)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isEmpty)
    }

    @Test
    fun delete_removesOnlyThatRecord() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository(initialRecords = allRecords)
        val viewModel = subscribedViewModel(repository)

        viewModel.delete(lastWeekRun)
        advanceUntilIdle()

        val expected = listOf(
            PastWeek("2026-11-29", "2026-12-05", listOf(lastWeekRead)),
            PastWeek("2026-11-22", "2026-11-28", listOf(weekBefore)),
        )
        assertEquals(expected, viewModel.uiState.value.weeks)
        assertEquals(2, repository.currentRecords.size)
    }

    @Test
    fun deletingAWeeksLastRecord_removesTheWeek() = runTest(dispatcher) {
        val viewModel = subscribedViewModel(FakeWeeklyGoalsRepository(initialRecords = allRecords))

        viewModel.delete(weekBefore)
        advanceUntilIdle()

        assertEquals(listOf("2026-11-29"), viewModel.uiState.value.weeks.map { it.weekStart })
    }

    @Test
    fun aDeleteThatCannotBeSaved_showsAnError_andKeepsTheRecord() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository(initialRecords = allRecords)
        val viewModel = subscribedViewModel(repository)
        repository.failWrites = true

        viewModel.delete(lastWeekRun)
        advanceUntilIdle()

        assertEquals("disk full", viewModel.uiState.value.errorMessage)
        assertEquals(3, viewModel.uiState.value.weeks.sumOf { it.records.size })

        viewModel.consumeError()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.errorMessage)
    }

    @Test
    fun pastWeeksThatCannotBeLoaded_areSaidByThePage() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository(initialRecords = allRecords)
        repository.failObserve = true

        val viewModel = subscribedViewModel(repository)

        assertFalse(viewModel.uiState.value.isLoading)
        assertTrue(viewModel.uiState.value.weeks.isEmpty())
        assertTrue(viewModel.uiState.value.loadFailed)
        assertNull("The page says so, and no message over it", viewModel.uiState.value.errorMessage)
    }
}

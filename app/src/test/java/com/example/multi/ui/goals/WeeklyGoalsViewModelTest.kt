package com.example.multi.ui.goals

import com.example.multi.WeeklyGoal
import com.example.multi.completedDays
import com.example.multi.dailyCompletion
import com.example.multi.testutil.FakeWeeklyGoalsPreferences
import com.example.multi.testutil.FakeWeeklyGoalsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Today is Wednesday, December 9, 2026: day 3 of week 50, which runs from
 * Sunday, December 6 to Saturday, December 12, with 3 days left after today.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WeeklyGoalsViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val now = Instant.parse("2026-12-09T12:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val monday = LocalDate.of(2026, 12, 7)
    private val tuesday = LocalDate.of(2026, 12, 8)

    /** Mindset cards get their IDs from the clock when the screen opens: this one, then the next. */
    private val firstMindsetId = now.toEpochMilli()

    private fun goal(
        id: Long,
        frequency: Int = 3,
        days: String = "-------",
        week: Int = 50,
        lastChecked: String? = null,
    ) = WeeklyGoal(
        id = id,
        header = "Goal $id",
        frequency = frequency,
        remaining = frequency,
        lastCheckedDate = lastChecked,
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

    /** Search changes a goal in its sheet too (#765), while this page waits below it. */
    @Test
    fun whatSearchChangedInAGoal_shows_whenThePageIsBack() = runTest(dispatcher) {
        val preferences = FakeWeeklyGoalsPreferences()
        val viewModel = subscribedViewModel(FakeWeeklyGoalsRepository(listOf(goal(1))), preferences)
        viewModel.saveDescription(1, "For energy")
        fun card() = viewModel.uiState.value.cards.single() as WeeklyGoalsCard.GoalCard
        advanceUntilIdle()
        assertEquals("For energy", card().description)

        preferences.setGoalDescription(1, "For strong bones")
        viewModel.shown()
        advanceUntilIdle()

        assertEquals("For strong bones", card().description)
        assertTrue("It stays open", card().descriptionExpanded)
    }

    private fun TestScope.subscribedViewModel(
        repository: FakeWeeklyGoalsRepository = FakeWeeklyGoalsRepository(),
        preferences: FakeWeeklyGoalsPreferences = FakeWeeklyGoalsPreferences(),
    ): WeeklyGoalsViewModel {
        val viewModel = WeeklyGoalsViewModel(repository, preferences, clock)
        viewModel.uiState.launchIn(backgroundScope)
        advanceUntilIdle()
        return viewModel
    }

    private val WeeklyGoalsViewModel.state: WeeklyGoalsUiState get() = uiState.value

    private fun WeeklyGoalsViewModel.card(goalId: Long): WeeklyGoalsCard.GoalCard =
        state.cards.filterIsInstance<WeeklyGoalsCard.GoalCard>().single { it.goal.id == goalId }

    @Test
    fun uiState_closesLastWeek_beforeShowingTheGoals() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository(listOf(goal(1, days = "CCC----", week = 49)))
        val viewModel = WeeklyGoalsViewModel(repository, FakeWeeklyGoalsPreferences(), clock)
        val states = mutableListOf<WeeklyGoalsUiState>()

        // Collects every state the screen could draw, not just the latest one.
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.toList(states) }
        advanceUntilIdle()

        assertEquals(1, repository.closeCallCount)
        assertEquals(listOf("2026-11-29" to "CCC----"), repository.currentRecords.map { it.weekStart to it.dayStates })
        val shown = states.filterNot { it.isLoading }
        assertTrue(shown.isNotEmpty())
        assertTrue(shown.all { state -> state.goals.map { it.weekNumber to it.dayStates } == listOf(50 to "-------") })
    }

    @Test
    fun uiState_isLoading_untilTheGoalsArrive() = runTest(dispatcher) {
        val viewModel = WeeklyGoalsViewModel(FakeWeeklyGoalsRepository(), FakeWeeklyGoalsPreferences(), clock)
        assertTrue(viewModel.state.isLoading)
        assertFalse(viewModel.state.isEmpty)

        viewModel.uiState.launchIn(backgroundScope)
        advanceUntilIdle()

        assertFalse(viewModel.state.isLoading)
        assertTrue(viewModel.state.isEmpty)
        assertEquals(3, viewModel.state.daysRemaining)
        assertEquals(LocalDate.of(2026, 12, 9), viewModel.state.today)
    }

    @Test
    fun opening_showsTheMindsetsFirst_thenTheGoalsInTheOrderAdded() = runTest(dispatcher) {
        val preferences = FakeWeeklyGoalsPreferences(
            mindsetTexts = listOf("Be kind", "Stay calm"),
            mindsetsOpen = listOf(true),
            // Saved the last time the screen was open. Mindsets get new IDs each time it opens,
            // so, as before, an order dragged into doesn't come back.
            savedOrder = listOf("G:2", "M:1", "G:1"),
        )

        val viewModel = subscribedViewModel(FakeWeeklyGoalsRepository(listOf(goal(1), goal(2))), preferences)

        assertEquals(listOf("Be kind" to true, "Stay calm" to false), viewModel.state.mindsets.map { it.text to it.expanded })
        val keys = listOf("M:$firstMindsetId", "M:${firstMindsetId + 1}", "G:1", "G:2")
        assertEquals(keys, viewModel.state.cards.map { it.key })
        assertEquals(keys, preferences.savedOrder)
    }

    @Test
    fun uiState_worksOutWhatIsLeft_fromTheDaysDone() = runTest(dispatcher) {
        val saved = goal(1, frequency = 3, days = "CC-M---").copy(remaining = 3)

        val viewModel = subscribedViewModel(FakeWeeklyGoalsRepository(listOf(saved)))

        assertEquals(1, viewModel.card(1).goal.remaining)
    }

    @Test
    fun theCheck_showsUntilTodayIsDone() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository(
            listOf(goal(1, lastChecked = "2026-12-08"), goal(2, lastChecked = "2026-12-09")),
        )

        val viewModel = subscribedViewModel(repository)

        assertTrue(viewModel.card(1).canCheckToday)
        assertFalse(viewModel.card(2).canCheckToday)
    }

    @Test
    fun checkToday_marksTodayDone_andSavesTheDay() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository(listOf(goal(1)))
        val viewModel = subscribedViewModel(repository)

        viewModel.checkToday(1)
        advanceUntilIdle()

        val card = viewModel.card(1)
        assertEquals("---C---", card.goal.dayStates)
        assertEquals(2, card.goal.remaining)
        assertEquals("2026-12-09", card.goal.lastCheckedDate)
        assertFalse(card.canCheckToday)
        assertEquals(listOf(dailyCompletion(1, "Goal 1", LocalDate.of(2026, 12, 9))), repository.currentCompletions)
        assertNull(viewModel.state.message)
    }

    @Test
    fun quickTaps_onTheCheck_saveTodayOnce() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository(listOf(goal(1)))
        val viewModel = subscribedViewModel(repository)

        viewModel.checkToday(1)
        viewModel.checkToday(1)
        advanceUntilIdle()

        assertEquals(1, repository.currentCompletions.size)
        assertEquals("---C---", repository.currentGoals.single().dayStates)
    }

    @Test
    fun reachingTheTarget_throwsConfetti() = runTest(dispatcher) {
        val preferences = FakeWeeklyGoalsPreferences()
        val viewModel = subscribedViewModel(
            FakeWeeklyGoalsRepository(listOf(goal(1, frequency = 1), goal(2, frequency = 2))),
            preferences,
        )

        viewModel.checkToday(1)
        advanceUntilIdle()

        assertEquals(WeeklyGoalsMessage.GoalCompleted, viewModel.state.message)
        assertFalse(viewModel.state.showWeekCompleted)
        assertFalse(viewModel.state.weekCelebrated)
        assertNull(preferences.celebratedWeekStart)
    }

    @Test
    fun doingEveryGoal_celebratesTheWeek_untilItEnds() = runTest(dispatcher) {
        val preferences = FakeWeeklyGoalsPreferences()
        val viewModel = subscribedViewModel(
            FakeWeeklyGoalsRepository(listOf(goal(1, frequency = 1, days = "C------"), goal(2, frequency = 1))),
            preferences,
        )

        viewModel.checkToday(2)
        advanceUntilIdle()

        assertEquals(WeeklyGoalsMessage.GoalCompleted, viewModel.state.message)
        assertTrue(viewModel.state.showWeekCompleted)
        assertTrue(viewModel.state.weekCelebrated)
        assertEquals(LocalDate.of(2026, 12, 6), preferences.celebratedWeekStart)

        viewModel.dismissWeekCompleted()
        advanceUntilIdle()

        assertFalse(viewModel.state.showWeekCompleted)
        assertTrue(viewModel.state.weekCelebrated)
    }

    @Test
    fun aCelebratedWeek_staysCelebrated_whenTheScreenOpensAgain() = runTest(dispatcher) {
        val thisWeek = subscribedViewModel(
            preferences = FakeWeeklyGoalsPreferences(celebratedWeekStart = LocalDate.of(2026, 12, 6)),
        )
        val lastWeek = subscribedViewModel(
            preferences = FakeWeeklyGoalsPreferences(celebratedWeekStart = LocalDate.of(2026, 11, 29)),
        )

        assertTrue(thisWeek.state.weekCelebrated)
        assertFalse(thisWeek.state.showWeekCompleted)
        assertFalse(lastWeek.state.weekCelebrated)
    }

    @Test
    fun completeDay_marksAnEarlierDay_withItsOwnDate() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository(listOf(goal(1)))
        val viewModel = subscribedViewModel(repository)

        viewModel.completeDay(1, dayIndex = 1)
        advanceUntilIdle()

        val card = viewModel.card(1)
        assertEquals("-C-----", card.goal.dayStates)
        assertEquals(2, card.goal.remaining)
        assertEquals(listOf(dailyCompletion(1, "Goal 1", monday)), repository.currentCompletions)
        // As before, marking any day done counts as checking in today, so the check hides.
        assertEquals("2026-12-09", card.goal.lastCheckedDate)
        assertFalse(card.canCheckToday)
    }

    @Test
    fun completeDay_onADayAlreadyDone_savesNoSecondCompletion() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository(
            initialGoals = listOf(goal(1, days = "-C-----")),
            initialCompletions = listOf(dailyCompletion(1, "Goal 1", monday)),
        )
        val viewModel = subscribedViewModel(repository)

        viewModel.completeDay(1, dayIndex = 1)
        advanceUntilIdle()

        assertEquals(listOf(dailyCompletion(1, "Goal 1", monday)), repository.currentCompletions)
        assertEquals("-C-----", repository.currentGoals.single().dayStates)
    }

    @Test
    fun missDay_marksTheDayMissed_andForgetsItWasDone() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository(
            initialGoals = listOf(goal(1, days = "-CC----")),
            initialCompletions = listOf(dailyCompletion(1, "Goal 1", monday), dailyCompletion(1, "Goal 1", tuesday)),
        )
        val viewModel = subscribedViewModel(repository)

        viewModel.missDay(1, dayIndex = 1)
        advanceUntilIdle()

        assertEquals("-MC----", viewModel.card(1).goal.dayStates)
        assertEquals(2, viewModel.card(1).goal.remaining)
        assertEquals(listOf(dailyCompletion(1, "Goal 1", tuesday)), repository.currentCompletions)
    }

    @Test
    fun addGoal_addsItToThisWeek_atTheEndOfTheList() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository(listOf(goal(1)))
        val viewModel = subscribedViewModel(repository, FakeWeeklyGoalsPreferences(mindsetTexts = listOf("Be kind")))

        viewModel.addGoal("Read", 4)
        advanceUntilIdle()

        val added = WeeklyGoal(
            id = 2,
            header = "Read",
            frequency = 4,
            remaining = 4,
            lastCheckedDate = null,
            weekNumber = 50,
            dayStates = ".......",
        )
        assertEquals(added, repository.currentGoals.last())
        assertEquals(listOf("M:$firstMindsetId", "G:1", "G:2"), viewModel.state.cards.map { it.key })
    }

    @Test
    fun editGoal_keepsTheDaysDone_andWorksOutWhatIsLeft() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository(listOf(goal(1, frequency = 3, days = "CC-----")))
        val viewModel = subscribedViewModel(repository)

        viewModel.editGoal(1, "Run more", 5)
        advanceUntilIdle()

        val edited = goal(1, frequency = 5, days = "CC-----").copy(header = "Run more", remaining = 3)
        assertEquals(edited, repository.currentGoals.single())
        assertEquals(edited, viewModel.card(1).goal)
    }

    @Test
    fun addGoal_keepsItsDescription_trimmedAndOpen() = runTest(dispatcher) {
        val preferences = FakeWeeklyGoalsPreferences()
        val viewModel = subscribedViewModel(FakeWeeklyGoalsRepository(listOf(goal(1))), preferences)

        viewModel.addGoal("Read", 7, " Two books before the new year. ")
        viewModel.addGoal("Swim", 2, "  ")
        advanceUntilIdle()

        val (read, swim) = viewModel.state.goals.drop(1)
        assertEquals("Two books before the new year.", viewModel.card(read.id).description)
        assertTrue(viewModel.card(read.id).descriptionExpanded)
        assertEquals(mapOf(read.id to "Two books before the new year."), preferences.descriptions)
        assertEquals("", viewModel.card(swim.id).description)
        assertNull(viewModel.state.message)
    }

    @Test
    fun savingAGoalsSheet_savesOnlyWhatChanged() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository(listOf(goal(1, days = "CC-----")))
        val preferences = FakeWeeklyGoalsPreferences().apply { descriptions[1] = "For energy" }
        val viewModel = subscribedViewModel(repository, preferences)
        val start = GoalForm("Goal 1", "For energy", 3)
        fun save(form: GoalForm) {
            viewModel.save(GoalSheet(goalId = 1, start = start, form = form))
            advanceUntilIdle()
        }

        // A goal that can't be written to: saving it as it was writes nothing, so nothing goes wrong.
        repository.failWrites = true
        save(start)
        assertNull(viewModel.state.message)
        // The description isn't in the database.
        save(start.copy(description = "To sleep better"))
        assertEquals(WeeklyGoalsMessage.DescriptionSaved, viewModel.state.message)
        assertEquals("To sleep better", viewModel.card(1).description)
        repository.failWrites = false
        viewModel.consumeMessage()

        save(start.copy(name = " Run ", frequency = 5))
        assertNull(viewModel.state.message)
        assertEquals("Run" to 5, repository.currentGoals.single().let { it.header to it.frequency })
        assertEquals(2, viewModel.card(1).goal.completedDays)
        assertEquals("To sleep better", viewModel.card(1).description)
    }

    @Test
    fun savingANewSheet_addsItsGoalOrItsMindset() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository()
        val viewModel = subscribedViewModel(repository)

        viewModel.save(GoalSheet(goalId = null, start = GoalForm(), form = GoalForm("Read ", "Two books", 7)))
        viewModel.save(MindsetSheet(mindsetId = null, start = "", text = "Be kind"))
        advanceUntilIdle()

        val goal = viewModel.state.goals.single()
        assertEquals("Read" to 7, goal.header to goal.frequency)
        assertEquals("Two books", viewModel.card(goal.id).description)
        assertEquals(listOf("Be kind"), viewModel.state.mindsets.map { it.text })
    }

    @Test
    fun aMindsetsSheet_changesIt_orDeletesIt() = runTest(dispatcher) {
        val preferences = FakeWeeklyGoalsPreferences(mindsetTexts = listOf("Be kind", "Stay calm"))
        val viewModel = subscribedViewModel(preferences = preferences)
        fun sheet(text: String) = MindsetSheet(mindsetId = firstMindsetId + 1, start = "Stay calm", text = text)

        viewModel.save(sheet("Stay calm, always"))
        assertEquals(listOf("Be kind", "Stay calm, always"), preferences.mindsetTexts)

        viewModel.delete(sheet("Stay calm, always"))
        assertEquals(listOf("Be kind"), preferences.mindsetTexts)
    }

    @Test
    fun aGoalsSheet_deletesItsGoal_andANewOneHasNoneToDelete() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository(listOf(goal(1), goal(2)))
        val viewModel = subscribedViewModel(repository)

        viewModel.delete(GoalSheet(goalId = null, start = GoalForm()))
        viewModel.delete(GoalSheet(goalId = 2, start = GoalForm("Goal 2")))
        advanceUntilIdle()

        assertEquals(listOf(1L), viewModel.state.goals.map { it.id })
    }

    @Test
    fun deleteGoal_removesOnlyThatGoal() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository(listOf(goal(1), goal(2)))
        val viewModel = subscribedViewModel(repository)

        viewModel.deleteGoal(1)
        advanceUntilIdle()

        assertEquals(listOf(2L), viewModel.state.goals.map { it.id })
        assertEquals(listOf(2L), repository.currentGoals.map { it.id })
    }

    @Test
    fun aGoalChangedOnAnotherScreen_showsWithoutReopening() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository(listOf(goal(1)))
        val viewModel = subscribedViewModel(repository)

        // As the goals calendar would.
        repository.update(goal(1, days = "C------"))
        advanceUntilIdle()

        assertEquals("C------", viewModel.card(1).goal.dayStates)
        assertEquals(2, viewModel.card(1).goal.remaining)
    }

    @Test
    fun descriptions_comeFromPreferences_andOpenOrCloseThere() = runTest(dispatcher) {
        val preferences = FakeWeeklyGoalsPreferences().apply {
            descriptions[1] = "Before work"
            descriptionsOpen[1] = true
        }
        val viewModel = subscribedViewModel(FakeWeeklyGoalsRepository(listOf(goal(1), goal(2))), preferences)

        assertEquals("Before work" to true, viewModel.card(1).let { it.description to it.descriptionExpanded })
        assertEquals("" to false, viewModel.card(2).let { it.description to it.descriptionExpanded })

        viewModel.toggleDescription(1)
        advanceUntilIdle()

        assertFalse(viewModel.card(1).descriptionExpanded)
        assertEquals(false, preferences.descriptionsOpen[1])
    }

    @Test
    fun saveDescription_trimsIt_opensIt_andSaysSo() = runTest(dispatcher) {
        val preferences = FakeWeeklyGoalsPreferences()
        val viewModel = subscribedViewModel(FakeWeeklyGoalsRepository(listOf(goal(1))), preferences)

        viewModel.saveDescription(1, "  Twice a day  ")
        advanceUntilIdle()

        assertEquals("Twice a day" to true, viewModel.card(1).let { it.description to it.descriptionExpanded })
        assertEquals("Twice a day", preferences.descriptions[1])
        assertEquals(true, preferences.descriptionsOpen[1])
        assertEquals(WeeklyGoalsMessage.DescriptionSaved, viewModel.state.message)
    }

    @Test
    fun addMindset_addsAnOpenCardAtTheEnd_andSavesIt() = runTest(dispatcher) {
        val preferences = FakeWeeklyGoalsPreferences(mindsetTexts = listOf("Be kind"), mindsetsOpen = listOf(false))
        val viewModel = subscribedViewModel(FakeWeeklyGoalsRepository(listOf(goal(1))), preferences)

        viewModel.addMindset("  Breathe  ")
        advanceUntilIdle()

        assertEquals(listOf("Be kind" to false, "Breathe" to true), viewModel.state.mindsets.map { it.text to it.expanded })
        val keys = listOf("M:$firstMindsetId", "G:1", "M:${firstMindsetId + 1}")
        assertEquals(keys, viewModel.state.cards.map { it.key })
        assertEquals(keys, preferences.savedOrder)
        assertEquals(listOf("Be kind", "Breathe"), preferences.mindsetTexts)
        assertEquals(listOf(false, true), preferences.mindsetsOpen)
        assertEquals(WeeklyGoalsMessage.MindsetSaved, viewModel.state.message)
    }

    @Test
    fun addMindset_ignoresBlankText() = runTest(dispatcher) {
        val preferences = FakeWeeklyGoalsPreferences()
        val viewModel = subscribedViewModel(preferences = preferences)

        viewModel.addMindset("   ")
        advanceUntilIdle()

        assertTrue(viewModel.state.mindsets.isEmpty())
        assertTrue(preferences.mindsetTexts.isEmpty())
        assertNull(viewModel.state.message)
    }

    @Test
    fun editMindset_changesTheText_andSavesIt() = runTest(dispatcher) {
        val preferences = FakeWeeklyGoalsPreferences(
            mindsetTexts = listOf("Be kind", "Stay calm"),
            mindsetsOpen = listOf(true, false),
        )
        val viewModel = subscribedViewModel(preferences = preferences)

        viewModel.editMindset(firstMindsetId + 1, " Stay patient ")
        advanceUntilIdle()

        assertEquals(listOf("Be kind", "Stay patient"), viewModel.state.mindsets.map { it.text })
        assertEquals(listOf("Be kind", "Stay patient"), preferences.mindsetTexts)
        assertEquals(listOf(true, false), preferences.mindsetsOpen)
        assertEquals(WeeklyGoalsMessage.MindsetSaved, viewModel.state.message)
    }

    @Test
    fun deleteMindset_removesTheCard_andSaysSo() = runTest(dispatcher) {
        val preferences = FakeWeeklyGoalsPreferences(
            mindsetTexts = listOf("Be kind", "Stay calm"),
            mindsetsOpen = listOf(true, false),
        )
        val viewModel = subscribedViewModel(FakeWeeklyGoalsRepository(listOf(goal(1))), preferences)

        viewModel.deleteMindset(firstMindsetId)
        advanceUntilIdle()

        val keys = listOf("M:${firstMindsetId + 1}", "G:1")
        assertEquals(keys, viewModel.state.cards.map { it.key })
        assertEquals(keys, preferences.savedOrder)
        assertEquals(listOf("Stay calm"), preferences.mindsetTexts)
        assertEquals(listOf(false), preferences.mindsetsOpen)
        assertEquals(WeeklyGoalsMessage.MindsetDeleted, viewModel.state.message)
    }

    @Test
    fun toggleMindset_opensOrClosesIt_andSavesThat() = runTest(dispatcher) {
        val preferences = FakeWeeklyGoalsPreferences(mindsetTexts = listOf("Be kind"), mindsetsOpen = listOf(false))
        val viewModel = subscribedViewModel(preferences = preferences)

        viewModel.toggleMindset(firstMindsetId)
        advanceUntilIdle()

        assertTrue(viewModel.state.mindsets.single().expanded)
        assertEquals(listOf(true), preferences.mindsetsOpen)
    }

    @Test
    fun reorder_keepsTheDraggedOrder_andNewGoalsGoAtTheEnd() = runTest(dispatcher) {
        val preferences = FakeWeeklyGoalsPreferences(mindsetTexts = listOf("Be kind"))
        val viewModel = subscribedViewModel(FakeWeeklyGoalsRepository(listOf(goal(1), goal(2))), preferences)
        val dragged = listOf("G:2", "M:$firstMindsetId", "G:1")

        viewModel.reorder(dragged)
        advanceUntilIdle()

        assertEquals(dragged, viewModel.state.cards.map { it.key })
        assertEquals(dragged, preferences.savedOrder)

        viewModel.addGoal("Read", 4)
        advanceUntilIdle()

        assertEquals(dragged + "G:3", viewModel.state.cards.map { it.key })
    }

    @Test
    fun aChangeThatCannotBeSaved_showsAnError_andKeepsTheGoal() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository(listOf(goal(1)))
        val viewModel = subscribedViewModel(repository)
        repository.failWrites = true

        viewModel.checkToday(1)
        advanceUntilIdle()

        assertEquals(WeeklyGoalsMessage.Error("disk full"), viewModel.state.message)
        assertEquals("-------", viewModel.card(1).goal.dayStates)
        assertTrue(repository.currentCompletions.isEmpty())
    }

    @Test
    fun aNewWeekThatCannotBeSaved_stillShowsTheGoals_andSaysSo() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository(listOf(goal(1, days = "C------", week = 49)))
        repository.failWrites = true

        val viewModel = subscribedViewModel(repository)

        assertEquals(WeeklyGoalsMessage.Error("disk full"), viewModel.state.message)
        assertEquals("C------", viewModel.card(1).goal.dayStates)
        assertTrue(repository.currentRecords.isEmpty())
    }

    @Test
    fun goalsThatCannotBeLoaded_areSaidByThePage_withTheMindsets() = runTest(dispatcher) {
        val repository = FakeWeeklyGoalsRepository(listOf(goal(1)))
        repository.failObserve = true

        val viewModel = subscribedViewModel(repository, FakeWeeklyGoalsPreferences(mindsetTexts = listOf("Be kind")))

        assertFalse(viewModel.state.isLoading)
        assertEquals(listOf("M:$firstMindsetId"), viewModel.state.cards.map { it.key })
        assertTrue(viewModel.state.loadFailed)
        assertNull("The page says so, and no message over it", viewModel.state.message)
    }

    @Test
    fun consumeMessage_clearsIt() = runTest(dispatcher) {
        val viewModel = subscribedViewModel()
        viewModel.addMindset("Breathe")
        advanceUntilIdle()

        viewModel.consumeMessage()
        advanceUntilIdle()

        assertNull(viewModel.state.message)
    }
}

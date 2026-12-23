package com.example.multi.ui.goals

import com.example.multi.WeeklyGoal
import com.example.multi.testutil.FakeDraftStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sheet over Weekly Goals (#763), which creates and edits goals and mindsets, and what it keeps of what's typed. */
class GoalEditorViewModelTest {

    private val drafts = FakeDraftStore()
    private var viewModel = GoalEditorViewModel(drafts)

    private val run = card(1, "Run", "For energy", 3)
    private val read = card(2, "Read", "", 7)
    private val calm = Mindset(100, "Stay calm", expanded = true)
    private val cards = listOf(WeeklyGoalsCard.MindsetCard(calm), run, read)

    private val sheet: GoalsSheet? get() = viewModel.uiState.value.sheet
    private val discarded: GoalsSheet? get() = viewModel.uiState.value.discarded

    private fun card(id: Long, name: String, description: String, frequency: Int) = WeeklyGoalsCard.GoalCard(
        goal = WeeklyGoal(id, name, frequency, weekNumber = 50),
        description = description,
        descriptionExpanded = false,
        canCheckToday = true,
    )

    /** Changes the goal's sheet in front, as the person does. */
    private fun changeGoal(edit: GoalForm.() -> GoalForm) {
        val sheet = sheet as GoalSheet
        viewModel.change(sheet.copy(form = sheet.form.edit()))
    }

    /** Changes the mindset's sheet in front, as the person does. */
    private fun changeMindset(text: String) = viewModel.change((sheet as MindsetSheet).copy(text = text))

    /** The app closes and opens again: only what's in the store is left. */
    private fun reopenTheApp() {
        viewModel = GoalEditorViewModel(drafts)
        viewModel.reopen(cards)
    }

    /** A goal's sheet can open over Search too (#765): the one left open comes back there, and not over Weekly Goals. */
    @Test
    fun theSheetLeftOpenOverSearch_isSearchsOwn() {
        val overSearch = GoalEditorViewModel(drafts, screen = "search-goal")
        overSearch.openGoal(run.goal, run.description)
        overSearch.change((overSearch.uiState.value.sheet as GoalSheet).let { it.copy(form = it.form.copy(name = "Run far")) })

        viewModel.reopen(cards)
        assertNull(sheet)
        assertNull(viewModel.goalLeftOpen)

        val later = GoalEditorViewModel(drafts, screen = "search-goal")
        assertEquals(1L, later.goalLeftOpen)
        later.openGoal(run.goal, run.description)
        assertEquals(GoalForm("Run far", "For energy", 3), (later.uiState.value.sheet as GoalSheet).form)
        assertNull("It's open already", later.goalLeftOpen)

        later.close()
        assertNull(GoalEditorViewModel(drafts, screen = "search-goal").goalLeftOpen)
    }

    // What a sheet opens with, and what it hands over

    @Test
    fun aNewGoal_isForThreeDaysAWeek_andNeedsAName() {
        viewModel.newGoal()
        assertEquals(GoalForm("", "", 3), (sheet as GoalSheet).form)
        assertTrue(sheet!!.isNew)
        assertFalse(sheet!!.canSave)

        changeGoal { copy(name = "  ") }
        assertFalse(sheet!!.canSave)
        changeGoal { copy(name = "Swim", frequency = 2) }
        assertTrue(sheet!!.canSave)

        val finished = viewModel.finish() as GoalSheet
        assertEquals(GoalForm("Swim", "", 2), finished.form)
        assertNull(finished.goalId)
        assertNull(sheet)
    }

    @Test
    fun aGoal_opensAsItIs_andTellsWhatChanged() {
        viewModel.openGoal(run)
        assertEquals(GoalForm("Run", "For energy", 3), (sheet as GoalSheet).form)
        assertFalse(sheet!!.isNew)
        assertEquals(emptyMap<String, String>(), sheet!!.changes)

        changeGoal { copy(description = "To sleep better") }
        assertEquals(mapOf("description" to "To sleep better"), sheet!!.changes)
        assertEquals(1L, (viewModel.finish() as GoalSheet).goalId)
    }

    @Test
    fun aMindset_needsItsWords() {
        viewModel.newMindset()
        assertFalse(sheet!!.canSave)
        changeMindset("Be kind")
        assertTrue(sheet!!.canSave)
        assertNull((viewModel.finish() as MindsetSheet).mindsetId)

        viewModel.openMindset(calm)
        assertEquals("Stay calm", (sheet as MindsetSheet).text)
        assertTrue(sheet!!.canSave)
        changeMindset("")
        assertFalse(sheet!!.canSave)
        assertEquals(100L, (viewModel.finish() as MindsetSheet).mindsetId)
    }

    @Test
    fun finishing_withNoSheetOpen_handsOverNothing() {
        assertNull(viewModel.finish())
    }

    // What was typed stays until it's saved or discarded (#757)

    @Test
    fun closing_keepsWhatWasTyped_forTheNextTime() {
        viewModel.newGoal()
        changeGoal { copy(name = "Swim", frequency = 2) }
        viewModel.close()
        assertNull(sheet)

        viewModel.newMindset()
        changeMindset("Be kind")
        viewModel.close()

        viewModel.newGoal()
        assertEquals(GoalForm("Swim", "", 2), (sheet as GoalSheet).form)
        viewModel.close()
        viewModel.newMindset()
        assertEquals("Be kind", (sheet as MindsetSheet).text)
    }

    @Test
    fun aGoalsChanges_comeBackWithIt_onTopOfWhatItIsNow() {
        viewModel.openGoal(run)
        changeGoal { copy(description = "To sleep better") }
        viewModel.close()
        assertEquals(mapOf("description" to "To sleep better"), drafts.draft("goal:1"))

        // It's for more days by now.
        viewModel.openGoal(card(1, "Run", "For energy", 5))
        assertEquals(GoalForm("Run", "To sleep better", 5), (sheet as GoalSheet).form)
        viewModel.close()

        // Another goal has none of it.
        viewModel.openGoal(read)
        assertEquals(GoalForm("Read", "", 7), (sheet as GoalSheet).form)
    }

    @Test
    fun whatIsTypedBackToHowItWas_isntKept() {
        viewModel.openGoal(run)
        changeGoal { copy(name = "Run far") }
        assertEquals(mapOf("name" to "Run far"), drafts.draft("goal:1"))
        changeGoal { copy(name = "Run") }
        assertNull(drafts.draft("goal:1"))
    }

    @Test
    fun finishing_dropsWhatWasTyped() {
        viewModel.openGoal(run)
        changeGoal { copy(name = "Run far") }
        viewModel.finish()
        assertEquals(emptyMap<String, Map<String, String>>(), drafts.drafts)

        viewModel.openGoal(run)
        assertEquals("Run", (sheet as GoalSheet).form.name)
    }

    @Test
    fun discard_throwsItAway_andUndoBringsItBack() {
        viewModel.newGoal()
        changeGoal { copy(name = "Swim") }
        val opening = sheet!!.opening
        viewModel.discard()
        assertNull(sheet)
        assertNull(drafts.draft(NEW_GOAL_BOX))

        val thrownAway = discarded!!
        viewModel.consumeDiscarded()
        assertNull(discarded)
        viewModel.undoDiscard(thrownAway)
        assertEquals("Swim", (sheet as GoalSheet).form.name)
        assertEquals(mapOf("name" to "Swim"), drafts.draft(NEW_GOAL_BOX))
        assertNotEquals("It's drawn as a new sheet", opening, sheet!!.opening)
    }

    @Test
    fun undoingADiscard_whileAnotherSheetIsOpen_keepsTheTextForItsOwn() {
        viewModel.newGoal()
        changeGoal { copy(name = "Swim") }
        viewModel.discard()
        val thrownAway = discarded!!

        viewModel.openGoal(run)
        viewModel.undoDiscard(thrownAway)
        assertEquals("Run", (sheet as GoalSheet).form.name)

        viewModel.close()
        viewModel.newGoal()
        assertEquals("Swim", (sheet as GoalSheet).form.name)
    }

    @Test
    fun discardingNothing_saysNothing() {
        viewModel.openGoal(run)
        viewModel.discard()
        assertNull(sheet)
        assertNull(discarded)
    }

    @Test
    fun whatAClosedSheetStillSends_changesNothing() {
        viewModel.newGoal()
        val closed = sheet as GoalSheet
        changeGoal { copy(name = "Swim") }
        viewModel.finish()

        viewModel.change(closed.copy(form = closed.form.copy(name = "Swim ")))
        assertNull(sheet)
        assertNull(drafts.draft(NEW_GOAL_BOX))

        // Nor does it in the next one.
        viewModel.newGoal()
        viewModel.change(closed.copy(form = closed.form.copy(name = "Swim ")))
        assertEquals("", (sheet as GoalSheet).form.name)
        assertNull(drafts.draft(NEW_GOAL_BOX))
    }

    // The sheet that was open comes back with the app (#756)

    @Test
    fun theOpenSheet_comesBack_afterTheAppCloses() {
        viewModel.newGoal()
        changeGoal { copy(name = "Swim") }
        reopenTheApp()
        assertEquals(GoalForm("Swim", "", 3), (sheet as GoalSheet).form)
        assertTrue(sheet!!.isNew)
        viewModel.close()

        viewModel.openGoal(run)
        changeGoal { copy(frequency = 4) }
        reopenTheApp()
        assertEquals(GoalForm("Run", "For energy", 4), (sheet as GoalSheet).form)
        assertEquals(1L, (sheet as GoalSheet).goalId)
        viewModel.close()

        viewModel.newMindset()
        changeMindset("Be kind")
        reopenTheApp()
        assertEquals("Be kind", (sheet as MindsetSheet).text)
        assertTrue(sheet!!.isNew)
        viewModel.close()

        viewModel.openMindset(calm)
        changeMindset("Stay calm, always")
        // Mindsets get new IDs each time the page opens. Their words tell them apart.
        val reopened = calm.copy(id = 200)
        viewModel = GoalEditorViewModel(drafts)
        viewModel.reopen(listOf(run, WeeklyGoalsCard.MindsetCard(reopened)))
        assertEquals("Stay calm, always", (sheet as MindsetSheet).text)
        assertEquals(200L, (sheet as MindsetSheet).mindsetId)
    }

    @Test
    fun aClosedSheet_staysClosed_afterTheAppCloses() {
        viewModel.openGoal(run)
        changeGoal { copy(name = "Run far") }
        viewModel.close()
        reopenTheApp()
        assertNull(sheet)
    }

    @Test
    fun theSheetOfAGoalThatsGone_staysClosed() {
        viewModel.openGoal(card(9, "Gone", "", 3))
        reopenTheApp()
        assertNull(sheet)
        assertNull(drafts.openBox("goals"))
    }

    @Test
    fun theSheetInFront_staysAsItIs_whenThePageComesBack() {
        viewModel.openGoal(run)
        changeGoal { copy(name = "Run far") }
        val inFront = sheet
        viewModel.reopen(cards)
        assertEquals(inFront, sheet)
    }

    // The description had a box of its own before #763

    @Test
    fun aDescriptionLeftOpenBeforeTheUpdate_opensInItsGoalsSheet() {
        drafts.keep("goal-description:1", mapOf("text" to "To sleep better"))
        drafts.setOpenBox("goals", "goal-description:1")

        reopenTheApp()
        assertEquals(GoalForm("Run", "To sleep better", 3), (sheet as GoalSheet).form)
        assertEquals(mapOf("goal:1" to mapOf("description" to "To sleep better")), drafts.drafts)
        assertEquals("goal:1", drafts.openBox("goals"))
    }

    @Test
    fun aDescriptionTypedBeforeTheUpdate_joinsWhatWasTypedInItsGoal() {
        drafts.keep("goal-description:1", mapOf("text" to "To sleep better"))
        drafts.keep("goal:1", mapOf("name" to "Run far"))

        viewModel.openGoal(run)
        assertEquals(GoalForm("Run far", "To sleep better", 3), (sheet as GoalSheet).form)
    }
}

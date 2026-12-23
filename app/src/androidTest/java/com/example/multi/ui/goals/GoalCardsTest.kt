package com.example.multi.ui.goals

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.WeeklyGoal
import com.example.multi.WeeklyGoalRecord
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * What TalkBack finds on Weekly Goals' cards (#763), and what a tap does on
 * each of their parts. A goal's card opens the goal, its check marks today
 * done, and a day asks whether it was done or missed; in a past week, the days
 * only show. A mindset's card hides what it says, and its pencil edits it.
 */
@RunWith(AndroidJUnit4::class)
class GoalCardsTest {

    @get:Rule
    val composeRule = createComposeRule()

    /** The Monday of the week from December 6 to 12, 2026. */
    private val today = LocalDate.of(2026, 12, 7)

    /** What the taps did, in order. */
    private val done = mutableListOf<String>()

    private fun clickLabel(label: String) = SemanticsMatcher("a click is \"$label\"") {
        it.config.getOrNull(SemanticsActions.OnClick)?.label == label
    }

    private fun goal(days: String, why: String = "", canCheckToday: Boolean = true) = WeeklyGoalsCard.GoalCard(
        goal = WeeklyGoal(id = 4, header = "Run", frequency = 3, weekNumber = 50, dayStates = days),
        description = why,
        descriptionExpanded = false,
        canCheckToday = canCheckToday,
    )

    private fun show(content: @Composable () -> Unit) = composeRule.setContent { MultiTheme(content = content) }

    private fun show(goal: WeeklyGoalsCard.GoalCard) {
        var card by mutableStateOf(goal)
        show {
            GoalCard(
                card = card,
                today = today,
                onOpen = { done += "open" },
                onCheckToday = { done += "check today" },
                onMarkDay = { dayIndex, isDone -> done += "day $dayIndex ${if (isDone) "done" else "missed"}" },
                onToggleDescription = { card = card.copy(descriptionExpanded = !card.descriptionExpanded) },
            )
        }
    }

    private fun assertDone(vararg expected: String) = composeRule.runOnIdle { assertEquals(expected.toList(), done) }

    @Test
    fun aGoal_saysHowItGoes_andATapOpensIt_whileItsCheckOnlyMarksToday() {
        show(goal(days = "C------", why = "To sleep better."))

        composeRule.onNode(hasClickAction() and hasText("Run"))
            .assert(hasContentDescription("1 of 3 days done") and hasText("To sleep better.") and clickLabel("Edit"))
        composeRule.onNodeWithText("Run", useUnmergedTree = true).performClick()
        composeRule.onNodeWithContentDescription("Mark today done").performClick()

        assertDone("open", "check today")
    }

    @Test
    fun aGoalOverItsTarget_saysSo_andHasNoCheckOnceTodayIsDone() {
        show(goal(days = "CCCCC--", canCheckToday = false))

        composeRule.onNodeWithText("Run").assert(hasContentDescription("5 of 3 days done, 2 over the target"))
        composeRule.onNodeWithContentDescription("Mark today done").assertDoesNotExist()
    }

    @Test
    fun aDay_saysHowItWent_andATapAsksWhetherItWasDoneOrMissed() {
        show(goal(days = "C-M----"))
        listOf("Sunday, done", "Monday, today, not done yet", "Tuesday, missed", "Wednesday, to come").forEach { day ->
            composeRule.onNodeWithContentDescription(day).assert(clickLabel("Mark it done or missed"))
        }

        composeRule.onNodeWithContentDescription("Sunday, done").performClick()
        composeRule.onNodeWithText("Sunday, Dec 6").assertIsDisplayed()
        composeRule.onNodeWithText("Missed").performClick()
        composeRule.onNodeWithText("Missed").assertDoesNotExist()

        composeRule.onNodeWithContentDescription("Monday, today, not done yet").performClick()
        composeRule.onNodeWithText("Done").performClick()

        assertDone("day 0 missed", "day 1 done")
    }

    @Test
    fun theDaysAndTheCheck_canBeTappedAsEasilyAsAnythingElse() {
        show(goal(days = "C------"))

        listOf("Sunday, done", "Monday, today, not done yet", "Saturday, to come", "Mark today done").forEach {
            composeRule.onNodeWithContentDescription(it).assertTouchHeightIsEqualTo(48.dp)
        }
    }

    @Test
    fun aLongWhy_showsItsFirstLine_andAllOfItAfterATap() {
        val text = "To sleep better. The park loop is 4 km, and twice around it is enough on a weekday. On Saturdays, the long one by the river."
        show(goal(days = "-------", why = text))
        val why = composeRule.onNode(hasClickAction() and hasText(text) and !hasText("Run"))
        val firstLine = why.assert(clickLabel("Show all of it")).fetchSemanticsNode().size.height

        why.performClick()

        why.assert(clickLabel("Show less"))
        assertTrue(why.fetchSemanticsNode().size.height >= 2 * firstLine)
        why.performClick()
        why.assert(clickLabel("Show all of it"))
        assertDone() // The goal itself didn't open.
    }

    @Test
    fun aPastWeek_onlyShowsItsDays_andCanBeDeleted() {
        val record = WeeklyGoalRecord(
            id = 9,
            header = "Run",
            completed = 4,
            frequency = 3,
            weekStart = "2026-11-29",
            weekEnd = "2026-12-05",
            dayStates = "-CMC-CC",
        )
        show { PastGoalCard(record, weekStart = LocalDate.of(2026, 11, 29), today = today, onDelete = { done += "delete" }) }

        listOf("4 of 3 days done, 1 over the target", "Sunday, not marked", "Monday, done", "Tuesday, missed").forEach {
            composeRule.onNodeWithText("Run").assert(hasContentDescription(it)).assertHasNoClickAction()
        }
        composeRule.onNodeWithContentDescription("Delete").performClick()

        assertDone("delete")
    }

    @Test
    fun aMindset_isHiddenAndShownWithATap_andItsPencilEditsIt() {
        var mindset by mutableStateOf(Mindset(1, "Be kind", expanded = true))
        show {
            MindsetCard(
                mindset = mindset,
                onToggle = { mindset = mindset.copy(expanded = !mindset.expanded) },
                onEdit = { done += "edit" },
            )
        }
        val card = composeRule.onNode(hasClickAction() and hasContentDescription("Mindset"))

        card.assert(hasText("Be kind") and clickLabel("Hide")).performClick()
        card.assert(hasText("Tap to view") and !hasText("Be kind") and clickLabel("Show")).performClick()
        card.assert(hasText("Be kind"))
        composeRule.onNodeWithContentDescription("Edit mindset").performClick()

        assertDone("edit")
    }
}

package com.example.multi.ui.home

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertTopPositionInRootIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.Task
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * The first row of Home (#898): the day, which is the page's heading, over what is due, in AI Multi's words. It leaves
 * the room to the cards, where the greeting pushed them down, and it grows with the phone's text without cutting any.
 */
@RunWith(AndroidJUnit4::class)
class HomeDayTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var state by mutableStateOf(
        HomeUiState(today = LocalDate.of(2026, 12, 23), isLoading = false, band = NowAndNext(task = Task(1, "Pay the rent"))),
    )
    private var width by mutableStateOf(412)
    private var fontScale by mutableStateOf(1f)

    /** What to do now, at the top of the first card. */
    private val firstCard = hasContentDescription("Now, ", substring = true) and hasClickAction()

    private fun show() = composeRule.setContent {
        CompositionLocalProvider(LocalDensity provides Density(density = 2f, fontScale)) {
            MultiTheme {
                HomeScreen(
                    state = state,
                    quickAddText = "",
                    actions = HomeActions({ true }, { true }, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}),
                    modifier = Modifier.width(width.dp),
                )
            }
        }
    }

    /** What the row says is due, with [dueToday] and [overdue] tasks. */
    private fun assertSays(words: String, dueToday: Int, overdue: Int) {
        composeRule.runOnIdle { state = state.copy(dueToday = dueToday, overdue = overdue) }
        composeRule.onNodeWithText(words).assertExists()
    }

    /** Whether any of [words] is left out where they are drawn. */
    private fun isCut(words: String): Boolean {
        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText(words).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        // Not hasVisualOverflow: it says so of any words narrower than the room they have.
        return layouts.single().let { it.didOverflowHeight || it.isLineEllipsized(it.lineCount - 1) }
    }

    @Test
    fun theDay_isThePagesHeading_overWhatIsDueAndWhatIsOverdue_withNoGreeting() {
        show()

        assertSays("Nothing is due today.", dueToday = 0, overdue = 0)
        assertSays("1 task due today.", dueToday = 1, overdue = 0)
        assertSays("2 tasks overdue.", dueToday = 0, overdue = 2)
        assertSays("3 tasks due today and 1 overdue.", dueToday = 3, overdue = 1)
        composeRule.onNode(hasText("Wednesday, Dec 23") and isHeading()).assertExists()
        composeRule.onAllNodes(hasText("Good ", substring = true)).assertCountEquals(0)

        // AI Multi says it to a new person too.
        composeRule.runOnIdle { state = HomeUiState(today = state.today, isLoading = false, isNew = true) }
        composeRule.onNodeWithText("Nothing is due today.").assertExists()
    }

    /** The design puts it 122 dp below the top of the bar, which has 56 of them. Its first words start inside its 1 dp border. */
    @Test
    fun theFirstCard_startsWhereTheDesignHasIt() {
        show()

        composeRule.onNode(firstCard).assertTopPositionInRootIsEqualTo(67.dp)
        composeRule.onNodeWithText("Wednesday, Dec 23").assertHeightIsEqualTo(26.dp)
        composeRule.onNodeWithText("Nothing is due today.").assertHeightIsEqualTo(20.dp)
    }

    @Test
    fun whileHomeLoads_theDayIsInItsPlace_andNothingIsSaidOfTheTasks() {
        state = HomeUiState(today = state.today, isLoading = true)
        show()
        val day = composeRule.onNodeWithText("Wednesday, Dec 23")
        val top = day.getUnclippedBoundsInRoot().top
        composeRule.onNodeWithText("Nothing is due today.").assertDoesNotExist()

        composeRule.runOnIdle { state = state.copy(isLoading = false) }

        composeRule.onNodeWithText("Nothing is due today.").assertExists()
        day.assertTopPositionInRootIsEqualTo(top)
    }

    @Test
    fun theRow_growsWithTheText_andNothingIsCut_howeverSmallThePhone() {
        val day = "Wednesday, Dec 23"
        val due = "12 tasks due today and 34 overdue."
        state = state.copy(dueToday = 12, overdue = 34)
        show()
        for (phone in listOf(412, 360, 320)) {
            for (text in listOf(1f, 1.3f, 2f)) {
                composeRule.runOnIdle {
                    width = phone
                    fontScale = text
                }
                composeRule.waitForIdle()
                val what = "on a phone $phone dp wide with its text at $text"
                assertFalse("The day is cut $what", isCut(day))
                assertFalse("What is due is cut $what", isCut(due))
                val dayAt = composeRule.onNodeWithText(day).getUnclippedBoundsInRoot()
                val dueAt = composeRule.onNodeWithText(due).getUnclippedBoundsInRoot()
                val card = composeRule.onNode(firstCard).getUnclippedBoundsInRoot()
                assertEquals("What is due starts under the day $what", dayAt.bottom.value, dueAt.top.value, 0.5f)
                assertTrue("The first card starts under the row $what", card.top - dueAt.bottom >= 14.dp)
                assertTrue("The row stays on the screen $what", maxOf(dayAt.right, dueAt.right) <= phone.dp)
            }
        }
    }
}

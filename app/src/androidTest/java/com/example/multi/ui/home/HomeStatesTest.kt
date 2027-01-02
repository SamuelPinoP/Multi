package com.example.multi.ui.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.Task
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** Home while it loads, without anything in it and when the tasks can't be read (#915), as on AI Multi. */
@RunWith(AndroidJUnit4::class)
class HomeStatesTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val today = LocalDate.of(2027, 1, 4)
    private var state by mutableStateOf(HomeUiState(today, isLoading = false))
    private var tries = 0

    private val day = hasText("Monday, Jan 4") and isHeading()
    private val quickAdd = hasContentDescription(QUICK_ADD_LABEL) and hasSetTextAction()
    private val loading = hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)

    private fun show() = composeRule.setContent {
        MultiTheme {
            HomeScreen(
                state = state,
                quickAddText = "",
                actions = HomeActions({ true }, { true }, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, onRetry = { tries++ }),
            )
        }
    }

    /** A new person has the same Home as everyone, as on the web. It used to welcome them instead of showing it. */
    @Test
    fun withNothingInIt_homeHasItsNumbersAndCards_andFocusLeadsToTheQuickAddLine() {
        show()
        listOf("Due today: 0. ", "Overdue: 0. ", "Done this week: 0. ").forEach {
            composeRule.onNode(hasContentDescription(it, substring = true)).assertExists()
        }
        composeRule.onNodeWithText("Nothing to focus on yet.").assertExists()
        composeRule.onNodeWithText("No weekly goals yet.").assertExists()
        composeRule.onNodeWithText("All tasks").assertDoesNotExist() // There are none to see.

        composeRule.onNode(hasText("Add your first task") and hasClickAction()).performScrollTo().performClick()

        composeRule.onNode(quickAdd).assertIsFocused()
    }

    @Test
    fun whileItLoads_homeSaysSo_andATaskCanBeAdded() {
        state = HomeUiState(today)
        show()

        composeRule.onAllNodes(loading).assertCountEquals(2) // Where the numbers and the cards will be.
        composeRule.onNode(quickAdd).assertExists()
        composeRule.onNodeWithText("Nothing to focus on yet.").assertDoesNotExist()

        composeRule.runOnIdle { state = HomeUiState(today, isLoading = false, focus = listOf(Task(1, "Pay the rent"))) }

        composeRule.onAllNodes(loading).assertCountEquals(0)
        composeRule.onNode(hasContentDescription("Pay the rent", substring = true) and hasClickAction()).assertExists()
    }

    /** It said that nothing is due today and that there was nothing to do. */
    @Test
    fun homeSaysThatItCouldNotBeLoaded_andTryAgainLoadsIt() {
        state = HomeUiState(today, isLoading = false, loadFailed = true)
        show()

        composeRule.onNode(hasText("We couldn’t load this page.") and isHeading()).assertExists()
        composeRule.onNode(day).assertDoesNotExist()
        composeRule.onNode(hasText("Try again") and hasClickAction()).performClick()
        assertEquals(1, tries)
    }
}

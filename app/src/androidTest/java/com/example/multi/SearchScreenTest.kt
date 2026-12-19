package com.example.multi

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.data.SearchWords
import com.example.multi.ui.search.SearchField
import com.example.multi.ui.search.SearchGroup
import com.example.multi.ui.search.SearchKind
import com.example.multi.ui.search.SearchScreen
import com.example.multi.ui.search.SearchUiState
import com.example.multi.ui.search.TaskResult
import com.example.multi.ui.theme.MultiTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** Search's page on its own (#765), while its results change: where its list is, and when TalkBack says how many there are. */
@RunWith(AndroidJUnit4::class)
class SearchScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var state by mutableStateOf(found("", 0))

    /** [count] tasks found for [words]. */
    private fun found(words: String, count: Int) = SearchUiState(
        today = LocalDate.of(2026, 12, 7),
        now = 0,
        words = SearchWords.of(words),
        groups = if (count == 0) {
            emptyList()
        } else {
            listOf(SearchGroup(SearchKind.TASKS, (1..count).map { TaskResult(Task(id = it.toLong(), title = "Milk $it"), null, null) }, count))
        },
    )

    private fun show() = composeRule.setContent {
        MultiTheme { SearchScreen(state, onOpen = {}, onShowAll = {}) }
    }

    private fun row(number: Int) = hasContentDescription("Milk $number, ", substring = true)

    @Test
    fun otherWords_startFromTheTop_andTheSameOnesStayWhereTheyWere() {
        state = found("milk", 40)
        show()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(25)
        composeRule.onNode(row(25)).assertIsDisplayed()

        state = found("milk", 39) // One was deleted meanwhile, as sync can.
        composeRule.onNode(row(25)).assertIsDisplayed()
        composeRule.onNode(isHeading()).assertDoesNotExist()

        state = found("milk 2", 30)
        composeRule.onNode(isHeading()).assertIsDisplayed()
        composeRule.onNode(row(1)).assertIsDisplayed()
        composeRule.onNode(row(25)).assertIsNotDisplayed()
    }

    /** However quick it is: on a slow phone, a whole flick can come between two frames. */
    @Test
    fun aFlickThroughTheResults_putsTheKeyboardAway() {
        state = found("milk", 40)
        val focus = FocusRequester()
        composeRule.setContent {
            MultiTheme {
                Column {
                    SearchField("milk", onType = {}, focus = focus)
                    SearchScreen(state, onOpen = {}, onShowAll = {})
                }
            }
        }
        composeRule.runOnIdle { focus.requestFocus() }
        composeRule.onNode(hasSetTextAction()).assertIsFocused()

        composeRule.onNode(hasScrollToIndexAction()).performTouchInput {
            down(center)
            repeat(3) { moveBy(Offset(0f, -100f), delayMillis = 1) }
            up()
        }

        composeRule.onNode(hasSetTextAction()).assertIsNotFocused()
    }

    /** TalkBack says the line when it changes: not for each letter typed, and not a count that is already over. */
    @Test
    fun howManyResultsThereAre_isSaidOnce_whenTheLettersStop() {
        val said = composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        show()
        composeRule.mainClock.autoAdvance = false

        listOf("m" to 40, "mi" to 23, "mil" to 12).forEach { (words, count) ->
            state = found(words, count)
            composeRule.mainClock.advanceTimeBy(900)
            said.assertTextEquals("")
        }
        composeRule.mainClock.advanceTimeBy(200)
        said.assertTextEquals("12 results for mil")

        state = found("milk", 12)
        composeRule.mainClock.advanceTimeBy(900)
        said.assertTextEquals("12 results for mil")
        composeRule.mainClock.advanceTimeBy(200)
        said.assertTextEquals("12 results for milk")
    }
}

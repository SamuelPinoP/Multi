package com.example.multi.ui.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.Event
import com.example.multi.Task
import com.example.multi.TaskStatus
import com.example.multi.ui.planner.PlannerSuggestion
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

/**
 * Home's "Now and next" band (#904): what each part says and opens, and that its times show whole on any phone. Its
 * rules are tested in NowAndNextTest and PlannerSuggestionsTest.
 */
@RunWith(AndroidJUnit4::class)
class NowAndNextCardTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val today = LocalDate.of(2026, 12, 7)
    private val review = Event(1, "Design review", "", "$today", startTime = LocalTime.of(11, 0))
    private val interview = Event(2, "Customer interview with the whole research team", "", "$today", startTime = LocalTime.of(15, 0))
    private val rent = Task(3, "Pay the rent", dueDate = today.minusDays(1))
    private val plants = Task(4, "Water the plants", dueDate = today)
    private val full = NowAndNext(
        task = rent,
        next = NextEvent(review, minutes = 49, later = interview),
        hasEvents = true,
        suggestion = PlannerSuggestion.OfTask(plants, "Due today; schedule it before flexible work."),
    )

    private var band by mutableStateOf(full)
    private var width by mutableStateOf(412)
    private var fontScale by mutableStateOf(1f)
    private val opened = mutableListOf<String>()

    private fun show() = composeRule.setContent {
        CompositionLocalProvider(LocalDensity provides Density(density = 2f, fontScale)) {
            MultiTheme {
                Column(
                    Modifier
                        .width(width.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    NowAndNextCard(
                        band = band,
                        today = today,
                        actions = HomeActions(
                            { true }, { true }, {}, {}, {}, {}, { opened += it.title }, {}, {}, { opened += it.title },
                            { opened += "calendar" }, { opened += "start ${it.title}" }, {}, {}, {},
                        ),
                        onAddTask = { opened += "quick add" },
                    )
                }
            }
        }
    }

    private fun set(change: () -> Unit) {
        composeRule.runOnIdle(change)
        composeRule.waitForIdle()
    }

    private fun assertOpened(vararg what: String) = composeRule.runOnIdle {
        assertEquals(what.toList(), opened.toList())
        opened.clear()
    }

    private fun tap(description: String) = composeRule.onNode(hasContentDescription(description, substring = true)).assertHasClickAction().performClick()

    /** How some of the band's words are drawn. */
    private fun layout(text: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.onNode(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        return layouts.single()
    }

    @Test
    fun everyPart_opensWhatItShows() {
        show()
        tap("Now, Pay the rent, top of your list, due yesterday")
        tap("Next, in 49 minutes, Design review")
        tap("Then Customer interview")
        tap("Start Water the plants")

        assertOpened("Pay the rent", "Design review", interview.title, "start Water the plants")
    }

    @Test
    fun anEventThatIsOn_takesThePlaceOfTheTask_withTheTimeLeft() {
        show()
        val end = today.atTime(9, 45).atZone(ZoneOffset.UTC)
        val standup = Event(5, "Standup", "", "$today", startTime = LocalTime.of(9, 30))
        set { band = full.copy(current = EventUnderWay(standup, end, minutesLeft = 4, progress = 0.73f), task = null) }

        composeRule.onNodeWithText("Standup", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("4\u00A0min\u00A0left\u00A0· until", substring = true, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Pay the rent", useUnmergedTree = true).assertDoesNotExist()
        tap("Now, Standup, 4 minutes left, until ")
        assertOpened("Standup")
    }

    @Test
    fun withNoEventLeft_nextOpensTheCalendar_andWithNoTask_nowSaysSo() {
        show()
        set { band = NowAndNext(hasEvents = true) }

        composeRule.onNodeWithText("Free right now", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Nothing else lined up").assertIsDisplayed()
        tap("Next, no more events today")
        assertOpened("calendar")

        set { band = NowAndNext(task = rent) }
        composeRule.onNodeWithText("No events today", useUnmergedTree = true).assertIsDisplayed()
        tap("Next, no events today")
        assertOpened("calendar")
    }

    @Test
    fun theButton_startsATask_continuesOneInProgress_andOpensTheRest() {
        show()
        fun button(suggestion: PlannerSuggestion): String {
            set { band = full.copy(suggestion = suggestion) }
            return listOf("Start", "Continue", "Open").single {
                composeRule.onAllNodes(hasContentDescription("$it ${suggestion.title}")).fetchSemanticsNodes().isNotEmpty()
            }
        }

        assertEquals("Start", button(PlannerSuggestion.OfTask(plants, "Due today.")))
        assertEquals("Continue", button(PlannerSuggestion.OfTask(plants.copy(status = TaskStatus.IN_PROGRESS), "Due today.")))
        assertEquals("Open", button(PlannerSuggestion.OfNote(1, "Turn note into action: Ideas", "Recently updated.")))
        assertEquals("Open", button(PlannerSuggestion.OfProject("garden", "Review Garden", "1 overdue project task.")))
        assertEquals("Open", button(PlannerSuggestion.OfChat("garden", "Respond or act on Garden discussion", "Recent.")))
    }

    @Test
    fun withNothingPlanned_theBandIsOneLine_thatLeadsToTheQuickAddLine() {
        show()
        set { band = NowAndNext() }

        composeRule.onNodeWithText("No events today and no open tasks.").assertIsDisplayed()
        composeRule.onNodeWithText("Add a task").performClick()
        assertOpened("quick add")
        composeRule.onNodeWithText("Free right now", useUnmergedTree = true).assertDoesNotExist()
    }

    /** The web's own sizes, in a browser 412 px wide: two halves of 189.5 px with a line between them. */
    @Test
    fun nowAndNext_areTwoEqualHalves_howeverMuchEachSays() {
        show()
        set { width = 380 }
        fun bounds(description: String) = composeRule.onNodeWithContentDescription(description, substring = true).getUnclippedBoundsInRoot()

        val now = bounds("Now, Pay the rent")
        val next = bounds("Next, in 49 minutes")
        val then = bounds("Then Customer interview")
        assertEquals(188.5f, now.width.value, 0.5f)
        assertEquals(now.width.value, next.width.value, 0.5f)
        assertEquals("Now is as tall as Next with the event after it", now.height.value, (next.height + then.height).value, 0.5f)
        assertEquals(now.top.value, next.top.value, 0f)
    }

    private fun assertIsWhole(words: String) {
        val drawn = layout(words)
        val what = "“$words” in a band $width dp wide with its text at $fontScale"
        // Not hasVisualOverflow: it says so of any words narrower than the room they have.
        assertFalse(what, drawn.didOverflowHeight || drawn.isLineEllipsized(drawn.lineCount - 1))
        assertTrue(what, drawn.getLineRight(drawn.lineCount - 1) <= drawn.size.width + 0.5f)
    }

    /** With large text, the time beside it left only "The…" of the event. */
    @Test
    fun theEventAfterTheNextOne_canBeRead_howeverSmallThePhoneOrLargeItsText() {
        show()
        val dentist = Event(6, "Dentist", "", "$today", startTime = LocalTime.of(15, 0))
        set { band = full.copy(next = NextEvent(review, minutes = 49, later = dentist)) }

        for (phone in listOf(380, 328, 288)) {
            for (text in listOf(1f, 1.3f, 2f)) {
                set {
                    width = phone
                    fontScale = text
                }
                assertIsWhole("Then Dentist")
                assertIsWhole("3:00")
            }
        }
    }

    @Test
    fun aLongTitleAfterTheNextEvent_isCut_andKeepsItsTimeOnTheSameLine() {
        show()
        fun top(text: String) = composeRule.onNodeWithText(text, substring = true, useUnmergedTree = true).getUnclippedBoundsInRoot().top.value

        for (phone in listOf(380, 328)) {
            set { width = phone }
            val title = layout("Then Customer interview")
            assertEquals(1, title.lineCount)
            assertTrue(title.isLineEllipsized(0))
            assertEquals(top("Then Customer interview"), top("3:00"), 0f)
        }
    }

    @Test
    fun wordsAndTimes_areNeverCut_howeverSmallThePhoneOrLargeItsText() {
        show()
        for (phone in listOf(380, 328, 288)) {
            for (text in listOf(1f, 1.3f, 2f)) {
                set {
                    width = phone
                    fontScale = text
                }
                for (words in listOf("Top of your list", "in\u00A049\u00A0min", "3:00", "Suggested next".uppercase(), "Due today; schedule")) {
                    assertIsWhole(words)
                }
            }
        }
    }
}

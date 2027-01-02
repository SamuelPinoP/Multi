package com.example.multi.ui.tasks

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTopPositionInRootIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.Task
import com.example.multi.TaskStatus
import com.example.multi.ui.aibar.LocalAiBarSpace
import com.example.multi.ui.theme.DarkMultiColors
import com.example.multi.ui.theme.LightMultiColors
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** The Tasks page without tasks (#915): while they load, when they can't be read, and when there are none to show. */
@RunWith(AndroidJUnit4::class)
class NoTasksTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val today = LocalDate.of(2027, 1, 4)
    private val rent = Task(1, "Pay the rent", dueDate = today)
    private val roses = Task(2, "Water the roses", status = TaskStatus.DONE, completedAt = 1)
    private val nothing = TasksUiState(today = today, isLoading = false)
    private val pressed = mutableListOf<String>()
    private var state by mutableStateOf(nothing)
    private var isDark by mutableStateOf(false)
    private var isOneProject by mutableStateOf(false)

    private fun withTasks(vararg tasks: Task) = nothing.copy(tasks = tasks.toList(), sections = taskSections(tasks.toList(), today))

    private fun show() = composeRule.setContent {
        CompositionLocalProvider(LocalDensity provides Density(2f), LocalAiBarSpace provides 72.dp) {
            MultiTheme(darkTheme = isDark) {
                // The page with the room that the AI bar takes under it.
                Box(Modifier.requiredWidth(412.dp).requiredHeight(600.dp).testTag("page")) {
                    TasksScreen(
                        state = state,
                        onNewTask = { pressed += "new task" },
                        onOpenTask = {},
                        onToggleDone = {},
                        onProjectFilter = {},
                        onLabelFilter = {},
                        onClearFilters = { pressed += "clear" },
                        onRetry = { pressed += "again" },
                        modifier = Modifier.requiredHeight(528.dp),
                        isOneProject = isOneProject,
                    )
                }
            }
        }
    }

    private fun segment(name: String) = composeRule.onNode(hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))

    @Test
    fun withoutTasks_thePageSaysHowToAddOne_underAllActiveAndDone() {
        show()

        segment("All").assertIsSelected()
        composeRule.onNode(hasText("No tasks yet.") and isHeading()).assertExists()
        composeRule.onNodeWithText("Tap + at the bottom of the screen to add one.").assertExists()
        composeRule.onAllNodes(hasClickAction() and !SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).assertCountEquals(0)
    }

    @Test
    fun aProjectWithoutTasks_hasAButtonForItsFirstOne() {
        isOneProject = true
        show()

        composeRule.onNodeWithText("No tasks are assigned to this project yet.").assertExists()
        composeRule.onNode(hasText("Add your first task") and hasClickAction()).performClick()
        assertEquals(listOf("new task"), pressed)
    }

    @Test
    fun noDoneTask_isNotNoTask_andClearFiltersGoesBackToAll() {
        state = withTasks(rent)
        show()
        segment("Done").performClick()
        composeRule.onNode(hasText("No tasks match these filters.") and isHeading()).assertExists()

        composeRule.onNode(hasText("Clear filters") and hasClickAction()).performClick()

        segment("All").assertIsSelected()
        composeRule.onNode(hasContentDescription("Pay the rent", substring = true) and hasClickAction()).assertExists()
        assertEquals("The projects and labels chosen too", listOf("clear"), pressed)
    }

    /** They were further down over a list, so the one that was tapped moved away from the finger. */
    @Test
    fun allActiveAndDone_stayWhereTheyAre_withTasksAndWithout() {
        show()
        for (now in listOf(nothing, nothing.copy(isLoading = true), nothing.copy(loadFailed = true), withTasks(rent, roses))) {
            composeRule.runOnIdle { state = now }
            // Where the web has it: the track is 40 dp tall, 3 dp under the title's row, and its segments are 3 dp inside it.
            segment("All").assertTopPositionInRootIsEqualTo(6.dp).assertHeightIsEqualTo(34.dp)
        }
    }

    @Test
    fun tasksThatCannotBeRead_areSaid_andTheLineTriesAgain() {
        state = nothing.copy(loadFailed = true)
        show()

        composeRule.onNode(hasText("Could not load tasks. Try again") and hasClickAction()).performClick()

        assertEquals(listOf("again"), pressed)
        composeRule.onNode(hasText("No tasks yet.")).assertDoesNotExist()
    }

    /** The web's page is `surface` from the line under the three down to the tabs, also behind the AI bar. */
    @Test
    fun underTheLine_thePageIsSurface_toItsVeryEnd() {
        show()
        for ((dark, colors) in listOf(false to LightMultiColors, true to DarkMultiColors)) {
            composeRule.runOnIdle { isDark = dark }
            val page = composeRule.onNodeWithTag("page").captureToImage().toPixelMap()
            val edge = (55 * 2 + 2 until page.height).map { page[4, it].toArgb() }.distinct()
            assertEquals("The line, in dark: $dark", colors.line.toArgb(), page[4, 55 * 2].toArgb())
            assertEquals("Under it, in dark: $dark", listOf(colors.surface.toArgb()), edge)
        }
    }
}

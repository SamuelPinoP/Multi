package com.example.multi.ui.voice

import android.Manifest
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.text.TextRange
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.multi.Label
import com.example.multi.LabelColor
import com.example.multi.Project
import com.example.multi.WithoutTheKeyboard
import com.example.multi.tap
import com.example.multi.ui.tasks.TaskDraft
import com.example.multi.ui.tasks.TaskEditorSheet
import com.example.multi.ui.tasks.TaskOrganizer
import com.example.multi.ui.theme.MultiTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * The task sheet's microphone: it shows only with speech to text, it starts
 * and stops listening, the panel shows the words, and what was said goes in
 * at the cursor of the field last typed in.
 */
@RunWith(AndroidJUnit4::class)
class TaskSheetDictationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val dictation = TestDictation()

    /** Every draft the sheet handed on, the last one being what it shows. */
    private val drafts = mutableListOf<TaskDraft>()

    private var sheetShown by mutableStateOf(true)

    @Before
    fun allowTheMicrophone() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.grantRuntimePermission(instrumentation.targetContext.packageName, Manifest.permission.RECORD_AUDIO)
    }

    private fun showSheet(draft: TaskDraft, dictation: Dictation? = this.dictation) = composeRule.setContent {
        WithoutTheKeyboard {
            MultiTheme {
                if (sheetShown) {
                    TaskEditorSheet(
                        draft = draft,
                        today = LocalDate.of(2026, 12, 7),
                        labels = emptyList(),
                        projects = emptyList(),
                        organizer = NoOrganizer,
                        onChange = { drafts += it },
                        onSave = {},
                        onDiscard = {},
                        onClose = {},
                        onMoveToTrash = {},
                        dictation = dictation,
                    )
                }
            }
        }
    }

    /**
     * What the phone hears, set on the main thread as the app does. Of 12,400 changes made on the test's own thread, 7
     * never showed: CI's emulator missed "Stop listening" that way (#765).
     */
    private fun dictate(state: DictationState) = composeRule.runOnUiThread { dictation.state.value = state }

    private val rent = TaskDraft(taskId = 4, title = "Pay rent", description = "Before Friday")

    @Test
    fun aSpokenTasksGuessedDate_saysToCheckIt() {
        val note = "You said Friday, but December 12 is a Saturday. Check the date."
        showSheet(TaskDraft(title = "Camping trip", dueDate = LocalDate.of(2026, 12, 12), dateNote = note))

        composeRule.onNodeWithText(note).assertIsDisplayed()
    }

    @Test
    fun withoutSpeechToText_theSheetHasNoMicrophone() {
        showSheet(rent, dictation = null)

        composeRule.onNodeWithText("Edit task").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Speak to type").assertDoesNotExist()
    }

    @Test
    fun theMicrophone_startsListening_thenStopsIt() {
        showSheet(rent)

        composeRule.onNodeWithContentDescription("Speak to type").tap()
        composeRule.runOnIdle { assertEquals(1, dictation.toggles) }

        dictate(DictationState.Listening(words = "ask for a receipt", ready = true))

        composeRule.onNodeWithText("ask for a receipt").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Stop listening").tap()
        composeRule.runOnIdle { assertEquals(2, dictation.toggles) }
    }

    @Test
    fun beforeAnyWords_thePanelSaysItsListening() {
        showSheet(rent)

        dictate(DictationState.Listening(ready = true))

        composeRule.onNodeWithText("Listening…").assertIsDisplayed()
    }

    @Test
    fun aProblem_showsInThePanel() {
        showSheet(rent)

        dictate(DictationState.Error("Didn't catch that. Tap the microphone and try again."))

        composeRule.onNodeWithText("Didn't catch that. Tap the microphone and try again.").assertIsDisplayed()
    }

    @Test
    fun aNewTasksWords_goInTheTitle() {
        showSheet(TaskDraft())

        dictate(DictationState.Result("buy milk"))

        composeRule.onNodeWithText("Buy milk").assertIsDisplayed()
        composeRule.runOnIdle {
            assertEquals("Buy milk", drafts.last().title)
            assertEquals(DictationState.Idle, dictation.state.value)
        }
    }

    @Test
    fun beforeEitherFieldWasTypedIn_aTasksWordsGoAtTheEndOfTheDescription() {
        showSheet(rent)

        dictate(DictationState.Result("ask for a receipt"))

        composeRule.runOnIdle {
            assertEquals("Pay rent", drafts.last().title)
            assertEquals("Before Friday ask for a receipt", drafts.last().description)
        }
    }

    @OptIn(ExperimentalTestApi::class) // performTextInputSelection
    @Test
    fun theWords_goInAtTheCursor_ofTheFieldLastTypedIn() {
        showSheet(rent)
        composeRule.onNodeWithContentDescription("Title").tap()
        composeRule.onNodeWithContentDescription("Title").performTextInputSelection(TextRange(3))

        dictate(DictationState.Result("the"))

        composeRule.runOnIdle {
            assertEquals("Pay the rent", drafts.last().title)
            assertEquals("Before Friday", drafts.last().description)
        }
    }

    @Test
    fun closingTheSheet_stopsListening() {
        showSheet(rent)
        dictate(DictationState.Listening(words = "ask", ready = true))

        sheetShown = false

        composeRule.runOnIdle { assertEquals(1, dictation.cancels) }
    }

    /** Speech to text that the test drives through [state]. */
    private class TestDictation : Dictation {
        override val state = MutableStateFlow<DictationState>(DictationState.Idle)
        var toggles = 0
        var cancels = 0

        override fun toggle() {
            toggles++
        }

        override fun consumeResult() {
            state.value = DictationState.Idle
        }

        override fun dismissError() {
            state.value = DictationState.Idle
        }

        override fun cancel() {
            cancels++
            state.value = DictationState.Idle
        }
    }

    private object NoOrganizer : TaskOrganizer {
        override suspend fun createLabel(name: String, projectUuid: String?) =
            Result.success(Label("new", name, LabelColor.TEAL.value, projectUuid))
        override suspend fun renameLabel(uuid: String, name: String) = Result.success(Unit)
        override fun recolorLabel(uuid: String, color: LabelColor) = Unit
        override fun deleteLabel(uuid: String) = Unit
        override suspend fun createProject(name: String) = Result.success(Project("new", name, LabelColor.TEAL.value))
    }
}

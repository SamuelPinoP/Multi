package com.example.multi

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.ui.aibar.AiBarItem
import com.example.multi.ui.aibar.AiBarSheet
import com.example.multi.ui.aibar.AiBarUiState
import com.example.multi.ui.aibar.PhoneCardActions
import com.example.multi.ui.assistant.AssistantUiState
import com.example.multi.ui.assistant.ChatActions
import com.example.multi.ui.events.EventEditorSheet
import com.example.multi.ui.events.EventForm
import com.example.multi.ui.events.EventSheet
import com.example.multi.ui.tasks.TaskDraft
import com.example.multi.ui.tasks.TaskEditorSheet
import com.example.multi.ui.tasks.TaskOrganizer
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.voice.VoiceTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * A sheet stays where it is when its text gets shorter or something other than
 * a finger scrolls it, and a finger still pulls it down (#868).
 *
 * Animations are off, as on CI's emulators and on a phone with "Remove
 * animations" on: only then does Compose scroll in one go to where a field was
 * before its text got shorter, which took the sheet along.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalMaterial3Api::class)
@RunWith(AndroidJUnit4::class)
class SheetStaysInPlaceTest {

    @get:Rule
    val composeRule = createComposeRule(object : MotionDurationScale {
        override val scaleFactor = 0f
    })

    private val today = LocalDate.of(2026, 12, 7)
    private val notes = "Buy stamps and paper. ".repeat(140).take(3000)

    private val title = hasContentDescription("Title") and hasSetTextAction()
    private val description = hasContentDescription("Description") and hasSetTextAction()
    private val saveTask = hasText("Save") and hasClickAction()
    private val saveEvent = hasText("Save event") and hasClickAction()
    private val send = hasContentDescription("Send") and hasClickAction()
    private val handle = SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss)

    private lateinit var scope: CoroutineScope
    private var closed = 0

    private fun show(sheet: @Composable () -> Unit) {
        composeRule.setContent {
            scope = rememberCoroutineScope()
            MultiTheme { sheet() }
        }
        composeRule.waitForIdle()
    }

    private fun showTask(title: String = "Buy stamps", description: String = "") = show {
        TaskEditorSheet(
            draft = TaskDraft(taskId = 4, title = title, description = description),
            today = today,
            labels = emptyList(),
            projects = emptyList(),
            organizer = NoOrganizer,
            onChange = {},
            onSave = {},
            onDiscard = {},
            onClose = { closed++ },
            onMoveToTrash = {},
        )
    }

    private fun showEvent(title: String = "Buy stamps", description: String = "") = show {
        EventEditorSheet(
            sheet = EventSheet(event = null, start = EventForm(title = title, description = description)),
            today = today,
            noteTitle = null,
            onChange = {},
            onReminderSet = {},
            onSave = {},
            onDiscard = {},
            onClose = { closed++ },
            onMoveToTrash = {},
            onOpenNote = {},
        )
    }

    /** The AI bar with what the phone made of [text]: the text and its card, more than fits on the screen. */
    private fun showAiBar(text: String) = show {
        AiBarSheet(
            state = AiBarUiState(text = text, isOpen = true, item = AiBarItem(VoiceTarget.TASK, title = text), today = today),
            chat = AssistantUiState(),
            chatActions = ChatActions({ _, _ -> }, {}, {}, {}, {}, {}),
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            snackbarHostState = remember { SnackbarHostState() },
            microphone = null,
            canMinimize = true,
            onType = {},
            onSend = {},
            onAddOnPhone = {},
            card = PhoneCardActions(onPickDate = {}, onPickPriority = {}, onEdit = {}, onSave = {}),
            onNewChat = {},
            onOpenPage = {},
            onMinimize = {},
            onHide = {},
            onClose = { closed++ },
        )
    }

    /** Whether all of [button] is on the screen, above the keyboard. */
    private fun isInReach(button: SemanticsMatcher): Boolean {
        val node = composeRule.onNode(button).fetchSemanticsNode()
        val window = (node.root as ViewRootForTest).view.rootView
        return composeRule.runOnIdle {
            val keyboard = ViewCompat.getRootWindowInsets(window)?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0
            val place = node.layoutInfo.coordinates.boundsInWindow()
            place.height == node.size.height.toFloat() && place.bottom <= window.height - keyboard
        }
    }

    /** Types something short over the long text in [box], and looks for [save] above the keyboard, before and after. */
    private fun typeOver(box: SemanticsMatcher, save: SemanticsMatcher) {
        composeRule.onNode(box).tap()
        composeRule.waitForTheKeyboard()
        composeRule.waitUntil("The sheet is above the keyboard", TIMEOUT_MS) { isInReach(save) }

        composeRule.onNode(box).performTextReplacement("Two rolls")

        composeRule.waitUntil("Save is still above the keyboard", TIMEOUT_MS) { isInReach(save) }
        assertEquals("The sheet closed.", 0, closed)
    }

    @Test
    fun aTasksLongDescription_canBeTypedOver() {
        showTask(description = notes)
        typeOver(description, saveTask)
    }

    @Test
    fun aTasksLongTitle_canBeTypedOver() {
        showTask(title = notes.take(2049))
        typeOver(title, saveTask)
    }

    @Test
    fun anEventsLongDescription_canBeTypedOver() {
        showEvent(description = notes)
        typeOver(description, saveEvent)
    }

    @Test
    fun anEventsLongTitle_canBeTypedOver() {
        showEvent(title = notes.take(2049))
        typeOver(title, saveEvent)
    }

    /** Down a little and back by a page, as TalkBack does, however little is left to scroll. */
    private fun scrollBackAsTalkBackDoes() {
        val content = composeRule.onNode(hasScrollAction())
        val page = content.fetchSemanticsNode().size.height.toFloat()
        content.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 300f) }
        composeRule.waitForIdle()
        content.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -page) }
        composeRule.waitForIdle()
    }

    @Test
    fun aTasksSheet_staysWhenTalkBackScrollsItBackToTheTop() {
        showTask(description = notes)
        scrollBackAsTalkBackDoes()
        assertTrue("The sheet went down.", isInReach(saveTask))
    }

    @Test
    fun theAiBar_staysWhenTalkBackScrollsItBackToTheTop() {
        showAiBar(notes)
        scrollBackAsTalkBackDoes()
        assertTrue("The sheet went down.", isInReach(send))
    }

    /** Android asks for more and more above the screen, until what it gets back says that nothing scrolled. */
    @Test
    fun aLongScreenshot_isToldWhereTheTopOfTheSheetIs() {
        showTask(description = notes)
        val scrollBy = composeRule.onNode(hasScrollAction()).fetchSemanticsNode().config[SemanticsActions.ScrollByOffset]
        var scrolled: Offset? = null

        composeRule.runOnIdle { scope.launch { scrolled = scrollBy(Offset(0f, -300f)) } }

        composeRule.waitUntil(TIMEOUT_MS) { scrolled != null }
        assertEquals(0f, scrolled!!.y, 0f)
    }

    /** Down past the distance that closes a sheet, slowly, then still for a moment: only where the sheet is by then counts. */
    private fun pullDown(from: SemanticsMatcher) {
        composeRule.onNode(from).performTouchInput {
            down(topCenter)
            repeat(20) { moveBy(Offset(0f, 20.dp.toPx())) }
            advanceEventTime(500)
            up()
        }
        composeRule.waitUntil("The sheet closes", TIMEOUT_MS) { closed == 1 }
    }

    @Test
    fun aFingerOnItsHandle_pullsTheSheetClosed() {
        showTask(description = notes)
        pullDown(from = handle)
    }

    @Test
    fun aFingerOnItsContent_pullsTheSheetClosed_fromTheTop() {
        showTask(description = notes)
        pullDown(from = hasScrollAction())
    }

    @Test
    fun aFingerOnTheAiBarsContent_pullsItClosed_fromTheTop() {
        showAiBar(notes)
        pullDown(from = hasScrollAction())
    }

    /** Changes nothing: these tests pick no labels or projects. */
    private object NoOrganizer : TaskOrganizer {
        override suspend fun createLabel(name: String, projectUuid: String?) = Result.success(Label("new", name, LabelColor.TEAL.value))
        override suspend fun renameLabel(uuid: String, name: String) = Result.success(Unit)
        override fun recolorLabel(uuid: String, color: LabelColor) = Unit
        override fun deleteLabel(uuid: String) = Unit
        override suspend fun createProject(name: String) = Result.success(Project("new", name, LabelColor.TEAL.value))
    }
}

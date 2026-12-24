package com.example.multi.ui.voice

import android.os.SystemClock
import android.util.Log
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.text.TextRange
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.multi.Label
import com.example.multi.Project
import com.example.multi.tap
import com.example.multi.ui.tasks.TaskDraft
import com.example.multi.ui.tasks.TaskEditorSheet
import com.example.multi.ui.tasks.TaskOrganizer
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.waitForTheKeyboard
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import kotlin.random.Random

/** Never committed (#816): what the phone's keyboard does to a cursor that a test moves. */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CursorProbe {

    @get:Rule
    val composeRule = createComposeRule()

    private val args = InstrumentationRegistry.getArguments()
    private val seconds = args.getString("seconds", "45").toInt()
    private val spread = args.getString("spread", "600").toInt()
    private val withoutKeyboard = args.getString("keyboard") == "none"

    private val dictation = ProbeDictation()
    private var title = ""
    private var round by mutableIntStateOf(0)
    private var shown by mutableStateOf(true)

    private var connection: InputConnection? = null
    private var beforeItsWord: (() -> Unit)? = null
    private var words = 0

    private fun said() {
        words++
        beforeItsWord?.invoke()
        beforeItsWord = null
    }

    private fun log(what: String) = Log.i("P816K", "r$round $what")

    /** Hands on all that the phone's keyboard says, and logs it. */
    private val spy = PlatformTextInputInterceptor { request, next ->
        next.startInputMethod { box ->
            val own = request.createInputConnection(box)
            log("the keyboard connects, cursor at ${box.initialSelStart}")
            connection = own
            object : InputConnectionWrapper(own, true) {
                override fun setComposingRegion(start: Int, end: Int): Boolean {
                    log("setComposingRegion($start, $end), title \"$title\"")
                    said()
                    return super.setComposingRegion(start, end)
                }

                override fun finishComposingText(): Boolean {
                    log("finishComposingText()")
                    said()
                    return super.finishComposingText()
                }

                override fun setSelection(start: Int, end: Int): Boolean {
                    log("setSelection($start, $end)")
                    return super.setSelection(start, end)
                }

                override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
                    log("setComposingText($text)")
                    return super.setComposingText(text, newCursorPosition)
                }

                override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                    log("commitText($text)")
                    return super.commitText(text, newCursorPosition)
                }
            }
        }
    }
    private val none = PlatformTextInputInterceptor { _, _ -> awaitCancellation() }

    private fun showSheet() = composeRule.setContent {
        InterceptPlatformTextInput(if (withoutKeyboard) none else spy) {
            MultiTheme {
                key(round) {
                    if (shown) {
                        TaskEditorSheet(
                            draft = TaskDraft(taskId = 4, title = "Pay rent", description = "Before Friday"),
                            today = LocalDate.of(2026, 12, 7),
                            labels = emptyList(),
                            projects = emptyList(),
                            organizer = NoOrganizer,
                            onChange = { title = it.title },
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
    }

    private fun titleNode(): SemanticsNode = composeRule.onNodeWithContentDescription("Title").fetchSemanticsNode()

    private fun moveCursor(node: SemanticsNode) = node.config[SemanticsActions.SetSelection].action!!(3, 3, true)

    private fun dictate(words: String) = composeRule.runOnUiThread { dictation.state.value = DictationState.Result(words) }

    /** The test plays the keyboard: it says which word it underlines right after the cursor moved. */
    @Test
    fun a_theTestPlaysTheKeyboard() {
        showSheet()
        composeRule.onNodeWithContentDescription("Title").tap()
        composeRule.waitForTheKeyboard()
        SystemClock.sleep(1500)
        val node = titleNode()
        composeRule.runOnUiThread {
            moveCursor(node)
            log("the cursor moved to 3, and the test plays the keyboard")
            checkNotNull(connection).setComposingRegion(4, 8)
        }
        dictate("the")
        composeRule.runOnIdle { log("A title \"$title\"") }
        assertEquals("Pay the rent", title)
    }

    /** The phone's own keyboard says it, and the cursor moves right before that. */
    @Test
    fun b_thePhonesKeyboard_saysItRightAfterTheMove() {
        showSheet()
        val node = titleNode()
        composeRule.runOnUiThread { beforeItsWord = { moveCursor(node); log("the cursor moved to 3") } }
        composeRule.onNodeWithContentDescription("Title").tap()
        val end = SystemClock.uptimeMillis() + 6_000
        while (words == 0 && SystemClock.uptimeMillis() < end) {
            composeRule.waitForIdle()
            SystemClock.sleep(20)
        }
        log("B the keyboard said something $words times")
        if (words == 0) return
        dictate("the")
        composeRule.runOnIdle { log("B title \"$title\"") }
        assertEquals("Pay the rent", title)
    }

    /** As the test does it, again and again, with the keyboard somewhere on its way. */
    @Test
    fun c_again() {
        showSheet()
        val random = Random(args.getString("seed", "1").toInt())
        val end = SystemClock.uptimeMillis() + seconds * 1000L
        val wrong = sortedMapOf<String, Int>()
        var done = 0
        while (SystemClock.uptimeMillis() < end) {
            composeRule.onNodeWithContentDescription("Title").tap()
            SystemClock.sleep(random.nextLong(spread.toLong() + 1))
            composeRule.onNodeWithContentDescription("Title").performTextInputSelection(TextRange(3))
            dictate("the")
            composeRule.runOnIdle { if (title != "Pay the rent") { wrong.merge(title, 1, Int::plus); log("WRONG \"$title\"") } }
            done++
            composeRule.runOnUiThread { shown = false }
            composeRule.waitForIdle()
            composeRule.runOnUiThread { title = ""; round++; shown = true }
            composeRule.waitForIdle()
        }
        log("LOOP keyboard=${if (withoutKeyboard) "none" else "the phone's"} done=$done said=$words wrong=${wrong.values.sum()} $wrong")
    }

    private class ProbeDictation : Dictation {
        override val state = MutableStateFlow<DictationState>(DictationState.Idle)
        override fun toggle() = Unit
        override fun consumeResult() { state.value = DictationState.Idle }
        override fun dismissError() { state.value = DictationState.Idle }
        override fun cancel() { state.value = DictationState.Idle }
    }

    private object NoOrganizer : TaskOrganizer {
        override suspend fun createLabel(name: String, projectUuid: String?): Result<Label> = error("")
        override suspend fun renameLabel(uuid: String, name: String) = Result.success(Unit)
        override fun recolorLabel(uuid: String, color: com.example.multi.LabelColor) = Unit
        override fun deleteLabel(uuid: String) = Unit
        override suspend fun createProject(name: String): Result<Project> = error("")
    }
}

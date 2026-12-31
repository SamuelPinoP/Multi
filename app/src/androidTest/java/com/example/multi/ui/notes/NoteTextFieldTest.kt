package com.example.multi.ui.notes

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.WithoutTheKeyboard
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The capitals that a note's title and text show where the keyboard typed small letters (#863). `TypingFastTest` types
 * into them.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class NoteTextFieldTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var value by mutableStateOf(TextFieldValue())

    /** In the place of the phone's own, which shows what is copied over the next test's screen. */
    private val clipboard = object : ClipboardManager {
        private var copied: AnnotatedString? = null

        override fun setText(annotatedString: AnnotatedString) {
            copied = annotatedString
        }

        override fun getText() = copied
    }

    private fun show(readOnly: Boolean = false) = composeRule.setContent {
        CompositionLocalProvider(LocalClipboardManager provides clipboard) {
            WithoutTheKeyboard {
                MultiTheme { NoteTextField(value, { value = it }, readOnly, MultiTheme.typography.body) }
            }
        }
    }

    @Test
    fun whatIsCopiedOrCut_hasTheCapitalsThatShow() {
        show()
        val box = composeRule.onNode(hasSetTextAction())
        box.performTextInput("hello there. next one")
        box.assertTextEquals("Hello there. Next one")

        box.performTextInputSelection(TextRange("hello ".length, "hello there. next".length))
        box.performSemanticsAction(SemanticsActions.CopyText)
        composeRule.runOnIdle { assertEquals("there. Next", clipboard.getText()?.text) }

        box.performTextInputSelection(TextRange("hello there. ".length, "hello there. next one".length))
        box.performSemanticsAction(SemanticsActions.CutText)
        composeRule.runOnIdle { assertEquals("Next one", clipboard.getText()?.text) }
        box.assertTextEquals("Hello there. ")
    }

    /** Here too, as Android's regular expressions aren't the ones of the PC that `TextUtilsTest` runs on (#1004). */
    @Test
    fun aLink_showsAndIsCopied_asItWasTyped() {
        show()
        val link = "https://docs.python.org/3/library/os.path.html"
        val box = composeRule.onNode(hasSetTextAction())
        box.performTextInput("$link is long. ana@example.com wrote notes.txt; it's 3.5 km. see $link")
        box.assertTextEquals("$link is long. ana@example.com wrote notes.txt; It's 3.5 km. See $link")

        box.performTextInputSelection(TextRange(0, link.length))
        box.performSemanticsAction(SemanticsActions.CopyText)
        composeRule.runOnIdle { assertEquals(link, clipboard.getText()?.text) }
    }

    @Test
    fun aNoteInTheTrash_showsAsItIs() {
        value = TextFieldValue("milk. eggs")

        show(readOnly = true)

        composeRule.onNodeWithText("milk. eggs").assertIsDisplayed()
    }
}

package com.example.multi.ui.voice

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.theme.MultiTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * Home's spoken requests (#744): what the phone hears goes to AI Multi's
 * assistant when there is one, and opens no editor. A request that comes back
 * says why, then opens its editor as the phone understands it (#738), as one
 * does at once without an assistant.
 */
@RunWith(AndroidJUnit4::class)
class VoiceCommandsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val dictation = HeardDictation()
    private val spoken = TestSpokenRequests()
    private val opened = mutableListOf<Screen>()
    private val said = mutableListOf<String>()

    private val tuesday = LocalDate.of(2026, 12, 8)
    private val camping = "Create an event on Saturday the 12th, camping trip"

    /** The editor the phone opens for [heard] by itself. */
    private fun editorFor(heard: String) = parseVoiceCommand(heard, tuesday, null, EnglishVoiceWords).screen()

    private fun showHome() = composeRule.setContent {
        MultiTheme {
            VoiceCommands(
                dictation = dictation,
                onOpen = { opened += it },
                spoken = spoken,
                say = { said += it },
                today = { tuesday },
                words = { EnglishVoiceWords },
            )
        }
    }

    /** What the phone heard, set on the main thread as the app does. */
    private fun hear(text: String) = composeRule.runOnUiThread { dictation.state.value = DictationState.Result(text) }

    private fun comeBack(request: ReturnedRequest) = composeRule.runOnUiThread { spoken.returned.value = request }

    @Test
    fun aSpokenRequest_goesToTheAssistant_andOpensNoEditor() {
        showHome()

        hear(camping)
        composeRule.waitUntil { dictation.state.value == DictationState.Idle }
        composeRule.waitForIdle()

        assertEquals(listOf(camping), spoken.asked)
        assertEquals(emptyList<Screen>(), opened)
        assertEquals(emptyList<String>(), said)
    }

    @Test
    fun aRequestThatComesBack_saysWhy_andOpensItsEditor() {
        showHome()

        comeBack(ReturnedRequest(camping, ReturnedWhy.OFFLINE))
        composeRule.waitUntil { opened.isNotEmpty() }

        assertEquals(listOf(ReturnedWhy.OFFLINE), said)
        assertEquals(listOf(editorFor(camping)), opened)
        assertNull("The page has it", spoken.returned.value)
    }

    @Test
    fun withoutAnAssistant_theEditorOpensAtOnce_withNothingToSay() {
        spoken.takes = false
        showHome()

        hear(camping)
        composeRule.waitUntil { opened.isNotEmpty() }

        assertEquals(listOf(camping), spoken.asked)
        assertEquals(listOf(editorFor(camping)), opened)
        assertEquals(emptyList<String>(), said)
    }

    @Test
    fun anUnclearRequestThatComesBack_asksWhatToMake() {
        showHome()

        comeBack(ReturnedRequest("call the bank", why = null))

        composeRule.onNodeWithText("What should AI Multi make?").assertIsDisplayed()
        composeRule.onNodeWithText("“call the bank”").assertIsDisplayed()
        assertEquals(emptyList<Screen>(), opened)
    }

    /** Listening that the test ends with what was heard. */
    private class HeardDictation : Dictation {
        override val state = MutableStateFlow<DictationState>(DictationState.Idle)

        override fun toggle() = Unit

        override fun consumeResult() {
            state.value = DictationState.Idle
        }

        override fun dismissError() {
            state.value = DictationState.Idle
        }

        override fun cancel() {
            state.value = DictationState.Idle
        }
    }

    /** AI Multi's assistant through the AI bar: it [takes] what is asked, and what the test says comes back. */
    private class TestSpokenRequests : SpokenRequests {
        var takes = true
        val asked = mutableListOf<String>()
        override val returned = MutableStateFlow<ReturnedRequest?>(null)

        override fun ask(heard: String): Boolean {
            asked += heard
            return takes
        }

        override fun consumeReturned() {
            returned.value = null
        }
    }
}

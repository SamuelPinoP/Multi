package com.example.multi.ui.notes

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.ui.attachments.FilePickers
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.voice.Dictation
import com.example.multi.ui.voice.DictationState
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The note page's row of tools (#906) on phones of any width, with any text size. */
@RunWith(AndroidJUnit4::class)
class NoteToolsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private data class Case(val width: Int = 412, val fontScale: Float = 1f)

    private var case by mutableStateOf(Case())
    private var voiceNotes = 0

    private val addFiles = hasContentDescription("Add files")
    private val voiceNote = hasText("Voice note") and hasClickAction()

    private val dictation = object : Dictation {
        override val state = MutableStateFlow<DictationState>(DictationState.Idle)
        override fun toggle() = Unit
        override fun consumeResult() = Unit
        override fun dismissError() = Unit
        override fun cancel() = Unit
    }

    private fun show(hasDictation: Boolean = true, canRecord: Boolean = true) = composeRule.setContent {
        CompositionLocalProvider(LocalDensity provides Density(DENSITY, case.fontScale)) {
            MultiTheme {
                NoteTools(
                    pickers = FilePickers(pickPhotos = {}, pickFiles = {}),
                    dictation = dictation.takeIf { hasDictation },
                    onVoiceNote = if (canRecord) ({ voiceNotes++ }) else null,
                    modifier = Modifier.width(case.width.dp).testTag(TOOLS),
                )
            }
        }
    }

    /** The narrowest phone has 320 dp, and Android's largest text is twice as large. */
    @Test
    fun onAnyPhone_theToolsAreOnOneLine_noneOverlaps_andVoiceNoteIsWhole() {
        show()
        for (width in listOf(320, 360, 412)) for (fontScale in listOf(1f, 1.3f, 2f)) {
            val next = Case(width, fontScale)
            composeRule.runOnIdle { case = next }
            composeRule.onNodeWithTag(TOOLS).assertWidthIsEqualTo(width.dp)

            val tools = composeRule.onAllNodes(hasClickAction()).fetchSemanticsNodes()
            assertEquals("$next", 3, tools.size)
            tools.forEach {
                val touch = it.touchBoundsInRoot
                assertTrue("$next: a target of $touch", minOf(touch.width, touch.height) >= 48 * DENSITY)
            }
            val places = tools.map { it.boundsInRoot }.sortedBy { it.left }
            places.zipWithNext { one, other -> assertTrue("$next: $one is over $other", one.right <= other.left) }
            assertTrue("$next: $places", places.first().left >= 0 && places.last().right <= width * DENSITY)

            val words = composeRule.onNode(hasText("Voice note") and !hasClickAction(), useUnmergedTree = true).fetchSemanticsNode()
            val pill = places.last()
            assertTrue("$next: ${words.boundsInRoot} in $pill", words.boundsInRoot.left >= pill.left && words.boundsInRoot.right <= pill.right)
            assertEquals("$next: nothing is cut off", words.size.width.toFloat(), words.boundsInRoot.width, 1f)
        }
    }

    @Test
    fun theRow_isAsTallAsOnTheWeb_andATapOnVoiceNoteStartsOne() {
        show()
        composeRule.onNodeWithTag(TOOLS).assertHeightIsEqualTo(52.dp)
        composeRule.onNode(addFiles).assertWidthIsEqualTo(46.dp).assertHeightIsEqualTo(46.dp)

        composeRule.onNode(voiceNote).performSemanticsAction(SemanticsActions.OnClick)

        composeRule.runOnIdle { assertEquals(1, voiceNotes) }
    }

    @Test
    fun aToolThatThePhoneDoesntHave_isntThere() {
        show(hasDictation = false, canRecord = false)
        composeRule.onNode(addFiles).assertHeightIsAtLeast(46.dp)
        composeRule.onNode(hasContentDescription("Speak to type")).assertDoesNotExist()
        composeRule.onNode(voiceNote).assertDoesNotExist()
    }

    private companion object {
        const val TOOLS = "tools"

        /** Pixels per dp here, whatever the phone's. */
        const val DENSITY = 2f
    }
}

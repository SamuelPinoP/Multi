package com.example.multi

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.ui.notes.noteItem
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What TalkBack finds on a note's card in the notes list (#762): the card is
 * one button with the note's title, its text, when it was edited and its
 * words; its event is a button of its own; and while notes are selected, the
 * card says whether it's one of them.
 */
@RunWith(AndroidJUnit4::class)
class NoteCardTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val now = 1_765_000_000_000L
    private var taps = 0
    private var longPresses = 0
    private val openedEvents = mutableListOf<Long>()

    private fun card(text: String) = hasClickAction() and hasText(text)
    private fun toggled(state: ToggleableState) = SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, state)

    private fun show(
        note: Note,
        eventTitles: Map<Long, String> = emptyMap(),
        files: Int = 0,
    ) = composeRule.setContent {
        MultiTheme {
            NoteCard(
                item = noteItem(note, eventTitles, files),
                now = now,
                selectionMode = false,
                selected = false,
                onClick = { taps++ },
                onLongClick = { longPresses++ },
                onOpenEvent = { openedEvents += it },
            )
        }
    }

    @Test
    fun aCard_isOneButton_withItsTitleTextWhenAndWords_andItsEventIsAButtonOfItsOwn() {
        show(
            Note(id = 3, header = "Groceries", content = "Milk, eggs, bread", attachmentUri = "event:7", updatedAt = now - 30_000),
            eventTitles = mapOf(7L to "Dentist"),
        )

        composeRule.onNode(card("Groceries"))
            .assert(hasText("Milk, eggs, bread") and hasText("Edited just now · 3 words"))
            .assert(SemanticsMatcher("a long press selects") { it.config.getOrNull(SemanticsActions.OnLongClick)?.label == "Select" })
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ToggleableState))
        composeRule.onNode(card("Event · Dentist")).performClick()

        composeRule.runOnIdle {
            assertEquals(listOf(7L), openedEvents)
            assertEquals("The note itself didn't open", 0, taps)
        }
    }

    @Test
    fun aVoiceNotesCard_saysHowLongItsSoundIs_inPlaceOfItsWords() {
        show(Note(id = 4, header = "", content = "Call the plumber about the sink", recordingSeconds = 36, updatedAt = now - 30_000))

        composeRule.onNode(card("Call the plumber about the sink"))
            .assert(hasContentDescription("Voice note, 36 seconds") and hasText("Edited just now"))
    }

    @Test
    fun aNewVoiceNotesCard_saysThatItsWordsAreComing_untilItHasSome() {
        show(Note(id = 4, content = "", recordingSeconds = 36, isWriting = true, updatedAt = now - 30_000))

        composeRule.onNode(card("Voice note")).assert(hasText("Writing the words…") and hasContentDescription("Voice note, 36 seconds"))
    }

    /** One that is from before the files had it, and that nobody has looked at yet (#907). */
    @Test
    fun aVoiceNoteWithoutItsLength_isStillOne() {
        show(Note(id = 4, header = "Ideas", content = "Ask Leo.", recordingSeconds = 0, updatedAt = now - 30_000), files = 1)

        composeRule.onNode(card("Ideas")).assert(hasContentDescription("Voice note") and hasText("1 file") and hasText("Edited just now"))
    }

    @Test
    fun aNoteWithFiles_saysHowManyThereAre() {
        show(Note(id = 5, header = "Garden", content = "Roses", updatedAt = now - 30_000), files = 2)

        composeRule.onNode(card("Garden")).assert(hasText("2 files") and hasText("Edited just now · 1 word"))
    }

    @Test
    fun whileSelecting_aCard_saysWhetherItIsSelected_andATapOrALongPressChangesThat() {
        var selected by mutableStateOf(false)
        composeRule.setContent {
            MultiTheme {
                NoteCard(
                    item = noteItem(Note(id = 3, header = "Groceries", content = "Milk", updatedAt = now)),
                    now = now,
                    selectionMode = true,
                    selected = selected,
                    onClick = { selected = !selected },
                    onLongClick = { longPresses++ },
                    onOpenEvent = {},
                )
            }
        }
        val groceries = composeRule.onNode(card("Groceries"))
        groceries
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            .assert(toggled(ToggleableState.Off))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnLongClick))

        groceries.performClick()
        groceries.assert(toggled(ToggleableState.On))

        groceries.performTouchInput { longClick() }
        groceries.assert(toggled(ToggleableState.Off))
        composeRule.runOnIdle { assertEquals(0, longPresses) }
    }
}

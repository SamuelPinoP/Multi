package com.example.multi.ui.components

import android.content.res.Configuration
import android.content.res.Resources
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEqualTo
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.data.assistant.Chat
import com.example.multi.pressBackIn
import com.example.multi.ui.assistant.ChatHeader
import com.example.multi.ui.events.ReminderTimeDialog
import com.example.multi.ui.notes.NoteMenu
import com.example.multi.ui.theme.LightMultiColors
import com.example.multi.ui.theme.MultiTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalTime

/**
 * The app's dialogs, menus and switches are as large as AI Multi's (#915), and a tap, Back and the keyboard do in them what a
 * person expects. The side-by-side check (#896) compares their colors, letters and shadows.
 */
@RunWith(AndroidJUnit4::class)
class PopUpsTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    /** What the taps did, in order. */
    private val done = mutableListOf<String>()

    private var isOpen by mutableStateOf(true)

    private val card = SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Dialog")

    private fun show(fontScale: Float = 1f, content: @Composable () -> Unit) {
        setFontScale(fontScale)
        composeRule.setContent { MultiTheme(darkTheme = false) { content() } }
    }

    /** How large the phone's text is, which is what a window of its own goes by, whatever the page that opened it says. */
    private fun setFontScale(fontScale: Float) = composeRule.runOnUiThread {
        val resources = composeRule.activity.resources
        val configuration = Configuration(resources.configuration).apply { this.fontScale = fontScale }
        @Suppress("DEPRECATION")
        resources.updateConfiguration(configuration, resources.displayMetrics)
    }

    /** Android keeps the change for the next activity. */
    @After
    fun putTheTextSizeBack() = setFontScale(Resources.getSystem().configuration.fontScale)

    private fun boundsOf(node: SemanticsMatcher): DpRect = composeRule.onNode(node).getUnclippedBoundsInRoot()

    private fun askToDelete(detail: String = "The words stay in the note.", fontScale: Float = 1f) = show(fontScale) {
        if (isOpen) {
            DeleteForeverDialog(
                title = "Delete the sound?",
                detail = detail,
                confirmText = "Delete it",
                onConfirm = { done += "deleted" },
                onDismiss = {
                    done += "closed"
                    isOpen = false
                },
            )
        }
    }

    @Test
    fun aQuestion_isAsWideAsTheScreenLeaves_withItsAnswerOverTheWayOut() {
        askToDelete()

        val screen = boundsOf(isDialog())
        val question = boundsOf(card)
        question.width.assertIsEqualTo(minOf(screen.width - 32.dp, 448.dp), "its width")
        (question.left - screen.left).assertIsEqualTo(screen.right - question.right, "the room at its sides")

        val answer = boundsOf(hasText("Delete it"))
        val wayOut = boundsOf(hasText("Cancel"))
        answer.height.assertIsEqualTo(36.dp, "the answer's height")
        wayOut.height.assertIsEqualTo(38.dp, "the way out's height")
        (wayOut.top - answer.bottom).assertIsEqualTo(8.dp, "the room between them")
        for (button in listOf(answer, wayOut)) {
            (button.left - question.left).assertIsEqualTo(25.dp, "the room at a button's left")
            (question.right - button.right).assertIsEqualTo(25.dp, "the room at a button's right")
        }
        (question.bottom - wayOut.bottom).assertIsEqualTo(25.dp, "the room under the buttons")
        composeRule.onNodeWithText("Cancel").assertTouchHeightIsEqualTo(48.dp)
    }

    /** Left to Compose, its window starts under the status bar and ends as far below the screen, so the question was too low. */
    @Test
    fun aQuestion_isInTheMiddleOfWhatAndroidsBarsAndTheCameraLeave() {
        askToDelete()
        val page = composeRule.activity.window.decorView
        val window = composeRule.onNode(isDialog()).fetchSemanticsNode()
        assertEquals("the window's place", Offset.Zero, window.positionOnScreen)
        assertEquals("the window's size", page.width to page.height, window.size.width to window.size.height)

        // On CI's emulator, the camera's hole reaches further down than the status bar.
        val taken = insetsOf(page, WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val question = composeRule.onNode(card).fetchSemanticsNode()
        val over = question.positionOnScreen.y - taken.top
        val under = page.height - taken.bottom - question.positionOnScreen.y - question.size.height
        assertEquals("the room over and under it", over, under, 1f)
    }

    private fun insetsOf(window: View, type: Int): Insets =
        checkNotNull(composeRule.runOnUiThread { ViewCompat.getRootWindowInsets(window) }).getInsets(type)

    @Test
    fun aQuestionsAnswer_closesItToo() {
        askToDelete()
        composeRule.onNodeWithText("Delete it").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("closed", "deleted"), done)
        composeRule.onNode(isDialog()).assertDoesNotExist()
    }

    @Test
    fun aTapBesideAQuestion_closesIt_andOneOnItDoesNot() {
        askToDelete()
        composeRule.onNodeWithText("The words stay in the note.").performTouchInput { click() }
        composeRule.onNode(card).performTouchInput { click(Offset(centerX, 4f)) }
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), done)

        composeRule.onNode(isDialog()).performTouchInput { click(Offset(centerX, height * 0.1f)) }
        composeRule.waitForIdle()
        assertEquals(listOf("closed"), done)
    }

    @Test
    fun back_closesAQuestion() {
        askToDelete()
        composeRule.pressBackIn(isDialog())
        composeRule.waitForIdle()
        assertEquals(listOf("closed"), done)
    }

    @Test
    fun aQuestionThatDoesNotFit_scrollsToItsAnswers() {
        askToDelete(detail = "The words stay in the note. ".repeat(40), fontScale = 2f)

        val screen = boundsOf(isDialog())
        val question = boundsOf(card)
        assertTrue("$question leaves $screen", question.top >= screen.top + 16.dp && question.bottom <= screen.bottom - 16.dp)
        composeRule.onNodeWithText("Cancel").assertIsNotDisplayed().performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("closed"), done)
    }

    @Test
    fun renamingAChat_startsWithItsNameSelected_overTheKeyboard() {
        show {
            ChatHeader(
                chat = Chat(id = "1", title = "Plan the launch"),
                onOpenChats = {},
                onNewChat = {},
                onRename = { done += it },
                onDelete = { done += "deleted" },
            )
        }
        composeRule.onNodeWithContentDescription("Chat options").performClick()
        composeRule.onNodeWithText("Rename").performClick()
        composeRule.waitUntil("the keyboard is up, and the whole dialog over it", TIMEOUT_MS) {
            val dialog = composeRule.onNode(card).fetchSemanticsNode()
            val window = (dialog.root as ViewRootForTest).view.rootView
            val keyboard = insetsOf(window, WindowInsetsCompat.Type.ime()).bottom
            keyboard > 0 && dialog.positionOnScreen.y + dialog.size.height <= window.height - keyboard
        }

        val name = composeRule.onNode(hasSetTextAction())
        name.assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(0, "Plan the launch".length)))
        name.performTextClearance()
        composeRule.onNodeWithText("Save").assertIsNotEnabled()
        name.performTextInput("Launch\nin May")
        composeRule.onNodeWithText("Save").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("Launch in May"), done)
        composeRule.onNode(isDialog()).assertDoesNotExist()
    }

    /** A page with a button at its [place], whose menu has [items]. */
    private fun showMenu(place: Alignment, items: Int = 3) {
        isOpen = false
        show {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.align(place)) {
                    TextButton(onClick = { isOpen = true }, modifier = Modifier.size(48.dp)) { Text("…") }
                    MultiMenu(expanded = isOpen, onDismiss = { isOpen = false }) {
                        repeat(items) { MenuItem("Item ${it + 1}", onClick = { done += "item ${it + 1}" }) }
                    }
                }
            }
        }
        composeRule.onNodeWithText("…").performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun aMenu_isAsLargeAsTheWebs_sixDpUnderItsButton() {
        showMenu(Alignment.CenterEnd)
        composeRule.onNodeWithText("Item 1").assertHeightIsEqualTo(36.dp).assertWidthIsEqualTo(182.dp)

        val button = composeRule.onNodeWithText("…").fetchSemanticsNode()
        val first = composeRule.onNodeWithText("Item 1").fetchSemanticsNode()
        with(composeRule.density) {
            val under = (first.positionOnScreen.y - button.positionOnScreen.y - button.size.height).toDp()
            under.assertIsEqualTo(11.dp, "the room over the first item, 5 dp of it in the menu", tolerance = 1.dp)
            val right = (button.positionOnScreen.x + button.size.width - first.positionOnScreen.x - first.size.width).toDp()
            right.assertIsEqualTo(5.dp, "the room at its right, in the menu", tolerance = 1.dp)
        }
    }

    @Test
    fun aMenusButton_standsOnAGround_whileItsMenuIsOpen() {
        show { NoteMenu({ null }, textSize = 16.5f, onTextSize = {}, onDelete = {}, onRestore = null, onDeleteForever = null) }
        val button = composeRule.onNodeWithContentDescription("More options")
        fun besideItsIcon() = button.captureToImage().toPixelMap().let { it[4, it.height / 2] }
        assertNotEquals(LightMultiColors.hover, besideItsIcon())

        button.performClick()
        assertEquals(LightMultiColors.hover, besideItsIcon())

        composeRule.onNodeWithText("Delete note").performClick()
        composeRule.waitForIdle()
        assertNotEquals(LightMultiColors.hover, besideItsIcon())
    }

    @Test
    fun aMenuAtTheBottom_opensOverItsButton() {
        showMenu(Alignment.BottomEnd)
        val button = composeRule.onNodeWithText("…").fetchSemanticsNode()
        val last = composeRule.onNodeWithText("Item 3").fetchSemanticsNode()
        with(composeRule.density) {
            val over = (button.positionOnScreen.y - last.positionOnScreen.y - last.size.height).toDp()
            over.assertIsEqualTo(11.dp, "the room under the last item, 5 dp of it in the menu", tolerance = 1.dp)
        }
    }

    @Test
    fun aMenuThatDoesNotFit_scrolls() {
        showMenu(Alignment.TopEnd, items = 60)
        composeRule.onNodeWithText("Item 60").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(listOf("item 60"), done)
    }

    @Test
    fun aTapBesideAMenu_andBack_closeIt() {
        showMenu(Alignment.CenterEnd)
        // In the room that its shadow has.
        composeRule.onNode(isPopup()).performTouchInput { click(Offset(8f, centerY)) }
        composeRule.onNode(isPopup()).assertDoesNotExist()

        composeRule.onNodeWithText("…").performClick()
        composeRule.pressBackIn(isPopup())
        composeRule.waitForIdle()
        composeRule.onNode(isPopup()).assertDoesNotExist()
        assertEquals(emptyList<String>(), done)
    }

    @Test
    fun buttonsSideBySide_areEquallyTall() {
        show {
            DialogButtonRow {
                MultiButton("Cancel", onClick = {})
                MultiButton("OK", onClick = {}, kind = ButtonKind.PRIMARY)
            }
        }
        for (name in listOf("Cancel", "OK")) composeRule.onNodeWithText(name).assertHeightIsEqualTo(38.dp)
    }

    @Test
    fun theClock_isInTheMiddleOfItsDialog() {
        show { ReminderTimeDialog(LocalTime.of(9, 30), is24Hour = false, onPick = {}, onDismiss = {}) }
        val dialog = composeRule.onNode(card).getUnclippedBoundsInRoot()
        val twelve = composeRule.onNodeWithContentDescription("12 o'clock").getUnclippedBoundsInRoot()
        ((twelve.left + twelve.right) / 2).assertIsEqualTo((dialog.left + dialog.right) / 2, "the middle of the clock")
    }

    @Test
    fun aSwitch_isAsLargeAsTheWebs() {
        show { SwitchTrack(on = true, Modifier.testTag("track")) }
        composeRule.onNodeWithTag("track").assertWidthIsEqualTo(28.dp).assertHeightIsEqualTo(16.dp)
    }

    @Test
    fun aSwitch_isTurnedByATapAnywhereOnItsRow() {
        var isOn by mutableStateOf(false)
        show { SwitchRow(Icons.Outlined.TaskAlt, "Show tasks on the calendar", checked = isOn, onCheckedChange = { isOn = it }) }

        val row = composeRule.onNode(hasText("Show tasks on the calendar") and hasClickAction())
        row.assertIsOff().assertWidthIsAtLeast(200.dp).performClick()
        row.assertIsOn()
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}

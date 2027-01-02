package com.example.multi.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEqualTo
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.center
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.AudioNotePage
import com.example.multi.data.AudioNoteState
import com.example.multi.data.RecordingMode
import com.example.multi.ui.tasks.SheetFrame
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The app's messages (#915) are as large as AI Multi's, stay as long, and go the same ways: by themselves, with their ×, with
 * their action and with a finger. The side-by-side check (#896) compares their colors, letters and shadow, and
 * `MessagePlacesTest` has where they are on the app's pages.
 */
@RunWith(AndroidJUnit4::class)
class MessageHostTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var messages: Messages

    /** What the person pressed, in order. */
    private val pressed = mutableListOf<String>()

    private val done = Message("Task completed", "Buy stamps", action = "Undo")
    private val saved = Message("Event saved")
    private val bank = Message("Moved to Trash", "Call the bank", action = "Undo")

    /** A message. The page that records says what it does in a place of its own. */
    private val card = SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion) and SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss)
    private val close = hasContentDescription("Close message")
    private fun button(text: String) = hasText(text) and hasClickAction()

    /**
     * The messages that can be read, of which [card] is the newest. One that isn't placed is neither drawn nor read. A sheet's
     * handle can be dismissed too, but there's nothing in it.
     */
    private val cards = SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss) and
        SemanticsMatcher.keyIsDefined(SemanticsProperties.IsTraversalGroup) and
        SemanticsMatcher("is placed") { it.layoutInfo.isPlaced }
    private fun cardOf(message: Message) = cards and hasAnyDescendant(hasText(message.text))

    /** A page of this size with the messages at its bottom, over what is [under] them. */
    private fun show(
        width: Dp = 360.dp,
        height: Dp = 600.dp,
        fontScale: Float = 1f,
        vararg said: Message,
        under: @Composable () -> Unit = {},
    ) {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                MultiTheme(darkTheme = false) {
                    messages = rememberMessages()
                    Box(
                        Modifier
                            .requiredSize(width, height)
                            .testTag("page")
                            .tapPutsBack(messages),
                    ) {
                        under()
                        MessageHost(messages, Modifier.align(Alignment.BottomCenter))
                    }
                }
            }
        }
        said.forEach(::say)
        composeRule.waitForIdle()
    }

    private fun say(message: Message) = composeRule.runOnUiThread { messages.say(message) { pressed += "${message.action} ${message.text}" } }

    private fun boundsOf(node: SemanticsMatcher): DpRect = composeRule.onNode(node).getUnclippedBoundsInRoot()

    /** Only [millis] go by, and not what Compose needs to come to rest. */
    private fun pass(millis: Long) {
        composeRule.mainClock.autoAdvance = false
        composeRule.mainClock.advanceTimeBy(millis)
    }

    private fun assertGone() {
        composeRule.onNode(card).assertDoesNotExist()
        assertEquals("What the page still has", 0, composeRule.runOnUiThread { messages.shown.size })
    }

    @Test
    fun aMessage_isAsLargeAsTheWebs() {
        show(said = arrayOf(done))
        val page = boundsOf(hasTestTag("page"))
        val message = boundsOf(card)
        (message.left - page.left).assertIsEqualTo(16.dp, "the room at its left", 1.dp)
        message.width.assertIsEqualTo(328.dp, "its width", 1.dp)
        message.height.assertIsEqualTo(73.7.dp, "its height", 1.dp)
        message.bottom.assertIsEqualTo(page.bottom, "its bottom", 1.dp)

        val undo = boundsOf(button("Undo"))
        undo.height.assertIsEqualTo(24.dp, "the action's height", 1.dp)
        (message.right - undo.right).assertIsEqualTo(17.dp, "the room at the action's right", 1.dp)

        val x = boundsOf(close)
        x.width.assertIsEqualTo(48.dp, "the room that a finger has for the ×", 1.dp)
        ((x.left + x.right) / 2 - message.left).assertIsEqualTo(4.dp, "the middle of the ×, from the message's left", 1.dp)
        ((x.top + x.bottom) / 2 - message.top).assertIsEqualTo(4.dp, "the middle of the ×, from the message's top", 1.dp)
    }

    @Test
    fun aMessageInOneLine_andTheSmallOne_areLower() {
        show(said = arrayOf(Message("Event saved")))
        boundsOf(card).height.assertIsEqualTo(53.5.dp, "the height of one line", 1.dp)
        composeRule.onNode(close).performClick()
        say(Message("Moved to", link = MessageLink("AI page") {}, action = "Undo"))
        composeRule.waitForIdle()
        boundsOf(card).height.assertIsEqualTo(36.dp, "the small one's height", 1.dp)
    }

    @Test
    fun onAWideWindow_aMessageIsAtTheRight() {
        show(width = 700.dp, said = arrayOf(done))
        val message = boundsOf(card)
        message.width.assertIsEqualTo(356.dp, "its width", 1.dp)
        (boundsOf(hasTestTag("page")).right - message.right).assertIsEqualTo(24.dp, "the room at its right", 1.dp)
    }

    /** With Android's largest letters, and words that take more than one line. */
    @Test
    fun withTheLargestText_nothingIsCut() {
        val long = Message("AI Multi signed this phone out. Sign in again to keep syncing.", kind = MessageKind.ERROR, action = "Sign in")
        val small = Message("Moved to", link = MessageLink("AI page") {}, action = "Undo")
        show(width = 320.dp, fontScale = 2f)
        for (message in listOf(done, long, small)) {
            say(message)
            composeRule.waitForIdle()
            assertNothingIsCut(message)
            composeRule.onNode(button(checkNotNull(message.action))).performClick()
            composeRule.waitForIdle()
            assertGone()
        }

        listOf(done, long, small).forEach(::say)
        composeRule.waitForIdle()
        composeRule.onNode(hasText("Moved to")).performClick()
        composeRule.waitForIdle()
        listOf(done, long, small).forEach(::assertNothingIsCut)
        val (oldest, middle, newest) = listOf(done, long, small).map { boundsOf(cardOf(it)) }
        (newest.top - middle.bottom).assertIsEqualTo(14.dp, "the room over the newest one", 1.dp)
        (middle.top - oldest.bottom).assertIsEqualTo(14.dp, "the room over the middle one", 1.dp)
    }

    private fun assertNothingIsCut(message: Message) {
        val around = boundsOf(cardOf(message))
        for (text in listOfNotNull(message.text, message.detail, message.action, message.link?.name)) {
            val inIt = SemanticsMatcher("in the message “${message.text}”") { node ->
                generateSequence(node.parent) { it.parent }.any { cardOf(message).matches(it) }
            }
            val node = composeRule.onNode(hasText(text) and inIt, useUnmergedTree = true)
            val laidOut = mutableListOf<TextLayoutResult>()
            node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(laidOut) }
            // Not hasVisualOverflow: it says so of any words narrower than the room they have.
            assertFalse("“$text” is cut", laidOut.single().let { it.didOverflowHeight || it.isLineEllipsized(it.lineCount - 1) })
            val words = node.getUnclippedBoundsInRoot()
            assertTrue(
                "“$text” at $words leaves the message at $around",
                words.left >= around.left && words.top >= around.top && words.right <= around.right && words.bottom <= around.bottom,
            )
        }
    }

    @Test
    fun aMessage_staysFourSeconds_andThenLeaves() {
        show()
        pass(0)
        say(done)
        pass(3_900)
        composeRule.onNode(card).assertExists()
        pass(500)
        assertGone()
        assertEquals(emptyList<String>(), pressed)
    }

    @Test
    fun aMessageWithMoreToRead_staysLonger() {
        show()
        pass(0)
        say(done.copy(millis = 10_000))
        pass(9_900)
        composeRule.onNode(card).assertExists()
        pass(500)
        assertGone()
    }

    @Test
    fun aFingerOnAMessage_stopsTheTimeOfAllOfThem() {
        show()
        pass(0)
        say(Message("Event saved"))
        say(done)
        pass(2_000)
        composeRule.onNode(card).performTouchInput { down(center) }
        pass(20_000)
        composeRule.onNode(card).assertExists()
        composeRule.onNode(card).performTouchInput { up() }
        pass(1_500)
        composeRule.onNode(hasText("Task completed")).assertExists()
        pass(1_000)
        assertGone()
    }

    /** As on the web, where a page that isn't in front stops its messages' time. */
    @Test
    fun timeStandsStill_whileTheAppIsNotOnTheScreen() {
        val app = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        composeRule.runOnUiThread { app.lifecycle.currentState = Lifecycle.State.RESUMED }
        composeRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides app) {
                MultiTheme(darkTheme = false) {
                    messages = rememberMessages()
                    MessageHost(messages)
                }
            }
        }
        pass(0)
        say(done)
        pass(1_000)
        composeRule.runOnUiThread { app.lifecycle.currentState = Lifecycle.State.CREATED }
        pass(20_000)
        composeRule.onNode(card).assertExists()
        composeRule.runOnUiThread { app.lifecycle.currentState = Lifecycle.State.RESUMED }
        pass(3_500)
        assertGone()
    }

    @Test
    fun itsAction_itsLink_andTheX_closeIt() {
        show(said = arrayOf(done))
        composeRule.onNode(button("Undo")).performClick()
        composeRule.waitForIdle()
        assertGone()

        say(done)
        composeRule.onNode(close).performClick()
        composeRule.waitForIdle()
        assertGone()

        say(Message("Moved to", link = MessageLink("AI page") { pressed += "AI page" }, action = "Undo"))
        composeRule.onNode(button("AI page")).performClick()
        composeRule.waitForIdle()
        assertGone()
        assertEquals(listOf("Undo Task completed", "AI page"), pressed)
    }

    private fun drag(from: TouchInjectionScope.() -> Offset = { center }, x: Dp = 0.dp, y: Dp = 0.dp, millis: Long) {
        composeRule.onNode(card).performTouchInput { swipe(from(), from() + Offset(x.toPx(), y.toPx()), millis) }
        composeRule.waitForIdle()
    }

    @Test
    fun aFinger_takesAMessageAway_downAndToTheRight() {
        show(said = arrayOf(done))
        drag(y = 80.dp, millis = 1_000)
        assertGone()

        say(done)
        composeRule.waitForIdle()
        drag(x = 90.dp, millis = 1_000)
        assertGone()
        assertEquals("None of them was its Undo", emptyList<String>(), pressed)
    }

    @Test
    fun aQuickSwipe_needsToGoLessFar() {
        show(said = arrayOf(done))
        drag(y = 30.dp, millis = 60)
        assertGone()
    }

    @Test
    fun aFingerThatGoesALittle_orTheOtherWay_leavesTheMessageWhereItWas() {
        show(said = arrayOf(done))
        val before = boundsOf(card)
        drag(y = 30.dp, millis = 1_000)
        drag(x = (-150).dp, millis = 1_500)
        drag(y = (-150).dp, millis = 1_500)
        assertEquals(before, boundsOf(card))
    }

    @Test
    fun aFingerThatStartsOnUndo_andMoves_doesNotUndo() {
        show(said = arrayOf(done))
        drag(from = { Offset(width - 40.dp.toPx(), centerY) }, y = 80.dp, millis = 1_000)
        assertGone()
        assertEquals(emptyList<String>(), pressed)
    }

    /** The one in front is all that a person can read and press, by sight and with TalkBack, until they spread them out. */
    @Test
    fun severalMessages_areBehindTheNewest_andComeUpOnceItHasGone() {
        show(said = arrayOf(bank, saved, done))
        composeRule.onNode(card).assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        composeRule.onNode(hasText("Event saved")).assertDoesNotExist()
        composeRule.onNode(hasText("Moved to Trash")).assertDoesNotExist()

        // Without a tap, as when their time is over.
        composeRule.onNode(card).performSemanticsAction(SemanticsActions.Dismiss)
        composeRule.waitForIdle()
        composeRule.onNode(hasText("Event saved")).assertExists()
        composeRule.onNode(hasText("Moved to Trash")).assertDoesNotExist()
        composeRule.onNode(card).performSemanticsAction(SemanticsActions.Dismiss)
        composeRule.waitForIdle()
        composeRule.onNode(button("Undo")).performClick()
        composeRule.waitForIdle()
        assertEquals("The oldest one's own", listOf("Undo Moved to Trash"), pressed)
        assertGone()
    }

    private fun tapOn(message: Message) {
        composeRule.onNode(hasText(message.text)).performClick()
        composeRule.waitForIdle()
    }

    private fun assertReadable(vararg which: Message) {
        composeRule.onAllNodes(cards).assertCountEquals(which.size)
        which.forEach { composeRule.onNode(cardOf(it)).assertExists() }
    }

    @Test
    fun aTapOnSeveral_spreadsThemOut_eachAsTallAsWhatItSays() {
        show(said = arrayOf(bank, saved, done))
        tapOn(done)

        assertReadable(bank, saved, done)
        val page = boundsOf(hasTestTag("page"))
        val (oldest, middle, newest) = listOf(bank, saved, done).map { boundsOf(cardOf(it)) }
        newest.bottom.assertIsEqualTo(page.bottom, "the newest one's bottom", 1.dp)
        (newest.top - middle.bottom).assertIsEqualTo(14.dp, "the room over the newest one", 1.dp)
        (middle.top - oldest.bottom).assertIsEqualTo(14.dp, "the room over the middle one", 1.dp)
        oldest.height.assertIsEqualTo(73.7.dp, "the height of two lines", 1.dp)
        middle.height.assertIsEqualTo(53.5.dp, "the height of one line", 1.dp)
        for (one in listOf(oldest, middle, newest)) {
            (one.left - page.left).assertIsEqualTo(16.dp, "the room at its left", 1.dp)
            one.width.assertIsEqualTo(328.dp, "its width", 1.dp)
        }
    }

    @Test
    fun spreadOut_eachHasItsOwnActionAndX() {
        show(said = arrayOf(bank, saved, done))
        tapOn(done)
        composeRule.onAllNodes(close).assertCountEquals(3)

        composeRule.onNode(button("Undo") and hasAnyAncestor(cardOf(bank))).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("Undo Moved to Trash"), pressed)
        assertReadable(saved, done)

        composeRule.onNode(close and hasAnyAncestor(cardOf(saved))).performClick()
        composeRule.waitForIdle()
        assertReadable(done)
        assertEquals("The × does nothing else", listOf("Undo Moved to Trash"), pressed)
    }

    /** As on the web: the others are there to read, and come down into the room of the one that has gone. */
    @Test
    fun closingTheNewestOne_spreadsTheOthersOut() {
        show(said = arrayOf(bank, saved, done))
        // On the part of the × that is out of the message.
        composeRule.onNode(close).performTouchInput { click(Offset(6.dp.toPx(), 6.dp.toPx())) }
        composeRule.waitForIdle()
        assertReadable(bank, saved)
        boundsOf(cardOf(saved)).bottom.assertIsEqualTo(boundsOf(hasTestTag("page")).bottom, "the bottom of the newest one left", 1.dp)
    }

    @Test
    fun aTapBesideThem_putsThemBack_andStillPressesWhatIsThere() {
        show(said = arrayOf(bank, saved, done)) { Text("Beside", Modifier.clickable { pressed += "Beside" }) }
        tapOn(done)
        assertReadable(bank, saved, done)
        composeRule.onNode(button("Beside")).performClick()
        composeRule.waitForIdle()
        assertReadable(done)
        composeRule.onNode(close).assertExists() // Only its own.
        assertEquals(listOf("Beside"), pressed)
    }

    @Test
    fun scrollingThePage_leavesThemSpreadOut() {
        val page = ScrollState(0)
        show(said = arrayOf(bank, saved, done)) {
            Column(Modifier.fillMaxSize().verticalScroll(page)) { repeat(40) { Text("Line $it", Modifier.height(48.dp)) } }
        }
        tapOn(done)
        composeRule.onNode(hasTestTag("page")).performTouchInput {
            swipe(Offset(centerX, 200.dp.toPx()), Offset(centerX, 80.dp.toPx()), 400)
        }
        composeRule.waitForIdle()
        assertTrue("The page went up", page.value > 0)
        assertReadable(bank, saved, done)
    }

    /** As on the web: a finger that misses one by a little mustn't reach what is under them. */
    @Test
    fun aTapBetweenTwo_isOnThem() {
        show(said = arrayOf(bank, saved, done)) { Box(Modifier.fillMaxSize().clickable { pressed += "the page" }) }
        tapOn(done)
        val between = boundsOf(cardOf(done)).top - boundsOf(hasTestTag("page")).top - 7.dp
        composeRule.onNode(hasTestTag("page")).performTouchInput { click(Offset(centerX, between.toPx())) }
        composeRule.waitForIdle()
        assertReadable(bank, saved, done)
        assertEquals(emptyList<String>(), pressed)
    }

    @Test
    fun aFingerThatMovesOne_orStaysOnIt_doesNotSpreadThemOut() {
        show(said = arrayOf(bank, saved, done))
        drag(y = 20.dp, millis = 1_000)
        assertReadable(done)
        composeRule.onNode(card).performTouchInput { longClick() }
        composeRule.waitForIdle()
        assertReadable(done)
    }

    /** Its button is there, behind the newest one, and a finger has more room for it than it shows. */
    @Test
    fun aTapOnTheEdgeOfAnOlderOne_spreadsThemOut_andDoesNotPressItsButton() {
        show(said = arrayOf(Message("Draft discarded", action = "Undo"), Message("Goal saved", action = "Undo")))
        val page = boundsOf(hasTestTag("page"))
        val undo = boundsOf(button("Undo"))
        val edge = DpOffset((undo.left + undo.right) / 2 - page.left, boundsOf(card).top - page.top - 2.dp)
        composeRule.onNode(hasTestTag("page")).performTouchInput { click(Offset(edge.x.toPx(), edge.y.toPx())) }
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), pressed)
        composeRule.onAllNodes(cards).assertCountEquals(2)
    }

    @Test
    fun whileTheyAreSpreadOut_theirTimeStandsStill() {
        show { Text("Beside", Modifier.clickable {}) }
        pass(0)
        say(bank)
        say(done)
        pass(2_000)
        composeRule.onNode(hasText(done.text)).performTouchInput { click() }
        pass(20_000)
        assertReadable(bank, done)
        composeRule.onNode(button("Beside")).performTouchInput { click() }
        pass(1_500)
        composeRule.onNode(cardOf(done)).assertExists()
        pass(1_000)
        assertGone()
    }

    @Test
    fun oneThatIsLeftAlone_goesAfterItsTime_andTheNextIsInFrontOfIt() {
        show()
        pass(0)
        say(bank)
        say(done)
        pass(500)
        composeRule.onNode(close).performTouchInput { click() }
        pass(1_000)
        assertReadable(bank)
        say(saved)
        pass(1_000)
        assertReadable(saved)
        pass(4_000)
        assertGone()
    }

    /** There's room for three, as on the web. Where the next one would be, a finger reaches the page. */
    @Test
    fun ofFour_theNewestThreeShow_andTheOldestOnceOneHasGone() {
        val goal = Message("Goal saved", action = "Undo")
        show(said = arrayOf(goal, bank, saved, done)) { Box(Modifier.fillMaxSize().clickable { pressed += "the page" }) }
        tapOn(done)
        assertReadable(bank, saved, done)
        composeRule.onNode(close and hasAnyAncestor(cardOf(saved))).performClick()
        composeRule.waitForIdle()
        assertReadable(goal, bank, done)

        say(saved)
        composeRule.waitForIdle()
        assertReadable(bank, done, saved)
        val over = boundsOf(cardOf(bank)).top - boundsOf(hasTestTag("page")).top - 40.dp
        composeRule.onNode(hasTestTag("page")).performTouchInput { click(Offset(centerX, over.toPx())) }
        composeRule.waitForIdle()
        assertEquals(listOf("the page"), pressed)
        assertReadable(saved)
    }

    /** A sheet can be low, and what reaches out of it is cut off. */
    @Test
    fun whereThereIsRoomForTwo_twoShow_andTheThirdOnceOneHasGone() {
        show(height = 200.dp, said = arrayOf(bank, saved, done))
        tapOn(done)
        assertReadable(saved, done)
        composeRule.onNode(close and hasAnyAncestor(cardOf(done))).performClick()
        composeRule.waitForIdle()
        assertReadable(bank, saved)
        assertTrue("The older one is in the page", boundsOf(cardOf(bank)).top >= boundsOf(hasTestTag("page")).top)
    }

    /** A sheet is a window of its own, so it has to put them back by itself. */
    @Test
    fun inASheet_theySpreadOutInsideOfIt_andATapOnTheSheet_putsThemBack() {
        composeRule.setContent {
            messages = rememberMessages()
            MultiTheme {
                SheetFrame(title = "New task", onClose = {}, messages = messages, buttons = { MultiButton("Discard", onClick = {}) }) {
                    Box(Modifier.height(160.dp))
                }
            }
        }
        listOf(bank, saved, done).forEach { say(it.copy(millis = 600_000)) }
        composeRule.waitForIdle()
        val title = hasText("New task") and isHeading()
        tapOn(done)
        assertReadable(saved, done)
        assertTrue("They stay in the sheet", boundsOf(cardOf(saved)).top >= boundsOf(title).top - 20.dp)
        boundsOf(cardOf(done)).bottom.assertIsEqualTo(boundsOf(button("Discard")).top - 37.dp, "the newest one's bottom", 2.dp)

        composeRule.onNode(title).performClick()
        composeRule.waitForIdle()
        assertReadable(done)
    }

    /** It can't tap beside them: what it presses there, it presses without a finger. */
    @Test
    fun talkBack_canReadThemAll_andPutThemBack() {
        show(said = arrayOf(bank, saved, done))
        composeRule.onNode(hasContentDescription("Show the last 3 messages"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        assertReadable(bank, saved, done)
        composeRule.onNode(card).assert(cardOf(done)) // The only one that it says by itself.
        composeRule.onNode(hasContentDescription("Show the last 3 messages")).assertDoesNotExist()

        val words = composeRule.onNode(hasText(bank.text)).assertTextEquals("Moved to Trash", "Call the bank").fetchSemanticsNode()
        val putBack = words.config[SemanticsActions.CustomActions].single()
        assertEquals("Show only the newest message", putBack.label)
        composeRule.runOnUiThread { putBack.action() }
        composeRule.waitForIdle()
        assertReadable(done)
        assertFalse(SemanticsActions.CustomActions in composeRule.onNode(hasText(done.text)).fetchSemanticsNode().config)
    }

    @Test
    fun talkBack_readsAMessageAtOnce_andCanCloseIt() {
        show(said = arrayOf(done))
        composeRule.onNode(hasText("Task completed")).assertTextEquals("Task completed", "Buy stamps")
        composeRule.onNode(card).performSemanticsAction(SemanticsActions.Dismiss)
        composeRule.waitForIdle()
        assertGone()
        assertEquals(emptyList<String>(), pressed)
    }

    /** It says "Undo, button" then. Words that are pressed themselves are only words to it. */
    @Test
    fun talkBack_callsWhatCanBePressedAButton() {
        val moved = Message("Moved to", link = MessageLink("AI page") {}, action = "Put back")
        show(said = arrayOf(done))
        assertIsAButton("Undo")
        say(moved)
        composeRule.waitForIdle()
        assertIsAButton("AI page")
        assertIsAButton("Put back")
    }

    private fun assertIsAButton(words: String) {
        composeRule.onNode(button(words)).assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        composeRule.onNode(button(words), useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun aMessageOverABox_takesNoRoomFromThePage() {
        composeRule.setContent {
            MultiTheme(darkTheme = false) {
                messages = rememberMessages()
                Column(Modifier.size(360.dp, 600.dp)) {
                    Box(Modifier.weight(1f).fillMaxWidth().testTag("chat"))
                    FloatingMessages(messages)
                    Text("The box", Modifier.testTag("box"))
                }
            }
        }
        val before = boundsOf(hasTestTag("chat"))
        say(done)
        composeRule.waitForIdle()
        assertEquals(before, boundsOf(hasTestTag("chat")))
        (boundsOf(hasTestTag("box")).top - boundsOf(card).bottom).assertIsEqualTo(24.dp, "the room over the box", 1.dp)
    }

    /** On the web too, a message never lies over the button that stops a recording. */
    @Test
    fun aMessageWhileAVoiceNoteRecords_isOverItsButtons() {
        composeRule.setContent {
            MultiTheme(darkTheme = false) {
                messages = rememberMessages()
                Recording { FloatingMessages(messages) }
            }
        }
        say(done)
        composeRule.waitForIdle()
        val stop = boundsOf(button("Stop and save"))
        val message = boundsOf(card)
        assertTrue("$message is over $stop", message.bottom <= stop.top - 24.dp && message.bottom >= stop.top - 60.dp)
    }

    @Composable
    private fun Recording(aboveButtons: @Composable () -> Unit) = Box(Modifier.fillMaxSize()) {
        AudioNotePage(
            state = AudioNoteState.Recording(mode = RecordingMode.AUDIO_AND_TEXT, runningSince = 0),
            elapsed = 24_000,
            level = remember { mutableFloatStateOf(1f) },
            mode = RecordingMode.AUDIO_AND_TEXT,
            modes = listOf(RecordingMode.AUDIO_AND_TEXT),
            before = "",
            onChoose = {}, onRecord = {}, onPause = {}, onResume = {}, onStop = {}, onDiscard = {},
            aboveButtons = aboveButtons,
        )
    }
}

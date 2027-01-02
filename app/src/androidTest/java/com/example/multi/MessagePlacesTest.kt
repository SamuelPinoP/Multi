package com.example.multi

import android.Manifest
import android.graphics.Insets
import android.os.Build
import android.view.View
import android.view.WindowInsets
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.AccessibilityManager
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.example.multi.data.EventDatabase
import com.example.multi.data.RoomEventsRepository
import com.example.multi.data.RoomNotesRepository
import com.example.multi.data.RoomTasksRepository
import com.example.multi.data.RoomWeeklyGoalsRepository
import com.example.multi.data.SharedDraftStore
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.aibar.AiBarPlace
import com.example.multi.ui.aibar.AiBarPreferences
import com.example.multi.ui.navigation.FirstScreen
import com.example.multi.ui.navigation.MultiApp
import com.example.multi.ui.navigation.Screen
import com.example.multi.util.LastVisitedPreferences
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * Where the app's messages are (#915): over whatever a page has at its bottom, as on AI Multi, so that none covers the tabs,
 * the AI bar, the keyboard or the box that the person types in; and they go along to the next page, with their Undo.
 */
@RunWith(AndroidJUnit4::class)
class MessagePlacesTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var database: EventDatabase
    private lateinit var tasks: RoomTasksRepository
    private val links = MutableSharedFlow<Screen>(extraBufferCapacity = 1)

    /** Where the phone has the bar, which the test puts back. */
    private val placeBefore = AiBarPreferences.place(context)

    private val message = SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion) and hasAnyDescendant(hasText("Task completed"))
    private val undo = hasText("Undo") and hasClickAction()
    private val isTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
    private val homeTab = hasText("Home") and isTab
    private val aiBar = hasContentDescription("Ask AI Multi") and hasClickAction() and !hasSetTextAction()
    private val chatBox = hasContentDescription("Ask AI Multi") and hasSetTextAction()

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context)
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        tasks = RoomTasksRepository(database, ServiceLocator.provideAttachedFiles(context))
        ServiceLocator.setTasksRepository(tasks)
        ServiceLocator.setNotesRepository(RoomNotesRepository(database, ServiceLocator.provideAttachedFiles(context)))
        ServiceLocator.setEventsRepository(RoomEventsRepository(database))
        ServiceLocator.setWeeklyGoalsRepository(RoomWeeklyGoalsRepository(database))
        context.getSharedPreferences(DRAFTS_FILE, 0).edit().clear().commit()
        ServiceLocator.setDraftStore(SharedDraftStore(context, DRAFTS_FILE))
        ServiceLocator.setAssistant(QuietAssistant())
        runBlocking { tasks.insert(Task(title = "Buy stamps", dueDate = LocalDate.now())) }
    }

    @After
    fun tearDown() {
        ServiceLocator.setTasksRepository(null)
        ServiceLocator.setNotesRepository(null)
        ServiceLocator.setEventsRepository(null)
        ServiceLocator.setWeeklyGoalsRepository(null)
        ServiceLocator.setDraftStore(null)
        ServiceLocator.setAssistant(null)
        AiBarPreferences.setPlace(context, placeBefore)
        LastVisitedPreferences.forget(context) // So the next test's app opens on the home screen.
    }

    /** As for a person who set Android to give them more time: the message waits for however long a busy phone takes. */
    private object NoHurry : AccessibilityManager {
        override fun calculateRecommendedTimeoutMillis(
            originalTimeoutMillis: Long,
            containsIcons: Boolean,
            containsText: Boolean,
            containsControls: Boolean,
        ) = Long.MAX_VALUE
    }

    /** Opens the app on Home, with the AI bar at its [place], and checks off a task there, which says so. */
    private fun checkOffATask(place: AiBarPlace = AiBarPlace.BAR, around: @Composable (@Composable () -> Unit) -> Unit = { it() }) {
        AiBarPreferences.setPlace(context, place)
        composeRule.setContent {
            around {
                CompositionLocalProvider(LocalAccessibilityManager provides NoHurry) {
                    MultiApp(FirstScreen(Screen.Home), links = links, onNotNow = {})
                }
            }
        }
        val ring = hasContentDescription("Mark done")
        waitFor(ring)
        composeRule.onNode(ring).performClick()
        waitFor(message)
        composeRule.waitForIdle()
    }

    /** As a link does, which Android hands over on the main thread. */
    private fun open(screen: Screen) = composeRule.runOnUiThread { assertTrue(links.tryEmit(screen)) }

    private fun waitFor(node: SemanticsMatcher) =
        composeRule.waitUntil(TIMEOUT_MS) { composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty() }

    private fun boundsOf(node: SemanticsMatcher): Rect = composeRule.onNode(node).fetchSemanticsNode().boundsInRoot

    private fun pixels(size: Dp): Float = with(composeRule.density) { size.toPx() }

    private fun assertOver(expected: Dp, top: Float, what: String) =
        assertEquals("The room between the message and $what", pixels(expected), top - boundsOf(message).bottom, pixels(1.dp))

    /** The line over the tabs, which the message's distance counts from. */
    private val tabsTop: Float get() = boundsOf(homeTab).top - pixels(1.dp)

    @Test
    fun aMessage_isAsFarOverTheAiBarAsOnTheWeb() {
        checkOffATask()
        assertOver(23.dp, boundsOf(aiBar).top, "the AI bar")
        assertOver(87.dp, tabsTop, "the tabs")
    }

    @Test
    fun withTheBarAsAButton_itIsInTheSamePlace() {
        checkOffATask(AiBarPlace.BUTTON)
        assertOver(87.dp, tabsTop, "the tabs")
    }

    @Test
    fun withoutTheBar_itIsOverTheTabs() {
        checkOffATask(AiBarPlace.HIDDEN)
        assertOver(24.dp, tabsTop, "the tabs")
    }

    /** It used to stay behind the keyboard. The test's own one is as high as it says, and the phone's stays away. */
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.R) // Android 11 is the first that tells a page about the keyboard apart.
    @Test
    fun whileAPageHasTheKeyboard_itIsOverTheKeyboard() {
        checkOffATask { app -> WithoutTheKeyboard { app() } }
        composeRule.onNode(home).performClick()
        composeRule.onNode(home).assertIsFocused()
        val page = (composeRule.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        for (height in listOf(320.dp, 250.dp)) {
            page.tellOfAKeyboard(height)
            assertOver(24.dp, page.height - pixels(height), "a keyboard of $height")
        }
        page.tellOfAKeyboard(0.dp)
        assertOver(87.dp, tabsTop, "the tabs")
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun View.tellOfAKeyboard(height: Dp) {
        val insets = WindowInsets.Builder()
            .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, pixels(24.dp).toInt(), 0, 0))
            .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, pixels(24.dp).toInt()))
            .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, pixels(height).toInt()))
            .setVisible(WindowInsets.Type.ime(), height > 0.dp)
            .build()
        composeRule.runOnIdle { dispatchApplyWindowInsets(insets) }
        composeRule.waitForIdle()
    }

    @Test
    fun aMessage_goesAlongToTheNextPage_overWhatThatOneHas_andUndoesItFromThere() {
        checkOffATask()
        open(Screen.NewNote())
        val files = hasContentDescription("Add files")
        waitFor(files)
        composeRule.waitForIdle()
        assertOver(24.dp, boundsOf(files).center.y - pixels(26.5.dp), "a note's tools")

        open(Screen.Assistant)
        waitFor(chatBox)
        composeRule.waitForIdle()
        val under = boundsOf(chatBox).top - boundsOf(message).bottom
        assertTrue("$under px over the chat's box", under >= pixels(24.dp) && under < pixels(60.dp))

        composeRule.onNode(undo).performClick()
        composeRule.waitUntil(TIMEOUT_MS) { runBlocking { tasks.observeTasks().first() }.none { it.isDone } }
        composeRule.onNode(message).assertDoesNotExist()
    }

    /** A message that can be read: only the newest one, until a tap spreads them out (#1017). */
    private val readable = SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss) and hasAnyDescendant(hasContentDescription("Close message"))

    private fun assertReadable(count: Int) {
        composeRule.waitForIdle()
        composeRule.onAllNodes(readable).assertCountEquals(count)
    }

    /** On a page, in a sheet and on the next page alike. A tap on a tab both opens its page and puts them back. */
    @Test
    fun severalMessages_spreadOutOnATap_andGoBackOnATapBesideThem_whereverTheyAre() {
        checkOffATask()
        val stamps = runBlocking { tasks.observeTasks().first() }.single { it.isDone }
        runBlocking { tasks.insert(Task(title = "Call the bank", dueDate = LocalDate.now())) }
        val ring = hasContentDescription("Mark done")
        waitFor(ring)
        composeRule.onNode(ring).performClick()
        waitFor(hasContentDescription("Show the last 2 messages"))
        val newest = hasText("Call the bank") and hasAnyAncestor(readable)

        composeRule.onNode(newest).performClick()
        assertReadable(2)
        assertOver(23.dp, boundsOf(aiBar).top, "the AI bar")
        composeRule.onNode(hasText("Tasks") and isTab).performClick()
        waitFor(hasText("Tasks") and isTab and isSelected())
        assertReadable(1)

        // The sheet has them over its buttons.
        composeRule.onNode(hasContentDescription("New task") and hasClickAction() and hasAnySibling(homeTab)).performClick()
        waitFor(hasText("Create task"))
        waitFor(newest)
        composeRule.onNode(newest).performClick()
        assertReadable(2)
        composeRule.onNode(hasText("New task") and isHeading()).performTouchInput { click() }
        assertReadable(1)

        // Without a tap, as with the back gesture or TalkBack.
        composeRule.onNode(newest).performClick()
        assertReadable(2)
        composeRule.onNode(hasContentDescription("Close")).performSemanticsAction(SemanticsActions.OnClick)
        waitFor(homeTab)
        composeRule.onNode(hasText("Calendar") and isTab).performSemanticsAction(SemanticsActions.OnClick)
        waitFor(hasText("Calendar") and isTab and isSelected())
        assertReadable(1)

        composeRule.onNode(newest).performClick()
        assertReadable(2)
        composeRule.onNode(undo and hasAnyAncestor(readable and hasAnyDescendant(hasText("Buy stamps")))).performClick()
        composeRule.waitUntil(TIMEOUT_MS) { runBlocking { tasks.observeTasks().first() }.filter { !it.isDone }.map { it.id } == listOf(stamps.id) }
        assertReadable(1)
    }

    private companion object {
        const val DRAFTS_FILE = "message-places-test"
    }
}

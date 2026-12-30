package com.example.multi

import android.Manifest
import android.graphics.Insets
import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import android.view.animation.LinearInterpolator
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.example.multi.data.EventDatabase
import com.example.multi.data.RoomEventsRepository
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
import kotlinx.coroutines.flow.emptyFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A page's keyboard comes up over the tabs and the AI bar and uncovers them as it goes, as in a phone's browser (#1005).
 * They used to come back only once it had gone, and the page's box fell to the bottom of the screen and jumped up again.
 *
 * The tests keep the phone's own keyboard out and play its way themselves, as Android tells a page about it, so that
 * they can look at each step.
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R) // Android 11 is the first that tells a page about each step.
class TabsBehindTheKeyboardTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var database: EventDatabase

    /** Where the phone has the bar, which the test puts back. */
    private val placeBefore = AiBarPreferences.place(context)

    private val homeTab = hasText("Home") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
    private val plus = hasContentDescription("New task") and hasClickAction()
    private val aiBar = hasContentDescription("Ask AI Multi") and hasClickAction() and !hasSetTextAction()
    private val chatBox = hasContentDescription("Ask AI Multi") and hasSetTextAction()

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context)
        AiBarPreferences.setPlace(context, AiBarPlace.BAR)
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        ServiceLocator.setTasksRepository(RoomTasksRepository(database, ServiceLocator.provideAttachedFiles(context)))
        ServiceLocator.setEventsRepository(RoomEventsRepository(database))
        ServiceLocator.setWeeklyGoalsRepository(RoomWeeklyGoalsRepository(database))
        context.getSharedPreferences(DRAFTS_FILE, 0).edit().clear().commit()
        ServiceLocator.setDraftStore(SharedDraftStore(context, DRAFTS_FILE))
        ServiceLocator.setAssistant(QuietAssistant())
    }

    @After
    fun tearDown() {
        ServiceLocator.setTasksRepository(null)
        ServiceLocator.setEventsRepository(null)
        ServiceLocator.setWeeklyGoalsRepository(null)
        ServiceLocator.setDraftStore(null)
        ServiceLocator.setAssistant(null)
        AiBarPreferences.setPlace(context, placeBefore)
        LastVisitedPreferences.forget(context) // So the next test's app opens on the home screen.
    }

    /** What a page has at its bottom, each from its top to its end on the screen, or null for what isn't there. */
    private data class Bottom(val field: IntRange?, val aiBar: IntRange?, val tab: IntRange?, val plus: IntRange?)

    private fun bottom(field: SemanticsMatcher) = Bottom(placeOf(field), placeOf(aiBar), placeOf(homeTab), placeOf(plus))

    private fun placeOf(node: SemanticsMatcher): IntRange? =
        composeRule.onAllNodes(node).fetchSemanticsNodes().singleOrNull()?.boundsInRoot?.let { it.top.toInt()..it.bottom.toInt() }

    /** Opens the app on [screen], puts the cursor in its [field], and returns what is at the bottom without a keyboard. */
    private fun openOn(screen: Screen, field: SemanticsMatcher): Bottom {
        composeRule.setContent { WithoutTheKeyboard { MultiApp(FirstScreen(screen), links = emptyFlow(), onNotNow = {}) } }
        composeRule.waitUntil(TIMEOUT_MS) { placeOf(field) != null && placeOf(homeTab) != null }
        tellThePage { dispatchApplyWindowInsets(withKeyboard(0.dp)) }
        composeRule.onNode(field).performClick()
        composeRule.onNode(field).assertIsFocused()
        return bottom(field)
    }

    private fun pixels(size: Dp): Int = with(composeRule.density) { size.roundToPx() }

    private val page: View get() = (composeRule.onRoot().fetchSemanticsNode().root as ViewRootForTest).view

    private fun tellThePage(what: View.() -> Unit) {
        val page = page
        composeRule.runOnIdle { page.what() }
        composeRule.waitForIdle()
    }

    /** Where Android's bars are, and a keyboard that takes [height] of the screen, the bar under it included. */
    private fun withKeyboard(height: Dp): WindowInsets = WindowInsets.Builder()
        .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, pixels(24.dp), 0, 0))
        .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, pixels(24.dp)))
        .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, pixels(height)))
        .setVisible(WindowInsets.Type.ime(), height > 0.dp)
        .build()

    /** The keyboard goes by [heights]. The page first hears where it goes, and then of each step, after which [look] looks. */
    private fun moveKeyboard(heights: List<Dp>, look: (Dp) -> Unit) {
        val way = WindowInsetsAnimation(WindowInsets.Type.ime(), LinearInterpolator(), 285)
        val farthest = Insets.of(0, 0, 0, pixels(heights.max()))
        tellThePage {
            dispatchWindowInsetsAnimationPrepare(way)
            dispatchApplyWindowInsets(withKeyboard(heights.last()))
            dispatchWindowInsetsAnimationStart(way, WindowInsetsAnimation.Bounds(Insets.NONE, farthest))
        }
        heights.dropLast(1).forEach { height ->
            tellThePage { dispatchWindowInsetsAnimationProgress(withKeyboard(height), listOf(way)) }
            look(height)
        }
        tellThePage {
            dispatchWindowInsetsAnimationProgress(withKeyboard(heights.last()), listOf(way))
            dispatchWindowInsetsAnimationEnd(way)
        }
    }

    /** How much higher than the tabs a keyboard of [height] is, or how much lower, as a negative number. */
    private fun overTheTabs(height: Dp, still: Bottom): Int {
        val tabs = checkNotNull(still.tab).first - pixels(1.dp) // The line over them.
        return pixels(height) - (page.height - tabs)
    }

    private fun IntRange?.up(by: Int): IntRange? = this?.let { first - by..last - by }

    @Test
    fun theTabs_stayWhereTheyAre_andTheChatsBoxStopsAboveThem_asTheKeyboardComesAndGoes() {
        val still = openOn(Screen.Assistant, chatBox)
        val lookAt = { height: Dp ->
            val up = overTheTabs(height, still).coerceAtLeast(0)
            assertEquals("With $height of the keyboard", still.copy(field = still.field.up(up)), bottom(chatBox))
        }

        moveKeyboard(TO_THE_TOP, lookAt)
        val onIt = still.field.up(overTheTabs(TO_THE_TOP.last(), still))
        assertEquals("What it covers isn't there for TalkBack", Bottom(onIt, aiBar = null, tab = null, plus = null), bottom(chatBox))

        moveKeyboard(TO_THE_TOP.reversed(), lookAt)
        assertEquals("Without it", still, bottom(chatBox))
    }

    @Test
    fun theAiBar_staysWhereItIsToo() {
        val still = openOn(Screen.Home, home)
        val lookAt = { height: Dp -> assertEquals("With $height of the keyboard", still, bottom(home)) }

        moveKeyboard(TO_THE_TOP, lookAt)
        assertEquals("What it covers isn't there for TalkBack", Bottom(still.field, aiBar = null, tab = null, plus = null), bottom(home))

        moveKeyboard(TO_THE_TOP.reversed(), lookAt)
        assertEquals("Without it", still, bottom(home))
    }

    /** Such as the strip that a phone shows while a keyboard is plugged in. */
    @Test
    fun aKeyboardThatIsLowerThanTheTabs_hasNoHalfOfThemOverIt() {
        val still = openOn(Screen.Assistant, chatBox)

        moveKeyboard(TO_THE_TABS) { assertEquals("With $it of the keyboard", still, bottom(chatBox)) }
        val onIt = still.field.up(overTheTabs(TO_THE_TABS.last(), still))
        assertEquals("Only the box is over it", Bottom(onIt, aiBar = null, tab = null, plus = null), bottom(chatBox))

        moveKeyboard(TO_THE_TABS.reversed()) { assertEquals("With $it of the keyboard", still, bottom(chatBox)) }
    }

    private companion object {
        const val DRAFTS_FILE = "tabs-behind-the-keyboard-test"

        /** Under the tabs, in the middle of them and of the AI bar, and over it. */
        val TO_THE_TOP = listOf(0.dp, 20.dp, 60.dp, 120.dp, 200.dp, 320.dp)

        val TO_THE_TABS = listOf(0.dp, 20.dp, 40.dp, 60.dp)
    }
}

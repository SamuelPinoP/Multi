package com.example.multi

import android.Manifest
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.example.multi.data.EventDatabase
import com.example.multi.data.PrivateAudioFiles
import com.example.multi.data.RoomEventsRepository
import com.example.multi.data.RoomNotesRepository
import com.example.multi.data.RoomTasksRepository
import com.example.multi.data.RoomWeeklyGoalsRepository
import com.example.multi.data.SharedDraftStore
import com.example.multi.data.SharedWeeklyGoalsPreferences
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.goals.dayDescription
import com.example.multi.util.LastVisitedPreferences
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

/**
 * Weekly Goals (#763) from the menu to what's behind it: a goal and a mindset
 * from a new one to a deleted one, the week's celebration, a week that has
 * ended in Past weeks, and the goals calendar. Everything is kept in memory
 * and in the test's own files, not among the phone's.
 */
@RunWith(AndroidJUnit4::class)
class WeeklyGoalsTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var database: EventDatabase
    private lateinit var goals: RoomWeeklyGoalsRepository
    private val today = LocalDate.now()

    /** Where the mindsets, the goals' descriptions and the cards' order are kept: files of the test's own. */
    private val testFiles = object : ContextWrapper(context) {
        val names = mutableSetOf<String>()

        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            names += "$name-test"
            return super.getSharedPreferences("$name-test", mode)
        }
    }

    private val noGoals = hasText("No goals yet")
    private val nameBox = hasContentDescription("Name") and hasSetTextAction()
    private val mindsetBox = hasContentDescription("Mindset") and hasSetTextAction()

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context)
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        val recordings = PrivateAudioFiles(File(context.cacheDir, "weekly-goals-test"))
        ServiceLocator.setNotesRepository(RoomNotesRepository(database, recordings))
        ServiceLocator.setAudioFiles(recordings)
        ServiceLocator.setAudioRecorder(null) // Makes the app's recorder again, with this folder.
        ServiceLocator.setEventsRepository(RoomEventsRepository(database))
        ServiceLocator.setTasksRepository(RoomTasksRepository(database))
        goals = RoomWeeklyGoalsRepository(database)
        ServiceLocator.setWeeklyGoalsRepository(goals)
        ServiceLocator.setWeeklyGoalsPreferences(SharedWeeklyGoalsPreferences(testFiles))
        ServiceLocator.setDraftStore(SharedDraftStore(testFiles, "drafts"))
    }

    @After
    fun tearDown() {
        instrumentation.runOnMainSync {
            val monitor = ActivityLifecycleMonitorRegistry.getInstance()
            Stage.entries.flatMap { monitor.getActivitiesInStage(it) }.forEach { it.finish() }
        }
        ServiceLocator.setNotesRepository(null)
        ServiceLocator.setAudioFiles(null)
        ServiceLocator.setAudioRecorder(null)
        ServiceLocator.setEventsRepository(null)
        ServiceLocator.setTasksRepository(null)
        ServiceLocator.setWeeklyGoalsRepository(null)
        ServiceLocator.setWeeklyGoalsPreferences(null)
        ServiceLocator.setDraftStore(null)
        testFiles.names.forEach { context.deleteSharedPreferences(it) }
        LastVisitedPreferences.forget(context) // So the next test's app opens on the home screen.
        database.close()
    }

    private fun waitFor(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) {
        try {
            composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty()
        } catch (e: IllegalStateException) {
            false // The activity hasn't drawn yet.
        }
    }

    private fun waitUntilGone(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) {
        composeRule.onAllNodes(node).fetchSemanticsNodes().isEmpty()
    }

    /** Opens the app, and Weekly Goals from its menu, once the page shows [what]. */
    private fun openWeeklyGoals(what: SemanticsMatcher = noGoals) {
        ActivityScenario.launch(MainActivity::class.java)
        waitFor(hasText("Good ", substring = true))
        composeRule.onNodeWithContentDescription("Open the menu").performClick()
        val item = hasText("Weekly Goals") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)
        waitFor(item)
        composeRule.onNode(item).performClick()
        waitFor(what)
    }

    private fun insert(name: String, target: Int, days: String = DEFAULT_DAY_STATES, weekNumber: Int = currentWeek()) {
        runBlocking { goals.insert(WeeklyGoal(header = name, frequency = target, weekNumber = weekNumber, dayStates = days)) }
    }

    /** The card of the goal [name], with [daysDone] on it as TalkBack reads them. */
    private fun card(name: String, daysDone: String) = hasText(name) and hasContentDescription("$daysDone days done") and hasClickAction()

    private fun tap(button: String) = composeRule.onNode(hasText(button) and hasClickAction()).performClick()

    /** Presses the button that TalkBack calls [name], which fails when TalkBack couldn't press it. */
    private fun tapIcon(name: String) = composeRule.onNode(hasContentDescription(name) and hasClickAction()).performClick()

    /** Taps a goal's name, which is where a person taps its card: the middle of the card is a day. */
    private fun tapName(name: String) = composeRule.onNodeWithText(name, useUnmergedTree = true).performClick()

    private fun pressBack() {
        composeRule.waitForIdle()
        instrumentation.runOnMainSync {
            val resumed = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).single()
            (resumed as MainActivity).onBackPressedDispatcher.onBackPressed()
        }
    }

    // ---- Goals.

    @Test
    fun aNewGoal_isOnThePage_whereTodayIsCheckedOff_orMissed() {
        openWeeklyGoals()
        tapIcon("New goal")
        waitFor(nameBox)
        composeRule.onNode(nameBox).performTextInput("Run")
        composeRule.onNode(hasContentDescription("Description") and hasSetTextAction()).performTextInput("To sleep better.")
        tapIcon("Twice a week")
        composeRule.onNode(hasContentDescription("Twice a week") and hasClickAction()).assertIsSelected()
        tap("Create goal")

        waitFor(card("Run", daysDone = "0 of 2") and hasText("To sleep better."))
        tapIcon("Mark today done")
        waitFor(card("Run", daysDone = "1 of 2"))
        val todayDone = hasContentDescription(dayDescription(today, 'C', today))
        waitFor(todayDone)
        waitUntilGone(hasContentDescription("Mark today done"))

        composeRule.onNode(todayDone).performClick()
        waitFor(hasText("Missed"))
        tap("Missed")
        waitFor(card("Run", daysDone = "0 of 2"))
        waitFor(hasContentDescription(dayDescription(today, 'M', today)))
    }

    @Test
    fun aGoalsNewName_isSaved_andDeletingItAsksFirst() {
        insert("Run", target = 3)
        openWeeklyGoals(card("Run", daysDone = "0 of 3"))
        tapName("Run")
        waitFor(nameBox and hasText("Run"))
        composeRule.onNode(nameBox).performTextReplacement("Swim")
        tap("Save")
        waitUntilGone(nameBox)
        waitFor(card("Swim", daysDone = "0 of 3"))

        tapName("Swim")
        waitFor(nameBox and hasText("Swim"))
        tapIcon("Delete goal")
        waitFor(hasText("Delete “Swim”?"))
        tap("Cancel")
        waitUntilGone(hasText("Delete “Swim”?"))
        tapIcon("Delete goal")
        waitFor(hasText("Delete “Swim”?"))
        tap("Delete goal")

        waitFor(noGoals)
        waitUntilGone(nameBox)
    }

    @Test
    fun theLastGoalDone_celebratesTheWeekOnce_andLeadsToPastWeeks() {
        insert("Run", target = 1)
        openWeeklyGoals(card("Run", daysDone = "0 of 1"))
        tapIcon("Mark today done")

        waitFor(hasText("Week Completed!"))
        composeRule.onNode(hasText("Past weeks") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        waitFor(hasText("No past weeks yet"))
        pressBack()
        waitFor(card("Run", daysDone = "1 of 1"))
        composeRule.onNodeWithText("Week Completed!").assertDoesNotExist()
    }

    @Test
    fun aWeekThatEnded_isInPastWeeks_whereItCanBeDeleted_andTheGoalStartsOver() {
        val lastWeek = startOfWeek(today).minusDays(7)
        insert("Run", target = 3, days = "CCM----", weekNumber = weekNumber(lastWeek))
        openWeeklyGoals(card("Run", daysDone = "0 of 3"))
        tap("Past weeks")

        val ended = hasText("Run") and hasContentDescription("2 of 3 days done") and hasContentDescription("Tuesday, missed")
        waitFor(ended)
        tapIcon("Delete")
        waitFor(hasText("Delete “Run” from this week?"))
        tap("Delete")
        waitFor(hasText("No past weeks yet"))

        pressBack()
        waitFor(card("Run", daysDone = "0 of 3"))
    }

    // ---- What else is on the page.

    @Test
    fun aMindset_isAdded_hidden_changed_andDeleted() {
        openWeeklyGoals()
        tapIcon("More options")
        waitFor(hasText("Add a mindset"))
        tap("Add a mindset")
        waitFor(mindsetBox)
        composeRule.onNode(mindsetBox).performTextInput("Be kind")
        tap("Save")
        waitUntilGone(mindsetBox)
        waitFor(hasText("Be kind"))

        tap("Be kind")
        waitFor(hasText("Tap to view"))
        composeRule.onNodeWithText("Be kind").assertDoesNotExist()
        tapIcon("Edit mindset")
        waitFor(mindsetBox and hasText("Be kind"))
        composeRule.onNode(mindsetBox).performTextReplacement("Be patient")
        tap("Save")
        waitUntilGone(mindsetBox)

        tapIcon("Edit mindset")
        waitFor(mindsetBox and hasText("Be patient"))
        tapIcon("Delete mindset")
        waitFor(hasText("Delete this mindset?"))
        tap("Delete mindset")
        waitUntilGone(mindsetBox)
        waitUntilGone(hasContentDescription("Edit mindset"))
    }

    @Test
    fun theGoalsCalendar_opensFromTheOptions_andBackComesToWeeklyGoals() {
        openWeeklyGoals()
        tapIcon("More options")
        waitFor(hasText("Goals calendar"))
        tap("Goals calendar")

        waitFor(hasText("No goals done on this day"))
        val view = hasText("Goals") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        composeRule.onNode(view).assertIsSelected()
        pressBack()
        waitFor(noGoals)
    }
}

package com.example.multi

import android.Manifest
import android.os.Build
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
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
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.navigation.Screen
import com.example.multi.util.LastCalendarPreferences
import com.example.multi.util.LastVisitedPreferences
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/**
 * Both calendars open and turn to the next month with a swipe. The calendar library is made for one version of
 * Compose: on Compose 1.7, the one for Compose 1.6 crashed the app as soon as a calendar opened (#819).
 * Events and goals are kept in memory, not in the phone's database.
 */
@RunWith(AndroidJUnit4::class)
class CalendarTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var database: EventDatabase

    /** The month itself, the only part of a calendar's screen that scrolls sideways. */
    private val month = SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)

    /** Home's greeting: "Good morning", "Good afternoon" or "Good evening". */
    private val home = hasText("Good ", substring = true)

    /** The Calendar tab at the bottom of the screen. */
    private val calendarTab = hasText("Calendar") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context)
        LastCalendarPreferences.setLastCalendar(context, Screen.CalendarMenu) // So the Calendar tab opens its page.
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        val recordings = PrivateAudioFiles(File(context.cacheDir, "calendar-test"))
        ServiceLocator.setNotesRepository(RoomNotesRepository(database, recordings))
        ServiceLocator.setAudioFiles(recordings)
        ServiceLocator.setAudioRecorder(null) // Makes the app's recorder again, with this folder.
        ServiceLocator.setEventsRepository(RoomEventsRepository(database))
        ServiceLocator.setWeeklyGoalsRepository(RoomWeeklyGoalsRepository(database))
        ServiceLocator.setTasksRepository(RoomTasksRepository(database))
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
        ServiceLocator.setWeeklyGoalsRepository(null)
        ServiceLocator.setTasksRepository(null)
        LastVisitedPreferences.forget(context) // So the next test's app opens on the home screen.
        database.close()
    }

    @Test
    fun theEventsCalendar_opens_andASwipeTurnsItToTheNextMonth() = swipeThrough("Events in Calendar")

    @Test
    fun theGoalsCalendar_opens_andASwipeTurnsItToTheNextMonth() = swipeThrough("Weekly Goals View")

    /** Opens a calendar from the Calendar page, as a person does, and swipes it once. */
    private fun swipeThrough(calendar: String) {
        val thisMonth = YearMonth.now()
        ActivityScenario.launch(MainActivity::class.java)
        waitFor(home)
        composeRule.onNode(calendarTab).performClick()
        waitFor(hasText(calendar) and hasClickAction())
        composeRule.onNode(hasText(calendar) and hasClickAction()).performClick()
        waitFor(hasText(title(thisMonth)))

        composeRule.onNode(month).performTouchInput { swipeLeft() }

        waitFor(hasText(title(thisMonth.plusMonths(1))))
    }

    /** The month as the calendar's title shows it. */
    private fun title(month: YearMonth) = "${month.month.getDisplayName(TextStyle.FULL, Locale.getDefault())} ${month.year}"

    private fun waitFor(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) {
        try {
            composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty()
        } catch (e: IllegalStateException) {
            false // One activity has closed and the next hasn't drawn yet.
        }
    }
}

package com.example.multi

import android.Manifest
import android.os.Build
import android.text.format.DateFormat
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.example.multi.data.EventDatabase
import com.example.multi.data.EventReminders
import com.example.multi.data.PrivateAudioFiles
import com.example.multi.data.RoomEventsRepository
import com.example.multi.data.RoomNotesRepository
import com.example.multi.data.RoomTasksRepository
import com.example.multi.data.RoomWeeklyGoalsRepository
import com.example.multi.data.SharedDraftStore
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.calendar.CalendarPreferences
import com.example.multi.ui.calendar.CalendarView
import com.example.multi.ui.calendar.dayDescription
import com.example.multi.ui.calendar.dayTitle
import com.example.multi.ui.home.QUICK_ADD_LABEL
import com.example.multi.ui.navigation.Screen
import com.example.multi.util.LastCalendarPreferences
import com.example.multi.util.LastVisitedPreferences
import com.example.multi.util.formatTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The Calendar tab (#761): its three views and how they turn, what TalkBack reads for a day, an event and a task, the
 * event sheet from a new event to the trash, and a reminder's way to its day. The calendar library is made for one
 * version of Compose: on Compose 1.7, the one for Compose 1.6 crashed the app as soon as a calendar opened (#819).
 * Everything is kept in memory and in the test's own files, not among the phone's, and no alarm is set.
 */
@RunWith(AndroidJUnit4::class)
class CalendarTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var database: EventDatabase
    private lateinit var events: RoomEventsRepository
    private lateinit var tasks: RoomTasksRepository
    private val reminders = TestReminders()
    private val today = LocalDate.now()

    /** Whether the phone shows tasks on the calendar, which the test puts back. */
    private val showsTasksBefore = CalendarPreferences.showsTasks(context)

    /** The week or the month itself, the only part of the calendar's page that scrolls sideways. */
    private val pages = SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)

    /** Home's quick add line, which no other page has. */
    private val home = hasContentDescription(QUICK_ADD_LABEL)

    /** The event sheet's title. */
    private val titleBox = hasContentDescription("Title") and hasSetTextAction()

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context)
        LastCalendarPreferences.setLastView(context, CalendarView.AGENDA) // The Calendar tab opens on the view used last.
        CalendarPreferences.setShowsTasks(context, true)
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        val recordings = PrivateAudioFiles(File(context.cacheDir, "calendar-test"))
        ServiceLocator.setNotesRepository(RoomNotesRepository(database, recordings, ServiceLocator.provideAttachedFiles(context)))
        ServiceLocator.setAudioFiles(recordings)
        ServiceLocator.setAudioRecorder(null) // Makes the app's recorder again, with this folder.
        events = RoomEventsRepository(database)
        ServiceLocator.setEventsRepository(events)
        ServiceLocator.setEventReminders(reminders)
        ServiceLocator.setWeeklyGoalsRepository(RoomWeeklyGoalsRepository(database))
        tasks = RoomTasksRepository(database, ServiceLocator.provideAttachedFiles(context))
        ServiceLocator.setTasksRepository(tasks)
        context.getSharedPreferences(DRAFTS_FILE, 0).edit().clear().commit()
        ServiceLocator.setDraftStore(SharedDraftStore(context, DRAFTS_FILE))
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
        ServiceLocator.setEventReminders(null)
        ServiceLocator.setWeeklyGoalsRepository(null)
        ServiceLocator.setTasksRepository(null)
        ServiceLocator.setDraftStore(null)
        CalendarPreferences.setShowsTasks(context, showsTasksBefore)
        LastVisitedPreferences.forget(context) // So the next test's app opens on the home screen.
        database.close()
    }

    // ---- The three views.

    @Test
    fun theWeek_turnsWithASwipe_andTheAgendaStartsOnTheNextWeeksFirstDay() {
        insert(Event(title = "Dentist", description = "", date = "$today"))
        openCalendar()
        waitFor(hasText(dayTitle(today, today)))

        composeRule.onNode(pages).performTouchInput { swipeLeft() }

        val nextWeek = today.with(TemporalAdjusters.next(WeekFields.of(Locale.getDefault()).firstDayOfWeek))
        waitFor(hasText(dayTitle(nextWeek, today)))
        waitUntilGone(event("Dentist"))
        tap("Today")
        waitFor(event("Dentist"))
    }

    @Test
    fun theMonth_turnsWithASwipe_andWithItsArrows_andTodayComesBack() {
        val thisMonth = YearMonth.from(today)
        openCalendar()
        composeRule.onNode(tab("Month")).tap()
        waitFor(hasText(title(thisMonth)))
        waitFor(hasText(dayTitle(today, today)))

        composeRule.onNode(pages).performTouchInput { swipeLeft() }
        waitFor(hasText(title(thisMonth.plusMonths(1))))
        waitFor(hasText(dayTitle(thisMonth.plusMonths(1).atDay(1), today)))

        composeRule.onNodeWithContentDescription("Previous month").tap()
        waitFor(hasText(title(thisMonth)))
        waitFor(hasText(dayTitle(today, today))) // Not the month's first day.
    }

    @Test
    fun twoQuickTapsOnAnArrow_turnTwoMonths() {
        val inTwoMonths = YearMonth.from(today).plusMonths(2)
        openCalendar()
        composeRule.onNode(tab("Month")).tap()
        waitFor(hasContentDescription("Next month"))
        composeRule.waitForIdle()

        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithContentDescription("Next month").tap()
        composeRule.mainClock.advanceTimeBy(100) // The first month is still coming in.
        composeRule.onNodeWithContentDescription("Next month").tap()
        composeRule.mainClock.autoAdvance = true

        composeRule.waitForIdle()
        waitFor(hasText(title(inTwoMonths)))
        waitFor(hasText(dayTitle(inTwoMonths.atDay(1), today)))
    }

    @Test
    fun theGoals_turnWithASwipe_andLeadToWeeklyGoals_andBack() {
        val thisMonth = YearMonth.from(today)
        openCalendar()
        composeRule.onNode(tab("Goals")).tap()
        waitFor(hasText(title(thisMonth)))
        waitFor(hasText("No goals done on this day"))

        composeRule.onNode(pages).performTouchInput { swipeLeft() }
        waitFor(hasText(title(thisMonth.plusMonths(1))))

        tap("Weekly Goals")
        waitFor(hasText("No goals yet"))
        pressBack()
        waitFor(hasText(title(thisMonth.plusMonths(1))))
        composeRule.onNode(tab("Goals")).assertIsSelected()
    }

    @Test
    fun aDayOfTheMonth_saysWhatIsOnIt_andShowsItWhenItsTapped() {
        // In the middle of the month, so it isn't also drawn beside another month's days.
        val day = YearMonth.from(today).atDay(15)
        insert(Event(title = "Dentist", description = "", date = "$day", address = "2 Elm St").apply { setNotificationTime(16, 0) })
        runBlocking { tasks.insert(Task(title = "Pay the rent", dueDate = day)) }
        openCalendar()
        composeRule.onNode(tab("Month")).tap()

        val onTheCalendar = hasContentDescription(dayDescription(day, today, events = 1, tasks = 1))
        waitFor(onTheCalendar)
        composeRule.onNode(onTheCalendar).tap().assertIsSelected()

        waitFor(hasText(dayTitle(day, today)))
        waitFor(hasContentDescription("Dentist, all day, reminder at ", substring = true) and hasClickAction())
        waitFor(hasContentDescription(", at 2 Elm St", substring = true) and hasClickAction())
        waitFor(hasContentDescription("Pay the rent, task, due this day"))
    }

    // ---- Tasks on their day.

    @Test
    fun aTask_isOnItsDueDay_whereItOpensAndIsCheckedOff_untilSettingsHidesTasks() {
        val id = runBlocking { tasks.insert(Task(title = "Pay the rent", dueDate = today)) }
        val onItsDay = hasContentDescription("Pay the rent, task, due this day")
        openCalendar()
        waitFor(onItsDay)

        composeRule.onNode(onItsDay).tap()
        waitFor(hasText("Pay the rent") and hasSetTextAction())
        composeRule.onNodeWithContentDescription("Close").tap()
        waitUntilGone(hasText("Pay the rent") and hasSetTextAction())

        composeRule.onNodeWithContentDescription("Mark done").tap()
        composeRule.waitUntil(TIMEOUT_MS) { runBlocking { tasks.getTask(id) }?.isDone == true }
        waitFor(onItsDay) // Still there, struck through.

        composeRule.onNodeWithContentDescription("Open the menu").tap()
        val settings = hasText("Settings") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)
        waitFor(settings)
        composeRule.onNode(settings).tap()
        val showTasks = hasText("Show tasks on the calendar") and isToggleable()
        waitFor(showTasks)
        composeRule.onNode(showTasks).performScrollTo().tap()
        composeRule.onNode(tab("Calendar")).tap()
        waitFor(hasText("No events yet"))
        composeRule.onNode(onItsDay).assertDoesNotExist()
    }

    // ---- The event sheet.

    @Test
    fun aNewEvent_thatRepeats_withAReminder_isSaved_andTheCalendarGoesToItsNextDay() {
        val tomorrow = today.plusDays(1)
        openCalendar()
        waitFor(hasText("No events yet"))
        tap("Event")
        waitFor(titleBox)
        composeRule.onNode(titleBox).performTextInput("Piano lesson")

        tap("Doesn't repeat")
        waitFor(hasText("Repeats"))
        tap("Repeats")
        // It starts on the weekday it was on: tomorrow's instead. One weekday always stays.
        listOf(tomorrow, today).forEach { composeRule.onNodeWithContentDescription(weekday(it)).tap() }
        tap("OK")
        waitFor(hasText("Every ${weekday(tomorrow)}"))

        composeRule.onNode(hasContentDescription("Reminder") and isToggleable()).tap()
        waitFor(hasText("Remind me at"))
        tap("OK")
        waitUntilGone(hasText("Remind me at"))

        tap("Save event")
        waitFor(hasText("Event saved"))
        waitFor(hasText(dayTitle(tomorrow, today)))
        waitFor(hasContentDescription("Piano lesson, all day, reminder at ", substring = true) and hasClickAction())
        val saved = savedEvents().single()
        assertEquals("Every ${weekday(tomorrow)}", saved.date)
        assertEquals(listOf(saved.id to saved.reminderTime), reminders.set.map { it.id to it.reminderTime })
    }

    @Test
    fun aStartTime_isPickedOnTheSheet_andSaidOnTheCalendar_untilItIsCleared() {
        insert(Event(title = "Dentist", description = "", date = "${today.plusDays(1)}")) // A new time today would start out later.
        val nine = formatTime(LocalTime.of(9, 0), DateFormat.is24HourFormat(context))
        val atNine = hasContentDescription("Dentist, $nine") and hasClickAction()
        openCalendar()
        waitFor(event("Dentist"))
        composeRule.onNode(event("Dentist")).tap()
        waitFor(hasText("Add a start time"))
        tap("Add a start time")
        waitFor(hasText("Starts at"))
        tap("OK")
        waitFor(hasText("Starts (optional)") and hasText(nine))

        tap("Save event")
        waitFor(atNine)
        assertEquals(LocalTime.of(9, 0), savedEvents().single().startTime)
        assertEquals("The reminder has a time of its own", null, savedEvents().single().reminderTime)

        waitUntilGone(titleBox)
        composeRule.onNode(atNine).tap()
        waitFor(hasContentDescription("Clear the start time"))
        composeRule.onNodeWithContentDescription("Clear the start time").tap()
        waitFor(hasText("Add a start time"))
        tap("Save event")
        waitFor(event("Dentist"))
        assertEquals(null, savedEvents().single().startTime)
    }

    @Test
    fun anEvent_isEdited_andMovedToTheTrash_andUndoBringsItBack() {
        insert(Event(title = "Dentist", description = "", date = "$today"))
        openCalendar()
        waitFor(event("Dentist"))
        composeRule.onNode(event("Dentist")).tap()
        waitFor(titleBox and hasText("Dentist"))
        composeRule.onNode(titleBox).performTextReplacement("Dentist at 5")
        tap("Save event")
        waitFor(event("Dentist at 5"))

        waitUntilGone(titleBox)
        composeRule.onNode(event("Dentist at 5")).tap()
        waitFor(titleBox)
        composeRule.onNodeWithContentDescription("Move to the trash").tap()
        waitUntilGone(event("Dentist at 5"))
        assertEquals(emptyList<Event>(), savedEvents())

        waitFor(hasText("Undo"))
        tap("Undo")
        waitFor(event("Dentist at 5"))
    }

    @Test
    fun anEventsNote_opensFromItsSheet_andBackGoesToTheCalendar() {
        insert(Event(title = "Dentist", description = "", date = "$today"))
        openCalendar()
        waitFor(event("Dentist"))
        composeRule.onNode(event("Dentist")).tap()
        waitFor(hasText("Add a note"))
        tap("Add a note")

        waitFor(hasText("Dentist") and hasSetTextAction() and !titleBox) // The note, named after its event.
        composeRule.onAllNodes(hasSetTextAction())[1].performTextInput("Bring the card") // The first one is the title.
        pressBack()
        waitFor(hasContentDescription("Dentist, all day, with a note") and hasClickAction())
        composeRule.onNode(titleBox).assertDoesNotExist()
    }

    // ---- From outside.

    @Test
    fun aReminder_opensTheAgendaOnItsDay_whateverTheTabWasShowing() {
        val day = today.plusDays(3)
        insert(Event(title = "Dentist", description = "", date = "$day"))
        openCalendar()
        composeRule.onNode(tab("Month")).tap()
        waitFor(hasText(title(YearMonth.from(today))))

        composeRule.openLink(Screen.Calendar(day = day))

        waitFor(hasText(dayTitle(day, today)))
        composeRule.onNode(tab("Agenda")).assertIsSelected()
        waitFor(event("Dentist"))
        pressBack()
        waitFor(home)
    }

    /** Opens the app and its Calendar tab, as a person does. */
    private fun openCalendar() {
        ActivityScenario.launch(MainActivity::class.java)
        waitFor(home)
        composeRule.onNode(tab("Calendar")).tap()
        waitFor(tab("Agenda"))
    }

    private fun insert(event: Event) = runBlocking { events.insert(event) }

    private fun savedEvents(): List<Event> = runBlocking { events.observeEvents().first() }

    /** A tab at the bottom, or one of the calendar's views. */
    private fun tab(name: String) = hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    /** An event on the calendar, as TalkBack reads it. */
    private fun event(title: String) = hasContentDescription("$title, all day", substring = true) and hasClickAction()

    /** Taps a button or a row of the page or the sheet in front. */
    private fun tap(text: String) = composeRule.onNode(hasText(text) and hasClickAction()).tap()

    /** The month as the calendar's title shows it. */
    private fun title(month: YearMonth) = "${month.month.getDisplayName(TextStyle.FULL, Locale.getDefault())} ${month.year}"

    private fun weekday(day: LocalDate) = day.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())

    private fun pressBack() {
        composeRule.waitForIdle()
        val activity = activityInFront()
        instrumentation.runOnMainSync { activity.onBackPressedDispatcher.onBackPressed() }
    }

    private fun waitFor(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) {
        try {
            composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty()
        } catch (e: IllegalStateException) {
            false // One activity has closed and the next hasn't drawn yet.
        }
    }

    private fun waitUntilGone(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) {
        composeRule.onAllNodes(node).fetchSemanticsNodes().isEmpty()
    }

    /** Keeps the reminders that were set, and sets none of the phone's alarms. */
    private class TestReminders : EventReminders {
        val set = CopyOnWriteArrayList<Event>()

        override fun canScheduleExactAlarms() = true

        override fun schedule(event: Event): Boolean = set.add(event)

        override fun cancel(event: Event) {
            set.removeAll { it.id == event.id }
        }
    }

    private companion object {
        const val DRAFTS_FILE = "calendar-test"
    }
}

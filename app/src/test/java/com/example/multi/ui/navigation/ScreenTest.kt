package com.example.multi.ui.navigation

import android.content.Context
import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.navigation.createGraph
import androidx.test.core.app.ApplicationProvider
import com.example.multi.ui.calendar.CalendarView
import com.example.multi.ui.tasks.TaskDraft
import com.example.multi.ui.tasks.TaskStat
import com.example.multi.ui.trash.TrashKind
import com.example.multi.ui.voice.EventPrefill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalTime

/** Every screen's route, through the navigation library itself: the screen that opens is the one asked for. */
@RunWith(RobolectricTestRunner::class)
class ScreenTest {

    private val controller = NavHostController(ApplicationProvider.getApplicationContext<Context>()).apply {
        navigatorProvider.addNavigator(ComposeNavigator())
        graph = createGraph(startDestination = ScreenTypes.home.pattern) {
            ScreenTypes.all.forEach { type -> composable(type.pattern, type.arguments) {} }
        }
    }

    private fun assertOpens(screen: Screen) {
        controller.navigate(screen.route)
        assertEquals(screen, controller.currentBackStackEntry?.screen())
    }

    @Test
    fun theAppStartsOnTheHomeScreen() {
        assertEquals(Screen.Home, controller.currentBackStackEntry?.screen())
    }

    @Test
    fun everyScreenWithoutArguments_opens() {
        listOf(
            Screen.Home, Screen.Notes, Screen.AudioNote(), Screen.Projects, Screen.Calendar(), Screen.Record, Screen.Account,
            Screen.Tasks(), Screen.WeeklyGoals(), Screen.NewNote(), Screen.Trash(), Screen.Settings, Screen.Search,
            Screen.Assistant, Screen.Chats,
        ).forEach(::assertOpens)
    }

    /** What the app reopens on is saved as a route (#756), so each screen's route has to lead back to it. */
    @Test
    fun aRoute_namesItsScreen() {
        val screens = listOf(
            Screen.Home, Screen.Notes, Screen.Note(5), Screen.NewNote(), Screen.TrashedNote(6), Screen.AudioNote(),
            Screen.Tasks(), Screen.Projects, Screen.Calendar(), Screen.WeeklyGoals(), Screen.Record, Screen.Account,
            Screen.Trash(), Screen.Settings, Screen.Search, Screen.Assistant, Screen.Chats, Screen.Chat("0b6b2a1e-6f4e"),
            Screen.OnlyHere,
        )
        assertEquals(screens, screens.map { screenAt(it.route) })
        assertEquals("A screen is missing here", ScreenTypes.all.size, screens.size)
    }

    /** A phone that updates reopens on the view that took the place of the screen it was left on (#761). */
    @Test
    fun aRouteFromBeforeTheCalendarWasOneTab_namesTheViewThatTookItsPlace() {
        assertEquals(Screen.Calendar(view = CalendarView.AGENDA), screenAt("events"))
        assertEquals(Screen.Calendar(), screenAt("calendar-menu"))
        assertEquals(Screen.Calendar(view = CalendarView.MONTH), screenAt("events-calendar"))
        assertEquals(Screen.Calendar(view = CalendarView.GOALS), screenAt("goals-calendar"))
    }

    /** The same for the notes' and the events' own trash (#764). */
    @Test
    fun aRouteFromBeforeThereWasOneTrash_namesTheTrash() {
        assertEquals(Screen.Trash(), screenAt("note-trash"))
        assertEquals(Screen.Trash(), screenAt("event-trash"))
    }

    @Test
    fun aRouteOfNoScreen_namesNone() {
        listOf("", "statistics", "note", "note/", "note/five", "note/5/6", "notes/5", "note/{noteId}", "chat", "chat/", "chat/a b").forEach {
            assertNull(it, screenAt(it))
        }
    }

    @Test
    fun ids_areKept() {
        assertOpens(Screen.Note(5))
        assertOpens(Screen.Note(Long.MAX_VALUE))
        assertOpens(Screen.TrashedNote(6))
        assertOpens(Screen.AudioNote(noteId = 6))
        assertOpens(Screen.Calendar(eventId = 7))
        assertOpens(Screen.WeeklyGoals(goalId = 8))
        assertOpens(Screen.Chat("0b6b2a1e-6f4e-4a8e-9c1d-2f3a4b5c6d17"))
    }

    @Test
    fun whatANewItemStartsWith_isKept_whateverTheWords() {
        val date = LocalDate.of(2026, 12, 12)
        listOf("Camping trip", "50% off + más & ¿qué? #1 / {title} = 2", "Two\nlines", "100%25", "\"Quotes\" 🎉").forEach { words ->
            assertOpens(Screen.NewNote(title = words, text = words))
            assertOpens(Screen.AudioNote(said = words))
            assertOpens(Screen.Tasks(TaskDraft(title = words, description = words, dueDate = date, dateNote = words)))
            assertOpens(Screen.Calendar(newEvent = EventPrefill(words, words, date, LocalTime.of(17, 30), words, LocalTime.of(18, 0))))
        }
    }

    @Test
    fun theTrashsKind_isKept() {
        TrashKind.entries.forEach { assertOpens(Screen.Trash(it)) }
    }

    @Test
    fun theCalendarsViewAndDay_areKept() {
        CalendarView.entries.forEach { assertOpens(Screen.Calendar(view = it)) }
        assertOpens(Screen.Calendar(day = LocalDate.of(2026, 12, 7)))
        assertOpens(Screen.Calendar(view = CalendarView.MONTH, day = LocalDate.of(2028, 2, 29)))
    }

    @Test
    fun theTasksANumberOnHomeCounts_openInTheirOwnList() {
        TaskStat.entries.forEach { assertOpens(Screen.Tasks(stat = it)) }
    }

    @Test
    fun aProjectsTasks_openInTheirOwnList() {
        assertOpens(Screen.Tasks(projectUuid = "3f2b8c1e-7a55-4d0e-9c1b-2f6f0f9d8a11"))
    }

    @Test
    fun aNewItemWithNothingFilledIn_stillOpensItsForm() {
        assertOpens(Screen.Calendar(newEvent = EventPrefill()))
        assertOpens(Screen.Tasks(newTask = TaskDraft()))
        assertOpens(Screen.Calendar(newEvent = EventPrefill("Midnight", reminder = LocalTime.MIDNIGHT)))
        assertOpens(Screen.Calendar(newEvent = EventPrefill("Midnight", startTime = LocalTime.MIDNIGHT)))
    }
}

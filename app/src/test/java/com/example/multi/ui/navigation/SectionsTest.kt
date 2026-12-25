package com.example.multi.ui.navigation

import com.example.multi.ui.calendar.CalendarView
import com.example.multi.ui.trash.TrashKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/**
 * The tabs and the menu's sections (#758): each keeps its own screens, the
 * tab in front goes back to its first screen, Back goes to Home, and links
 * open in their own section.
 */
@RunWith(RobolectricTestRunner::class)
class SectionsTest {

    private val controller = testController()
    private val sections = Sections(controller)

    private val monday = LocalDate.of(2026, 12, 7)

    private val inFront: Screen? get() = controller.currentBackStackEntry?.screen()
    private val below: Screen? get() = controller.previousBackStackEntry?.screen()

    /** Opens [screen] over the one in front, as a screen's own button does. */
    private fun push(screen: Screen) = controller.navigate(screen.route)

    @Test
    fun theAppStartsOnHome() {
        assertEquals(Screen.Home, inFront)
        assertNull(below)
        assertEquals(Section.HOME, sections.current)
    }

    /**
     * What the app keeps for reopening it (#756) is read as soon as a screen
     * is in front, which can be before the code that put it there goes on: its
     * section has to be in front by then too.
     */
    @Test
    fun theSection_isInFront_asSoonAsItsScreenIs() {
        val seen = mutableListOf<Pair<Screen, Section>>()
        controller.addOnDestinationChangedListener { _, _, _ -> seen += checkNotNull(inFront) to sections.current }

        sections.open(Section.CALENDAR)
        sections.show(Screen.Note(5))
        sections.open(Section.SETTINGS)
        sections.show(Screen.Calendar(day = monday))
        sections.open(Section.HOME)
        sections.start(Screen.Note(7), Section.NOTES)

        assertEquals(
            listOf(
                Screen.Home, Screen.Calendar(), Screen.Notes, Screen.Note(5), Screen.Settings, Screen.Calendar(),
                Screen.Calendar(day = monday), Screen.Home, Screen.Notes, Screen.Note(7),
            ),
            seen.map { it.first },
        )
        seen.forEach { (screen, section) -> assertEquals("the section of $screen", screen.section(), section) }
    }

    @Test
    fun aTab_opensItsFirstScreen_overHome() {
        sections.open(Section.TASKS)

        assertEquals(Screen.Tasks(), inFront)
        assertEquals(Screen.Home, below)
        assertEquals(Section.TASKS, sections.current)
    }

    @Test
    fun eachSection_keepsItsOwnScreens() {
        sections.open(Section.NOTES)
        push(Screen.Note(5))
        sections.open(Section.CALENDAR)
        push(Screen.Note(6)) // An event's note.

        sections.open(Section.NOTES)
        assertEquals(Screen.Note(5), inFront)
        assertEquals(Screen.Notes, below)

        sections.open(Section.CALENDAR)
        assertEquals(Screen.Note(6), inFront)
        assertEquals(Screen.Calendar(), below)
    }

    @Test
    fun aSectionsScreens_areOverHome_only() {
        sections.open(Section.NOTES)
        push(Screen.Note(5))
        sections.open(Section.TASKS)

        controller.popBackStack()
        assertEquals(Screen.Home, inFront)
        assertNull(below)
    }

    @Test
    fun theHomeTab_keepsTheScreensOfTheSectionItLeft() {
        sections.open(Section.NOTES)
        push(Screen.Note(5))

        sections.open(Section.HOME)
        assertEquals(Screen.Home, inFront)
        assertNull(below)
        assertEquals(Section.HOME, sections.current)

        sections.open(Section.NOTES)
        assertEquals(Screen.Note(5), inFront)
    }

    @Test
    fun tappingTheTabInFront_goesBackToItsFirstScreen_thenToItsTop() {
        sections.open(Section.PROJECTS)
        push(Screen.Chat("garden"))
        push(Screen.Search)

        assertFalse(sections.open(Section.PROJECTS))
        assertEquals(Screen.Projects, inFront)
        assertEquals(Screen.Home, below)

        assertTrue(sections.open(Section.PROJECTS))
        assertEquals(Screen.Projects, inFront)
    }

    /** As on AI Multi, where a project's chat is a page of its project, and Chats lights no tab. */
    @Test
    fun aProjectsChat_isInTheSectionItOpenedFrom() {
        sections.open(Section.PROJECTS)
        push(Screen.Chat("garden"))
        assertEquals(Section.PROJECTS, sections.current)

        sections.show(Screen.Chat("garden")) // From a notification.
        assertEquals(Section.CHATS, sections.current)
        assertEquals(Screen.Chats, below)
    }

    @Test
    fun tappingHome_onHome_goesToItsTop() {
        assertTrue(sections.open(Section.HOME))
        assertEquals(Screen.Home, inFront)
    }

    @Test
    fun backOnASectionsFirstScreen_goesToHome() {
        sections.open(Section.WEEKLY_GOALS)
        push(Screen.Record)

        controller.popBackStack()
        assertEquals(Screen.WeeklyGoals(), inFront)
        assertEquals(Section.WEEKLY_GOALS, sections.current)

        controller.popBackStack()
        assertEquals(Screen.Home, inFront)
        assertEquals(Section.HOME, sections.current)
    }

    @Test
    fun aSectionLeftWithBack_startsAgainOnItsFirstScreen() {
        sections.open(Section.NOTES)
        push(Screen.Note(5))
        controller.popBackStack()
        controller.popBackStack()

        sections.open(Section.NOTES)
        assertEquals(Screen.Notes, inFront)
        assertEquals(Screen.Home, below)
    }

    @Test
    fun theMenusSections_lightNoTab() {
        for (section in listOf(Section.NOTES, Section.AI, Section.CHATS, Section.WEEKLY_GOALS, Section.TRASH, Section.SETTINGS)) {
            sections.open(section)
            assertEquals(section.root, inFront)
            assertEquals(Screen.Home, below)
            assertFalse(sections.current.isTab)
        }
    }

    @Test
    fun theTabs_areHomeTasksCalendarAndProjects_asOnTheWeb() {
        assertEquals(listOf(Section.HOME, Section.TASKS, Section.CALENDAR, Section.PROJECTS), Section.tabs)
    }

    /** The calendar is one page (#761): a reminder's day, or a new event, opens there and not on another one over it. */
    @Test
    fun theCalendarWithSomethingToShow_takesItsPagesPlace() {
        sections.show(Screen.Calendar(eventId = 3))
        assertEquals(Section.CALENDAR, sections.current)
        assertEquals(Screen.Calendar(eventId = 3), inFront)
        assertEquals(Screen.Home, below)
        assertTrue(isTopLevel(checkNotNull(controller.currentBackStackEntry), controller))

        push(Screen.Note(5))
        sections.show(Screen.Calendar(day = monday))
        assertEquals(Screen.Calendar(day = monday), inFront)
        assertEquals(Screen.Home, below)

        sections.open(Section.HOME)
        sections.open(Section.CALENDAR) // As it was left.
        assertEquals(Screen.Calendar(day = monday), inFront)
        assertEquals(Screen.Home, below)
        assertTrue(sections.open(Section.CALENDAR))
    }

    /** The person can have gone to another day since: the same reminder's day opens again. */
    @Test
    fun theSameDayOnTheCalendar_opensAgain() {
        sections.show(Screen.Calendar(day = monday))
        val first = controller.currentBackStackEntry?.id

        sections.show(Screen.Calendar(day = monday))

        assertEquals(Screen.Calendar(day = monday), inFront)
        assertNotEquals(first, controller.currentBackStackEntry?.id)
        assertEquals(Screen.Home, below)
    }

    @Test
    fun aLink_opensInItsOwnSection_overTheScreensItHas() {
        sections.open(Section.NOTES)
        push(Screen.Note(4))
        sections.open(Section.TASKS)

        sections.show(Screen.Note(5))
        assertEquals(Section.NOTES, sections.current)
        assertEquals(Screen.Note(5), inFront)
        assertEquals(Screen.Note(4), below)

        sections.open(Section.TASKS) // The tab it came from still has its screens.
        assertEquals(Screen.Tasks(), inFront)
    }

    @Test
    fun aLink_fromHome_opensOverItsSectionsFirstScreen() {
        sections.show(Screen.Note(3))

        assertEquals(Section.NOTES, sections.current)
        assertEquals(Screen.Note(3), inFront)
        assertEquals(Screen.Notes, below)
    }

    @Test
    fun aLinkToTheScreenInFront_opensNothing() {
        sections.show(Screen.Note(5))
        sections.show(Screen.Note(5))
        assertEquals(Screen.Notes, below)

        sections.show(Screen.Note(6))
        assertEquals(Screen.Note(6), inFront)
        assertEquals(Screen.Note(5), below)
    }

    @Test
    fun aLinkToASectionsFirstScreen_closesTheScreensOverIt() {
        sections.open(Section.WEEKLY_GOALS)
        push(Screen.Record)

        sections.show(Screen.WeeklyGoals())
        assertEquals(Screen.WeeklyGoals(), inFront)
        assertEquals(Screen.Home, below)
    }

    @Test
    fun aLinkToAMenuSection_lightsNoTab() {
        sections.show(Screen.Account)

        assertEquals(Section.SETTINGS, sections.current)
        assertEquals(Screen.Account, inFront)
        assertEquals(Screen.Settings, below)
    }

    @Test
    fun theAppStarts_onAScreen_inItsSection_overHome() {
        sections.start(Screen.Note(5), Section.NOTES)

        assertEquals(Section.NOTES, sections.current)
        assertEquals(Screen.Note(5), inFront)
        assertEquals(Screen.Notes, below)
        controller.popBackStack()
        controller.popBackStack()
        assertEquals(Screen.Home, inFront)
    }

    @Test
    fun theAppStarts_onASectionsFirstScreen() {
        sections.start(Screen.Tasks(), Section.TASKS)

        assertEquals(Screen.Tasks(), inFront)
        assertEquals(Screen.Home, below)
    }

    @Test
    fun theAppStarts_onTheCalendarWithSomethingToShow() {
        sections.start(Screen.Calendar(day = monday), Section.CALENDAR)

        assertEquals(Screen.Calendar(day = monday), inFront)
        assertEquals(Screen.Home, below)
    }

    @Test
    fun theAppStarts_onHome() {
        sections.start(Screen.Home, Section.HOME)

        assertEquals(Screen.Home, inFront)
        assertNull(below)
        assertEquals(Section.HOME, sections.current)
    }

    @Test
    fun theAppStarts_inTheSectionItWasLeftIn() {
        // A note opened from an event, in the Calendar tab.
        sections.start(Screen.Note(5), Section.CALENDAR)

        assertEquals(Section.CALENDAR, sections.current)
        assertEquals(Screen.Note(5), inFront)
        assertEquals(Screen.Calendar(), below)
    }

    @Test
    fun aScreenKeptOnHome_opensInItsOwnSection() {
        sections.start(Screen.Note(5), Section.HOME)

        assertEquals(Section.NOTES, sections.current)
        assertEquals(Screen.Notes, below)
    }

    // Search (#765), which opens over the screen in front, in its section.

    @Test
    fun searchOverHome_staysInHome_andTheHomeTabClosesIt() {
        push(Screen.Search)
        assertEquals(Section.HOME, sections.current)
        assertFalse("It has Back, and not the menu", isTopLevel(checkNotNull(controller.currentBackStackEntry), controller))

        push(Screen.Note(5))
        assertEquals(Section.HOME, sections.current)
        controller.popBackStack()
        assertEquals("Back returns to the results", Screen.Search, inFront)

        push(Screen.Note(5))
        assertFalse(sections.open(Section.HOME))
        assertEquals(Screen.Home, inFront)
        assertNull(below)
        assertTrue("Home goes back to its top", sections.open(Section.HOME))
    }

    @Test
    fun searchOverHome_isClosed_byAnotherSection() {
        push(Screen.Search)

        sections.open(Section.TASKS)
        assertEquals(Screen.Home, below)

        sections.open(Section.HOME)
        assertEquals(Screen.Home, inFront)
    }

    @Test
    fun searchOverASectionsScreen_waitsThere_andTheSectionClosesIt() {
        sections.open(Section.NOTES)
        push(Screen.Search)
        push(Screen.Note(5))

        sections.open(Section.TASKS)
        sections.open(Section.NOTES)
        assertEquals(Screen.Note(5), inFront)
        assertEquals(Screen.Search, below)

        assertFalse(sections.open(Section.NOTES))
        assertEquals(Screen.Notes, inFront)
        assertEquals(Screen.Home, below)
    }

    @Test
    fun theAppStarts_onTheSearchItWasLeftOn_inItsSection() {
        sections.start(Screen.Search, Section.HOME)
        assertEquals(Section.HOME, sections.current)
        assertEquals(Screen.Search, inFront)
        assertEquals(Screen.Home, below)

        val other = testController()
        Sections(other).start(Screen.Search, Section.CALENDAR)
        assertEquals(Screen.Search, other.currentBackStackEntry?.screen())
        assertEquals(Screen.Calendar(), other.previousBackStackEntry?.screen())
    }

    // The AI Multi page (#895), which the top bar opens over the screen in front, too.

    @Test
    fun theAiMultiPage_overHome_hasBack_andTheHomeTabClosesIt() {
        push(Screen.Account)
        assertEquals(Section.HOME, sections.current)
        assertFalse("It has Back, and not the menu", isTopLevel(checkNotNull(controller.currentBackStackEntry), controller))

        assertFalse(sections.open(Section.HOME))
        assertEquals(Screen.Home, inFront)
        assertNull(below)
    }

    @Test
    fun theAppStarts_onTheAiMultiPageItWasLeftOn_overSettings() {
        sections.start(Screen.Account, Section.HOME)

        assertEquals(Section.SETTINGS, sections.current)
        assertEquals(Screen.Account, inFront)
        assertEquals(Screen.Settings, below)
    }

    @Test
    fun theFirstScreenOfEachSection_andHome_areTopLevel() {
        val home = checkNotNull(controller.currentBackStackEntry)
        assertTrue(isTopLevel(home, controller))

        sections.open(Section.NOTES)
        val notes = checkNotNull(controller.currentBackStackEntry)
        assertTrue(isTopLevel(notes, controller))

        push(Screen.Note(5))
        assertFalse(isTopLevel(checkNotNull(controller.currentBackStackEntry), controller))
    }

    @Test
    fun aSectionsFirstScreen_openedFromAnother_isNotTopLevel() {
        sections.open(Section.CALENDAR)
        push(Screen.WeeklyGoals())

        assertEquals(Section.CALENDAR, sections.current)
        assertFalse(isTopLevel(checkNotNull(controller.currentBackStackEntry), controller))
    }

    @Test
    fun eachScreen_hasASection() {
        assertEquals(Section.HOME, Screen.Search.section())
        assertEquals(Section.NOTES, Screen.AudioNote().section())
        assertEquals(Section.NOTES, Screen.NewNote().section())
        assertEquals(Section.TRASH, Screen.TrashedNote(5).section())
        assertEquals(Section.TRASH, Screen.Trash(TrashKind.EVENT).section())
        assertEquals(Section.CALENDAR, Screen.Calendar(view = CalendarView.GOALS).section())
        assertEquals(Section.WEEKLY_GOALS, Screen.Record.section())
        assertEquals(Section.SETTINGS, Screen.Account.section())
        Section.entries.forEach { assertEquals(it, it.root.section()) }
    }
}

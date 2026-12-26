package com.example.multi.ui.navigation

import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.navigation.NavBackStackEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/**
 * Which page is on the screen while the app goes from one to another (#959): between sections, the page before until
 * the new one is whole; inside a section, the new one from the start. The emulator's `TabSwitchTest` looks at the frames.
 */
@RunWith(RobolectricTestRunner::class)
class PageSwitchTest {

    /** Nothing is drawn here, so there's never a picture of a page. */
    private val graphics = object : GraphicsContext {
        override fun createGraphicsLayer(): GraphicsLayer = error("Nothing is drawn here")
        override fun releaseGraphicsLayer(layer: GraphicsLayer) = Unit
    }

    private val controller = testController()
    private val pages = PageSwitch(controller, graphics)
    private val sections = Sections(controller)

    private val front: NavBackStackEntry get() = checkNotNull(controller.currentBackStackEntry)
    private val shown: Screen? get() = pages.shown?.screen()
    private val awaited: Screen? get() = pages.awaited?.screen()

    private fun push(screen: Screen) = controller.navigate(screen.route)

    /** The page in front comes, as the navigation library does it, in the frame after the app went to it. */
    private fun comes(isWhole: Boolean = true): NavBackStackEntry = front.also {
        pages.comes(it)
        if (isWhole) pages.isWhole(it)
    }

    /** Goes to the page in front, which has all that it shows, and the one [before] leaves. */
    private fun arrives(before: NavBackStackEntry): NavBackStackEntry = comes().also { pages.goes(before) }

    @Test
    fun theAppsFirstPage_showsAsItComes() {
        comes(isWhole = false)

        assertEquals(Screen.Home, shown)
        assertNull(awaited)
    }

    @Test
    fun betweenSections_thePageBeforeStays_untilTheNewOneIsWhole() {
        val home = comes()
        sections.open(Section.TASKS)
        assertEquals(Screen.Home, shown)
        val tasks = comes(isWhole = false)

        assertEquals(Screen.Home, shown)
        assertEquals(Screen.Tasks(), awaited)
        assertTrue(pages.draws(home))
        assertFalse(pages.draws(tasks))

        pages.isWhole(tasks)

        assertEquals(Screen.Tasks(), shown)
        assertNull(awaited)
        assertFalse(pages.draws(home))
        assertTrue(pages.draws(tasks))
    }

    /** On Android 9, or when nothing was drawn in between. */
    @Test
    fun withoutAPictureOfThePageBefore_theNewOneShowsAsItIs() {
        val home = comes()
        sections.open(Section.TASKS)
        comes(isWhole = false)
        pages.goes(home)

        assertEquals(Screen.Tasks(), shown)
        assertNull(awaited)
    }

    @Test
    fun aPageThatIsLeftAgain_neverShows() {
        comes()
        sections.open(Section.TASKS)
        val tasks = comes(isWhole = false)
        sections.open(Section.CALENDAR)
        pages.isWhole(tasks)
        assertEquals(Screen.Home, shown)

        comes()

        assertEquals(Screen.Calendar(), shown)
    }

    /** Back can follow a tap on a tab so fast that Home hasn't left yet, so it doesn't come again. */
    @Test
    fun backToAPageThatIsStillThere_showsIt() {
        val home = comes()
        sections.open(Section.TASKS)
        val tasks = comes()
        controller.popBackStack()

        assertEquals(Screen.Home, shown)
        assertTrue(pages.draws(home))
        assertFalse(pages.draws(tasks))
    }

    @Test
    fun insideASection_thePagesSlide_bothDrawn() {
        val home = comes()
        sections.open(Section.NOTES)
        val notes = arrives(before = home)
        push(Screen.Note(5))

        assertTrue(pages.slides(from = notes, to = front))
        val note = comes(isWhole = false)

        assertEquals(Screen.Note(5), shown)
        assertTrue(pages.draws(notes))
        assertTrue(pages.draws(note))

        pages.goes(notes)
        controller.popBackStack()

        assertTrue(pages.slides(from = note, to = front))
        comes(isWhole = false)
        assertEquals(Screen.Notes, shown)
        assertTrue(pages.draws(note))
    }

    @Test
    fun aTabTappedAgain_slidesBackToItsFirstPage_fromFurtherInToo() {
        val home = comes()
        sections.open(Section.NOTES)
        val notes = arrives(before = home)
        push(Screen.Trash())
        val trash = arrives(before = notes)
        push(Screen.TrashedNote(5))
        val note = arrives(before = trash)
        sections.open(Section.NOTES)

        assertEquals(Screen.Notes, front.screen())
        assertTrue(pages.slides(from = note, to = front))
    }

    @Test
    fun whatOpensOverHome_slides_andSoDoesTheWayBack() {
        val home = comes()
        push(Screen.Search)
        assertTrue(pages.slides(from = home, to = front))
        val search = arrives(before = home)
        controller.popBackStack()

        assertTrue(pages.slides(from = search, to = front))
    }

    @Test
    fun theFirstPageOfASection_doesNotSlide_norDoesHomeAfterIt() {
        val home = comes()
        sections.open(Section.TASKS)
        assertFalse(pages.slides(from = home, to = front))
        val tasks = arrives(before = home)
        controller.popBackStack()

        assertFalse(pages.slides(from = tasks, to = front))
    }

    @Test
    fun aPageInPlaceOfAnother_doesNotSlide() {
        val home = comes()
        sections.open(Section.CALENDAR)
        val calendar = arrives(before = home)
        sections.show(Screen.Calendar(day = LocalDate.of(2026, 12, 7)))

        assertFalse(pages.slides(from = calendar, to = front))
    }

    /** A link to a note opens the notes and the note over them at once: only the note comes, from Home. */
    @Test
    fun aLinkIntoAnotherSection_waitsForTheScreenItOpens() {
        val home = comes()
        sections.show(Screen.Note(5))
        assertFalse(pages.slides(from = home, to = front))
        comes(isWhole = false)

        assertEquals(Screen.Home, shown)
        assertEquals(Screen.Note(5), awaited)
    }
}

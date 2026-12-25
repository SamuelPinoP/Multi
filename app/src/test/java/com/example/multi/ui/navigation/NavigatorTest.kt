package com.example.multi.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** How a screen goes to others: once per tap, however fast the taps come. */
@RunWith(RobolectricTestRunner::class)
class NavigatorTest {

    private val controller = testController()
    private val sections = Sections(controller)

    /** The screens kept for the app to reopen on. */
    private val kept = mutableListOf<Screen>()

    /** The navigator of the screen in front, as that screen has it. */
    private fun front() = Navigator(controller, checkNotNull(controller.currentBackStackEntry), sections, keep = { kept += it })

    private val inFront: Screen? get() = controller.currentBackStackEntry?.screen()
    private val below: Screen? get() = controller.previousBackStackEntry?.screen()

    @Test
    fun twoTapsOnTheSameScreen_openOneScreen() {
        sections.open(Section.NOTES)
        val notes = front()
        notes.open(Screen.Note(5))
        notes.open(Screen.Note(5))

        assertEquals(Screen.Note(5), inFront)
        assertEquals(Screen.Notes, below)
    }

    @Test
    fun twoTapsOnBack_goBackOnce() {
        sections.open(Section.NOTES)
        front().open(Screen.Note(5))
        front().open(Screen.Note(6))
        val note = front()
        note.back()
        note.back()

        assertEquals(Screen.Note(5), inFront)
    }

    @Test
    fun replacing_leavesTheScreenBelow() {
        sections.open(Section.NOTES)
        front().open(Screen.AudioNote())
        front().replaceWith(Screen.Note(5))

        assertEquals(Screen.Note(5), inFront)
        assertEquals(Screen.Notes, below)
    }

    @Test
    fun openingASection_opensItOnce() {
        val home = front()
        home.open(Section.NOTES)
        front().open(Screen.Note(5))
        home.open(Section.NOTES) // Home isn't in front any more.

        assertEquals(Screen.Note(5), inFront)
        assertEquals(Section.NOTES, sections.current)
    }

    @Test
    fun goingToAScreen_opensItInItsOwnSection_once() {
        val home = front()
        home.go(Screen.Note(5))
        home.go(Screen.Note(6))

        assertEquals(Screen.Note(5), inFront)
        assertEquals(Screen.Notes, below)
        assertEquals(Section.NOTES, sections.current)
    }

    @Test
    fun goingToAScreen_isWhatTheShellSaysItIs() {
        val shown = mutableListOf<Screen>()
        val home = Navigator(controller, checkNotNull(controller.currentBackStackEntry), sections, keep = {}, show = { shown += it })
        home.go(Screen.Tasks())

        assertEquals(listOf<Screen>(Screen.Tasks()), shown)
        assertEquals(Screen.Home, inFront)
    }

    @Test
    fun aNewNoteThatIsSaved_isWhatTheAppReopensOn_andItsEditorStays() {
        sections.open(Section.NOTES)
        front().open(Screen.NewNote())
        front().becomes(Screen.Note(5))

        assertEquals(listOf(Screen.Note(5)), kept)
        assertEquals(Screen.NewNote(), inFront)
    }

    @Test
    fun aNewNoteThatIsSavedOnceThePersonWentBack_isNotWhatTheAppReopensOn() {
        sections.open(Section.NOTES)
        front().open(Screen.NewNote())
        val editor = front()
        editor.back()
        editor.becomes(Screen.Note(5))

        assertEquals(emptyList<Screen>(), kept)
    }
}

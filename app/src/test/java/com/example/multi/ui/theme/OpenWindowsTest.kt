package com.example.multi.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Test

/** Which of the app's windows are shaded, and how many times (#972). `PageBehindTest` checks how that looks. */
class OpenWindowsTest {

    private val windows = OpenWindows()
    private val page = OpenWindow(isOpen = true).also(windows::add)

    private fun open(isOpen: Boolean = true) = OpenWindow(isOpen).also(windows::add)

    @Test
    fun eachWindowIsShaded_onceForEachThatOpensOverIt() {
        assertEquals(0, page.overlays)

        val sheet = open()
        val dialog = open()

        assertEquals(2, page.overlays)
        assertEquals(1, sheet.overlays)
        assertEquals(0, dialog.overlays)
    }

    @Test
    fun aSheet_shadesNothing_beforeItComesInAndOnceItLeaves() {
        val sheet = open(isOpen = false)
        assertEquals(0, page.overlays)

        windows.setOpen(sheet, true)
        assertEquals(1, page.overlays)

        windows.setOpen(sheet, false)
        assertEquals(0, page.overlays)
    }

    @Test
    fun whatIsGone_shadesNothing_inWhateverOrderTheyClose() {
        val sheet = open()
        val dialog = open()

        windows.remove(sheet)
        assertEquals(1, page.overlays)

        windows.remove(dialog)
        assertEquals(0, page.overlays)
    }
}

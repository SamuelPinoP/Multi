package com.example.multi.ui.components

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

/** Where a menu opens (#915): as on the web, beside what opens it and where the person can see all of it. */
class MenuPlaceTest {

    /** A phone's screen, less its status bar and the bar for gestures. */
    private val screen = IntRect(left = 0, top = 50, right = 400, bottom = 850)
    private val menu = IntSize(width = 200, height = 120)

    private fun place(opener: IntRect, atRight: Boolean = true, menu: IntSize = this.menu, seen: IntRect = screen) =
        menuPlace(opener, menu, seen, gap = 6, atRight)

    @Test
    fun itOpensUnderItsButton_andEndsWhereThatDoes() {
        val button = IntRect(left = 340, top = 60, right = 390, bottom = 110)
        assertEquals(IntOffset(190, 116), place(button))
    }

    @Test
    fun itCanStartWhereItsButtonDoes() {
        val button = IntRect(left = 20, top = 60, right = 70, bottom = 110)
        assertEquals(IntOffset(20, 116), place(button, atRight = false))
    }

    @Test
    fun withTooLittleRoomUnderItsButton_itOpensOverIt() {
        val button = IntRect(left = 340, top = 760, right = 390, bottom = 810)
        assertEquals(IntOffset(190, 634), place(button))
    }

    @Test
    fun overTheKeyboard_itOpensOverItsButton() {
        val button = IntRect(left = 340, top = 400, right = 390, bottom = 450)
        assertEquals(IntOffset(190, 274), place(button, seen = screen.copy(bottom = 500)))
    }

    @Test
    fun withTooLittleRoomOnEitherSide_itEndsWhereTheScreenDoes() {
        val button = IntRect(left = 340, top = 400, right = 390, bottom = 450)
        assertEquals(IntOffset(190, 250), place(button, menu = IntSize(menu.width, 600)))
    }

    @Test
    fun itNeverLeavesTheScreen() {
        val button = IntRect(left = 10, top = 60, right = 60, bottom = 110)
        assertEquals("at the left", IntOffset(0, 116), place(button))
        val last = IntRect(left = 350, top = 60, right = 400, bottom = 110)
        assertEquals("at the right", IntOffset(200, 116), place(last, atRight = false))
        assertEquals("one as tall as the screen", IntOffset(190, 50), place(IntRect(340, 400, 390, 450), menu = IntSize(menu.width, 900)))
    }
}

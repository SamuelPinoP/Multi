package com.example.multi.ui.attachments

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** How a photo in the viewer (#865) zooms and moves, on a page of 1000 by 2000 that it fills from side to side. */
class ZoomTest {

    private val zoom = Zoom().apply {
        page = Size(1_000f, 2_000f)
        photo = Size(4_000f, 3_000f) // 1000 by 750 on the page.
    }
    private val middle = Offset(500f, 1_000f)

    @Test
    fun whatIsUnderTheFingers_staysThere() {
        val point = Offset(700f, 1_100f)
        zoom.change(around = point, by = 3f)

        assertEquals(3f, zoom.scale, 0f)
        // 200 to the right of the middle is now 600 to the right of the photo's.
        assertEquals(-400f, zoom.offset.x, 0.01f)
        assertTrue(zoom.isZoomed)
    }

    /** -0 is another number than 0 to an [Offset], but not to the photo. */
    private fun assertInTheMiddle(zoom: Zoom) = assertEquals(0f, zoom.offset.getDistance(), 0f)

    @Test
    fun aPhoto_neverLeavesTheEdgesOfThePage() {
        zoom.change(around = middle, by = 2f)
        zoom.change(around = middle, move = Offset(5_000f, 5_000f))
        assertEquals("2000 wide, on a page of 1000", Offset(500f, 0f), zoom.offset)

        zoom.change(around = middle, by = 2f)
        zoom.change(around = middle, move = Offset(-9_000f, -9_000f))
        assertEquals("4000 by 3000", Offset(-1_500f, -500f), zoom.offset)
    }

    @Test
    fun zoomingOut_endsAtTheWholePhoto_inTheMiddle() {
        zoom.change(around = Offset(900f, 1_300f), by = 4f)
        zoom.change(around = Offset(100f, 200f), by = 0.01f)

        assertEquals(1f, zoom.scale, 0f)
        assertInTheMiddle(zoom)
        assertFalse(zoom.isZoomed)
    }

    @Test
    fun zoomingIn_endsAtFiveTimes() {
        zoom.change(around = middle, by = 100f)
        assertEquals(5f, zoom.scale, 0f)
    }

    @Test
    fun aWholePhoto_doesntMove() {
        zoom.change(around = middle, move = Offset(300f, -300f))
        assertInTheMiddle(zoom)
        assertFalse(zoom.isZoomed)
    }

    @Test
    fun beforeThePhotoIsThere_nothingBreaks() {
        val empty = Zoom()
        empty.change(around = middle, move = Offset(10f, 10f), by = 2f)
        assertInTheMiddle(empty)
        empty.reset()
        assertEquals(1f, empty.scale, 0f)
    }
}

package com.example.multi.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The dashed line around a page that has nothing yet (#915): as on AI Multi, where the last dash isn't cut short. */
class DashesTest {

    @Test
    fun aWholeNumberOfDashes_goesRoundALineOfAnyLength() {
        for (length in 40..4_000) {
            val gap = evenGap(length.toFloat(), dash = 6f, gap = 4f)
            val dashes = length / (6 + gap)

            assertEquals("$length px", Math.round(dashes).toFloat(), dashes, 0.01f)
            assertTrue("$gap px between the dashes of $length px", gap in 3f..5.2f)
        }
    }

    /** Measured on the web: dashes 6 px long and 3.98 px apart, around a card 380 dp wide and 192 tall at 2 px per dp. */
    @Test
    fun theGap_isTheWebs() {
        assertEquals(3.98f, evenGap(length = 2 * (758f + 382f) - (8 - 2 * Math.PI.toFloat()) * 23f, dash = 6f, gap = 4f), 0.03f)
    }

    @Test
    fun aLineTooShortForTwoDashes_hasOne() {
        assertEquals(2f, evenGap(length = 8f, dash = 6f, gap = 4f), 0f)
        assertEquals(0f, evenGap(length = 5f, dash = 6f, gap = 4f), 0f)
    }
}

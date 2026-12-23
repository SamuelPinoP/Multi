package com.example.multi

import com.example.multi.util.formatDuration
import com.example.multi.util.spokenDuration
import org.junit.Assert.assertEquals
import org.junit.Test

/** Recording times as the clock shows them and as TalkBack says them. */
class DurationsTest {

    @Test
    fun formatDuration_showsMinutesAndSeconds_andHoursOnceThereAreAny() {
        assertEquals("0:00", formatDuration(0))
        assertEquals("0:00", formatDuration(999))
        assertEquals("0:01", formatDuration(1_000))
        assertEquals("0:59", formatDuration(59_999))
        assertEquals("1:05", formatDuration(65_000))
        assertEquals("10:00", formatDuration(600_000))
        assertEquals("59:59", formatDuration(3_599_000))
        assertEquals("1:00:00", formatDuration(3_600_000))
        assertEquals("1:02:05", formatDuration(3_725_000))
        assertEquals("0:00", formatDuration(-5_000))
    }

    @Test
    fun spokenDuration_saysEachUnitThatIsThere() {
        assertEquals("0 seconds", spokenDuration(0))
        assertEquals("1 second", spokenDuration(1_000))
        assertEquals("45 seconds", spokenDuration(45_500))
        assertEquals("1 minute", spokenDuration(60_000))
        assertEquals("1 minute 5 seconds", spokenDuration(65_000))
        assertEquals("1 hour", spokenDuration(3_600_000))
        assertEquals("2 hours 2 minutes 2 seconds", spokenDuration(7_322_000))
    }
}

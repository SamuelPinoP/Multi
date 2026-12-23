package com.example.multi.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.multi.util.MindsetPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/** The Weekly Goals screen's preferences stay in the files and keys it has always used. */
@RunWith(RobolectricTestRunner::class)
class SharedWeeklyGoalsPreferencesTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val preferences = SharedWeeklyGoalsPreferences(context)

    private fun file(name: String) = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    @Test
    fun mindsets_areKeptWhereTheScreenKeptThem() {
        preferences.saveMindsets(listOf("Be kind", "Breathe"), listOf(true, false))

        assertEquals(listOf("Be kind", "Breathe"), MindsetPrefs.getMindsets(context))
        assertEquals(listOf(true, false), MindsetPrefs.getExpandedStates(context))
        assertEquals(listOf("Be kind", "Breathe"), SharedWeeklyGoalsPreferences(context).mindsets())
        assertEquals(listOf(true, false), SharedWeeklyGoalsPreferences(context).mindsetsExpanded())
    }

    @Test
    fun descriptions_areKeptPerGoal_inTheGoalNotesFile() {
        preferences.setGoalDescription(7, "Before work")
        preferences.setGoalExpanded(7, true)

        assertEquals("Before work", file("goal_notes_prefs").getString("text_7", null))
        assertTrue(file("goal_notes_prefs").getBoolean("expanded_7", false))
        assertEquals("Before work", preferences.goalDescription(7))
        assertTrue(preferences.isGoalExpanded(7))
        assertEquals("", preferences.goalDescription(8))
        assertFalse(preferences.isGoalExpanded(8))
    }

    @Test
    fun cardOrder_isKeptAsOneLine() {
        assertEquals(emptyList<String>(), preferences.cardOrder())

        preferences.setCardOrder(listOf("M:1", "G:2"))

        assertEquals("M:1|G:2", file("dashboard_order_prefs").getString("order", null))
        assertEquals(listOf("M:1", "G:2"), preferences.cardOrder())

        preferences.setCardOrder(emptyList())

        assertEquals(emptyList<String>(), preferences.cardOrder())
    }

    @Test
    fun aCelebratedWeek_lastsFromSundayToSaturday() {
        preferences.celebrateWeek(LocalDate.of(2026, 12, 9))

        assertEquals("2026-12-06", file("weekly_goals_prefs").getString("last_celebrated_week_start", null))
        assertFalse(preferences.isWeekCelebrated(LocalDate.of(2026, 12, 5)))
        assertTrue(preferences.isWeekCelebrated(LocalDate.of(2026, 12, 6)))
        assertTrue(preferences.isWeekCelebrated(LocalDate.of(2026, 12, 12)))
        assertFalse(preferences.isWeekCelebrated(LocalDate.of(2026, 12, 13)))
    }
}

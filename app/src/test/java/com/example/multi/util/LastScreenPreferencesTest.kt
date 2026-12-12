package com.example.multi.util

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.multi.ui.navigation.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The last calendar and the last screen, as they're kept between launches. */
@RunWith(RobolectricTestRunner::class)
class LastScreenPreferencesTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun saveCalendarAsBefore739(activity: String) =
        context.getSharedPreferences("last_calendar_activity", Context.MODE_PRIVATE)
            .edit().putString("last_calendar_class", "com.example.multi.$activity").commit()

    @Test
    fun theLastCalendar_isTheOneSaved() {
        assertNull(LastCalendarPreferences.getLastCalendar(context))

        listOf(Screen.CalendarMenu, Screen.Calendar, Screen.EventsCalendar, Screen.GoalsCalendar).forEach {
            LastCalendarPreferences.setLastCalendar(context, it)
            assertEquals(it, LastCalendarPreferences.getLastCalendar(context))
        }
    }

    @Test
    fun aPhoneThatUpdates_keepsItsLastCalendar() {
        saveCalendarAsBefore739("KizCalendarActivity")
        assertEquals(Screen.EventsCalendar, LastCalendarPreferences.getLastCalendar(context))

        saveCalendarAsBefore739("WeeklyGoalsCalendarActivity")
        assertEquals(Screen.GoalsCalendar, LastCalendarPreferences.getLastCalendar(context))

        saveCalendarAsBefore739("SomeOtherActivity")
        assertNull(LastCalendarPreferences.getLastCalendar(context))
    }

    @Test
    fun theLastScreen_isKeptAsItsRoute_withoutWhatANewItemStartedWith() {
        assertNull(LastVisitedPreferences.getLastRoute(context))

        LastVisitedPreferences.setLastVisited(context, Screen.Note(5, backToNotes = true))
        assertEquals("note/5", LastVisitedPreferences.getLastRoute(context))

        LastVisitedPreferences.setLastVisited(context, Screen.NewNote("Private", "words"))
        assertEquals("new-note", LastVisitedPreferences.getLastRoute(context))
    }
}

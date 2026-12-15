package com.example.multi.util

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.Section
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The last calendar and the last screen, as they're kept between launches. */
@RunWith(RobolectricTestRunner::class)
class LastScreenPreferencesTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val crashHandler = Thread.getDefaultUncaughtExceptionHandler()

    @After
    fun tearDown() = Thread.setDefaultUncaughtExceptionHandler(crashHandler)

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

        LastVisitedPreferences.setLastVisited(context, Screen.Note(5), Section.NOTES)
        assertEquals("note/5", LastVisitedPreferences.getLastRoute(context))

        LastVisitedPreferences.setLastVisited(context, Screen.NewNote("Private", "words"), Section.NOTES)
        assertEquals("new-note", LastVisitedPreferences.getLastRoute(context))
    }

    @Test
    fun theLastScreensSection_isKept_andForgotten() {
        assertNull(LastVisitedPreferences.getLastSection(context))

        LastVisitedPreferences.setLastVisited(context, Screen.Note(5), Section.CALENDAR)
        assertEquals(Section.CALENDAR, LastVisitedPreferences.getLastSection(context))

        LastVisitedPreferences.forget(context)
        assertNull(LastVisitedPreferences.getLastRoute(context))
        assertNull(LastVisitedPreferences.getLastSection(context))
    }

    /** Or a screen that can't open would crash the app at every start. */
    @Test
    fun afterACrash_theLastScreenIsForgotten_andTheAppEndsAsBefore() {
        val ended = mutableListOf<Throwable>()
        Thread.setDefaultUncaughtExceptionHandler { _, exception -> ended += exception }
        LastVisitedPreferences.forgetOnCrash(context)
        val handler = Thread.getDefaultUncaughtExceptionHandler()
        LastVisitedPreferences.forgetOnCrash(context) // The activity starts more than once.
        assertSame(handler, Thread.getDefaultUncaughtExceptionHandler())
        LastVisitedPreferences.setLastVisited(context, Screen.Notes, Section.NOTES)

        val crash = IllegalStateException("boom")
        Thread.getDefaultUncaughtExceptionHandler()?.uncaughtException(Thread.currentThread(), crash)

        assertNull(LastVisitedPreferences.getLastRoute(context))
        assertEquals(listOf<Throwable>(crash), ended)
    }
}

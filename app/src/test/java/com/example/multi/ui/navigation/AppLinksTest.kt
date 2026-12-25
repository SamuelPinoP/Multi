package com.example.multi.ui.navigation

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.multi.MainActivity
import com.example.multi.ui.calendar.CalendarView
import com.example.multi.ui.voice.EventPrefill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate

/** The screens that the widget and the notifications open from outside the app. */
@RunWith(RobolectricTestRunner::class)
class AppLinksTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val reminder = Screen.Calendar(day = LocalDate.of(2026, 12, 7))
    private val linked = listOf(
        Screen.Notes, Screen.Note(5), Screen.AudioNote(), reminder, Screen.WeeklyGoals(), Screen.Chat("site"), Screen.Chat("trip"),
    )

    @Test
    fun aLink_opensTheAppsOnlyActivity_onItsScreen() {
        linked.forEach { screen ->
            val intent = linkIntent(context, screen)
            assertEquals(MainActivity::class.java.name, intent.component?.className)
            assertEquals(screen, linkedScreen(intent.data))
        }
    }

    @Test
    fun pendingIntentsToDifferentScreens_staySeparate() {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pending = linked.map { PendingIntent.getActivity(context, 0, linkIntent(context, it), flags) }

        // Each still opens its own screen after the others were made.
        assertEquals(linked, pending.map { linkedScreen(shadowOf(it).savedIntent.data) })
    }

    @Test
    fun aReminder_closesWhatWasOpen_andTheWidgetOpensOverIt() {
        val reminder = linkIntent(context, reminder, startOver = true).flags
        val widget = linkIntent(context, Screen.Notes).flags

        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK, reminder)
        assertEquals(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
            widget,
        )
        assertNotEquals(reminder, widget)
    }

    @Test
    fun aLinkCannotFillAnythingIn() {
        assertThrows(IllegalStateException::class.java) {
            linkIntent(context, Screen.Calendar(newEvent = EventPrefill("From another app")))
        }
        assertThrows(IllegalStateException::class.java) {
            linkIntent(context, reminder.copy(newEvent = EventPrefill("From another app")))
        }
        assertEquals(Screen.Calendar(), linkedScreen(Uri.parse("multi://open/calendar?create=true&title=Hello")))
    }

    @Test
    fun aReminderShownBeforeAnUpdate_opensTheAgenda() {
        assertEquals(Screen.Calendar(view = CalendarView.AGENDA), linkedScreen(Uri.parse("multi://open/events")))
    }

    @Test
    fun aLinkToADayThatIsNone_opensTheCalendar() {
        assertEquals(Screen.Calendar(), linkedScreen(Uri.parse("multi://open/calendar/someday")))
    }

    @Test
    fun anythingElse_isNotALink() {
        listOf(
            null,
            "",
            "multi://open",
            "multi://open/new-note?title=Hello",
            "multi://open/note",
            "multi://open/note/five",
            "multi://open/chat",
            "multi://open/chat/a%2Fb",
            "multi://elsewhere/notes",
            "https://open/notes",
            "android-app://androidx.navigation/notes",
        ).forEach { assertNull(it, linkedScreen(it?.let(Uri::parse))) }
    }

    @Test
    fun theManifestHasOneActivity() {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_ACTIVITIES)
        val ours = info.activities.orEmpty().map { it.name }.filter { it.startsWith("com.example.multi.") }

        assertEquals(listOf(MainActivity::class.java.name), ours)
    }
}

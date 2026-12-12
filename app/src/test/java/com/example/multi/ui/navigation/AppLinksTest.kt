package com.example.multi.ui.navigation

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.multi.MainActivity
import com.example.multi.ui.voice.EventPrefill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** The screens that the widget and the notifications open from outside the app. */
@RunWith(RobolectricTestRunner::class)
class AppLinksTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val linked = listOf(Screen.Notes, Screen.Note(5), Screen.AudioNote, Screen.Events(), Screen.WeeklyGoals())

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
        val reminder = linkIntent(context, Screen.Events(), startOver = true).flags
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
            linkIntent(context, Screen.Events(newEvent = EventPrefill("From another app")))
        }
        assertEquals(Screen.Events(), linkedScreen(Uri.parse("multi://open/events?create=true&title=Hello")))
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

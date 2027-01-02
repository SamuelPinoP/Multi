package com.example.multi

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteCantOpenDatabaseException
import androidx.test.core.app.ApplicationProvider
import com.example.multi.data.WeeklyGoalsRepository
import com.example.multi.testutil.FakeWeeklyGoalsRepository
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.linkedScreen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate

/** The midnight "Daily Activities" reminder reads the goals through the repository, and each reminder opens its screen and shows the logo. */
@RunWith(RobolectricTestRunner::class)
class NotificationReceiverTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private val notifications: List<Notification>
        get() = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications

    private fun goal(frequency: Int, days: String) =
        WeeklyGoal(id = 1, header = "Run", frequency = frequency, weekNumber = 50, dayStates = days)

    @Test
    fun dailyReminder_showsWhileAGoalHasDaysLeft() = runBlocking {
        val repository = FakeWeeklyGoalsRepository(listOf(goal(frequency = 3, days = "C------")))

        NotificationReceiver().showDailyActivityReminder(context, repository)

        val notification = notifications.single()
        assertEquals("Daily Activities", notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals(
            "You have daily activities to do.",
            notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString(),
        )
        assertEquals(Screen.WeeklyGoals(), linkedScreen(shadowOf(notification.contentIntent).savedIntent.data))
    }

    @Test
    fun dailyReminder_staysQuiet_onceEveryGoalIsDone() = runBlocking {
        val repository = FakeWeeklyGoalsRepository(listOf(goal(frequency = 1, days = "C------")))

        NotificationReceiver().showDailyActivityReminder(context, repository)

        assertTrue(notifications.isEmpty())
    }

    @Test
    fun dailyReminder_staysQuiet_whenTheGoalsCantBeRead() = runBlocking {
        val goals = FakeWeeklyGoalsRepository(listOf(goal(frequency = 3, days = "C------")))
        val repository = object : WeeklyGoalsRepository by goals {
            override suspend fun getGoals(): List<WeeklyGoal> = throw SQLiteCantOpenDatabaseException()
        }

        NotificationReceiver().showDailyActivityReminder(context, repository)

        assertTrue(notifications.isEmpty())
    }

    @Test
    fun anEventsReminder_opensTheCalendarOnItsDay_alsoWhileADailyReminderIsShown() = runBlocking {
        val repository = FakeWeeklyGoalsRepository(listOf(goal(frequency = 3, days = "C------")))
        NotificationReceiver().showDailyActivityReminder(context, repository)
        NotificationReceiver().onReceive(
            context,
            Intent().putExtra("event_type", "event_reminder").putExtra("title", "Dentist").putExtra("description", "At 5"),
        )

        val screens = notifications.map { linkedScreen(shadowOf(it.contentIntent).savedIntent.data) }
        assertEquals(setOf(Screen.WeeklyGoals(), Screen.Calendar(day = LocalDate.now())), screens.toSet())
    }

    /** Events can have their reminders at the same moment, and each has to show. */
    @Test
    fun remindersInTheSameMillisecond_allShow() {
        repeat(20) { NotificationReceiver().onReceive(context, Intent().putExtra("event_type", "event_reminder")) }

        assertEquals(20, notifications.size)
    }

    @Test
    fun everyReminder_showsTheLogo() = runBlocking {
        val repository = FakeWeeklyGoalsRepository(listOf(goal(frequency = 3, days = "C------")))
        NotificationReceiver().showDailyActivityReminder(context, repository)
        NotificationReceiver().onReceive(
            context,
            Intent().putExtra("event_type", "event_reminder").putExtra("title", "Dentist").putExtra("description", "At 5"),
        )

        assertEquals(2, notifications.size)
        notifications.forEach {
            assertEquals(R.drawable.ic_logo, it.smallIcon.resId)
            assertEquals(context.getColor(R.color.logo), it.color)
        }
    }
}

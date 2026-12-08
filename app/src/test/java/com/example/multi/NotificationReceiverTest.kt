package com.example.multi

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.multi.testutil.FakeWeeklyGoalsRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** The midnight "Daily Activities" reminder reads the goals through the repository. */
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
        assertEquals(
            WeeklyGoalsActivity::class.java.name,
            shadowOf(notification.contentIntent).savedIntent.component?.className,
        )
    }

    @Test
    fun dailyReminder_staysQuiet_onceEveryGoalIsDone() = runBlocking {
        val repository = FakeWeeklyGoalsRepository(listOf(goal(frequency = 1, days = "C------")))

        NotificationReceiver().showDailyActivityReminder(context, repository)

        assertTrue(notifications.isEmpty())
    }
}

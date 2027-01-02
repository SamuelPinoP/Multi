package com.example.multi

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteCantOpenDatabaseException
import androidx.test.core.app.ApplicationProvider
import com.example.multi.data.DueReminders
import com.example.multi.data.EventsRepository
import com.example.multi.di.ServiceLocator
import com.example.multi.testutil.FakeEventReminders
import com.example.multi.testutil.FakeEventsRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CopyOnWriteArrayList

/** A restart of the phone clears every alarm, so the app sets the events' reminders again, or the next time that it opens ([DueReminders]). */
@RunWith(RobolectricTestRunner::class)
class BootReceiverTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val dentist = Event(id = 1, title = "Dentist", description = "").apply { setNotificationTime(9, 30) }
    private val reminders = FakeEventReminders()

    /** Whether the phone's database can't be opened. */
    @Volatile
    private var fails = false

    /** Whether the receiver got as far as reading the events. */
    @Volatile
    private var hasRead = false

    /** What would have ended the app. */
    private val uncaught = CopyOnWriteArrayList<Throwable>()
    private val handler = Thread.getDefaultUncaughtExceptionHandler()

    @Before
    fun setUp() {
        val events = FakeEventsRepository(listOf(dentist))
        ServiceLocator.setEventsRepository(object : EventsRepository by events {
            override suspend fun getEvents(): List<Event> {
                hasRead = true
                return if (fails) throw SQLiteCantOpenDatabaseException() else events.getEvents()
            }
        })
        ServiceLocator.setEventReminders(reminders)
        Thread.setDefaultUncaughtExceptionHandler { _, e -> uncaught += e }
    }

    @After
    fun tearDown() {
        Thread.setDefaultUncaughtExceptionHandler(handler)
        ServiceLocator.reset()
    }

    private fun restart() = BootReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))

    /** Waits until [isDone], for up to [ms]. The receiver does its work on a thread of its own. */
    private fun waitFor(ms: Int = 10_000, isDone: () -> Boolean) {
        repeat(ms / 25) { if (!isDone()) Thread.sleep(25) }
    }

    @Test
    fun aRestart_setsTheRemindersAgain() {
        restart()
        waitFor { reminders.scheduled.isNotEmpty() }
        assertEquals(mapOf(1L to dentist), reminders.scheduled)
    }

    /** Android starts the app for this, maybe while the person opens it (#1018). */
    @Test
    fun aRestart_withADatabaseThatCantBeRead_doesntEndTheApp_andTheNextTimeItOpensSetsTheReminders() = runBlocking {
        fails = true
        restart()
        waitFor { hasRead }
        waitFor(ms = 500) { uncaught.isNotEmpty() }
        assertEquals(emptyList<Throwable>(), uncaught)

        open()
        assertTrue("It can't be read yet", reminders.scheduled.isEmpty())
        fails = false
        open()
        assertEquals(mapOf(1L to dentist), reminders.scheduled)
    }

    /** Otherwise each start would put an event of every other week off once more. */
    @Test
    fun openingTheApp_setsNothing_whenNothingIsDue() = runBlocking {
        open()
        assertTrue(reminders.scheduled.isEmpty())

        ServiceLocator.provideDueReminders(context).onRestart()
        reminders.scheduled.clear()
        open()
        assertTrue("They're set already", reminders.scheduled.isEmpty())
    }

    /** What the app does each time that it opens. */
    private suspend fun open() = ServiceLocator.provideDueReminders(context).setAgain()
}

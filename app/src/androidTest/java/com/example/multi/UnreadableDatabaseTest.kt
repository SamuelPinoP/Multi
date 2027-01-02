package com.example.multi

import android.content.Intent
import android.os.SystemClock
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.multi.data.EventDatabase
import com.example.multi.data.EventReminders
import com.example.multi.data.OpenTogether
import com.example.multi.data.RoomEventsRepository
import com.example.multi.data.RoomTasksRepository
import com.example.multi.data.account.AccountStatus
import com.example.multi.di.ServiceLocator
import com.example.multi.testutil.FakeAiMultiAccount
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.Section
import com.example.multi.util.LastVisitedPreferences
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

/**
 * The app on a phone that can't open its database (#1018), which Android starts for a restart as well: the app stays open and
 * its pages say so. Try again shows everything once it can be opened, and sets the reminders that the restart cleared.
 *
 * Everything the app reads comes from that database here, unlike in [FailedPagesTest]: also what no page shows.
 */
@RunWith(AndroidJUnit4::class)
class UnreadableDatabaseTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private val scheduled = ConcurrentHashMap.newKeySet<String>()

    private val wholePage = hasText("We couldn’t load this page.") and isHeading()
    private val tryAgain = hasText("Try again") and hasClickAction()

    /** What `adb shell chmod` does to the database's files: the phone can't open them, and they stay as they are. */
    private fun setReadable(isReadable: Boolean) {
        val files = listOf("", "-wal", "-shm").map { File(context.getDatabasePath(NAME).path + it) }.filter { it.exists() }
        files.forEach { it.setReadable(isReadable) && it.setWritable(isReadable) }
        assertEquals(isReadable, files.first().canRead())
    }

    @Before
    fun setUp() {
        LastVisitedPreferences.forget(context)
        context.deleteDatabase(NAME)
        EventDatabase.build(context, NAME).let { database ->
            runBlocking {
                RoomTasksRepository(database, ServiceLocator.provideAttachedFiles(context))
                    .insert(Task(title = "Pay the rent", dueDate = LocalDate.now()))
                RoomEventsRepository(database).insert(
                    Event(title = "Dentist", description = "", date = LocalDate.now().plusDays(7).toString()).apply { setNotificationTime(9, 0) },
                )
            }
            database.close()
        }
        setReadable(false)
        ServiceLocator.reset()
        EventDatabase.setInstance(EventDatabase.build(context, NAME))
        ServiceLocator.setAiMultiAccount(FakeAiMultiAccount().apply { status.value = AccountStatus.SignedOut })
        ServiceLocator.setEventReminders(object : EventReminders {
            override fun canScheduleExactAlarms() = true
            override fun schedule(event: Event) = true.also { scheduled += event.title }
            override fun cancel(event: Event) = Unit
            override fun clearShown() = Unit
        })
    }

    @After
    fun tearDown() {
        setReadable(true)
        ServiceLocator.reset()
        EventDatabase.setInstance(null)
        LastVisitedPreferences.forget(context)
        context.deleteDatabase(NAME)
    }

    private fun waitFor(node: SemanticsMatcher) {
        composeRule.waitUntil(TIMEOUT_MS) { composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty() }
        composeRule.waitForIdle()
    }

    /** Waits until the page in front says that it can't load, then taps Try again, with a database that can be opened. */
    private fun tryAgain() {
        waitFor(wholePage)
        setReadable(true)
        SystemClock.sleep(2 * OpenTogether.SHARED_MS) // A person needs longer than that to read the page and to tap.
        composeRule.onNode(tryAgain).tap()
    }

    @Test
    fun theAppStaysOpen_andTryAgainBringsEverythingBack() {
        BootReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor(wholePage)
            assertEquals(emptySet<String>(), scheduled)

            tryAgain()
            waitFor(hasContentDescription("Pay the rent", substring = true) and hasClickAction())
            composeRule.waitUntil(TIMEOUT_MS) { scheduled == setOf("Dentist") }
        }
    }

    /** What is not in the person's account has its own page, which the app opens on here. */
    @Test
    fun whatIsOnlyOnThisPhone_saysSoToo() {
        LastVisitedPreferences.setLastVisited(context, Screen.OnlyHere, Section.SETTINGS)
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor(hasText("Only on this phone") and !hasClickAction())
            tryAgain()
            waitFor(hasText("What you leave out of your account when you sign in waits here."))
        }
    }

    private companion object {
        const val NAME = "unreadable.db"
    }
}

package com.example.multi

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.example.multi.data.EventDatabase
import com.example.multi.data.EventsRepository
import com.example.multi.data.NotesRepository
import com.example.multi.data.RoomEventsRepository
import com.example.multi.data.RoomNotesRepository
import com.example.multi.data.RoomTasksRepository
import com.example.multi.data.RoomWeeklyGoalsRepository
import com.example.multi.data.TasksRepository
import com.example.multi.data.WeeklyGoalsRepository
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.navigation.Screen
import com.example.multi.util.LastVisitedPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.time.LocalDate

/** In the app, pages whose list the phone's database doesn't give (#915): each of them says so, and Try again reads it. */
@RunWith(AndroidJUnit4::class)
class FailedPagesTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var database: EventDatabase

    @Volatile
    private var fails = true

    private fun <T> Flow<T>.whenItWorks(): Flow<T> = onStart { if (fails) throw IOException("disk I/O error") }

    @Before
    fun setUp() {
        LastVisitedPreferences.forget(context)
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        val notes = RoomNotesRepository(database, ServiceLocator.provideAttachedFiles(context))
        val events = RoomEventsRepository(database)
        val goals = RoomWeeklyGoalsRepository(database)
        val tasks = RoomTasksRepository(database, ServiceLocator.provideAttachedFiles(context))
        runBlocking {
            tasks.insert(Task(title = "Pay the rent", dueDate = LocalDate.now()))
            tasks.insertProject(Project(uuid = "garden", name = "Garden", color = "#16a34a"))
            notes.insert(Note(header = "Groceries", content = "Milk"))
            goals.insert(WeeklyGoal(header = "Run", frequency = 3, remaining = 3, ))
            events.insert(Event(title = "Dentist", description = "", date = LocalDate.now().toString()))
        }
        ServiceLocator.setNotesRepository(object : NotesRepository by notes {
            override fun observeNotes() = notes.observeNotes().whenItWorks()
        })
        ServiceLocator.setAudioRecorder(null) // Makes the app's recorder again, with these notes.
        ServiceLocator.setEventsRepository(object : EventsRepository by events {
            override fun observeEvents() = events.observeEvents().whenItWorks()
        })
        ServiceLocator.setWeeklyGoalsRepository(object : WeeklyGoalsRepository by goals {
            override fun observeGoals() = goals.observeGoals().whenItWorks()
        })
        ServiceLocator.setTasksRepository(object : TasksRepository by tasks {
            override fun observeTasks() = tasks.observeTasks().whenItWorks()
            override fun observeProjects() = tasks.observeProjects().whenItWorks()
        })
    }

    @After
    fun tearDown() {
        instrumentation.runOnMainSync {
            val monitor = ActivityLifecycleMonitorRegistry.getInstance()
            Stage.entries.flatMap { monitor.getActivitiesInStage(it) }.forEach { it.finish() }
        }
        ServiceLocator.setNotesRepository(null)
        ServiceLocator.setAudioRecorder(null)
        ServiceLocator.setEventsRepository(null)
        ServiceLocator.setWeeklyGoalsRepository(null)
        ServiceLocator.setTasksRepository(null)
        database.close()
    }

    private fun waitFor(node: SemanticsMatcher) {
        composeRule.waitUntil(TIMEOUT_MS) { composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty() }
        composeRule.waitForIdle()
    }

    private fun tap(node: SemanticsMatcher) {
        waitFor(node)
        composeRule.onNode(node).tap()
    }

    private fun tab(name: String) = hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    private val wholePage = hasText("We couldn’t load this page.") and isHeading()
    private val tryAgain = hasText("Try again") and hasClickAction()

    /** On the page in front: waits for what it says while its list can't be read, then tries again, with a list that can be. */
    private fun assertTriesAgain(says: SemanticsMatcher, again: SemanticsMatcher, shows: SemanticsMatcher) {
        fails = true
        instrumentation.runOnMainSync { ServiceLocator.reading.again() } // The last page's Try again read this one's list too (#1018).
        waitFor(says)
        fails = false
        tap(again)
        waitFor(shows)
        composeRule.onNode(says).assertDoesNotExist()
        fails = true
    }

    @Test
    fun eachPage_saysThatItsListCouldNotBeRead_andTryAgainReadsIt() {
        ActivityScenario.launch(MainActivity::class.java)
        val rent = hasContentDescription("Pay the rent", substring = true) and hasClickAction()
        assertTriesAgain(wholePage, tryAgain, rent)

        fun line(words: String) = hasText("$words Try again") and hasClickAction()
        tap(tab("Tasks"))
        line("Could not load tasks.").let { assertTriesAgain(it, it, rent) }
        tap(tab("Calendar"))
        line("Could not load events.").let { assertTriesAgain(it, it, hasContentDescription("Dentist", substring = true)) }
        tap(tab("Projects"))
        line("Could not load projects.").let { assertTriesAgain(it, it, hasText("Garden")) }

        composeRule.openLink(Screen.Notes)
        assertTriesAgain(wholePage, tryAgain, hasText("Groceries"))
        composeRule.openLink(Screen.WeeklyGoals())
        line("Could not load your goals.").let { assertTriesAgain(it, it, hasText("Run")) }
    }
}

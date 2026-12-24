package com.example.multi

import android.Manifest
import android.os.Build
import android.text.format.DateFormat
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.example.multi.data.EventDatabase
import com.example.multi.data.PrivateAudioFiles
import com.example.multi.data.RoomEventsRepository
import com.example.multi.data.RoomNotesRepository
import com.example.multi.data.RoomTasksRepository
import com.example.multi.data.RoomWeeklyGoalsRepository
import com.example.multi.di.ServiceLocator
import com.example.multi.util.LastVisitedPreferences
import com.example.multi.util.formatTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.time.LocalTime

/**
 * The Trash (#764): the deleted notes, events and tasks in one list, opening
 * one to read it, and putting it back or deleting it forever. Everything is
 * kept in memory, not among the phone's, and was deleted some days ago.
 */
@RunWith(AndroidJUnit4::class)
class TrashTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var database: EventDatabase
    private lateinit var notes: RoomNotesRepository
    private lateinit var events: RoomEventsRepository
    private lateinit var tasks: RoomTasksRepository

    /** The repositories' clock, which [daysAgo] turns back. */
    private var daysBack = 0
    private fun clock() = System.currentTimeMillis() - daysBack * DAY_MILLIS - HOUR_MILLIS

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context)
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        val recordings = PrivateAudioFiles(File(context.cacheDir, "trash-test"))
        notes = RoomNotesRepository(database, recordings, ServiceLocator.provideAttachedFiles(context), now = ::clock)
        events = RoomEventsRepository(database, now = ::clock)
        tasks = RoomTasksRepository(database, ServiceLocator.provideAttachedFiles(context), now = ::clock)
        ServiceLocator.setNotesRepository(notes)
        ServiceLocator.setAudioFiles(recordings)
        ServiceLocator.setAudioRecorder(null) // Makes the app's recorder again, with this folder.
        ServiceLocator.setEventsRepository(events)
        ServiceLocator.setTasksRepository(tasks)
        ServiceLocator.setWeeklyGoalsRepository(RoomWeeklyGoalsRepository(database))
    }

    @After
    fun tearDown() {
        instrumentation.runOnMainSync {
            val monitor = ActivityLifecycleMonitorRegistry.getInstance()
            Stage.entries.flatMap { monitor.getActivitiesInStage(it) }.forEach { it.finish() }
        }
        ServiceLocator.setNotesRepository(null)
        ServiceLocator.setAudioFiles(null)
        ServiceLocator.setAudioRecorder(null)
        ServiceLocator.setEventsRepository(null)
        ServiceLocator.setTasksRepository(null)
        ServiceLocator.setWeeklyGoalsRepository(null)
        LastVisitedPreferences.forget(context) // So the next test's app opens on the home screen.
        database.close()
    }

    /** Runs [change] as the person would have [days] days ago. */
    private fun daysAgo(days: Int, change: suspend () -> Unit) {
        daysBack = days
        runBlocking { change() }
        daysBack = 0
    }

    private fun trashNote(title: String, text: String, daysAgo: Int) = daysAgo(daysAgo) {
        notes.moveToTrash(listOf(checkNotNull(notes.getNote(notes.insert(Note(header = title, content = text))))))
    }

    private fun trashEvent(event: Event, daysAgo: Int) = daysAgo(daysAgo) {
        events.moveToTrash(event.copy(id = events.insert(event)))
    }

    private fun trashTask(task: Task, daysAgo: Int) = daysAgo(daysAgo) { tasks.moveToTrash(tasks.insert(task)) }

    private val piano = Event(
        title = "Piano lessons", description = "Bring the blue book.", date = "Every Monday", address = "2 Elm St", startTime = LocalTime.of(17, 0),
    )

    /** A note, an event and a task, deleted one after the other. */
    private fun trashOneOfEach() {
        trashNote("Summer recipes", "Gazpacho and lemon ice.", daysAgo = 27)
        trashEvent(piano, daysAgo = 10)
        trashTask(Task(title = "Book the hotel"), daysAgo = 4)
    }

    private fun waitFor(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) {
        try {
            composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty()
        } catch (e: IllegalStateException) {
            false // The activity hasn't drawn yet.
        }
    }

    private fun waitFor(text: String) = waitFor(hasText(text))

    private fun waitUntilGone(text: String) = composeRule.waitUntil(TIMEOUT_MS) {
        composeRule.onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty()
    }

    private val explanation = hasText("Deleted items stay 30 days", substring = true)

    /** Opens the app, and the Trash from its menu, once it shows [what]. */
    private fun openTrash(what: String): ActivityScenario<MainActivity> {
        val app = ActivityScenario.launch(MainActivity::class.java)
        waitFor(hasText("Good ", substring = true))
        composeRule.onNodeWithContentDescription("Open the menu").performClick()
        val item = hasText("Trash") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)
        waitFor(item)
        composeRule.onNode(item).performClick()
        waitFor(explanation)
        waitFor(what)
        return app
    }

    /** Presses what TalkBack reads as [name], which fails when TalkBack couldn't press it. */
    private fun tap(name: String) = composeRule.onNode((hasText(name) or hasContentDescription(name)) and hasClickAction()).performClick()

    /** Presses [button] in the dialog that asks first. */
    private fun answer(button: String) =
        composeRule.onNode(hasText(button) and hasClickAction() and hasAnyAncestor(isDialog())).performClick()

    /** A segment of the filter. The Notes tab and the Tasks tab have the same words, at the bottom of the screen. */
    private fun segment(name: String) = hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and
        SemanticsMatcher("is in the filter") { node -> node.parent?.children.orEmpty().any { "All" in it.texts() } }

    private fun SemanticsNode.texts(): List<String> =
        config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } + children.flatMap { it.texts() }

    private fun assertListed(vararg titles: String) {
        titles.forEach { waitFor(it) }
        val tops = titles.map { composeRule.onNode(hasText(it) and hasClickAction()).fetchSemanticsNode().boundsInRoot.top }
        assertEquals("Not in this order: ${titles.toList()}", tops.sorted(), tops)
    }

    @Test
    fun everythingDeleted_isInOneList_theLastOneFirst_withItsKindAndDaysLeft() {
        trashOneOfEach()
        openTrash("Book the hotel")

        assertListed("Book the hotel", "Piano lessons", "Summer recipes")
        listOf("Book the hotel" to "Task, 26 days left", "Piano lessons" to "Event, 20 days left", "Summer recipes" to "Note, 3 days left")
            .forEach { (title, said) -> composeRule.onNode(hasText(title) and hasContentDescription(said)).assertExists() }
    }

    @Test
    fun restore_putsEachKindBack_andSaysSo_untilTheTrashIsEmpty() {
        trashOneOfEach()
        openTrash("Book the hotel")

        listOf("Book the hotel" to "Task restored.", "Piano lessons" to "Event restored.", "Summer recipes" to "Note restored.")
            .forEach { (title, said) ->
                tap("Restore $title")
                waitFor(said)
                waitUntilGone(title)
            }

        waitFor("The trash is empty")
        composeRule.onNode(hasText("Empty trash")).assertDoesNotExist()
        runBlocking {
            assertEquals(listOf("Summer recipes"), notes.getNotes().map { it.header })
            assertEquals(listOf("Piano lessons"), events.getEvents().map { it.title })
            assertEquals(listOf("Book the hotel"), tasks.observeTasks().first().map { it.title })
        }
    }

    @Test
    fun theFilter_showsOneKind_andItsButtonDeletesOnlyThatKind_afterAsking() {
        trashOneOfEach()
        openTrash("Book the hotel")

        composeRule.onNode(segment("Notes")).performClick()
        waitUntilGone("Book the hotel")
        waitUntilGone("Piano lessons")
        composeRule.onNode(segment("Notes")).assertIsSelected()
        tap("Delete all")
        waitFor("Delete 1 note forever?")
        answer("Cancel")
        waitFor("Summer recipes")

        tap("Delete all")
        waitFor("Delete 1 note forever?")
        answer("Delete forever")
        waitFor("Deleted forever.")
        waitFor("No deleted notes")

        composeRule.onNode(segment("All")).performClick()
        assertListed("Book the hotel", "Piano lessons")
        tap("Empty trash")
        waitFor("It deletes 1 event and 1 task forever. This can’t be undone.")
        answer("Empty trash")
        waitFor("Trash emptied.")
        waitFor("The trash is empty")
        runBlocking {
            assertTrue(notes.getNotes().isEmpty() && events.getEvents().isEmpty() && tasks.observeTasks().first().isEmpty())
        }
    }

    @Test
    fun aDeletedTask_opensToRead_andIsDeletedForever_onlyOnceThePersonSaysSo() {
        val today = LocalDate.now()
        daysAgo(5) {
            val trip = tasks.insertProject(Project(uuid = "", name = "Trip", color = null))
            val bookings = tasks.createLabel("Bookings", projectUuid = trip.uuid)
            val hotel = Task(
                title = "Book the hotel", description = "Near the station.", status = TaskStatus.IN_PROGRESS,
                priority = TaskPriority.HIGH, dueDate = today, projectUuid = trip.uuid, labelUuids = setOf(bookings.uuid),
            )
            tasks.moveToTrash(tasks.insert(hotel))
        }
        trashNote("Summer recipes", "Gazpacho and lemon ice.", daysAgo = 2)
        openTrash("Book the hotel")

        tap("Book the hotel")
        waitFor("Deleted task")
        listOf("Near the station.", "25 days left", "High priority", "In progress", "Trip", "Bookings").forEach { waitFor(it) }
        waitFor(hasText("Due ", substring = true))
        tap("Delete forever")
        waitFor("Delete this task forever?")
        answer("Cancel")
        waitUntilGone("Delete this task forever?")
        runBlocking { assertEquals(1, tasks.observeTrash().first().size) }

        tap("Delete forever")
        waitFor("Delete this task forever?")
        answer("Delete forever")
        waitFor("Deleted forever.")
        waitUntilGone("Book the hotel")
        waitFor("Summer recipes")
        runBlocking {
            assertTrue(tasks.observeTrash().first().isEmpty())
            assertTrue(tasks.observeTasks().first().isEmpty())
        }
    }

    @Test
    fun aDeletedEvent_opensToRead_alsoWhenAndroidMakesTheActivityAgain_andRestoreBringsItBack() {
        trashOneOfEach()
        val app = openTrash("Piano lessons")
        composeRule.onNode(segment("Events")).performClick()
        waitUntilGone("Book the hotel")

        tap("Piano lessons")
        waitFor("Deleted event")
        app.recreate()
        waitFor("Deleted event")
        val five = formatTime(LocalTime.of(17, 0), DateFormat.is24HourFormat(context))
        listOf("Bring the blue book.", "20 days left", "Every Monday", five, "2 Elm St", "Open in Maps").forEach { waitFor(it) }
        tap("Restore")
        waitFor("Event restored.")

        waitFor("No deleted events") // Still only the events.
        runBlocking { assertEquals(listOf(piano.address to piano.startTime), events.getEvents().map { it.address to it.startTime }) }
    }

    @Test
    fun aDeletedNote_opensOnItsPage_whereItIsRestored_orDeletedForever() {
        trashNote("Summer recipes", "Gazpacho and lemon ice.", daysAgo = 27)
        trashNote("Old packing list", "Sweaters.", daysAgo = 1)
        openTrash("Summer recipes")

        tap("Summer recipes")
        waitFor("Gazpacho and lemon ice.")
        waitFor("3 days left")
        tap("More options")
        waitFor("Restore")
        tap("Restore")
        waitFor("Note restored.")
        waitFor(explanation) // Back in the Trash.
        waitUntilGone("Summer recipes")

        tap("Old packing list")
        waitFor("Sweaters.")
        tap("More options")
        waitFor("Delete forever")
        tap("Delete forever")
        waitFor("Delete this note forever?")
        answer("Delete forever")
        waitFor("Deleted forever.")
        waitFor("The trash is empty")
        runBlocking { assertEquals(listOf("Summer recipes"), notes.getNotes().map { it.header }) }
    }

    @Test
    fun trashInTheNotesMenu_showsTheDeletedNotes_overTheNotesTab() {
        trashOneOfEach()
        ActivityScenario.launch(MainActivity::class.java)
        waitFor(hasText("Good ", substring = true))
        composeRule.onNode(hasText("Notes") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
        waitFor("No notes yet")

        tap("More options")
        waitFor("Trash")
        tap("Trash")
        waitFor("Summer recipes")
        composeRule.onNode(segment("Notes")).assertIsSelected()
        composeRule.onNode(hasText("Piano lessons")).assertDoesNotExist()

        tap("Back")
        waitFor("No notes yet")
    }

    private companion object {
        const val TIMEOUT_MS = 15_000L
        const val HOUR_MILLIS = 60 * 60 * 1000L
        const val DAY_MILLIS = 24 * HOUR_MILLIS
    }
}

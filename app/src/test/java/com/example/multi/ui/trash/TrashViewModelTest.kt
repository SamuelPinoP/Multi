package com.example.multi.ui.trash

import com.example.multi.Event
import com.example.multi.Label
import com.example.multi.Note
import com.example.multi.Project
import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.TrashedEvent
import com.example.multi.TrashedNote
import com.example.multi.TrashedTask
import com.example.multi.data.TasksRepository
import com.example.multi.testutil.FakeEventReminders
import com.example.multi.testutil.FakeEventsRepository
import com.example.multi.testutil.FakeNotesRepository
import com.example.multi.testutil.FakeTasksRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The Trash (#764): the deleted notes, events and tasks in one list, and what can be done with them. */
@OptIn(ExperimentalCoroutinesApi::class)
class TrashViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val day = 24L * 60 * 60 * 1000
    private val now = 100 * day

    private fun note(id: Long, deletedDaysAgo: Long) = TrashedNote(
        id = id,
        header = "Note $id",
        content = "Text $id",
        created = id,
        deleted = now - deletedDaysAgo * day,
        attachmentUri = "content://docs/$id",
    )

    private fun event(id: Long, deletedDaysAgo: Long) = TrashedEvent(
        id = id,
        title = "Event $id",
        description = "About $id",
        date = "2026-12-1$id",
        address = "Street $id",
        deleted = now - deletedDaysAgo * day,
    )

    private val trip = Project(uuid = "project", name = "Trip", color = null)

    private fun task(id: Long, deletedDaysAgo: Long) = TrashedTask(
        Task(id = id, title = "Task $id", priority = TaskPriority.HIGH, projectUuid = trip.uuid),
        deleted = now - deletedDaysAgo * day,
    )

    private val dentist = Event(
        id = 4, title = "Dentist", description = "", date = "2026-12-20",
        notificationHour = 9, notificationMinute = 30, notificationEnabled = true,
    )

    // The same IDs in each kind, as on a phone.
    private var notes = FakeNotesRepository(
        initialTrash = listOf(note(1, deletedDaysAgo = 3), note(2, deletedDaysAgo = 6)),
        now = { now },
    )
    private var events = FakeEventsRepository(
        initialTrash = listOf(event(1, deletedDaysAgo = 2), event(2, deletedDaysAgo = 5)),
        now = { now },
    )
    private var tasks = FakeTasksRepository(
        projects = listOf(trip),
        initialTrash = listOf(task(1, deletedDaysAgo = 1), task(2, deletedDaysAgo = 4)),
        now = { now },
    )
    private val reminders = FakeEventReminders()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.subscribedViewModel(tasks: TasksRepository = this@TrashViewModelTest.tasks): TrashViewModel {
        val viewModel = TrashViewModel(notes, events, tasks, reminders)
        viewModel.uiState.launchIn(backgroundScope)
        advanceUntilIdle()
        return viewModel
    }

    private val TrashViewModel.titles get() = uiState.value.items.map { it.title }

    private fun TrashViewModel.item(title: String) = uiState.value.items.single { it.title == title }

    private fun assertNothingIsInUse() {
        assertTrue(notes.currentNotes.isEmpty())
        assertTrue(events.currentEvents.isEmpty())
        assertTrue(tasks.currentTasks.isEmpty())
    }

    @Test
    fun theTrash_listsEveryKind_theLastOneDeletedFirst() = runTest(dispatcher) {
        val viewModel = subscribedViewModel()

        assertFalse(viewModel.uiState.value.isLoading)
        assertEquals(listOf("Task 1", "Event 1", "Note 1", "Task 2", "Event 2", "Note 2"), viewModel.titles)
        assertEquals(trip, (viewModel.item("Task 1") as DeletedTask).project)
    }

    @Test
    fun whatHasBeenThereForOver30Days_isDropped_beforeTheTrashShows() = runTest(dispatcher) {
        notes = FakeNotesRepository(initialTrash = listOf(note(1, deletedDaysAgo = 1), note(2, deletedDaysAgo = 31)), now = { now })
        events = FakeEventsRepository(initialTrash = listOf(event(1, deletedDaysAgo = 2), event(2, deletedDaysAgo = 31)), now = { now })
        tasks = FakeTasksRepository(initialTrash = listOf(task(1, deletedDaysAgo = 3), task(2, deletedDaysAgo = 31)), now = { now })
        val viewModel = TrashViewModel(notes, events, tasks, reminders)
        val states = mutableListOf<TrashUiState>()

        // Collects every state the screen could draw, not just the latest one.
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.toList(states) }
        advanceUntilIdle()

        assertEquals(listOf(1, 1, 1), listOf(notes.purgeCallCount, events.purgeCallCount, tasks.purgeCallCount))
        val shown = states.filterNot { it.isLoading }
        assertTrue(shown.isNotEmpty())
        assertTrue(shown.all { state -> state.items.map { it.title } == listOf("Note 1", "Event 1", "Task 1") })
    }

    @Test
    fun restoringANote_putsItBackAsTheMostRecentlyOpened_andSaysSo() = runTest(dispatcher) {
        val viewModel = subscribedViewModel()

        viewModel.restore(viewModel.item("Note 1"))
        advanceUntilIdle()

        assertEquals(listOf("Task 1", "Event 1", "Task 2", "Event 2", "Note 2"), viewModel.titles)
        val restored = notes.currentNotes.single()
        assertEquals(
            Note(
                id = restored.id, header = "Note 1", content = "Text 1", created = 1, lastOpened = now,
                attachmentUri = "content://docs/1",
            ),
            restored,
        )
        assertEquals(TrashMessage.Restored(TrashKind.NOTE), viewModel.uiState.value.message)
    }

    @Test
    fun restoringAnEvent_putsItBack_andSaysSo() = runTest(dispatcher) {
        val viewModel = subscribedViewModel()

        viewModel.restore(viewModel.item("Event 1"))
        advanceUntilIdle()

        assertEquals(listOf("Task 1", "Note 1", "Task 2", "Event 2", "Note 2"), viewModel.titles)
        val restored = events.currentEvents.single()
        assertEquals("Event 1", restored.title)
        assertEquals("About 1", restored.description)
        assertEquals("2026-12-11", restored.date)
        assertEquals("Street 1", restored.address)
        assertFalse(restored.notificationEnabled)
        assertTrue(reminders.scheduled.isEmpty())
        assertEquals(TrashMessage.Restored(TrashKind.EVENT), viewModel.uiState.value.message)
    }

    @Test
    fun restoringAnEvent_setsItsReminderAgain() = runTest(dispatcher) {
        events = FakeEventsRepository(listOf(dentist), now = { now })
        events.moveToTrash(dentist)
        val viewModel = subscribedViewModel()

        viewModel.restore(viewModel.item("Dentist"))
        advanceUntilIdle()

        assertEquals(listOf(dentist), events.currentEvents)
        assertEquals(mapOf(4L to dentist), reminders.scheduled)
        assertEquals(TrashMessage.Restored(TrashKind.EVENT), viewModel.uiState.value.message)
    }

    @Test
    fun restoringAnEvent_whoseReminderCannotBeSet_putsItBackWithoutIt() = runTest(dispatcher) {
        events = FakeEventsRepository(listOf(dentist), now = { now })
        events.moveToTrash(dentist)
        reminders.scheduleSucceeds = false
        val viewModel = subscribedViewModel()

        viewModel.restore(viewModel.item("Dentist"))
        advanceUntilIdle()

        val restored = events.currentEvents.single()
        assertEquals("Dentist", restored.title)
        assertNull(restored.reminderTime)
        assertTrue(reminders.scheduled.isEmpty())
        assertEquals(TrashMessage.Restored(TrashKind.EVENT), viewModel.uiState.value.message)
    }

    @Test
    fun restoringATask_putsItBackAsItWas_andSaysSo() = runTest(dispatcher) {
        val viewModel = subscribedViewModel()

        viewModel.restore(viewModel.item("Task 2"))
        advanceUntilIdle()

        assertEquals(listOf("Task 1", "Event 1", "Note 1", "Event 2", "Note 2"), viewModel.titles)
        assertEquals(listOf(task(2, deletedDaysAgo = 4).task.copy(updatedAt = now)), tasks.currentTasks)
        assertEquals(TrashMessage.Restored(TrashKind.TASK), viewModel.uiState.value.message)
    }

    @Test
    fun deletingOneForever_removesOnlyThatOne_whateverItsKind_andSaysSo() = runTest(dispatcher) {
        val viewModel = subscribedViewModel()

        viewModel.deleteForever(viewModel.item("Note 1"))
        advanceUntilIdle()
        assertEquals(listOf("Task 1", "Event 1", "Task 2", "Event 2", "Note 2"), viewModel.titles)
        assertEquals(TrashMessage.DeletedForever, viewModel.uiState.value.message)

        viewModel.deleteForever(viewModel.item("Event 1"))
        advanceUntilIdle()
        assertEquals(listOf("Task 1", "Task 2", "Event 2", "Note 2"), viewModel.titles)

        viewModel.deleteForever(viewModel.item("Task 1"))
        advanceUntilIdle()
        assertEquals(listOf("Task 2", "Event 2", "Note 2"), viewModel.titles)
        assertNothingIsInUse()
    }

    @Test
    fun emptyingTheTrash_removesEverything_andSaysSo() = runTest(dispatcher) {
        val viewModel = subscribedViewModel()

        viewModel.empty()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.items.isEmpty())
        assertTrue(notes.currentTrash.isEmpty())
        assertTrue(events.currentTrash.isEmpty())
        assertTrue(tasks.currentTrash.isEmpty())
        assertNothingIsInUse()
        assertEquals(TrashMessage.Emptied, viewModel.uiState.value.message)
    }

    @Test
    fun deletingAllOfOneKind_keepsTheOthers() = runTest(dispatcher) {
        val viewModel = subscribedViewModel()

        viewModel.empty(TrashKind.NOTE)
        advanceUntilIdle()
        assertEquals(listOf("Task 1", "Event 1", "Task 2", "Event 2"), viewModel.titles)
        assertEquals(TrashMessage.DeletedForever, viewModel.uiState.value.message)

        viewModel.empty(TrashKind.TASK)
        advanceUntilIdle()
        assertEquals(listOf("Event 1", "Event 2"), viewModel.titles)

        viewModel.empty(TrashKind.EVENT)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.items.isEmpty())
        assertNothingIsInUse()
    }

    @Test
    fun consumeMessage_clearsIt() = runTest(dispatcher) {
        val viewModel = subscribedViewModel()
        viewModel.empty()
        advanceUntilIdle()

        viewModel.consumeMessage()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.message)
    }

    @Test
    fun aChangeThatCannotBeSaved_showsAnError_andKeepsTheTrash() = runTest(dispatcher) {
        val viewModel = subscribedViewModel()
        val before = viewModel.uiState.value.items
        notes.failWrites = true
        events.failWrites = true
        tasks.failWrites = true

        val changes = listOf("Note 1", "Event 1", "Task 1").flatMap { title ->
            listOf({ viewModel.restore(viewModel.item(title)) }, { viewModel.deleteForever(viewModel.item(title)) })
        }
        (changes + { viewModel.empty() }).forEach { change ->
            change()
            advanceUntilIdle()

            assertEquals(before, viewModel.uiState.value.items)
            assertEquals(TrashMessage.Error("disk full"), viewModel.uiState.value.message)
            viewModel.consumeMessage()
            advanceUntilIdle()
        }
        assertNothingIsInUse()
    }

    @Test
    fun aKindThatCannotBeRead_isSaidByThePage_andTheOthersStillShow_untilTryingAgainReadsIt() = runTest(dispatcher) {
        notes.failObserve = true
        val withoutNotes = subscribedViewModel()
        assertFalse(withoutNotes.uiState.value.isLoading)
        assertEquals(listOf("Task 1", "Event 1", "Task 2", "Event 2"), withoutNotes.titles)
        assertTrue(withoutNotes.uiState.value.loadFailed)
        assertNull("The page says so, and no message over it", withoutNotes.uiState.value.message)

        notes.failObserve = false
        withoutNotes.retry()
        advanceUntilIdle()
        assertFalse(withoutNotes.uiState.value.loadFailed)
        assertEquals(listOf("Task 1", "Event 1", "Note 1", "Task 2", "Event 2", "Note 2"), withoutNotes.titles)

        events.failObserve = true
        assertEquals(listOf("Task 1", "Note 1", "Task 2", "Note 2"), subscribedViewModel().titles)

        events.failObserve = false
        tasks.failObserve = true
        assertEquals(listOf("Event 1", "Note 1", "Event 2", "Note 2"), subscribedViewModel().titles)
    }

    @Test
    fun projectsAndLabelsThatCannotBeRead_leaveTheTasksWithoutTheirNames() = runTest(dispatcher) {
        val viewModel = subscribedViewModel(
            object : TasksRepository by tasks {
                override fun observeProjects(): Flow<List<Project>> = flow { throw IllegalStateException("boom") }
                override fun observeLabels(): Flow<List<Label>> = flow { throw IllegalStateException("boom") }
            },
        )

        assertEquals(6, viewModel.uiState.value.items.size)
        assertNull((viewModel.item("Task 1") as DeletedTask).project)
        assertNull(viewModel.uiState.value.message)
    }

    @Test
    fun messages_sayWhatWasDone() {
        assertEquals("Note restored.", TrashMessage.Restored(TrashKind.NOTE).text)
        assertEquals("Event restored.", TrashMessage.Restored(TrashKind.EVENT).text)
        assertEquals("Task restored.", TrashMessage.Restored(TrashKind.TASK).text)
        assertEquals("Deleted forever.", TrashMessage.DeletedForever.text)
        assertEquals("Trash emptied.", TrashMessage.Emptied.text)
        assertEquals("disk full", TrashMessage.Error("disk full").text)
    }
}

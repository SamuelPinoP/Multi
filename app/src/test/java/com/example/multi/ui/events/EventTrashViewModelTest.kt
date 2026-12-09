package com.example.multi.ui.events

import com.example.multi.Event
import com.example.multi.TrashedEvent
import com.example.multi.data.EventsRepository
import com.example.multi.testutil.FakeEventReminders
import com.example.multi.testutil.FakeEventsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

@OptIn(ExperimentalCoroutinesApi::class)
class EventTrashViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val day = 24L * 60 * 60 * 1000
    private val now = 100 * day

    private fun trashed(id: Long, deletedDaysAgo: Long) = TrashedEvent(
        id = id,
        title = "Event $id",
        description = "About $id",
        date = "2026-12-1$id",
        address = "Street $id",
        deleted = now - deletedDaysAgo * day,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val reminders = FakeEventReminders()

    private fun TestScope.subscribedViewModel(repository: EventsRepository): EventTrashViewModel {
        val viewModel = EventTrashViewModel(repository, reminders)
        viewModel.uiState.launchIn(backgroundScope)
        advanceUntilIdle()
        return viewModel
    }

    @Test
    fun uiState_dropsEventsOlderThan30Days_beforeShowingTheTrash() = runTest(dispatcher) {
        val repository = FakeEventsRepository(
            initialTrash = listOf(trashed(1, deletedDaysAgo = 1), trashed(2, deletedDaysAgo = 31)),
            now = { now },
        )
        val viewModel = EventTrashViewModel(repository, reminders)
        val states = mutableListOf<EventTrashUiState>()

        // Collects every state the screen could draw, not just the latest one.
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.toList(states) }
        advanceUntilIdle()

        assertEquals(1, repository.purgeCallCount)
        val shown = states.filterNot { it.isLoading }
        assertTrue(shown.isNotEmpty())
        assertTrue(shown.all { state -> state.events.map { it.id } == listOf(1L) })
    }

    @Test
    fun restore_putsTheEventBack_andSaysSo() = runTest(dispatcher) {
        val repository = FakeEventsRepository(initialTrash = listOf(trashed(1, deletedDaysAgo = 1)), now = { now })
        val viewModel = subscribedViewModel(repository)

        viewModel.restore(trashed(1, deletedDaysAgo = 1))
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.events.isEmpty())
        val restored = repository.currentEvents.single()
        assertEquals("Event 1", restored.title)
        assertEquals("About 1", restored.description)
        assertEquals("2026-12-11", restored.date)
        assertEquals("Street 1", restored.address)
        assertFalse(restored.notificationEnabled)
        assertTrue(reminders.scheduled.isEmpty())
        assertEquals(EventTrashMessage.Restored, viewModel.uiState.value.message)
    }

    @Test
    fun restore_setsTheEventsReminderAgain() = runTest(dispatcher) {
        val dentist = Event(
            id = 4, title = "Dentist", description = "", date = "2026-12-20",
            notificationHour = 9, notificationMinute = 30, notificationEnabled = true,
        )
        val repository = FakeEventsRepository(listOf(dentist), now = { now })
        repository.moveToTrash(dentist)
        val viewModel = subscribedViewModel(repository)

        viewModel.restore(viewModel.uiState.value.events.single())
        advanceUntilIdle()

        assertEquals(listOf(dentist), repository.currentEvents)
        assertEquals(mapOf(4L to dentist), reminders.scheduled)
        assertEquals(EventTrashMessage.Restored, viewModel.uiState.value.message)
    }

    @Test
    fun restore_whenTheReminderCannotBeSet_putsTheEventBackWithoutIt() = runTest(dispatcher) {
        val dentist = Event(
            id = 4, title = "Dentist", description = "", date = "2026-12-20",
            notificationHour = 9, notificationMinute = 30, notificationEnabled = true,
        )
        val repository = FakeEventsRepository(listOf(dentist), now = { now })
        repository.moveToTrash(dentist)
        reminders.scheduleSucceeds = false
        val viewModel = subscribedViewModel(repository)

        viewModel.restore(viewModel.uiState.value.events.single())
        advanceUntilIdle()

        val restored = repository.currentEvents.single()
        assertEquals("Dentist", restored.title)
        assertNull(restored.getFormattedNotificationTime())
        assertTrue(reminders.scheduled.isEmpty())
        assertEquals(EventTrashMessage.Restored, viewModel.uiState.value.message)
    }

    @Test
    fun deleteForever_removesOnlyThatEvent_andSaysSo() = runTest(dispatcher) {
        val repository = FakeEventsRepository(
            initialTrash = listOf(trashed(1, deletedDaysAgo = 1), trashed(2, deletedDaysAgo = 2)),
            now = { now },
        )
        val viewModel = subscribedViewModel(repository)

        viewModel.deleteForever(trashed(1, deletedDaysAgo = 1))
        advanceUntilIdle()

        assertEquals(listOf(2L), viewModel.uiState.value.events.map { it.id })
        assertTrue(repository.currentEvents.isEmpty())
        assertEquals(EventTrashMessage.DeletedForever, viewModel.uiState.value.message)
    }

    @Test
    fun emptyTrash_removesEverything_andSaysSo() = runTest(dispatcher) {
        val repository = FakeEventsRepository(
            initialTrash = listOf(trashed(1, deletedDaysAgo = 1), trashed(2, deletedDaysAgo = 2)),
            now = { now },
        )
        val viewModel = subscribedViewModel(repository)

        viewModel.emptyTrash()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.events.isEmpty())
        assertEquals(EventTrashMessage.Emptied, viewModel.uiState.value.message)
    }

    @Test
    fun consumeMessage_clearsIt() = runTest(dispatcher) {
        val repository = FakeEventsRepository(initialTrash = listOf(trashed(1, deletedDaysAgo = 1)), now = { now })
        val viewModel = subscribedViewModel(repository)
        viewModel.emptyTrash()
        advanceUntilIdle()

        viewModel.consumeMessage()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.message)
    }

    @Test
    fun aChangeThatCannotBeSaved_showsAnError_andKeepsTheTrash() = runTest(dispatcher) {
        val repository = FakeEventsRepository(initialTrash = listOf(trashed(1, deletedDaysAgo = 1)), now = { now })
        val viewModel = subscribedViewModel(repository)
        repository.failWrites = true

        viewModel.emptyTrash()
        advanceUntilIdle()

        assertEquals(listOf(1L), viewModel.uiState.value.events.map { it.id })
        assertEquals(EventTrashMessage.Error("disk full"), viewModel.uiState.value.message)
    }
}

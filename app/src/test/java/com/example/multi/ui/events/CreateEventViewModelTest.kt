package com.example.multi.ui.events

import com.example.multi.Event
import com.example.multi.testutil.FakeDraftStore
import com.example.multi.testutil.FakeEventReminders
import com.example.multi.testutil.FakeEventsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CreateEventViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val repository = FakeEventsRepository()
    private val reminders = FakeEventReminders()
    private val drafts = FakeDraftStore()
    private lateinit var viewModel: CreateEventViewModel

    private fun draft(withReminderAt: Pair<Int, Int>? = null) =
        Event(title = "Dentist", description = "Check-up", date = "2026-12-20", address = "Main St").apply {
            withReminderAt?.let { (hour, minute) -> setNotificationTime(hour, minute) }
        }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        viewModel = CreateEventViewModel(repository, reminders, drafts)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun create_withoutReminder_savesTheEvent_andSchedulesNothing() = runTest(dispatcher) {
        viewModel.create(draft())
        advanceUntilIdle()

        val saved = repository.currentEvents.single()
        assertEquals("Dentist", saved.title)
        assertEquals(CreateEventResult.Created(saved), viewModel.uiState.value.result)
        assertTrue(reminders.scheduled.isEmpty())
    }

    @Test
    fun create_withReminder_savesTheEvent_andSchedulesItsReminder() = runTest(dispatcher) {
        viewModel.create(draft(withReminderAt = 9 to 30))
        advanceUntilIdle()

        val saved = repository.currentEvents.single()
        assertEquals("09:30", saved.getFormattedNotificationTime())
        assertEquals(saved, reminders.scheduled.getValue(saved.id))
        assertEquals(CreateEventResult.Created(saved), viewModel.uiState.value.result)
    }

    @Test
    fun create_whenTheReminderCannotBeScheduled_doesNotKeepTheEvent() = runTest(dispatcher) {
        reminders.scheduleSucceeds = false

        viewModel.create(draft(withReminderAt = 9 to 30))
        advanceUntilIdle()

        assertTrue(repository.currentEvents.isEmpty())
        assertEquals(listOf(1L), reminders.cancelled)
        assertEquals(CreateEventResult.ReminderFailed, viewModel.uiState.value.result)
    }

    @Test
    fun create_withReminder_withoutTheAlarmPermission_savesNothing_andAsksForIt() = runTest(dispatcher) {
        reminders.exactAlarmsAllowed = false

        viewModel.create(draft(withReminderAt = 9 to 30))
        advanceUntilIdle()

        assertTrue(repository.currentEvents.isEmpty())
        assertEquals(CreateEventResult.ExactAlarmPermissionNeeded, viewModel.uiState.value.result)
    }

    @Test
    fun create_withoutReminder_doesNotNeedTheAlarmPermission() = runTest(dispatcher) {
        reminders.exactAlarmsAllowed = false

        viewModel.create(draft())
        advanceUntilIdle()

        assertEquals(1, repository.currentEvents.size)
        assertTrue(viewModel.uiState.value.result is CreateEventResult.Created)
    }

    @Test
    fun create_whenSavingFails_reportsTheError() = runTest(dispatcher) {
        repository.failWrites = true

        viewModel.create(draft())
        advanceUntilIdle()

        assertEquals(CreateEventResult.Error("disk full"), viewModel.uiState.value.result)
    }

    @Test
    fun aSavedEvent_dropsTheFormsDraft_andOneNotSavedKeepsIt() = runTest(dispatcher) {
        drafts.keep(NEW_EVENT_BOX, mapOf("title" to "Dentist"))
        repository.failWrites = true

        viewModel.create(draft())
        advanceUntilIdle()
        assertEquals(mapOf("title" to "Dentist"), drafts.draft(NEW_EVENT_BOX))

        reminders.scheduleSucceeds = false
        repository.failWrites = false
        viewModel.create(draft(withReminderAt = 9 to 30))
        advanceUntilIdle()
        assertEquals(mapOf("title" to "Dentist"), drafts.draft(NEW_EVENT_BOX))

        reminders.scheduleSucceeds = true
        viewModel.create(draft())
        advanceUntilIdle()
        assertNull(drafts.draft(NEW_EVENT_BOX))
    }

    @Test
    fun consumeResult_clearsIt() = runTest(dispatcher) {
        viewModel.create(draft())
        advanceUntilIdle()

        viewModel.consumeResult()

        assertNull(viewModel.uiState.value.result)
    }

    @Test
    fun aSaveThatFinishesAfterItsDialogClosed_isKept_butNotReportedToTheNextDialog() = runTest(dispatcher) {
        drafts.keep(NEW_EVENT_BOX, mapOf("title" to "Dentist"))
        viewModel.create(draft())
        viewModel.onDialogClosed()
        advanceUntilIdle()

        assertEquals(1, repository.currentEvents.size)
        assertNull(viewModel.uiState.value.result)
        // The form doesn't offer the event again when it opens next.
        assertNull(drafts.draft(NEW_EVENT_BOX))

        viewModel.create(draft())
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.result is CreateEventResult.Created)
    }
}

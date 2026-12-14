package com.example.multi.ui.events

import com.example.multi.Event
import com.example.multi.Note
import com.example.multi.testutil.FakeEventReminders
import com.example.multi.testutil.FakeEventsRepository
import com.example.multi.testutil.FakeNotesRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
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
class EventsViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val reminders = FakeEventReminders()

    private fun event(id: Long, title: String = "Event $id", hour: Int? = null, minute: Int? = null) = Event(
        id = id,
        title = title,
        description = "About $id",
        date = "2026-12-1$id",
        address = "Street $id",
        notificationHour = hour,
        notificationMinute = minute,
        notificationEnabled = hour != null,
    )

    private fun note(id: Long, attachment: String?, content: String = "Text $id") =
        Note(id = id, header = "Note $id", content = content, created = id, lastOpened = id, attachmentUri = attachment)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** A ViewModel whose state is being collected, as the screen does, with the first state loaded. */
    private fun TestScope.subscribedViewModel(
        events: FakeEventsRepository,
        notes: FakeNotesRepository = FakeNotesRepository(),
    ): EventsViewModel {
        val viewModel = EventsViewModel(events, notes, reminders, now = { 42L })
        viewModel.uiState.launchIn(backgroundScope)
        advanceUntilIdle()
        return viewModel
    }

    @Test
    fun uiState_startsLoading_thenShowsTheEventsAndTheirNotes() = runTest(dispatcher) {
        val events = FakeEventsRepository(listOf(event(1), event(2), event(3)))
        val notes = FakeNotesRepository(
            listOf(
                note(1, attachment = "event:2"),
                note(2, attachment = "event:3", content = "  "),
                note(3, attachment = null),
            )
        )
        val viewModel = EventsViewModel(events, notes, reminders)
        assertTrue(viewModel.uiState.value.isLoading)

        viewModel.uiState.launchIn(backgroundScope)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertEquals(listOf(1L, 2L, 3L), state.events.map { it.id })
        assertEquals(mapOf(2L to 1L), state.attachedNotes.mapValues { it.value.id })
        assertEquals(listOf(1L, 3L), state.eventsWithoutNote.map { it.id })
    }

    @Test
    fun uiState_withNoEvents_isEmpty_onlyOnceLoaded() = runTest(dispatcher) {
        val viewModel = EventsViewModel(FakeEventsRepository(), FakeNotesRepository(), reminders)
        assertFalse(viewModel.uiState.value.isEmpty)

        viewModel.uiState.launchIn(backgroundScope)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isEmpty)
    }

    @Test
    fun uiState_whenEventsCannotLoad_showsAnErrorAndNoEvents() = runTest(dispatcher) {
        val events = FakeEventsRepository(listOf(event(1))).apply { failObserve = true }

        val state = subscribedViewModel(events).uiState.value

        assertTrue(state.events.isEmpty())
        assertTrue(state.message is EventsMessage.Error)
    }

    @Test
    fun attachedNotes_ignoreOtherAttachments_andTheLastNoteForAnEventWins() {
        val attached = attachedNotes(
            listOf(
                note(1, attachment = "event:7"),
                note(2, attachment = "event:7"),
                note(3, attachment = "event:abc"),
                note(4, attachment = "content://files/report.pdf"),
            )
        )

        assertEquals(mapOf(7L to 2L), attached.mapValues { it.value.id })
    }

    @Test
    fun edit_savesOnlyWhatChangedSinceTheDialogOpened_soWhatSyncBroughtMeanwhileStays() = runTest(dispatcher) {
        // Sync moved the event to another day while its dialog was open.
        val events = FakeEventsRepository(listOf(event(1).copy(date = "2026-12-24")))
        val viewModel = subscribedViewModel(events)

        viewModel.edit(event(1), "Dentist", "About 1", "2026-12-11", "Street 1")
        advanceUntilIdle()

        assertEquals("Dentist" to "2026-12-24", events.currentEvents.single().let { it.title to it.date })
    }

    @Test
    fun edit_savesTheNewDetails_andLeavesTheReminderAlone() = runTest(dispatcher) {
        val events = FakeEventsRepository(listOf(event(1, hour = 9, minute = 30)))
        val viewModel = subscribedViewModel(events)

        viewModel.edit(event(1, hour = 9, minute = 30), "Dentist", "Bring the card", "2026-12-20", null)
        advanceUntilIdle()

        val saved = events.currentEvents.single()
        assertEquals("Dentist", saved.title)
        assertEquals("Bring the card", saved.description)
        assertEquals("2026-12-20", saved.date)
        assertNull(saved.address)
        assertEquals("09:30", saved.getFormattedNotificationTime())
        assertTrue(reminders.scheduled.isEmpty())
        assertTrue(reminders.cancelled.isEmpty())
        assertEquals("Dentist", viewModel.uiState.value.events.single().title)
    }

    @Test
    fun moveToTrash_cancelsTheReminder_andMovesTheEventToTheTrash() = runTest(dispatcher) {
        val events = FakeEventsRepository(listOf(event(1, hour = 8, minute = 0), event(2)), now = { 1_000L })
        val viewModel = subscribedViewModel(events)

        viewModel.moveToTrash(event(1, hour = 8, minute = 0))
        advanceUntilIdle()

        assertEquals(listOf(1L), reminders.cancelled)
        assertEquals(listOf(2L), viewModel.uiState.value.events.map { it.id })
        val trashed = events.currentTrash.single()
        assertEquals("Event 1", trashed.title)
        assertEquals(1_000L, trashed.deleted)
    }

    @Test
    fun removeNotification_cancelsTheReminder_clearsTheTime_andSaysSo() = runTest(dispatcher) {
        val events = FakeEventsRepository(listOf(event(1, hour = 8, minute = 0)))
        val viewModel = subscribedViewModel(events)

        viewModel.removeNotification(event(1, hour = 8, minute = 0))
        advanceUntilIdle()

        assertEquals(listOf(1L), reminders.cancelled)
        val saved = events.currentEvents.single()
        assertFalse(saved.notificationEnabled)
        assertNull(saved.notificationHour)
        assertNull(saved.notificationMinute)
        assertEquals(EventsMessage.NotificationRemoved, viewModel.uiState.value.message)
    }

    @Test
    fun setNotificationTime_onAnEventWithoutOne_schedulesIt_savesIt_andSaysScheduled() = runTest(dispatcher) {
        val events = FakeEventsRepository(listOf(event(1)))
        val viewModel = subscribedViewModel(events)

        viewModel.setNotificationTime(event(1), 8, 15)
        advanceUntilIdle()

        assertEquals("08:15", reminders.scheduled.getValue(1L).getFormattedNotificationTime())
        assertEquals("08:15", events.currentEvents.single().getFormattedNotificationTime())
        assertEquals(EventsMessage.NotificationScheduled, viewModel.uiState.value.message)
    }

    @Test
    fun setNotificationTime_onAnEventWithOne_reschedulesIt_andSaysUpdated() = runTest(dispatcher) {
        val events = FakeEventsRepository(listOf(event(1, hour = 8, minute = 15)))
        val viewModel = subscribedViewModel(events)

        viewModel.setNotificationTime(event(1, hour = 8, minute = 15), 18, 45)
        advanceUntilIdle()

        assertEquals("18:45", reminders.scheduled.getValue(1L).getFormattedNotificationTime())
        assertEquals("18:45", events.currentEvents.single().getFormattedNotificationTime())
        assertEquals(EventsMessage.NotificationUpdated, viewModel.uiState.value.message)
    }

    @Test
    fun setNotificationTime_whenSchedulingFails_keepsTheOldTime_andSaysItFailed() = runTest(dispatcher) {
        val events = FakeEventsRepository(listOf(event(1)))
        val viewModel = subscribedViewModel(events)
        reminders.scheduleSucceeds = false

        viewModel.setNotificationTime(event(1), 8, 15)
        advanceUntilIdle()

        assertFalse(events.currentEvents.single().notificationEnabled)
        assertEquals(EventsMessage.NotificationFailed, viewModel.uiState.value.message)
    }

    @Test
    fun setNotificationTime_withoutTheAlarmPermission_asksForIt_andChangesNothing() = runTest(dispatcher) {
        val events = FakeEventsRepository(listOf(event(1)))
        val viewModel = subscribedViewModel(events)
        reminders.exactAlarmsAllowed = false

        viewModel.setNotificationTime(event(1), 8, 15)
        advanceUntilIdle()

        assertTrue(reminders.scheduled.isEmpty())
        assertFalse(events.currentEvents.single().notificationEnabled)
        assertEquals(EventsMessage.ExactAlarmPermissionNeeded, viewModel.uiState.value.message)
    }

    @Test
    fun consumeMessage_clearsIt() = runTest(dispatcher) {
        val viewModel = subscribedViewModel(FakeEventsRepository(listOf(event(1, hour = 8, minute = 0))))
        viewModel.removeNotification(event(1, hour = 8, minute = 0))
        advanceUntilIdle()

        viewModel.consumeMessage()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.message)
    }

    @Test
    fun attachNote_createsAnEmptyNoteForTheEvent_andAsksToOpenIt() = runTest(dispatcher) {
        val notes = FakeNotesRepository()
        val viewModel = subscribedViewModel(FakeEventsRepository(listOf(event(1, title = "Dentist"))), notes)

        viewModel.attachNote(event(1, title = "Dentist"))
        advanceUntilIdle()

        val created = notes.getNotes().single()
        assertEquals("Dentist", created.header)
        assertEquals("", created.content)
        assertEquals("event:1", created.attachmentUri)
        assertEquals(42L, created.created)
        assertEquals(42L, created.lastOpened)
        assertEquals(created, viewModel.uiState.value.noteToOpen)
        // An empty note doesn't count as attached until it has text.
        assertTrue(viewModel.uiState.value.attachedNotes.isEmpty())

        viewModel.consumeNoteToOpen()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.noteToOpen)
    }

    @Test
    fun aChangeThatCannotBeSaved_showsAnError_insteadOfCrashing() = runTest(dispatcher) {
        val events = FakeEventsRepository(listOf(event(1)))
        val viewModel = subscribedViewModel(events)
        events.failWrites = true

        viewModel.edit(event(1), "New title", "", null, null)
        advanceUntilIdle()

        assertEquals("Event 1", events.currentEvents.single().title)
        assertEquals(EventsMessage.Error("disk full"), viewModel.uiState.value.message)
    }
}

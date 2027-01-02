package com.example.multi.ui.events

import com.example.multi.Event
import com.example.multi.Note
import com.example.multi.testutil.FakeDraftStore
import com.example.multi.testutil.FakeEventReminders
import com.example.multi.testutil.FakeEventsRepository
import com.example.multi.testutil.FakeNotesRepository
import com.example.multi.ui.voice.EventPrefill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

/** The event sheet (#761), which creates and edits events. It's noon on Monday, December 7, 2026. */
@OptIn(ExperimentalCoroutinesApi::class)
class EventEditorViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val monday = LocalDate.of(2026, 12, 7)
    private val clock = Clock.fixed(monday.atTime(12, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC)

    private val dentist = Event(
        id = 1,
        title = "Dentist",
        description = "Check-up",
        date = "2026-12-20",
        address = "Main St 4",
        notificationHour = 9,
        notificationMinute = 30,
        notificationEnabled = true,
    )
    private val party = Event(id = 2, title = "Party", description = "", date = "2026-12-12")

    private val events = FakeEventsRepository(listOf(dentist, party), now = { 1_000L })
    private val notes = FakeNotesRepository()
    private val reminders = FakeEventReminders().apply { schedule(dentist) }
    private val drafts = FakeDraftStore()
    private lateinit var viewModel: EventEditorViewModel

    private fun editor() = EventEditorViewModel(events, notes, reminders, drafts, clock)

    private val sheet: EventSheet? get() = viewModel.uiState.value.sheet
    private val message: EventEditorMessage? get() = viewModel.uiState.value.message
    private val saved: Event get() = events.currentEvents.single { it.id == dentist.id }

    /** Changes the sheet in front, as the person does. */
    private fun change(edit: EventForm.() -> EventForm) {
        val sheet = checkNotNull(sheet)
        viewModel.change(sheet.opening, sheet.form.edit())
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        viewModel = editor()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** An event's sheet can open over Search too (#765): the one left open comes back there, and not over the Calendar. */
    @Test
    fun theSheetLeftOpenOverSearch_isSearchsOwn() = runTest(dispatcher) {
        fun overSearch() = EventEditorViewModel(events, notes, reminders, drafts, clock, screen = "search-event")
        overSearch().openEvent(party)

        viewModel.reopen()
        advanceUntilIdle()
        assertNull(sheet)

        viewModel = overSearch()
        viewModel.reopen()
        advanceUntilIdle()
        assertEquals(party, sheet?.event)

        viewModel.close()
        viewModel = overSearch()
        viewModel.reopen()
        advanceUntilIdle()
        assertNull(sheet)
    }

    // A new event

    @Test
    fun aNewEvent_isOnItsDay_andNeedsATitle() = runTest(dispatcher) {
        viewModel.newEvent(monday)
        assertEquals(EventForm(date = "2026-12-07"), sheet?.form)
        assertEquals(true, sheet?.isNew)

        viewModel.save()
        advanceUntilIdle()
        assertEquals("It has no title yet", listOf(dentist, party), events.currentEvents)
        assertNotEquals(null, sheet)

        change { copy(title = " Camping ", description = "With Ana ", address = " The lake ") }
        viewModel.save()
        assertNull(sheet)
        advanceUntilIdle()

        val camping = Event(id = 3, title = "Camping", description = "With Ana", date = "2026-12-07", address = "The lake")
        assertEquals(listOf(dentist, party, camping), events.currentEvents)
        assertEquals(EventEditorMessage.Saved(camping, isNew = true, isMoved = true), message)
        assertEquals(setOf(dentist.id), reminders.scheduled.keys)
    }

    @Test
    fun aNewEventWithAReminder_setsIt() = runTest(dispatcher) {
        viewModel.newEvent(monday)
        change { copy(title = "Yoga", reminder = 18 to 15).repeating(List(7) { it == 1 }, everyOther = false) }
        viewModel.save()
        advanceUntilIdle()

        val yoga = events.currentEvents.last()
        assertEquals("Every Monday" to LocalTime.of(18, 15), yoga.date to yoga.reminderTime)
        assertEquals(yoga, reminders.scheduled[yoga.id])
    }

    @Test
    fun aNewEventWhoseReminderCantBeSet_isntSaved_andItsSheetComesBackSayingWhy() = runTest(dispatcher) {
        reminders.scheduleSucceeds = false
        viewModel.newEvent(monday)
        change { copy(title = "Yoga", reminder = 18 to 15) }
        val opening = sheet?.opening
        viewModel.save()
        advanceUntilIdle()

        assertEquals(listOf(dentist, party), events.currentEvents)
        assertEquals(listOf(3L), reminders.cancelled)
        assertEquals(REMINDER_FAILED, sheet?.error)
        assertEquals("Yoga", sheet?.form?.title)
        assertNotEquals("It's drawn as a new sheet", opening, sheet?.opening)

        change { copy(title = "Yoga class") }
        assertNull("The reason goes with the next change", sheet?.error)
    }

    @Test
    fun aReminder_withoutTheAlarmPermission_asksForIt_andSavesNothing() = runTest(dispatcher) {
        reminders.exactAlarmsAllowed = false
        viewModel.newEvent(monday)
        change { copy(title = "Yoga", reminder = 18 to 15) }
        viewModel.save()
        advanceUntilIdle()

        assertEquals(listOf(dentist, party), events.currentEvents)
        assertEquals(EventEditorMessage.AlarmPermissionNeeded, message)
        assertEquals("Yoga", sheet?.form?.title)
        assertNull(sheet?.error)
    }

    @Test
    fun aNewEventThatCannotBeSaved_comesBackWithItsText() = runTest(dispatcher) {
        events.failWrites = true
        viewModel.newEvent(monday)
        change { copy(title = "Yoga") }
        viewModel.save()
        advanceUntilIdle()

        assertEquals("Couldn't save the event", sheet?.error)
        assertEquals("Yoga", sheet?.form?.title)
        assertEquals("Yoga", drafts.draft(NEW_EVENT_BOX)?.get("title"))

        events.failWrites = false
        viewModel.save()
        advanceUntilIdle()
        assertNull(sheet)
        assertNull(drafts.draft(NEW_EVENT_BOX))
        assertEquals("Yoga", events.currentEvents.last().title)
    }

    @Test
    fun aSpokenRequest_fillsInTheSheet_insteadOfWhatWasTypedBefore() = runTest(dispatcher) {
        viewModel.newEvent(monday)
        change { copy(title = "Yoga") }
        viewModel.close()

        val prefill = EventPrefill("Camping", "With Ana", LocalDate.of(2026, 12, 12), LocalTime.of(17, 30), dateNote = "Check the date")
        viewModel.newEvent(prefill, monday)

        assertEquals(EventForm.of(prefill), sheet?.form)
        assertTrue("Nothing is saved until Save", events.currentEvents.none { it.title == "Camping" })
        viewModel.save()
        advanceUntilIdle()
        assertEquals("2026-12-12", events.currentEvents.last().date)
    }

    @Test
    fun aRequestWithoutADate_isSavedWithoutOne() = runTest(dispatcher) {
        viewModel.newEvent(EventPrefill("Camping"), monday)
        assertNull(sheet?.form?.shownDate)

        viewModel.save()
        advanceUntilIdle()

        assertNull(events.currentEvents.last().date)
    }

    @Test
    fun aRequestThatSaysNothing_opensTheSheetAsTheButtonDoes() {
        viewModel.newEvent(monday)
        change { copy(title = "Yoga") }
        viewModel.close()

        viewModel.newEvent(EventPrefill(), monday)

        assertEquals(EventForm(title = "Yoga", date = "2026-12-07"), sheet?.form)
    }

    // An event that's there

    @Test
    fun anEvent_opensAsItIsSaved() {
        viewModel.openEvent(dentist)

        assertEquals(false, sheet?.isNew)
        assertEquals(EventForm("Dentist", "Check-up", "Main St 4", date = "2026-12-20", reminder = 9 to 30), sheet?.form)
    }

    @Test
    fun saving_savesTheNewDetails_andItsReminderFollows() = runTest(dispatcher) {
        viewModel.openEvent(dentist)
        change { copy(title = "Dr. Ruiz", description = "Bring the card", address = "").on(LocalDate.of(2026, 12, 21)) }
        viewModel.save()
        advanceUntilIdle()

        val moved = dentist.copy(title = "Dr. Ruiz", description = "Bring the card", date = "2026-12-21", address = null)
        assertEquals(moved, saved)
        assertEquals(EventEditorMessage.Saved(moved, isNew = false, isMoved = true), message)
        assertEquals(mapOf(1L to moved), reminders.scheduled)
        assertNull(sheet)
    }

    @Test
    fun aStartTime_isSetChangedAndCleared_andTheReminderKeepsItsOwn() = runTest(dispatcher) {
        listOf(LocalTime.of(10, 0), LocalTime.of(10, 15), null).forEach { time ->
            viewModel.openEvent(saved)
            change { copy(startTime = time) }
            viewModel.save()
            advanceUntilIdle()

            assertEquals(dentist.copy(startTime = time), saved)
            assertEquals(LocalTime.of(9, 30), reminders.scheduled.getValue(dentist.id).reminderTime)
        }
    }

    @Test
    fun savingOnTheSameDay_doesntMoveTheCalendar() = runTest(dispatcher) {
        viewModel.openEvent(dentist)
        change { copy(title = "Dr. Ruiz") }
        viewModel.save()
        advanceUntilIdle()

        assertEquals(EventEditorMessage.Saved(dentist.copy(title = "Dr. Ruiz"), isNew = false, isMoved = false), message)
    }

    @Test
    fun saving_keepsWhatSyncChangedMeanwhile() = runTest(dispatcher) {
        viewModel.openEvent(party)
        change { copy(title = "Birthday party") }
        val synced = party.copy(date = "2026-12-24", startTime = LocalTime.of(20, 0))
        events.update(synced, from = party) // As sync writes it.
        viewModel.save()
        advanceUntilIdle()

        assertEquals(synced.copy(title = "Birthday party"), events.currentEvents.last())
    }

    @Test
    fun savingWithoutAChange_closesTheSheet_andSavesNothing() = runTest(dispatcher) {
        events.failWrites = true
        viewModel.openEvent(dentist)
        viewModel.save()
        advanceUntilIdle()

        assertNull(sheet)
        assertNull(message)
        assertTrue(drafts.drafts.isEmpty())
    }

    @Test
    fun aChangeWhoseReminderCantBeSet_isntKept_andTheSheetComesBackSayingWhy() = runTest(dispatcher) {
        viewModel.openEvent(party)
        change { copy(title = "Birthday", reminder = 8 to 0) }
        reminders.scheduleSucceeds = false
        viewModel.save()
        advanceUntilIdle()

        assertEquals(party, events.currentEvents.last())
        assertEquals(REMINDER_FAILED, sheet?.error)
        assertEquals("Birthday" to (8 to 0), sheet?.form?.let { it.title to it.reminder })
    }

    @Test
    fun anEventsChangesThatCannotBeSaved_comeBack() = runTest(dispatcher) {
        viewModel.openEvent(dentist)
        change { copy(title = "Dr. Ruiz") }
        events.failWrites = true
        viewModel.save()
        advanceUntilIdle()

        assertEquals(dentist, saved)
        assertEquals("Couldn't save the event" to "Dr. Ruiz", sheet?.error to sheet?.form?.title)
        assertEquals(mapOf(1L to dentist), reminders.scheduled)
    }

    @Test
    fun anEventAskedForByItsId_opens_unlessItsGone() = runTest(dispatcher) {
        val found = mutableListOf<Event>()
        viewModel.openEvent(1L) { found += it }
        advanceUntilIdle()
        assertEquals(listOf(dentist), found)
        assertEquals(dentist, sheet?.event)
        viewModel.close()

        viewModel.openEvent(9L) { found += it }
        advanceUntilIdle()
        assertNull(sheet)
        assertEquals(listOf(dentist), found)
    }

    // The trash

    @Test
    fun moveToTrash_cancelsTheReminder_andUndoBringsBothBack() = runTest(dispatcher) {
        viewModel.openEvent(dentist)
        change { copy(title = "Dr. Ruiz") }
        viewModel.moveToTrash()
        advanceUntilIdle()

        assertNull(sheet)
        assertEquals(listOf(party), events.currentEvents)
        assertEquals("Dentist" to 1_000L, events.currentTrash.single().let { it.title to it.deleted })
        assertEquals(listOf(1L), reminders.cancelled)
        assertTrue(reminders.scheduled.isEmpty())
        assertTrue(drafts.drafts.isEmpty())
        val trashed = checkNotNull(message)
        assertEquals(EventEditorMessage.MovedToTrash(dentist), trashed)

        viewModel.undo(trashed)
        advanceUntilIdle()

        assertEquals(dentist, saved)
        assertEquals(mapOf(1L to dentist), reminders.scheduled)
    }

    @Test
    fun anEventThatCannotBeMovedToTheTrash_staysWithItsReminder() = runTest(dispatcher) {
        events.failWrites = true
        viewModel.openEvent(dentist)
        viewModel.moveToTrash()
        advanceUntilIdle()

        assertEquals(dentist, saved)
        assertEquals(mapOf(1L to dentist), reminders.scheduled)
        assertEquals(EventEditorMessage.Error("Couldn't move the event to the trash"), message)
    }

    // What was typed (#757)

    @Test
    fun closing_keepsWhatWasTyped_forTheNextTime() {
        viewModel.newEvent(monday)
        change { copy(title = "Camping") }
        viewModel.close()
        assertNull(sheet)
        assertNull(message)

        // Another day was picked since: the event is on that one, with the same words.
        viewModel.newEvent(monday.plusDays(3))

        assertEquals(EventForm(title = "Camping", date = "2026-12-10"), sheet?.form)
    }

    @Test
    fun aDayPickedInTheSheet_isKeptWithTheWords() {
        viewModel.newEvent(monday)
        change { copy(title = "Camping").on(LocalDate.of(2026, 12, 24)) }
        viewModel.close()

        viewModel.newEvent(monday.plusDays(3))

        assertEquals(EventForm(title = "Camping", date = "2026-12-24"), sheet?.form)
    }

    @Test
    fun closingASheetWithNothingTyped_keepsNothing() {
        viewModel.newEvent(monday)
        viewModel.close()
        viewModel.openEvent(dentist)
        viewModel.close()

        assertTrue(drafts.drafts.isEmpty())
        assertTrue(drafts.openBoxes.isEmpty())
    }

    @Test
    fun anEventsChanges_comeBackWithIt_onTopOfWhatSyncChanged() = runTest(dispatcher) {
        viewModel.openEvent(dentist)
        change { copy(title = "Dr. Ruiz") }
        viewModel.close()
        val synced = dentist.copy(title = "Dentist appointment", address = "Oak Ave 1")

        viewModel.openEvent(synced)

        assertEquals("Dr. Ruiz" to "Oak Ave 1", sheet?.form?.let { it.title to it.address })
        viewModel.openEvent(party)
        assertEquals("Each event keeps its own", "Party", sheet?.form?.title)
    }

    @Test
    fun discard_throwsItAway_andUndoBringsItBack() = runTest(dispatcher) {
        viewModel.openEvent(dentist)
        change { copy(title = "Dr. Ruiz") }
        viewModel.discard()
        assertNull(sheet)
        assertTrue(drafts.drafts.isEmpty())
        val discarded = message as EventEditorMessage.DraftDiscarded

        viewModel.undo(discarded)
        assertEquals("Dr. Ruiz", sheet?.form?.title)
        viewModel.discard()
        viewModel.openEvent(party)
        viewModel.undo(discarded)
        assertEquals("Another sheet is open: the draft waits for its own", party, sheet?.event)
        assertEquals(mapOf("title" to "Dr. Ruiz"), drafts.draft(eventBox(1)))
    }

    @Test
    fun discardingNothing_saysNothing() {
        viewModel.newEvent(monday)
        viewModel.discard()

        assertNull(sheet)
        assertNull(message)
    }

    @Test
    fun theOpenSheet_comesBack_afterTheAppCloses() = runTest(dispatcher) {
        viewModel.newEvent(monday.plusDays(1))
        viewModel.change(checkNotNull(sheet).opening, EventForm(title = "Camping", date = "2026-12-08"))

        viewModel = editor() // Android ended the app, and it opened again.
        viewModel.reopen()
        assertEquals(EventForm(title = "Camping", date = "2026-12-08"), sheet?.form)
        assertEquals("Only what was typed is a change", mapOf("title" to "Camping"), sheet?.changes)
        viewModel.close()
        viewModel.openEvent(dentist)

        viewModel = editor()
        viewModel.reopen()
        advanceUntilIdle()
        assertEquals(dentist, sheet?.event)
    }

    @Test
    fun aClosedSheet_staysClosed_afterTheAppCloses() {
        viewModel.newEvent(monday)
        change { copy(title = "Camping") }
        viewModel.close()

        viewModel = editor()
        viewModel.reopen()

        assertNull(sheet)
    }

    @Test
    fun theSheetOfAnEventThatsGone_staysClosed() = runTest(dispatcher) {
        viewModel.openEvent(dentist)
        events.delete(dentist)

        viewModel = editor()
        viewModel.reopen()
        advanceUntilIdle()

        assertNull(sheet)
        assertTrue(drafts.openBoxes.isEmpty())
    }

    @Test
    fun theCalendarOpenedForSomethingElse_leavesTheSheetClosed_andItsDraft() {
        viewModel.newEvent(monday)
        change { copy(title = "Camping") }

        viewModel = editor()
        viewModel.leaveClosed()
        viewModel.reopen()

        assertNull(sheet)
        assertEquals("Camping", drafts.draft(NEW_EVENT_BOX)?.get("title"))
    }

    @Test
    fun whatAClosedSheetStillSends_changesNothing() {
        viewModel.newEvent(monday)
        val closed = checkNotNull(sheet)
        viewModel.close()
        viewModel.change(closed.opening, closed.form.copy(title = "Late"))
        assertTrue(drafts.drafts.isEmpty())

        viewModel.newEvent(monday)
        viewModel.change(closed.opening, closed.form.copy(title = "Late"))
        assertEquals("", sheet?.form?.title)
    }

    @Test
    fun aNextEventStartedWhileOneIsSaved_startsEmpty_andKeepsItsText() = runTest(dispatcher) {
        viewModel.newEvent(monday)
        change { copy(title = "Camping") }
        viewModel.save()

        viewModel.newEvent(monday) // Before the first is saved.
        assertEquals(EventForm(date = "2026-12-07"), sheet?.form)
        change { copy(title = "Yoga") }
        advanceUntilIdle()

        assertEquals("Camping", events.currentEvents.last().title)
        assertEquals("Yoga", sheet?.form?.title)
        assertEquals("Yoga", drafts.draft(NEW_EVENT_BOX)?.get("title"))
    }

    @Test
    fun aSaveThatFails_whileAnotherSheetIsTypedIn_doesntTakeItsPlace() = runTest(dispatcher) {
        viewModel.newEvent(monday)
        change { copy(title = "Camping") }
        events.failWrites = true
        viewModel.save()

        viewModel.openEvent(dentist)
        change { copy(title = "Dr. Ruiz") }
        advanceUntilIdle()

        assertEquals(dentist, sheet?.event)
        assertEquals(EventEditorMessage.Error("Couldn't save the event"), message)
        assertEquals("It waits for the next new event", "Camping", drafts.draft(NEW_EVENT_BOX)?.get("title"))
    }

    // Its note

    @Test
    fun theNoteOfAnEvent_opens_andWhatWasTypedIsKept() = runTest(dispatcher) {
        val note = Note(id = 4, header = "", content = "Ask about the crown", created = 1, lastOpened = 1, attachmentUri = "event:1")
        notes.insert(note)
        viewModel.openEvent(dentist)
        change { copy(title = "Dr. Ruiz") }
        viewModel.openNote()
        advanceUntilIdle()

        assertNull(sheet)
        assertEquals(notes.currentNotes.single().id, viewModel.uiState.value.noteToOpen)
        assertEquals(mapOf("title" to "Dr. Ruiz"), drafts.draft(eventBox(1)))

        viewModel.consumeNoteToOpen()
        assertNull(viewModel.uiState.value.noteToOpen)
    }

    @Test
    fun anEventWithoutANote_getsANewOne_once() = runTest(dispatcher) {
        repeat(2) { // The empty note is still attached the second time.
            viewModel.openEvent(dentist)
            viewModel.openNote()
            advanceUntilIdle()
        }

        val created = notes.currentNotes.single()
        assertEquals("Dentist", created.header)
        assertEquals("", created.content)
        assertEquals("event:1", created.attachmentUri)
        assertEquals(clock.millis() to clock.millis(), created.created to created.lastOpened)
        assertEquals(created.id, viewModel.uiState.value.noteToOpen)
    }

    @Test
    fun aNewEvent_hasNoNote() = runTest(dispatcher) {
        viewModel.newEvent(monday)
        viewModel.openNote()
        viewModel.moveToTrash()
        advanceUntilIdle()

        assertNotEquals(null, sheet)
        assertTrue(notes.currentNotes.isEmpty())
    }

    @Test
    fun attachedNotes_ignoreOtherAttachmentsAndEmptyNotes_andTheLastNoteForAnEventWins() {
        fun note(id: Long, attachment: String?, content: String = "Text $id") =
            Note(id = id, header = "Note $id", content = content, created = id, lastOpened = id, attachmentUri = attachment)

        val attached = attachedNotes(
            listOf(
                note(1, attachment = "event:7"),
                note(2, attachment = "event:7"),
                note(3, attachment = "event:abc"),
                note(4, attachment = "content://files/report.pdf"),
                note(5, attachment = null),
                note(6, attachment = "event:8", content = "  "),
            ),
        )

        assertEquals(mapOf(7L to 2L), attached.mapValues { it.value.id })
    }

    @Test
    fun aMessage_goesOnceItsShown() = runTest(dispatcher) {
        viewModel.newEvent(monday)
        change { copy(title = "Yoga") }
        viewModel.save()
        advanceUntilIdle()
        assertFalse(message == null)

        viewModel.consumeMessage()

        assertNull(message)
    }
}

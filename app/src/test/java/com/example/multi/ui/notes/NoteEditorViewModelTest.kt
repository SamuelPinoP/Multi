package com.example.multi.ui.notes

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.multi.Event
import com.example.multi.Note
import com.example.multi.TrashedNote
import com.example.multi.data.NotesRepository
import com.example.multi.data.attachments.FilesOf
import com.example.multi.data.attachments.NewRecording
import com.example.multi.data.attachments.WordsEnd
import com.example.multi.testutil.FakeEventsRepository
import com.example.multi.testutil.FakeNotesRepository
import com.example.multi.ui.trash.TrashKind
import com.example.multi.ui.trash.TrashMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NoteEditorViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val openedAt = 5_000L
    private val deletedAt = 9_000L

    /** What the test's editors share, as the app's do. */
    private val turns = Mutex()

    private val tramTour = Event(id = 4, title = "Tram tour", description = "", date = "2026-12-11")
    private val events = FakeEventsRepository(listOf(Event(id = 3, title = "Dentist", description = ""), tramTour))

    private val groceries = Note(
        id = 7,
        header = "Groceries",
        content = "Milk. eggs",
        created = 100,
        lastOpened = 200,
        scroll = 40,
        cursor = 3,
        attachmentUri = "content://docs/7",
    )

    /** What a screen passes when it opens [note]: its ID. */
    private fun argsFor(note: Note) = NoteEditorArgs(noteId = note.id)

    /** A voice note (#737), as the recorder saves one: its transcript, with no title. */
    private val memo = Note(id = 11, content = "Call the plumber on Monday.", created = 500, lastOpened = 600, recordingSeconds = 36)

    /** What the recorder puts on a note. */
    private val recording = NewRecording("3d2f6c1a-8b7e-4f5d-9a0b-1c2d3e4f5a6b", seconds = 12, madeAt = 700)

    /** What the notes list's new-note button passes: nothing. */
    private val newNote = NoteEditorArgs()

    /** The note in #784's steps. */
    private val bookList = Note(id = 3, header = "Book list", content = "Dune.\nThe Hobbit.", created = 300, lastOpened = 400)

    /**
     * What happens when Android ends the app's process while the editor is in
     * the background, and the user comes back: a new editor, built from the
     * note ID that [before] left in the saved state.
     */
    private fun TestScope.bringBack(repository: NotesRepository, before: NoteEditorViewModel): NoteEditorViewModel =
        openEditor(repository, NoteEditorArgs(noteId = before.noteId, broughtBack = true))

    /** What happens when another screen opens over this one, such as a note's from the widget. */
    private fun NoteEditorViewModel.cover() {
        saveOnLeave()
        onCovered()
    }

    private fun repositoryWith(vararg notes: Note) = FakeNotesRepository(notes.toList(), now = { deletedAt })

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.openEditor(repository: NotesRepository, args: NoteEditorArgs): NoteEditorViewModel {
        val viewModel = NoteEditorViewModel(repository, args, events, now = { openedAt }, turns = turns)
        advanceUntilIdle()
        return viewModel
    }

    @Test
    fun opening_marksTheNoteOpened_andSavesItTrimmedAndCapitalized() = runTest(dispatcher) {
        val repository = repositoryWith(groceries.copy(content = "  milk. eggs \n"))

        openEditor(repository, argsFor(groceries))

        assertEquals(listOf(7L to openedAt), repository.opened)
        assertEquals(listOf(groceries.copy(content = "Milk. Eggs", lastOpened = openedAt)), repository.currentNotes)
    }

    @Test
    fun theNotesEvent_isAsItIsNow_untilItsGone() = runTest(dispatcher) {
        val questions = groceries.copy(attachmentUri = "event:4")

        val viewModel = openEditor(repositoryWith(questions), argsFor(questions))
        assertEquals(tramTour, viewModel.event.value)

        val later = tramTour.copy(date = "2026-12-18")
        events.update(later, from = tramTour)
        advanceUntilIdle()
        assertEquals(later, viewModel.event.value)

        events.moveToTrash(later)
        advanceUntilIdle()
        assertNull(viewModel.event.value)
    }

    @Test
    fun aNoteMadeFromAFile_orANewOne_hasNoEvent() = runTest(dispatcher) {
        assertNull(openEditor(repositoryWith(groceries), argsFor(groceries)).event.value)
        assertNull(openEditor(repositoryWith(), newNote).event.value)
    }

    /** The note still opens when the events can't be read. */
    @Test
    fun withoutTheEvents_theNoteHasNone() = runTest(dispatcher) {
        events.failObserve = true
        val questions = groceries.copy(attachmentUri = "event:4")

        val viewModel = openEditor(repositoryWith(questions), argsFor(questions))

        assertNull(viewModel.event.value)
        assertTrue(viewModel.ready.value)
    }

    @Test
    fun opening_startsAtTheSavedScrollAndCursor_withTheCursorKeptInTheText() = runTest(dispatcher) {
        val viewModel = openEditor(repositoryWith(groceries), argsFor(groceries))
        val pastTheEnd = openEditor(repositoryWith(groceries.copy(cursor = 99)), argsFor(groceries))

        assertEquals(40, viewModel.scroll)
        assertEquals(3, viewModel.cursor)
        assertEquals("Milk. eggs".length, pastTheEnd.cursor)
    }

    @Test
    fun openingATrashedNote_showsItButSavesNothing() = runTest(dispatcher) {
        val old = TrashedNote(id = 4, header = "Old", content = "Gone", created = 100, deleted = 50, recordingSeconds = 36)
        val repository = FakeNotesRepository(initialTrash = listOf(old), now = { deletedAt })
        val viewModel = openEditor(repository, NoteEditorArgs(noteId = 4, trashed = true))

        assertTrue(viewModel.ready.value)
        viewModel.onContentChange("Changed", 7)
        viewModel.cover()
        viewModel.onReturn()
        viewModel.moveToTrash()
        advanceUntilIdle()

        assertTrue(viewModel.ready.value)
        assertEquals("Old", viewModel.header)
        assertEquals("Gone", viewModel.content)
        assertEquals(100L, viewModel.created)
        assertEquals(50L, viewModel.deleted)
        assertTrue(repository.opened.isEmpty())
        assertTrue(repository.currentNotes.isEmpty())
        assertEquals(listOf(old), repository.currentTrash)
        assertFalse(viewModel.closed.value)
    }

    @Test
    fun openingATrashedNoteThatIsGone_closes() = runTest(dispatcher) {
        val viewModel = openEditor(FakeNotesRepository(), NoteEditorArgs(noteId = 4, trashed = true))

        assertTrue(viewModel.closed.value)
        assertFalse(viewModel.ready.value)
        assertNull(viewModel.trashMessage)
    }

    private val recipes = TrashedNote(id = 4, header = "Summer recipes", content = "Gazpacho", created = 100, deleted = 50)

    @Test
    fun restoringATrashedNote_putsItBack_andCloses_sayingSo() = runTest(dispatcher) {
        val repository = FakeNotesRepository(initialTrash = listOf(recipes), now = { deletedAt })
        val viewModel = openEditor(repository, NoteEditorArgs(noteId = 4, trashed = true))

        viewModel.restore()
        viewModel.deleteForever() // As if asked for just before the page closes: the note is back, and stays.
        viewModel.cover()
        advanceUntilIdle()

        assertTrue(viewModel.closed.value)
        assertEquals(TrashMessage.Restored(TrashKind.NOTE), viewModel.trashMessage)
        assertEquals("Summer recipes", repository.currentNotes.single().header)
        assertTrue(repository.currentTrash.isEmpty())
    }

    @Test
    fun deletingATrashedNoteForever_removesOnlyThatOne_andCloses_sayingSo() = runTest(dispatcher) {
        val other = recipes.copy(id = 5, header = "Winter recipes")
        val repository = FakeNotesRepository(initialTrash = listOf(recipes, other), now = { deletedAt })
        val viewModel = openEditor(repository, NoteEditorArgs(noteId = 4, trashed = true))

        viewModel.deleteForever()
        advanceUntilIdle()

        assertTrue(viewModel.closed.value)
        assertEquals(TrashMessage.DeletedForever, viewModel.trashMessage)
        assertEquals(listOf(other), repository.currentTrash)
        assertTrue(repository.currentNotes.isEmpty())
    }

    @Test
    fun aTrashedNoteThatCannotBeRestoredOrDeleted_staysOpen_andSaysWhy() = runTest(dispatcher) {
        val repository = FakeNotesRepository(initialTrash = listOf(recipes), now = { deletedAt })
        val viewModel = openEditor(repository, NoteEditorArgs(noteId = 4, trashed = true))
        repository.failWrites = true

        listOf({ viewModel.restore() }, { viewModel.deleteForever() }).forEach { change ->
            change()
            advanceUntilIdle()

            assertEquals("disk full", viewModel.errorMessage.value)
            viewModel.consumeError()
            assertFalse(viewModel.closed.value)
            assertNull(viewModel.trashMessage)
        }
        assertEquals(listOf(recipes), repository.currentTrash)

        repository.failWrites = false
        viewModel.restore()
        advanceUntilIdle()
        assertTrue(viewModel.closed.value)
    }

    @Test
    fun aNoteThatIsNotInTheTrash_isNeitherRestoredNorDeletedForever() = runTest(dispatcher) {
        val repository = repositoryWith(groceries)
        val viewModel = openEditor(repository, argsFor(groceries))

        viewModel.restore()
        viewModel.deleteForever()
        advanceUntilIdle()

        assertFalse(viewModel.closed.value)
        assertEquals(listOf(7L), repository.currentNotes.map { it.id })
    }

    @Test
    fun aSavedNote_isShownOnlyOnceItHasBeenRead() = runTest(dispatcher) {
        val viewModel = NoteEditorViewModel(repositoryWith(groceries), argsFor(groceries), events, now = { openedAt }, turns = turns)
        runCurrent()
        assertFalse(viewModel.ready.value)

        advanceUntilIdle()

        assertTrue(viewModel.ready.value)
        assertEquals("Groceries", viewModel.header)
        assertEquals("Milk. eggs", viewModel.content)
        assertEquals("content://docs/7", viewModel.currentNote().attachmentUri)
    }

    @Test
    fun aNewNoteFromASpokenRequest_startsWithItsWords_andIsSaved() = runTest(dispatcher) {
        val repository = FakeNotesRepository()
        val viewModel = openEditor(repository, NoteEditorArgs(header = "Groceries", content = "milk", cursor = 4))

        assertEquals(4, viewModel.cursor)
        assertEquals(
            listOf(Note(id = 1, header = "Groceries", content = "Milk", created = openedAt, lastOpened = openedAt, cursor = 4)),
            repository.currentNotes,
        )
    }

    @Test
    fun typingIntoANewNote_insertsItOnce_howeverFastTheChangesCome() = runTest(dispatcher) {
        val repository = FakeNotesRepository()
        val viewModel = openEditor(repository, newNote)

        viewModel.onHeaderChange("Plan")
        runCurrent() // The first save is now inserting the note.
        viewModel.onContentChange("first step", 10)
        runCurrent()
        viewModel.onContentChange("first steps", 11)
        advanceUntilIdle()

        assertEquals(
            listOf(Note(id = 1, header = "Plan", content = "First steps", created = openedAt, lastOpened = openedAt, cursor = 11)),
            repository.currentNotes,
        )
    }

    @Test
    fun aNewNoteLeftEmpty_isNeverSaved() = runTest(dispatcher) {
        val repository = FakeNotesRepository()
        val viewModel = openEditor(repository, newNote)

        viewModel.onContentChange("   ", 3)
        viewModel.saveOnLeave()
        advanceUntilIdle()

        assertTrue(repository.currentNotes.isEmpty())
    }

    @Test
    fun edits_saveTheCursorAndTheScrollPosition_toReopenThere() = runTest(dispatcher) {
        val repository = repositoryWith(groceries)
        val viewModel = openEditor(repository, argsFor(groceries))

        viewModel.onScroll(320)
        viewModel.onContentChange("Milk. Eggs. Bread", 17)
        advanceUntilIdle()

        val saved = repository.currentNotes.single()
        assertEquals("Milk. Eggs. Bread", saved.content)
        assertEquals(320, saved.scroll)
        assertEquals(17, saved.cursor)
    }

    /** The page scrolls as a whole (#906), so where its words were corrected, the player can be out of sight. */
    @Test
    fun aVoiceNote_opensFromTheTop_whereItsPlayerIs() = runTest(dispatcher) {
        val corrected = memo.copy(scroll = 320, cursor = 9)

        val viewModel = openEditor(repositoryWith(corrected), argsFor(corrected))

        assertEquals(0, viewModel.scroll)
        assertEquals(9, viewModel.cursor)
    }

    @Test
    fun emptyingTheTitleAndText_deletesTheNoteWithoutTheTrash_andTypingAgainStartsANewOne() = runTest(dispatcher) {
        val repository = repositoryWith(groceries)
        val viewModel = openEditor(repository, argsFor(groceries))

        viewModel.onHeaderChange("")
        viewModel.onContentChange(" ", 1)
        advanceUntilIdle()

        assertTrue(repository.currentNotes.isEmpty())
        assertTrue(repository.currentTrash.isEmpty())

        viewModel.onContentChange("again", 5)
        advanceUntilIdle()

        val again = repository.currentNotes.single()
        assertTrue(again.id != 7L)
        assertEquals("Again", again.content)
        assertEquals(100L, again.created)
    }

    @Test
    fun emptyingAVoiceNotesTitleAndText_keepsTheNote_withItsRecording() = runTest(dispatcher) {
        val repository = repositoryWith(memo)
        val viewModel = openEditor(repository, argsFor(memo))

        viewModel.onContentChange("", 0)
        viewModel.saveOnLeave()
        advanceUntilIdle()

        assertEquals(listOf(memo.copy(content = "", cursor = 0, lastOpened = openedAt)), repository.currentNotes)
        assertEquals(11L, viewModel.noteId)
        assertTrue(viewModel.hasRecording)
    }

    @Test
    fun aVoiceNoteBroughtBackAfterTheProcessEnds_stillHasItsRecording() = runTest(dispatcher) {
        val repository = repositoryWith(memo)
        val before = openEditor(repository, argsFor(memo))

        val after = bringBack(repository, before)

        assertTrue(after.hasRecording)
        after.onContentChange("Call the plumber on Tuesday.", 0)
        advanceUntilIdle()
        assertEquals(36L, repository.currentNotes.single().recordingSeconds)
    }

    @Test
    fun moveToTrash_trashesTheNoteAsTyped_closes_andIsNotSavedAgainOnLeaving() = runTest(dispatcher) {
        val repository = repositoryWith(groceries)
        val viewModel = openEditor(repository, argsFor(groceries))
        viewModel.onContentChange("Milk. Eggs. Bread ", 18)
        advanceUntilIdle()

        viewModel.moveToTrash()
        advanceUntilIdle()
        viewModel.saveOnLeave()
        advanceUntilIdle()

        assertTrue(viewModel.closed.value)
        assertTrue(repository.currentNotes.isEmpty())
        assertEquals(
            listOf(
                TrashedNote(
                    id = 7, header = "Groceries", content = "Milk. Eggs. Bread ", created = 100,
                    deleted = deletedAt, attachmentUri = "content://docs/7",
                )
            ),
            repository.currentTrash,
        )
    }

    /** With Undo in the message that says it, which the person can press once the page has closed. */
    @Test
    fun undoingMoveToTrash_bringsTheNoteBackAsTyped_afterTheEditorIsGone() = runTest(dispatcher) {
        val repository = repositoryWith(groceries)
        val viewModel = openEditor(repository, argsFor(groceries))
        assertNull(viewModel.inTrash)
        viewModel.onContentChange("Milk. Eggs. Bread", 17)
        viewModel.moveToTrash()
        advanceUntilIdle()
        assertEquals("Groceries", viewModel.inTrash?.header)
        viewModel.viewModelScope.cancel() // As when its page has closed.

        assertTrue(viewModel.undoMoveToTrash())
        assertEquals(listOf(7L to "Milk. Eggs. Bread"), repository.currentNotes.map { it.id to it.content })
        assertTrue(repository.currentTrash.isEmpty())
    }

    @Test
    fun moveToTrash_beforeTheNoteWasEverSaved_doesNothing() = runTest(dispatcher) {
        val repository = FakeNotesRepository()
        val viewModel = openEditor(repository, newNote)

        viewModel.moveToTrash()
        advanceUntilIdle()

        assertFalse(viewModel.closed.value)
        assertTrue(repository.currentTrash.isEmpty())
    }

    @Test
    fun leaving_savesTheLastEdits_evenWhenTheScreenClosesAtOnce() = runTest(dispatcher) {
        // viewModelScope runs on Main.immediate, which starts each save at once, as an unconfined dispatcher does.
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val repository = FakeNotesRepository()
        val store = ViewModelStore()
        val factory = viewModelFactory { initializer { NoteEditorViewModel(repository, newNote, events, turns = turns) } }
        val viewModel = ViewModelProvider(store, factory)[NoteEditorViewModel::class.java]

        viewModel.onContentChange("last words", 10)
        viewModel.saveOnLeave()
        store.clear() // The screen closes: its ViewModel is cleared, which cancels viewModelScope.
        advanceUntilIdle()

        assertEquals(listOf("Last words"), repository.currentNotes.map { it.content })
    }

    @Test
    fun aSaveThatFails_showsAnError_andIsTriedAgainOnLeaving() = runTest(dispatcher) {
        val repository = repositoryWith(groceries)
        val viewModel = openEditor(repository, argsFor(groceries))
        repository.failWrites = true

        viewModel.onContentChange("Milk", 4)
        advanceUntilIdle()

        assertEquals("disk full", viewModel.errorMessage.value)
        assertEquals("Milk. Eggs", repository.currentNotes.single().content)

        repository.failWrites = false
        viewModel.consumeError()
        viewModel.saveOnLeave()
        advanceUntilIdle()

        assertNull(viewModel.errorMessage.value)
        assertEquals("Milk", repository.currentNotes.single().content)
    }

    @Test
    fun aTrashThatFails_showsAnError_andTheNoteStaysAndKeepsSaving() = runTest(dispatcher) {
        val repository = repositoryWith(groceries)
        val viewModel = openEditor(repository, argsFor(groceries))
        repository.failWrites = true

        viewModel.moveToTrash()
        advanceUntilIdle()

        assertEquals("disk full", viewModel.errorMessage.value)
        assertFalse(viewModel.closed.value)

        repository.failWrites = false
        viewModel.onContentChange("Milk", 4)
        advanceUntilIdle()

        assertEquals("Milk", repository.currentNotes.single().content)
        assertTrue(repository.currentTrash.isEmpty())
    }

    @Test
    fun anEditorBroughtBackAfterTheProcessEnds_showsTheLatestEdits_andSavesNothingOlderOverThem() = runTest(dispatcher) {
        val repository = repositoryWith(bookList)
        val before = openEditor(repository, argsFor(bookList))
        before.onHeaderChange("Books to read")
        before.onScroll(120)
        before.onContentChange("ZedDune.\nThe Hobbit.", 3)
        before.saveOnLeave()
        advanceUntilIdle()

        val after = bringBack(repository, before)

        val saved = repository.currentNotes.single()
        assertEquals("ZedDune.\nThe Hobbit.", saved.content)
        assertEquals("Books to read", saved.header)
        assertEquals(3, saved.cursor)
        assertTrue(after.ready.value)
        assertEquals(3L, after.noteId)
        assertEquals("Books to read", after.header)
        assertEquals("ZedDune.\nThe Hobbit.", after.content)
        assertEquals(3, after.cursor)
        assertEquals(120, after.scroll)
    }

    @Test
    fun aNewNoteBroughtBackAfterTheProcessEnds_isUpdated_notSavedASecondTime() = runTest(dispatcher) {
        val repository = FakeNotesRepository()
        val before = openEditor(repository, newNote)
        before.onHeaderChange("Plan")
        before.onContentChange("First step", 10)
        before.saveOnLeave()
        advanceUntilIdle()

        val after = bringBack(repository, before)
        after.onContentChange("First step. Second", 18)
        advanceUntilIdle()

        assertEquals(1L, after.noteId)
        assertEquals(
            listOf(Note(id = 1, header = "Plan", content = "First step. Second", created = openedAt, lastOpened = openedAt, cursor = 18)),
            repository.currentNotes,
        )
    }

    @Test
    fun anEditorBroughtBackAfterItsNoteWasEmptied_opensEmpty_andTypingStartsANewNote() = runTest(dispatcher) {
        val repository = repositoryWith(bookList)
        val before = openEditor(repository, argsFor(bookList))
        before.onHeaderChange("")
        before.onContentChange("", 0)
        advanceUntilIdle() // The emptied note is deleted.

        val after = bringBack(repository, before)

        assertEquals("", after.header)
        assertEquals("", after.content)
        assertTrue(repository.currentNotes.isEmpty())

        after.onContentChange("Again", 5)
        advanceUntilIdle()

        val again = repository.currentNotes.single()
        assertEquals("Again", again.content)
        assertTrue(again.id != 3L)
    }

    @Test
    fun openingANoteThatIsGone_startsEmpty_andSavesNothing() = runTest(dispatcher) {
        val repository = FakeNotesRepository()

        val editor = openEditor(repository, argsFor(bookList))
        editor.saveOnLeave()
        advanceUntilIdle()

        assertEquals(0L, editor.noteId)
        assertEquals("", editor.content)
        assertFalse(editor.gone.value)
        assertTrue(repository.currentNotes.isEmpty())
    }

    /** Sync can delete a note while the app is closed (#742). */
    @Test
    fun anEditorBroughtBackToANoteDeletedMeanwhile_saysItIsGone_andSavesNothing() = runTest(dispatcher) {
        val repository = repositoryWith(bookList)
        val before = openEditor(repository, argsFor(bookList))
        repository.delete(bookList)

        val after = bringBack(repository, before)

        assertTrue(after.gone.value)
        assertFalse(after.ready.value)
        after.saveOnLeave()
        advanceUntilIdle()
        assertTrue(repository.currentNotes.isEmpty())
    }

    @Test
    fun anEditorBroughtBackThatCannotReadItsNote_showsAnError_andNeitherSavesNorTrashesIt() = runTest(dispatcher) {
        val repository = repositoryWith(bookList)
        repository.failReads = true

        val after = openEditor(repository, argsFor(bookList))
        after.onContentChange("Typed anyway", 12)
        after.saveOnLeave()
        after.moveToTrash()
        advanceUntilIdle()

        assertFalse(after.ready.value)
        assertEquals("disk unreadable", after.errorMessage.value)
        assertEquals(listOf(bookList), repository.currentNotes)
        assertTrue(repository.currentTrash.isEmpty())
        assertFalse(after.closed.value)
    }

    // ---- A note open in two editors, as when the widget opens it over its own (#799).

    @Test
    fun comingBack_goesOnFromWhatAnotherEditorSaved() = runTest(dispatcher) {
        val repository = FakeNotesRepository()
        val first = openEditor(repository, newNote)
        first.onContentChange("Gamma", 5)
        advanceUntilIdle()
        first.cover()
        val second = openEditor(repository, NoteEditorArgs(noteId = first.noteId))
        second.onHeaderChange("Greek")
        second.onScroll(80)
        second.onContentChange("Gamma delta", 11)
        second.saveOnLeave()

        first.onReturn()
        advanceUntilIdle()

        assertEquals("Greek", first.header)
        assertEquals("Gamma delta", first.content)
        assertEquals(11, first.cursor)
        assertEquals(80, first.scroll)
        assertEquals(1, first.revision.value)

        first.onContentChange("Gamma delta x", 13)
        advanceUntilIdle()

        val saved = repository.currentNotes.single()
        assertEquals("Greek", saved.header)
        assertEquals("Gamma delta x", saved.content)
    }

    @Test
    fun comingBack_waitsForTheOtherEditorsLastSave_andTakesNothingTypedUntilThen() = runTest(dispatcher) {
        val repository = repositoryWith(bookList)
        val first = openEditor(repository, argsFor(bookList))
        first.cover()
        val second = openEditor(repository, argsFor(bookList))

        second.onContentChange("Dune. Emma", 10)
        runCurrent() // This save is now on its way, and the next one waits for it.
        second.onContentChange("Dune. Emma. Ulysses", 19)
        second.saveOnLeave()
        first.onReturn()
        first.onContentChange("Dune.\nThe Hobbit. Typed too soon", 33)
        runCurrent()
        assertFalse(first.ready.value)
        advanceUntilIdle()

        assertTrue(first.ready.value)
        assertEquals("Dune. Emma. Ulysses", first.content)
        assertEquals("Dune. Emma. Ulysses", repository.currentNotes.single().content)
    }

    @Test
    fun comingBackToANoteNobodyChanged_goesOnAsItWas() = runTest(dispatcher) {
        val repository = repositoryWith(groceries)
        val first = openEditor(repository, argsFor(groceries))
        first.onContentChange("Milk. Eggs. ", 12) // Saved without the space at the end.
        advanceUntilIdle()
        first.onScroll(90)
        first.cover()
        openEditor(repository, argsFor(groceries)).saveOnLeave()

        first.onReturn()
        advanceUntilIdle()

        assertTrue(first.ready.value)
        assertEquals("Milk. Eggs. ", first.content)
        assertEquals(12, first.cursor)
        assertEquals(90, first.scroll)
        assertEquals(0, first.revision.value)
    }

    @Test
    fun comingBackToTheApp_keepsTheNoteThereMeanwhile() = runTest(dispatcher) {
        val repository = repositoryWith(groceries)
        val viewModel = openEditor(repository, argsFor(groceries))

        viewModel.saveOnLeave() // The app goes to the background, with nothing over the editor.
        advanceUntilIdle()
        viewModel.onReturn()
        assertTrue(viewModel.ready.value)
        viewModel.onContentChange("Milk", 4)
        advanceUntilIdle()

        assertEquals("Milk", viewModel.content)
        assertEquals("Milk", repository.currentNotes.single().content)
    }

    /** An editor that isn't covered still has its text fields, and the keyboard can report back to them late. */
    @Test
    fun whatTheKeyboardReportsAfterThePersonLeft_isNeverSavedOverANewerNote() = runTest(dispatcher) {
        val repository = repositoryWith(bookList)
        val first = openEditor(repository, argsFor(bookList))
        first.onContentChange("Dune.", 5)
        advanceUntilIdle()
        first.saveOnLeave()
        val second = openEditor(repository, argsFor(bookList))
        second.onContentChange("Dune. Emma.", 11)
        advanceUntilIdle()

        first.onContentChange("Dune.", 5) // Only the word it underlines changed.
        advanceUntilIdle()
        assertEquals("Dune. Emma.", repository.currentNotes.single().content)

        first.onContentChange("Dune. It", 8)
        first.onReturn() // The change isn't saved yet.
        advanceUntilIdle()

        assertEquals("Dune. Emma.", repository.currentNotes.single().content)
        assertEquals("Dune. Emma.", first.content)
    }

    @Test
    fun whatTheKeyboardReportsAfterThePersonLeft_isSaved_whenTheNoteIsStillTheSame() = runTest(dispatcher) {
        val repository = repositoryWith(bookList)
        val viewModel = openEditor(repository, argsFor(bookList))
        viewModel.saveOnLeave()

        viewModel.onContentChange("Dune. Emma.", 11)
        advanceUntilIdle()
        viewModel.onContentChange("Dune. Emma. It", 14)
        viewModel.onReturn()
        advanceUntilIdle()

        assertEquals("Dune. Emma. It", repository.currentNotes.single().content)
        assertEquals("Dune. Emma. It", viewModel.content)
    }

    @Test
    fun comingBackToTheApp_withANoteThatCannotBeRead_readsItBeforeTheNextSave() = runTest(dispatcher) {
        val repository = repositoryWith(bookList)
        val first = openEditor(repository, argsFor(bookList))
        first.saveOnLeave()
        openEditor(repository, argsFor(bookList)).onContentChange("Dune. Emma.", 11)
        advanceUntilIdle()
        repository.failReads = true
        first.onReturn()
        advanceUntilIdle()
        assertEquals("disk unreadable", first.errorMessage.value)
        repository.failReads = false

        first.onContentChange("Dune. It", 8)
        advanceUntilIdle()

        assertEquals("Dune. Emma.", repository.currentNotes.single().content)
        assertEquals("Dune. Emma.", first.content)
        first.onContentChange("Dune. Emma. It", 14)
        advanceUntilIdle()
        assertEquals("Dune. Emma. It", repository.currentNotes.single().content)
    }

    @Test
    fun comingBackToANoteDeletedInAnotherEditor_closes_andLeavesItInTheTrash() = runTest(dispatcher) {
        val repository = repositoryWith(groceries)
        val first = openEditor(repository, argsFor(groceries))
        first.cover()
        val second = openEditor(repository, argsFor(groceries))
        second.onContentChange("Milk", 4)
        second.moveToTrash()

        first.onReturn()
        advanceUntilIdle()
        first.saveOnLeave()
        advanceUntilIdle()

        assertTrue(first.closed.value)
        assertTrue(repository.currentNotes.isEmpty())
        assertEquals(listOf("Milk"), repository.currentTrash.map { it.content })
    }

    @Test
    fun comingBackToANoteEmptiedInAnotherEditor_closes_andSavesNothing() = runTest(dispatcher) {
        val repository = repositoryWith(groceries)
        val first = openEditor(repository, argsFor(groceries))
        first.cover()
        val second = openEditor(repository, argsFor(groceries))
        second.onHeaderChange("")
        second.onContentChange("", 0)
        second.saveOnLeave()

        first.onReturn()
        advanceUntilIdle()
        first.saveOnLeave()
        advanceUntilIdle()

        assertTrue(first.closed.value)
        assertTrue(repository.currentNotes.isEmpty())
    }

    @Test
    fun comingBackToANewNoteStillEmpty_isReadyForItsFirstWords() = runTest(dispatcher) {
        val repository = FakeNotesRepository()
        val viewModel = openEditor(repository, newNote)
        viewModel.cover()
        assertFalse(viewModel.ready.value)

        viewModel.onReturn()
        advanceUntilIdle()
        viewModel.onContentChange("Plan", 4)
        advanceUntilIdle()

        assertTrue(viewModel.ready.value)
        assertEquals("Plan", repository.currentNotes.single().content)
    }

    @Test
    fun comingBackToANoteThatCannotBeRead_savesNothingOverIt_untilItCan() = runTest(dispatcher) {
        val repository = repositoryWith(groceries)
        val first = openEditor(repository, argsFor(groceries))
        first.cover()
        openEditor(repository, argsFor(groceries)).apply { onContentChange("Milk", 4) }.saveOnLeave()
        advanceUntilIdle()
        repository.failReads = true

        first.onReturn()
        advanceUntilIdle()
        first.onContentChange("Milk. Eggs. Bread", 17)
        first.cover()
        advanceUntilIdle()

        assertEquals("disk unreadable", first.errorMessage.value)
        assertFalse(first.ready.value)
        assertEquals("Milk", repository.currentNotes.single().content)

        repository.failReads = false
        first.onReturn()
        advanceUntilIdle()

        assertTrue(first.ready.value)
        assertEquals("Milk", first.content)
    }

    @Test
    fun anEditorCoveredWhileItReadsItsNote_readsItAgain_whenThePersonComesBack() = runTest(dispatcher) {
        val repository = repositoryWith(groceries)
        val first = NoteEditorViewModel(repository, argsFor(groceries), events, now = { openedAt }, turns = turns)
        runCurrent()
        first.cover()
        val second = openEditor(repository, argsFor(groceries))
        assertFalse(first.ready.value)
        second.onContentChange("Milk", 4)
        second.saveOnLeave()

        first.onReturn()
        advanceUntilIdle()

        assertTrue(first.ready.value)
        assertEquals("Milk", first.content)
    }

    // Sync with AI Multi changes the note while it is open (#741).

    @Test
    fun whatSyncChanges_showsWhileTheNoteIsOpen_andStays() = runTest(dispatcher) {
        val repository = repositoryWith(groceries)
        val viewModel = openEditor(repository, argsFor(groceries))

        repository.sync(7) { copy(header = "Shopping", content = "Milk. Eggs. Bread.") }
        advanceUntilIdle()

        assertEquals("Shopping" to "Milk. Eggs. Bread.", viewModel.header to viewModel.content)
        assertEquals(1, viewModel.revision.value)
        assertEquals("The cursor stays where it was", 3, viewModel.cursor)

        viewModel.onContentChange("Milk. Eggs. Bread. Tea.", 23)
        advanceUntilIdle()
        assertEquals("Shopping" to "Milk. Eggs. Bread. Tea.", repository.currentNotes.single().let { it.header to it.content })
        assertEquals("Its own saves aren't news", 1, viewModel.revision.value)
    }

    @Test
    fun aTitleTypedWhileSyncChangesTheText_isSavedWithIt() = runTest(dispatcher) {
        val repository = repositoryWith(groceries)
        val viewModel = openEditor(repository, argsFor(groceries))

        viewModel.onHeaderChange("Groceries for Sunday ")
        repository.sync(7) { copy(content = "Milk. Eggs. Bread.") }
        advanceUntilIdle()

        assertEquals("Groceries for Sunday" to "Milk. Eggs. Bread.", repository.currentNotes.single().let { it.header to it.content })
        assertEquals("As typed, so the next word can follow", "Groceries for Sunday ", viewModel.header)
        assertEquals("Milk. Eggs. Bread.", viewModel.content)
    }

    @Test
    fun aTextTypedWhileSyncChangesItToo_staysOnScreen_andSyncsIsKeptAsANoteOfItsOwn() = runTest(dispatcher) {
        val repository = repositoryWith(groceries)
        val viewModel = openEditor(repository, argsFor(groceries))

        viewModel.onContentChange("Milk. Eggs. Tea.", 16)
        repository.sync(7) { copy(content = "Milk. Eggs. Bread.") }
        advanceUntilIdle()

        assertEquals("Milk. Eggs. Tea.", viewModel.content)
        assertEquals(0, viewModel.revision.value)
        assertEquals(
            listOf("Groceries" to "Milk. Eggs. Tea.", "Groceries (conflict copy)" to "Milk. Eggs. Bread."),
            repository.currentNotes.map { it.header to it.content },
        )
    }

    @Test
    fun aTextTypedWhileASaveFindsSyncsText_losesNeither() = runTest(dispatcher) {
        val repository = repositoryWith(groceries)
        val viewModel = openEditor(repository, argsFor(groceries))

        viewModel.onHeaderChange("Shopping")
        repository.sync(7) { copy(content = "Milk. Eggs. Bread.") }
        runCurrent() // The title's save is under way.
        viewModel.onContentChange("Milk. Eggs. Tea.", 16)
        advanceUntilIdle()

        assertEquals("Shopping" to "Milk. Eggs. Tea.", viewModel.header to viewModel.content)
        assertEquals(
            listOf("Shopping" to "Milk. Eggs. Tea.", "Shopping (conflict copy)" to "Milk. Eggs. Bread."),
            repository.currentNotes.map { it.header to it.content },
        )
    }

    @Test
    fun aNoteThatSyncDeletes_closesItsEditor() = runTest(dispatcher) {
        val repository = repositoryWith(groceries)
        val viewModel = openEditor(repository, argsFor(groceries))

        repository.moveToTrash(repository.currentNotes)
        advanceUntilIdle()

        assertTrue(viewModel.closed.value)
    }

    @Test
    fun whatSyncChangesWhileThePersonIsAway_showsOnceTheyAreBack() = runTest(dispatcher) {
        val repository = repositoryWith(groceries)
        val viewModel = openEditor(repository, argsFor(groceries))
        viewModel.saveOnLeave()
        advanceUntilIdle()

        repository.sync(7) { copy(content = "Milk. Eggs. Bread.") }
        advanceUntilIdle()
        assertEquals("Milk. eggs", viewModel.content)
        viewModel.onReturn()
        advanceUntilIdle()

        assertEquals("Milk. Eggs. Bread.", viewModel.content)
        assertEquals(1, viewModel.revision.value)
    }

    @Test
    fun aNoteEmptiedAndWrittenAgain_isNotTakenForDeleted() = runTest(dispatcher) {
        val repository = repositoryWith(groceries.copy(header = ""))
        val viewModel = openEditor(repository, argsFor(groceries))

        viewModel.onContentChange("", 0)
        advanceUntilIdle()
        assertTrue(repository.currentNotes.isEmpty())
        viewModel.onContentChange("Tea", 3)
        advanceUntilIdle()

        assertFalse(viewModel.closed.value)
        assertEquals("Tea", repository.currentNotes.single().content)
    }

    // What the editor says about the note under its title, and in its top bar (#762).

    @Test
    fun aSavedNote_saysWhenItWasLastEdited_andTypingInItMakesThatNow() = runTest(dispatcher) {
        val repository = repositoryWith(bookList.copy(updatedAt = 150))
        val viewModel = openEditor(repository, argsFor(bookList))

        assertEquals("Opening it isn't an edit", 150L, viewModel.edited.value)

        viewModel.onContentChange("Dune.\nThe Hobbit.\nEmma.", 22)
        advanceUntilIdle()

        assertEquals(openedAt, viewModel.edited.value)
    }

    @Test
    fun movingTheCursor_orCapitalsTheEditorAdds_areNotEdits() = runTest(dispatcher) {
        val repository = repositoryWith(bookList.copy(content = "dune.\nthe Hobbit.", updatedAt = 150))
        val viewModel = openEditor(repository, argsFor(bookList))

        viewModel.onContentChange(viewModel.content, 2)
        advanceUntilIdle()

        assertEquals("Dune.\nThe Hobbit.", repository.currentNotes.single().content)
        assertEquals(150L, viewModel.edited.value)
    }

    /** The keyboard goes on from the letters it typed: a box that has others loses the next ones (#863). */
    @Test
    fun smallLetters_stayAsTyped_andAreSharedAndSavedWithCapitals() = runTest(dispatcher) {
        val repository = repositoryWith()
        val viewModel = openEditor(repository, newNote)

        viewModel.onHeaderChange("plans. and lists")
        viewModel.onContentChange("hello there. next one ", 22)
        advanceUntilIdle()

        assertEquals("plans. and lists" to "hello there. next one ", viewModel.header to viewModel.content)
        assertEquals("Plans. And lists" to "Hello there. Next one ", viewModel.currentNote().run { header to content })
        assertEquals("Plans. And lists" to "Hello there. Next one", repository.currentNotes.single().run { header to content })
    }

    /** The steps in #1004: the app made "https://docs.Python.Org/3/library/os.Path.Html" of it, a page that isn't there. */
    @Test
    fun aLink_staysAsItWasWritten_whenItsNoteIsOpenedAndChanged() = runTest(dispatcher) {
        val link = "https://docs.python.org/3/library/os.path.html"
        val repository = repositoryWith(groceries.copy(header = "5 km. notes.txt", content = "see $link"))
        val viewModel = openEditor(repository, argsFor(groceries))
        assertEquals("5 km. notes.txt" to "See $link", repository.currentNotes.single().run { header to content })

        viewModel.onContentChange("${viewModel.content} today\n$link", 0)
        advanceUntilIdle()

        assertEquals("See $link today\n$link", repository.currentNotes.single().content)
        assertEquals("See $link today\n$link", viewModel.currentNote().content)
    }

    @Test
    fun aLinkThatIsPutRight_isAnEdit() = runTest(dispatcher) {
        val repository = repositoryWith(groceries.copy(content = "See https://example.Com/map.Html", updatedAt = 150))
        val viewModel = openEditor(repository, argsFor(groceries))
        assertEquals("Opening it isn't one", 150L, viewModel.edited.value)

        viewModel.onContentChange("See https://example.com/map.html", 0)
        advanceUntilIdle()

        assertEquals("See https://example.com/map.html", repository.currentNotes.single().content)
        assertEquals(openedAt, viewModel.edited.value)
    }

    @Test
    fun aTrashedNote_isSharedAsItIs() = runTest(dispatcher) {
        val old = TrashedNote(id = 4, header = "old list", content = "milk. eggs", created = 100, deleted = 50)
        val viewModel = openEditor(FakeNotesRepository(initialTrash = listOf(old)), NoteEditorArgs(noteId = 4, trashed = true))

        assertEquals("old list" to "milk. eggs", viewModel.currentNote().run { header to content })
    }

    @Test
    fun aNewNote_isEditedOnceItIsSaved_andNoLongerOnceItIsEmptied() = runTest(dispatcher) {
        val repository = repositoryWith()
        val viewModel = openEditor(repository, newNote)

        assertNull("A new note isn't saved yet", viewModel.edited.value)

        viewModel.onContentChange("Milk", 4)
        advanceUntilIdle()
        assertEquals(openedAt, viewModel.edited.value)

        viewModel.onContentChange("", 0)
        advanceUntilIdle()
        assertTrue(repository.currentNotes.isEmpty())
        assertNull(viewModel.edited.value)
    }

    @Test
    fun whatSyncChanges_isWhenTheNoteWasEdited() = runTest(dispatcher) {
        val repository = repositoryWith(bookList.copy(updatedAt = 150))
        val viewModel = openEditor(repository, argsFor(bookList))

        repository.sync(3) { copy(content = "Dune.\nThe Hobbit.\nPersuasion.", updatedAt = 777) }
        advanceUntilIdle()

        assertEquals("Dune.\nThe Hobbit.\nPersuasion.", viewModel.content)
        assertEquals(777L, viewModel.edited.value)
    }

    @Test
    fun aNoteInTheTrash_wasNotEditedHere() = runTest(dispatcher) {
        val repository = FakeNotesRepository(
            initialTrash = listOf(TrashedNote(id = 9, header = "Old list", content = "Milk", created = 1, deleted = deletedAt)),
        )
        val viewModel = openEditor(repository, NoteEditorArgs(noteId = 9, trashed = true))

        assertNull(viewModel.edited.value)
        assertFalse(viewModel.saveFailed.value)
    }

    @Test
    fun aSaveThatFails_saysSo_untilASaveWorksAgain() = runTest(dispatcher) {
        val repository = repositoryWith(bookList)
        val viewModel = openEditor(repository, argsFor(bookList))
        assertFalse(viewModel.saveFailed.value)

        repository.failWrites = true
        viewModel.onContentChange("Dune.\nThe Hobbit.\nEmma.", 22)
        advanceUntilIdle()
        assertTrue(viewModel.saveFailed.value)

        repository.failWrites = false
        viewModel.onContentChange("Dune.\nThe Hobbit.\nEmma.\nPersuasion.", 34)
        advanceUntilIdle()
        assertFalse(viewModel.saveFailed.value)
        assertEquals("Dune.\nThe Hobbit.\nEmma.\nPersuasion.", repository.currentNotes.single().content)
    }

    // Files on the note (#865).

    @Test
    fun theFilesAreOnTheNote_onceItIsSaved() = runTest(dispatcher) {
        val repository = repositoryWith()
        val viewModel = openEditor(repository, newNote)
        assertNull(viewModel.filesOf.value)

        viewModel.onContentChange("Milk", 4)
        advanceUntilIdle()
        assertEquals(repository.filesOf(viewModel.noteId), viewModel.filesOf.value)
        assertNotNull(viewModel.filesOf.value)

        viewModel.onContentChange("", 0)
        advanceUntilIdle()
        assertNull("The emptied note is deleted", viewModel.filesOf.value)

        val trash = FakeNotesRepository(
            initialTrash = listOf(TrashedNote(id = 9, header = "Old list", content = "Milk", created = 1, deleted = deletedAt)),
        )
        assertEquals("Also one in the trash", FilesOf.note("note-9"), openEditor(trash, NoteEditorArgs(noteId = 9, trashed = true)).filesOf.value)
    }

    @Test
    fun pickingFilesForANewNote_savesIt_andItStaysWithNothingTypedInIt() = runTest(dispatcher) {
        val repository = repositoryWith()
        val viewModel = openEditor(repository, newNote)
        // The picker is over the editor, which is in front again before the files come.
        viewModel.saveOnLeave()
        viewModel.onReturn()

        val item = viewModel.saveForFiles()

        val id = repository.currentNotes.single().id
        assertEquals(repository.filesOf(id), item)
        viewModel.saveOnLeave() // While they're being copied.
        viewModel.onReturn()
        advanceUntilIdle()
        assertEquals(listOf(id), repository.currentNotes.map { it.id })

        repository.fileCounts.value += id to 1
        viewModel.onFilesAdded()
        advanceUntilIdle()
        viewModel.onContentChange("Milk", 4)
        viewModel.onContentChange("", 0)
        advanceUntilIdle()
        assertEquals("It has files", listOf(id), repository.currentNotes.map { it.id })
        assertEquals(id, viewModel.noteId)
    }

    @Test
    fun aNewNote_whoseFilesWereAllRefused_goesAway() = runTest(dispatcher) {
        val repository = repositoryWith()
        val viewModel = openEditor(repository, newNote)
        viewModel.saveForFiles()

        viewModel.onFilesAdded()
        advanceUntilIdle()

        assertTrue(repository.currentNotes.isEmpty())
        assertEquals(0L, viewModel.noteId)

        // It's still there to type in, and to add others to.
        viewModel.onContentChange("Milk", 4)
        advanceUntilIdle()
        assertEquals(listOf("Milk"), repository.currentNotes.map { it.content })
    }

    @Test
    fun aNoteWithOnlyFiles_opensAgain() = runTest(dispatcher) {
        val repository = repositoryWith(groceries.copy(header = "", content = "", attachmentUri = null))
        repository.fileCounts.value += groceries.id to 1

        val viewModel = openEditor(repository, argsFor(groceries))

        assertTrue(viewModel.ready.value)
        assertEquals(listOf(groceries.id), repository.currentNotes.map { it.id })
    }

    @Test
    fun leavingANoteWithOnlyFiles_givesItATitle_whichShows() = runTest(dispatcher) {
        val repository = repositoryWith(groceries.copy(header = "", content = "", attachmentUri = null))
        repository.fileCounts.value += groceries.id to 1
        val viewModel = openEditor(repository, argsFor(groceries))
        val revision = viewModel.revision.value

        viewModel.saveOnLeave() // To the picker, for another file.
        viewModel.onReturn()
        advanceUntilIdle()
        assertEquals("", repository.currentNotes.single().header)

        viewModel.saveOnLeave(title = "Photo")
        advanceUntilIdle()
        assertEquals("Photo", repository.currentNotes.single().header)

        viewModel.onReturn()
        advanceUntilIdle()
        assertEquals("Photo", viewModel.header)
        assertTrue(viewModel.revision.value > revision)
    }

    @Test
    fun aNoteWithATitleOrAText_keepsThem_andANewOneWithoutFilesIsntSaved() = runTest(dispatcher) {
        val repository = repositoryWith(bookList.copy(header = ""))
        openEditor(repository, argsFor(bookList)).saveOnLeave(title = "Photo")
        openEditor(repository, newNote).saveOnLeave(title = "Photo")
        advanceUntilIdle()
        assertEquals(listOf("" to bookList.content), repository.currentNotes.map { it.header to it.content })
    }

    @Test
    fun aNoteThatCantBeSaved_takesNoFiles_andSaysSo() = runTest(dispatcher) {
        val repository = repositoryWith()
        val viewModel = openEditor(repository, newNote)
        repository.failWrites = true

        assertNull(viewModel.saveForFiles())

        assertEquals("disk full", viewModel.errorMessage.value)
        assertTrue(viewModel.saveFailed.value)
        assertTrue(repository.currentNotes.isEmpty())
    }

    // Adding a recording to a note (#905): the recording page opens over the editor, and the recorder puts it on the saved note.

    @Test
    fun aRecordingMadeForTheNote_isThereWhenThePersonIsBack_withItsWordsAtTheEnd() = runTest(dispatcher) {
        val repository = repositoryWith(groceries)
        val viewModel = openEditor(repository, argsFor(groceries))
        viewModel.onContentChange("Milk. Eggs. Bread", 17)

        val id = saveForRecording(viewModel)
        assertEquals(7L, id)
        assertEquals("Milk. Eggs. Bread", repository.currentNotes.single().content)
        viewModel.cover()
        repository.addVoiceNote(7, "And two lemons.", recording)
        viewModel.onReturn()
        advanceUntilIdle()

        assertTrue(viewModel.hasRecording)
        assertEquals("Milk. Eggs. Bread\n\nAnd two lemons.", viewModel.content)
        assertEquals(17, viewModel.cursor)
        assertTrue(viewModel.ready.value)

        // It stays on the note as the person goes on.
        viewModel.onContentChange("Milk\n\nAnd two lemons.", 4)
        advanceUntilIdle()
        assertEquals(12L, repository.currentNotes.single().recordingSeconds)
    }

    @Test
    fun aNewNoteWithNothingTyped_isSavedForItsRecording_andKeepsIt() = runTest(dispatcher) {
        val repository = repositoryWith()
        val viewModel = openEditor(repository, newNote)

        val id = checkNotNull(saveForRecording(viewModel))
        viewModel.saveOnLeave(title = "photo.jpg")
        viewModel.onCovered()
        advanceUntilIdle()
        assertEquals("", repository.currentNotes.single().header)

        repository.addVoiceNote(id, "", recording)
        viewModel.onReturn()
        advanceUntilIdle()

        assertEquals(id, viewModel.noteId)
        assertEquals(listOf(true), repository.currentNotes.map { it.hasRecording })
    }

    @Test
    fun aNewNoteWithNothingTyped_goesAway_whenNothingWasRecorded() = runTest(dispatcher) {
        val repository = repositoryWith()
        val viewModel = openEditor(repository, newNote)
        saveForRecording(viewModel)
        viewModel.cover()
        advanceUntilIdle()
        assertEquals(1, repository.currentNotes.size)

        viewModel.onReturn()
        advanceUntilIdle()

        assertEquals(emptyList<Note>(), repository.currentNotes)
        assertEquals(0L, viewModel.noteId)
        assertTrue(viewModel.ready.value)
        assertFalse(viewModel.closed.value)
    }

    /** The recording page can be closed while it records, and its notification stops it. */
    @Test
    fun aRecordingThatEndsWhileTheNoteIsOpen_showsAtOnce_andSoDoItsLastWords() = runTest(dispatcher) {
        val repository = repositoryWith(groceries)
        val viewModel = openEditor(repository, argsFor(groceries))

        repository.addVoiceNote(7, "Two", recording)
        advanceUntilIdle()
        assertEquals("Milk. Eggs\n\nTwo", viewModel.content)

        repository.finishWords(7, recording.uuid, from = "Two", to = "Two lemons.", end = WordsEnd.ALL_IN)
        advanceUntilIdle()
        assertEquals("Milk. Eggs\n\nTwo lemons.", viewModel.content)
    }

    /** The phone writes the words of a recording while the person types in its note: they go after what was typed (#907). */
    @Test
    fun wordsThatComeInWhileThePersonTypes_goAtTheEnd_andNoCopyIsMade() = runTest(dispatcher) {
        val repository = repositoryWith(groceries)
        val viewModel = openEditor(repository, argsFor(groceries))
        repository.addVoiceNote(7, "", recording)
        advanceUntilIdle()

        viewModel.onContentChange("Milk. Eggs. Bread", 17)
        runCurrent() // It isn't saved yet.
        repository.writeWords(recording.uuid, "Two lemons.")
        advanceUntilIdle()

        assertEquals(listOf("Milk. Eggs. Bread\n\nTwo lemons."), repository.currentNotes.map { it.content })
        assertEquals("Milk. Eggs. Bread\n\nTwo lemons.", viewModel.content)
        assertEquals("The cursor stays where the person types", 17, viewModel.cursor)
    }

    @Test
    fun aRecordingWithoutWords_showsAsWell() = runTest(dispatcher) {
        val repository = repositoryWith(groceries)
        val viewModel = openEditor(repository, argsFor(groceries))
        val revision = viewModel.revision.value

        repository.addVoiceNote(7, "", recording)
        advanceUntilIdle()

        // The text is as it was, so the cursor stays where the person has it.
        assertEquals(revision, viewModel.revision.value)
        assertEquals("Milk. eggs", viewModel.content)
    }

    @Test
    fun deletingTheSound_leavesTheWords() = runTest(dispatcher) {
        val repository = repositoryWith(memo)
        val viewModel = openEditor(repository, argsFor(memo))

        repository.sync(11) { copy(recordingSeconds = null) }
        viewModel.onFileDeleted()
        advanceUntilIdle()

        assertEquals(listOf(memo.content to false), repository.currentNotes.map { it.content to it.hasRecording })
        assertEquals(11L, viewModel.noteId)
    }

    @Test
    fun deletingOneOfTwoSounds_leavesTheNote_alsoWithNothingElseOnIt() = runTest(dispatcher) {
        val repository = repositoryWith(memo.copy(content = "", recordingSeconds = 72))
        val viewModel = openEditor(repository, argsFor(memo))

        repository.sync(11) { copy(recordingSeconds = 36) }
        viewModel.onFileDeleted()
        advanceUntilIdle()

        assertEquals(listOf(11L), repository.currentNotes.map { it.id })
    }

    @Test
    fun deletingTheSoundOfANoteWithNothingElse_leavesNoEmptyNote() = runTest(dispatcher) {
        val repository = repositoryWith(memo.copy(content = ""))
        val viewModel = openEditor(repository, argsFor(memo))

        repository.sync(11) { copy(recordingSeconds = null) }
        viewModel.onFileDeleted()
        advanceUntilIdle()

        assertEquals(emptyList<Note>(), repository.currentNotes)
        assertEquals(0L, viewModel.noteId)
        assertFalse(viewModel.closed.value)
    }

    private suspend fun TestScope.saveForRecording(viewModel: NoteEditorViewModel): Long? {
        val id = viewModel.saveForRecording()
        advanceUntilIdle()
        return id
    }
}

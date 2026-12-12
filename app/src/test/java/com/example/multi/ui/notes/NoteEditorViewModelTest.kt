package com.example.multi.ui.notes

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.multi.Note
import com.example.multi.TrashedNote
import com.example.multi.data.NotesRepository
import com.example.multi.testutil.FakeNotesRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NoteEditorViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val openedAt = 5_000L
    private val deletedAt = 9_000L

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

    /** An audio note (#737), as the recorder saves one: its transcript, with no title. */
    private val memo = Note(id = 11, content = "Call the plumber on Monday.", created = 500, lastOpened = 600, audioFile = "memo.m4a")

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
        openEditor(repository, NoteEditorArgs(noteId = before.noteId))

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
        val viewModel = NoteEditorViewModel(repository, args, now = { openedAt })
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
    fun opening_startsAtTheSavedScrollAndCursor_withTheCursorKeptInTheText() = runTest(dispatcher) {
        val viewModel = openEditor(repositoryWith(groceries), argsFor(groceries))
        val pastTheEnd = openEditor(repositoryWith(groceries.copy(cursor = 99)), argsFor(groceries))

        assertEquals(40, viewModel.scroll)
        assertEquals(3, viewModel.cursor)
        assertEquals("Milk. eggs".length, pastTheEnd.cursor)
    }

    @Test
    fun openingATrashedNote_showsItButSavesNothing() = runTest(dispatcher) {
        val old = TrashedNote(id = 4, header = "Old", content = "Gone", created = 100, deleted = 50, audioFile = "old.m4a")
        val repository = FakeNotesRepository(initialTrash = listOf(old), now = { deletedAt })
        val viewModel = openEditor(repository, NoteEditorArgs(noteId = 4, trashed = true))

        assertTrue(viewModel.ready.value)
        viewModel.onContentChange("Changed", 7)
        viewModel.saveOnLeave()
        viewModel.moveToTrash()
        advanceUntilIdle()

        assertEquals("Old", viewModel.header)
        assertEquals("Gone", viewModel.content)
        assertEquals(100L, viewModel.created)
        assertEquals(50L, viewModel.deleted)
        assertEquals("old.m4a", viewModel.audioFile)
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
    }

    @Test
    fun aSavedNote_isShownOnlyOnceItHasBeenRead() = runTest(dispatcher) {
        val viewModel = NoteEditorViewModel(repositoryWith(groceries), argsFor(groceries), now = { openedAt })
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
    fun emptyingAnAudioNotesTitleAndText_keepsTheNote_withItsRecording() = runTest(dispatcher) {
        val repository = repositoryWith(memo)
        val viewModel = openEditor(repository, argsFor(memo))

        viewModel.onContentChange("", 0)
        viewModel.saveOnLeave()
        advanceUntilIdle()

        assertEquals(listOf(memo.copy(content = "", cursor = 0, lastOpened = openedAt)), repository.currentNotes)
        assertEquals(11L, viewModel.noteId)
        assertEquals("memo.m4a", viewModel.audioFile)
    }

    @Test
    fun anAudioNoteBroughtBackAfterTheProcessEnds_stillHasItsRecording() = runTest(dispatcher) {
        val repository = repositoryWith(memo)
        val before = openEditor(repository, argsFor(memo))

        val after = bringBack(repository, before)

        assertEquals("memo.m4a", after.audioFile)
        assertEquals("memo.m4a", after.currentNote().audioFile)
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
        val factory = viewModelFactory { initializer { NoteEditorViewModel(repository, newNote) } }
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
    fun anEditorBroughtBackToANoteThatIsGone_opensEmpty_andSavesNothing() = runTest(dispatcher) {
        val repository = FakeNotesRepository()

        val after = openEditor(repository, argsFor(bookList))
        after.saveOnLeave()
        advanceUntilIdle()

        assertEquals(0L, after.noteId)
        assertEquals("", after.content)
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
}

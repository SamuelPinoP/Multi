package com.example.multi.ui.notes

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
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

    /** What a screen passes when it opens [note], as the notes list does. */
    private fun argsFor(note: Note) = NoteEditorArgs(
        noteId = note.id,
        header = note.header,
        content = note.content,
        created = note.created,
        scroll = note.scroll,
        cursor = note.cursor,
        attachmentUri = note.attachmentUri,
    )

    /** What the notes list's new-note button passes: nothing but the time. */
    private val newNote = NoteEditorArgs(created = 1_000L)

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

        openEditor(repository, argsFor(groceries.copy(content = "  milk. eggs \n")))

        assertEquals(listOf(7L to openedAt), repository.opened)
        assertEquals(listOf(groceries.copy(content = "Milk. Eggs", lastOpened = openedAt)), repository.currentNotes)
    }

    @Test
    fun opening_startsAtTheSavedScrollAndCursor_withTheCursorKeptInTheText() = runTest(dispatcher) {
        val viewModel = openEditor(repositoryWith(groceries), argsFor(groceries))
        val pastTheEnd = openEditor(repositoryWith(groceries), argsFor(groceries.copy(cursor = 99)))

        assertEquals(40, viewModel.scroll)
        assertEquals(3, viewModel.cursor)
        assertEquals("Milk. eggs".length, pastTheEnd.cursor)
    }

    @Test
    fun openingATrashedNote_showsItButSavesNothing() = runTest(dispatcher) {
        val repository = FakeNotesRepository(now = { deletedAt })
        val viewModel = openEditor(
            repository,
            NoteEditorArgs(header = "Old", content = "Gone", created = 100, deleted = 50, readOnly = true),
        )

        viewModel.onContentChange("Changed", 7)
        viewModel.saveOnLeave()
        viewModel.moveToTrash()
        advanceUntilIdle()

        assertEquals("Gone", viewModel.content)
        assertEquals(50L, viewModel.deleted)
        assertTrue(repository.opened.isEmpty())
        assertTrue(repository.currentNotes.isEmpty())
        assertTrue(repository.currentTrash.isEmpty())
        assertFalse(viewModel.closed.value)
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
            listOf(Note(id = 1, header = "Plan", content = "First steps", created = 1_000L, lastOpened = openedAt, cursor = 11)),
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
                    id = 1, header = "Groceries", content = "Milk. Eggs. Bread ", created = 100,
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
        val viewModel = ViewModelProvider(store, NoteEditorViewModel.factory(repository, newNote))[NoteEditorViewModel::class.java]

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
}

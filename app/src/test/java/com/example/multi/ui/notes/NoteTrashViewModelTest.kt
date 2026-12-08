package com.example.multi.ui.notes

import com.example.multi.Note
import com.example.multi.TrashedNote
import com.example.multi.data.NotesRepository
import com.example.multi.testutil.FakeNotesRepository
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
class NoteTrashViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val day = 24L * 60 * 60 * 1000
    private val now = 100 * day

    private fun trashed(id: Long, deletedDaysAgo: Long) = TrashedNote(
        id = id,
        header = "Note $id",
        content = "Text $id",
        created = id,
        deleted = now - deletedDaysAgo * day,
        attachmentUri = "content://docs/$id",
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.subscribedViewModel(repository: NotesRepository): NoteTrashViewModel {
        val viewModel = NoteTrashViewModel(repository)
        viewModel.uiState.launchIn(backgroundScope)
        advanceUntilIdle()
        return viewModel
    }

    @Test
    fun uiState_dropsNotesOlderThan30Days_beforeShowingTheTrash() = runTest(dispatcher) {
        val repository = FakeNotesRepository(
            initialTrash = listOf(trashed(1, deletedDaysAgo = 1), trashed(2, deletedDaysAgo = 31)),
            now = { now },
        )
        val viewModel = NoteTrashViewModel(repository)
        val states = mutableListOf<NoteTrashUiState>()

        // Collects every state the screen could draw, not just the latest one.
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.toList(states) }
        advanceUntilIdle()

        assertEquals(1, repository.purgeCallCount)
        val shown = states.filterNot { it.isLoading }
        assertTrue(shown.isNotEmpty())
        assertTrue(shown.all { state -> state.notes.map { it.id } == listOf(1L) })
    }

    @Test
    fun restore_putsTheNoteBackAsTheMostRecentlyOpened_andSaysSo() = runTest(dispatcher) {
        val repository = FakeNotesRepository(initialTrash = listOf(trashed(1, deletedDaysAgo = 1)), now = { now })
        val viewModel = subscribedViewModel(repository)

        viewModel.restore(trashed(1, deletedDaysAgo = 1))
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.notes.isEmpty())
        val restored = repository.currentNotes.single()
        assertEquals(
            Note(
                id = restored.id, header = "Note 1", content = "Text 1", created = 1, lastOpened = now,
                attachmentUri = "content://docs/1",
            ),
            restored,
        )
        assertEquals(NoteTrashMessage.Restored, viewModel.uiState.value.message)
    }

    @Test
    fun deleteForever_removesOnlyThatNote_andSaysSo() = runTest(dispatcher) {
        val repository = FakeNotesRepository(
            initialTrash = listOf(trashed(1, deletedDaysAgo = 1), trashed(2, deletedDaysAgo = 2)),
            now = { now },
        )
        val viewModel = subscribedViewModel(repository)

        viewModel.deleteForever(trashed(1, deletedDaysAgo = 1))
        advanceUntilIdle()

        assertEquals(listOf(2L), viewModel.uiState.value.notes.map { it.id })
        assertTrue(repository.currentNotes.isEmpty())
        assertEquals(NoteTrashMessage.DeletedForever, viewModel.uiState.value.message)
    }

    @Test
    fun emptyTrash_removesEverything_andSaysSo() = runTest(dispatcher) {
        val repository = FakeNotesRepository(
            initialTrash = listOf(trashed(1, deletedDaysAgo = 1), trashed(2, deletedDaysAgo = 2)),
            now = { now },
        )
        val viewModel = subscribedViewModel(repository)

        viewModel.emptyTrash()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.notes.isEmpty())
        assertTrue(repository.currentNotes.isEmpty())
        assertEquals(NoteTrashMessage.Emptied, viewModel.uiState.value.message)
    }

    @Test
    fun consumeMessage_clearsIt() = runTest(dispatcher) {
        val repository = FakeNotesRepository(initialTrash = listOf(trashed(1, deletedDaysAgo = 1)), now = { now })
        val viewModel = subscribedViewModel(repository)
        viewModel.emptyTrash()
        advanceUntilIdle()

        viewModel.consumeMessage()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.message)
    }

    @Test
    fun aChangeThatCannotBeSaved_showsAnError_andKeepsTheTrash() = runTest(dispatcher) {
        val repository = FakeNotesRepository(initialTrash = listOf(trashed(1, deletedDaysAgo = 1)), now = { now })
        val viewModel = subscribedViewModel(repository)
        repository.failWrites = true

        viewModel.restore(trashed(1, deletedDaysAgo = 1))
        advanceUntilIdle()

        assertEquals(listOf(1L), viewModel.uiState.value.notes.map { it.id })
        assertTrue(repository.currentNotes.isEmpty())
        assertEquals(NoteTrashMessage.Error("disk full"), viewModel.uiState.value.message)
    }

    @Test
    fun aTrashThatCannotBeRead_showsAnError_andAnEmptyList() = runTest(dispatcher) {
        val repository = FakeNotesRepository(initialTrash = listOf(trashed(1, deletedDaysAgo = 1)), now = { now })
        repository.failObserve = true
        val viewModel = subscribedViewModel(repository)

        assertFalse(viewModel.uiState.value.isLoading)
        assertTrue(viewModel.uiState.value.notes.isEmpty())
        assertEquals(NoteTrashMessage.Error("boom"), viewModel.uiState.value.message)
    }
}

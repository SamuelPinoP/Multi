package com.example.multi

import com.example.multi.data.attachments.FilesOf
import com.example.multi.testutil.FakeAttachmentsRepository
import com.example.multi.testutil.FakeAudioFiles
import com.example.multi.testutil.FakeEventsRepository
import com.example.multi.testutil.FakeNotesRepository
import com.example.multi.ui.notes.LinkedEvent
import com.example.multi.ui.notes.NotesViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.advanceUntilIdle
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
class NotesViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val events = FakeEventsRepository()
    private val attachments = FakeAttachmentsRepository()
    private val recordings = FakeAudioFiles()
    private val writing = MutableStateFlow(emptySet<String>())

    private fun viewModel(repo: FakeNotesRepository) =
        NotesViewModel(repo, events, attachments, recordings, writing, itemsDispatcher = dispatcher, ioDispatcher = dispatcher)

    private fun note(id: Long, header: String = "n$id") =
        Note(id = id, header = header, content = "body $id", created = id, lastOpened = id)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun uiState_startsLoading_thenEmitsNotes() = runTest(dispatcher) {
        val repo = FakeNotesRepository(listOf(note(1), note(2)))
        val vm = viewModel(repo)

        assertTrue(vm.uiState.value.isLoading)

        vm.uiState.launchIn(backgroundScope)
        advanceUntilIdle()

        assertFalse(vm.uiState.value.isLoading)
        assertEquals(listOf(1L, 2L), vm.uiState.value.notes.map { it.id })
    }

    @Test
    fun moveToTrash_removesSelectedNotes_andTrashesThem() = runTest(dispatcher) {
        val repo = FakeNotesRepository(listOf(note(1), note(2), note(3)))
        val vm = viewModel(repo)
        vm.uiState.launchIn(backgroundScope)
        advanceUntilIdle()

        vm.moveToTrash(setOf(1L, 3L))
        advanceUntilIdle()

        assertEquals(listOf(2L), vm.uiState.value.notes.map { it.id })
        assertEquals(listOf(1L, 3L), repo.trashed.map { it.id }.sorted())
    }

    @Test
    fun moveToTrash_withEmptySelection_isNoOp() = runTest(dispatcher) {
        val repo = FakeNotesRepository(listOf(note(1)))
        val vm = viewModel(repo)
        vm.uiState.launchIn(backgroundScope)
        advanceUntilIdle()

        vm.moveToTrash(emptySet())
        advanceUntilIdle()

        assertEquals(listOf(1L), vm.uiState.value.notes.map { it.id })
        assertTrue(repo.trashed.isEmpty())
    }

    @Test
    fun importNote_makesANoteWithTheFileOnIt() = runTest(dispatcher) {
        val repo = FakeNotesRepository()
        val vm = viewModel(repo)
        vm.uiState.launchIn(backgroundScope)
        attachments.addingWaitsFor = CompletableDeferred()

        vm.importNote("report.pdf", "content://docs/1")
        advanceUntilIdle()
        assertEquals("Until it's there, the note opens the file where it is", "content://docs/1", vm.uiState.value.notes.single().attachmentUri)
        attachments.addingWaitsFor!!.complete(Unit)
        advanceUntilIdle()

        val note = vm.uiState.value.notes.single()
        assertEquals("report.pdf", note.header)
        assertNull(note.attachmentUri)
        assertEquals(listOf("content://docs/1"), attachments.on(FilesOf.note("note-${note.id}")).map { it.name })
    }

    @Test
    fun eachNote_saysHowManyFilesItHas() = runTest(dispatcher) {
        val repo = FakeNotesRepository(initial = listOf(note(1), note(2)))
        val vm = viewModel(repo)
        vm.uiState.launchIn(backgroundScope)
        repo.fileCounts.value = mapOf(2L to 3)
        advanceUntilIdle()

        assertEquals(mapOf(1L to 0, 2L to 3), vm.uiState.value.items.associate { it.id to it.files })
    }

    @Test
    fun importNote_ofAFileThatCantBeOnANote_opensItWhereItIs() = runTest(dispatcher) {
        val repo = FakeNotesRepository()
        val vm = viewModel(repo)
        vm.uiState.launchIn(backgroundScope)
        attachments.refusals["content://docs/1"] = "“drawing.dwg” can't be attached."

        vm.importNote("drawing.dwg", "content://docs/1")
        advanceUntilIdle()

        val note = vm.uiState.value.notes.single()
        assertEquals("drawing.dwg", note.header)
        assertEquals("content://docs/1", note.attachmentUri)
        assertNull(vm.uiState.value.errorMessage)
    }

    @Test
    fun importNote_thatFails_saysSo_andKeepsWhatThereIs() = runTest(dispatcher) {
        val repo = FakeNotesRepository()
        val vm = viewModel(repo)
        vm.uiState.launchIn(backgroundScope)
        attachments.fails = true

        vm.importNote("report.pdf", "content://docs/1")
        advanceUntilIdle()

        assertEquals("content://docs/1", vm.uiState.value.notes.single().attachmentUri)
        assertEquals("boom", vm.uiState.value.errorMessage)
    }

    @Test
    fun init_purgesExpiredTrashOnce() = runTest(dispatcher) {
        val repo = FakeNotesRepository()
        viewModel(repo)
        advanceUntilIdle()

        assertEquals(1, repo.purgeCallCount)
    }

    @Test
    fun observeFailure_surfacesErrorMessage_andKeepsListEmpty() = runTest(dispatcher) {
        val repo = FakeNotesRepository().apply { failObserve = true }
        val vm = viewModel(repo)
        vm.uiState.launchIn(backgroundScope)
        advanceUntilIdle()

        assertNotNull(vm.uiState.value.errorMessage)
        assertTrue(vm.uiState.value.notes.isEmpty())
        assertFalse(vm.uiState.value.isLoading)
    }

    @Test
    fun eachNote_showsItsTitle_preview_words_andWhenItWasEdited() = runTest(dispatcher) {
        val repo = FakeNotesRepository(
            listOf(Note(id = 1, header = "", content = "Reading list\nTwo novels for the holidays.", updatedAt = 50)),
        )
        val vm = viewModel(repo)
        vm.uiState.launchIn(backgroundScope)
        advanceUntilIdle()

        val item = vm.uiState.value.items.single()
        assertEquals("Reading list" to "Two novels for the holidays.", item.title to item.preview)
        assertEquals(7, item.words)
        assertEquals(50L, item.edited)
    }

    @Test
    fun aNoteAttachedToAnEvent_showsTheEventsTitle_asItIsNow() = runTest(dispatcher) {
        events.insert(Event(title = "Dentist", description = "")) // Its ID is 1.
        val repo = FakeNotesRepository(
            listOf(Note(id = 1, header = "Dentist questions", content = "Night guard?", attachmentUri = "event:1")),
        )
        val vm = viewModel(repo)
        vm.uiState.launchIn(backgroundScope)
        advanceUntilIdle()

        assertEquals(LinkedEvent(1, "Dentist"), vm.uiState.value.items.single().event)

        val saved = events.currentEvents.single()
        events.update(saved.copy(title = "Dentist at 4"), from = saved)
        advanceUntilIdle()

        assertEquals(LinkedEvent(1, "Dentist at 4"), vm.uiState.value.items.single().event)
    }

    @Test
    fun eventsThatCannotBeRead_leaveTheNotesAsTheyAre() = runTest(dispatcher) {
        events.failObserve = true
        val repo = FakeNotesRepository(listOf(Note(id = 1, header = "Dentist questions", content = "", attachmentUri = "event:4")))
        val vm = viewModel(repo)
        vm.uiState.launchIn(backgroundScope)
        advanceUntilIdle()

        assertEquals(LinkedEvent(4, null), vm.uiState.value.items.single().event)
        assertEquals(null, vm.uiState.value.errorMessage)
    }

    /** The list doesn't wait for the lengths, which are read from the files (#905). */
    @Test
    fun aVoiceNote_showsAtOnce_andThenHowLongItsSoundIs() = runTest(dispatcher) {
        recordings.realLengths = mapOf("a.m4a" to 36_400L)
        val vm = viewModel(FakeNotesRepository(listOf(note(1).copy(audioFile = "a.m4a"), note(2).copy(audioFile = "gone.m4a"), note(3))))
        val lengths = mutableListOf<List<Long?>>()
        backgroundScope.launch { vm.uiState.collect { state -> if (!state.isLoading) lengths += state.items.map { it.length } } }

        advanceUntilIdle()

        assertEquals(listOf(null, null, null), lengths.first())
        assertEquals(listOf(36_400L, null, null), lengths.last())
    }

    @Test
    fun aVoiceNoteWhoseLastWordsAreComing_saysSo_untilTheyAreIn() = runTest(dispatcher) {
        writing.value = setOf("a.m4a")
        val vm = viewModel(FakeNotesRepository(listOf(note(1).copy(audioFile = "a.m4a"), note(2))))
        vm.uiState.launchIn(backgroundScope)
        advanceUntilIdle()
        assertEquals(listOf(true, false), vm.uiState.value.items.map { it.isWriting })

        writing.value = emptySet()
        advanceUntilIdle()

        assertEquals(listOf(false, false), vm.uiState.value.items.map { it.isWriting })
    }
}

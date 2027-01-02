package com.example.multi.ui.attachments

import com.example.multi.data.attachments.Attachment
import com.example.multi.data.attachments.FileState
import com.example.multi.data.attachments.FilesException
import com.example.multi.data.attachments.FilesOf
import com.example.multi.data.attachments.MissingReason
import com.example.multi.data.sync.SyncProblem
import com.example.multi.testutil.FakeAttachmentsRepository
import com.example.multi.ui.components.Message
import com.example.multi.ui.components.MessageKind
import kotlinx.coroutines.CompletableDeferred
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

/** The files on the page of a task or a note (#865). */
@OptIn(ExperimentalCoroutinesApi::class)
class AttachmentsViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val repository = FakeAttachmentsRepository()
    private val note = FilesOf.note("n1")
    private val task = FilesOf.task("t1")
    private val roses = Attachment("roses", "roses.jpg", "image/jpeg", 9, FileState.Here(), isShared = true)

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.open(item: FilesOf? = note) = AttachmentsViewModel(repository).also {
        it.uiState.launchIn(backgroundScope)
        it.show(item)
        advanceUntilIdle()
    }

    private fun TestScope.messageAfter(viewModel: AttachmentsViewModel, action: AttachmentsViewModel.() -> Unit): Message? {
        viewModel.consumeMessage()
        viewModel.action()
        advanceUntilIdle()
        return viewModel.uiState.value.message
    }

    private fun problem(text: String) = Message(text, kind = MessageKind.ERROR)

    @Test
    fun aPage_showsItsOwnFiles_andNeverAnotherOnes() = runTest(dispatcher) {
        repository.put(note, roses)
        val viewModel = open()
        assertEquals(listOf(roses), viewModel.uiState.value.filesOn(note))

        viewModel.show(task)
        assertEquals("Not even before the task's are read", emptyList<Attachment>(), viewModel.uiState.value.filesOn(task))
        advanceUntilIdle()
        assertEquals(task, viewModel.uiState.value.item)
        assertEquals(emptyList<Attachment>(), viewModel.uiState.value.files)

        viewModel.show(null)
        advanceUntilIdle()
        assertEquals(emptyList<Attachment>(), viewModel.uiState.value.filesOn(null))
    }

    @Test
    fun filesThatCantBeRead_sayTheyCant() = runTest(dispatcher) {
        repository.fails = true
        assertEquals(problem("Couldn't load the attachments"), open().uiState.value.message)
    }

    @Test
    fun pickedFiles_goOnThePage_andTheRefusedOnesSayWhy() = runTest(dispatcher) {
        val viewModel = open()
        var isDone = false
        repository.refusals += mapOf("a.exe" to "No a.", "b.exe" to "No b.")

        val message = messageAfter(viewModel) { add(listOf("tulips.jpg", "a.exe", "b.exe"), to = { note }, then = { isDone = true }) }

        assertEquals(problem("No a. 1 more couldn't be attached either."), message)
        assertTrue(isDone)
        assertEquals(listOf("tulips.jpg"), viewModel.uiState.value.files.map { it.name })
    }

    @Test
    fun goingBackFromThePicker_addsNothing() = runTest(dispatcher) {
        val viewModel = open()
        assertNull(messageAfter(viewModel) { add(emptyList(), to = { error("Nothing to add") }) })
    }

    @Test
    fun aNoteThatCantBeSaved_getsNoFiles() = runTest(dispatcher) {
        val viewModel = open(item = null)
        assertNull("The note says so itself", messageAfter(viewModel) { add(listOf("tulips.jpg"), to = { null }, then = { error("Not added") }) })
        assertTrue(repository.files.value.isEmpty())
    }

    @Test
    fun thePageHearsThatFilesAreAdded_onlyOnceTheyAre() = runTest(dispatcher) {
        val viewModel = open()
        var isDone = false
        repository.addingWaitsFor = CompletableDeferred()
        viewModel.add(listOf("tulips.jpg"), to = { note }, then = { isDone = true })
        advanceUntilIdle()
        assertFalse(isDone)

        repository.addingWaitsFor!!.complete(Unit)
        advanceUntilIdle()
        assertTrue(isDone)
    }

    @Test
    fun askingForAFile_saysWhyItDoesntCome() = runTest(dispatcher) {
        val viewModel = open()
        assertNull(messageAfter(viewModel) { get(roses) })
        repository.missing = MissingReason.Waiting
        assertEquals(problem("Waiting for a device that has this file"), messageAfter(viewModel) { get(roses) })
        assertEquals(listOf("get roses", "get roses"), repository.asked)
    }

    @Test
    fun deleting_asksFirst() = runTest(dispatcher) {
        repository.put(note, roses)
        val viewModel = open()

        viewModel.askToDelete(roses)
        advanceUntilIdle()
        val question = viewModel.uiState.value.question!!
        assertEquals("Delete this attachment?", question.title)
        assertEquals("“roses.jpg” is deleted from every device, for everyone who can see it.", question.detail)
        viewModel.keep()
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.question)
        assertEquals(emptyList<String>(), repository.asked)

        viewModel.askToDelete(roses)
        viewModel.delete(roses)
        advanceUntilIdle()
        assertEquals(listOf("delete roses"), repository.asked)
        assertEquals(emptyList<Attachment>(), viewModel.uiState.value.files)
        assertNull(viewModel.uiState.value.question)
        assertNull(viewModel.uiState.value.message)
    }

    @Test
    fun aFileThatAiMultiDoesntHave_isDeletedFromThePhoneOnly() {
        assertEquals(
            "“roses.jpg” is only on this phone, so this deletes it for good.",
            DeleteQuestion(roses.copy(isShared = false), last = false).detail,
        )
    }

    @Test
    fun removingAFileFromThePhone_saysSo_andAsksWhenItIsTheLast() = runTest(dispatcher) {
        repository.put(note, roses)
        val viewModel = open()
        assertEquals(Message("Removed “roses.jpg” from this phone."), messageAfter(viewModel) { removeFromPhone(roses) })

        repository.last = setOf("roses")
        assertNull(messageAfter(viewModel) { removeFromPhone(roses) })
        val question = viewModel.uiState.value.question!!
        assertEquals("Delete the last copy?", question.title)
        assertEquals(
            "No other device has “roses.jpg” yet, so removing it from this phone deletes it for good, for everyone.",
            question.detail,
        )
        viewModel.delete(question.file)
        advanceUntilIdle()
        assertEquals("delete roses", repository.asked.last())
    }

    @Test
    fun removingAFile_whenAiMultiCantSayWhetherItIsTheLast_leavesIt() = runTest(dispatcher) {
        val viewModel = open()
        repository.problem = FilesException(SyncProblem.Unreachable, "Offline")
        assertEquals(problem("Couldn't reach AI Multi. Check your connection, then try again."), messageAfter(viewModel) { removeFromPhone(roses) })
        repository.problem = FilesException(SyncProblem.Unavailable, "Not connected")
        assertEquals(
            problem("This phone isn't connected to AI Multi, which knows whether another device has “roses.jpg”."),
            messageAfter(viewModel) { removeFromPhone(roses) },
        )
        repository.problem = FilesException(SyncProblem.Failed, "Refused", words = "This project is read-only.")
        assertEquals(problem("This project is read-only."), messageAfter(viewModel) { removeFromPhone(roses) })
    }

    @Test
    fun whatFails_saysSo() = runTest(dispatcher) {
        val viewModel = open()
        repository.fails = true
        assertEquals(problem("Something went wrong with “roses.jpg”. Try again."), messageAfter(viewModel) { clearProblem(roses) })
        var isDone = false
        assertEquals(
            problem("Something went wrong. Try again."),
            messageAfter(viewModel) { add(listOf("tulips.jpg"), to = { note }, then = { isDone = true }) },
        )
        assertTrue("Nothing more is coming", isDone)
        assertEquals(
            problem("Couldn't delete “roses.jpg”. Try again."),
            messageAfter(viewModel) { delete(roses) },
        )
    }

    @Test
    fun anotherPage_doesntAskTheLastOnesQuestion() = runTest(dispatcher) {
        val viewModel = open()
        viewModel.askToDelete(roses)
        viewModel.show(note)
        advanceUntilIdle()
        assertEquals(roses, viewModel.uiState.value.question?.file)
        viewModel.show(task)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.question)
    }
}

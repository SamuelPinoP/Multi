package com.example.multi.data

import com.example.multi.data.attachments.NewRecording
import com.example.multi.data.attachments.WordsEnd
import com.example.multi.testutil.FakeNotesRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

/** The words that this phone writes of a recording that has none (#907), when the person asks for them. */
@OptIn(ExperimentalCoroutinesApi::class)
class RecordedWordsTest {

    private val notes = FakeNotesRepository()

    /** What happened, in order. */
    private val steps = mutableListOf<String>()
    private var check: suspend () -> Unit = {}

    /** Hears what the test [says][say] about the recording it's at. */
    private val listener = object : RecordingListener {
        private var words = CompletableDeferred<String>()
        var isThere = true

        override fun isAvailable() = isThere

        override suspend fun listenTo(recording: File): String {
            steps += "listens to ${recording.name}"
            return words.await()
        }

        fun say(heard: String) = CompletableDeferred<String>().let { next -> words.also { words = next }.complete(heard) }

        fun fail(why: Exception) = CompletableDeferred<String>().let { next -> words.also { words = next }.completeExceptionally(why) }
    }

    private fun TestScope.recordedWords() = RecordedWords(
        listener, notes,
        // Not the test's background scope, whose work advanceUntilIdle doesn't wait for.
        scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)),
        check = {
            steps += "checks"
            check()
        },
        onWritten = { steps += "tells AI Multi" },
    )

    /** A recording without words on a note of its own, or on the one with this ID. */
    private suspend fun record(uuid: String, note: Long? = null): Long {
        val id = notes.addVoiceNote(note, "", NewRecording(uuid, seconds = 36, madeAt = 5)).id
        notes.finishWords(id, uuid, from = "", to = "", end = WordsEnd.NOT_ASKED)
        return id
    }

    private suspend fun text(note: Long) = notes.getNote(note)!!.content

    @Test
    fun theWords_goIntoTheNote_afterALookAtWhatOtherDevicesDid_andAiMultiHearsOfThem() = runTest {
        val note = record("a")
        val words = recordedWords()
        assertTrue(words.canWrite)

        words.write("a", File("a"))
        words.write("a", File("a")) // Tapped twice.
        runCurrent()
        assertEquals(mapOf("a" to WordsWriting.WRITING), words.progress.value)
        assertEquals("Nothing yet", "", text(note))
        listener.say("Ask Leo")
        advanceUntilIdle()

        assertEquals("Ask Leo", text(note))
        assertEquals(emptyMap<String, WordsWriting>(), words.progress.value)
        assertEquals(listOf("listens to a", "checks", "tells AI Multi"), steps)
    }

    @Test
    fun wordsThatAnotherDeviceWroteMeanwhile_arentWrittenTwice() = runTest {
        val words = recordedWords()
        // What this phone hears in it, which can be nothing.
        for ((recording, heard) in listOf("a" to "Ask Theo", "b" to "")) {
            val note = record(recording)
            check = { notes.writeWords(recording, "Ask Leo.") }
            steps.clear()

            words.write(recording, File(recording))
            runCurrent()
            listener.say(heard)
            advanceUntilIdle()

            assertEquals("Ask Leo.", text(note))
            assertEquals("There's nothing to tell", listOf("listens to $recording", "checks"), steps)
            assertEquals("Nor to say", emptyMap<String, WordsWriting>(), words.progress.value)
        }
    }

    @Test
    fun whenNothingIsHeard_itSaysSo_andTheTextStays() = runTest {
        val note = record("a")
        val words = recordedWords()

        words.write("a", File("a"))
        runCurrent()
        listener.say("")
        advanceUntilIdle()

        assertEquals("", text(note))
        assertEquals(mapOf("a" to WordsWriting.NONE_HEARD), words.progress.value)
        assertEquals("No other device has to listen to it", "tells AI Multi", steps.last())
    }

    @Test
    fun whatGoesWrong_isSaid_andThePersonCanTryAgain() = runTest {
        val note = record("a")
        val words = recordedWords()

        for (failure in listOf(ListeningException("The words stopped"), IOException("It isn't sound"))) {
            words.write("a", File("a"))
            runCurrent()
            assertEquals(mapOf("a" to WordsWriting.WRITING), words.progress.value)
            listener.fail(failure)
            advanceUntilIdle()
            assertEquals(mapOf("a" to WordsWriting.FAILED), words.progress.value)
        }
        assertFalse("checks" in steps)

        words.write("a", File("a"))
        runCurrent()
        listener.say("Ask Leo")
        advanceUntilIdle()
        assertEquals("Ask Leo", text(note))
        assertEquals(emptyMap<String, WordsWriting>(), words.progress.value)
    }

    /** A phone has one speech recognizer. */
    @Test
    fun oneRecording_waitsForTheOther() = runTest {
        val note = record("a")
        record("b", note)
        val words = recordedWords()

        words.write("a", File("a"))
        words.write("b", File("b"))
        runCurrent()
        assertEquals(mapOf("a" to WordsWriting.WRITING, "b" to WordsWriting.WRITING), words.progress.value)
        assertEquals(listOf("listens to a"), steps)

        listener.say("Ask Leo")
        advanceUntilIdle()
        assertEquals("listens to b", steps.last())
        listener.say("Buy milk")
        advanceUntilIdle()
        assertEquals("Ask Leo\n\nRecording 2, 3:15 PM\nBuy milk", text(note))
    }

    @Test
    fun aPhoneThatCant_saysSo() = runTest {
        listener.isThere = false
        assertFalse(recordedWords().canWrite)
    }
}

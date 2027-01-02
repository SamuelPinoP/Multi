package com.example.multi.ui.components

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a message comes, what its action does, and when it goes (#915). `MessageHostTest` has how they look and move. */
@OptIn(ExperimentalCoroutinesApi::class)
class MessagesTest {
    private val done = Message("Task completed", "Buy stamps", action = "Undo")
    private val saved = Message("Event saved")

    private fun Messages.texts() = shown.map { it.message.text }

    @Test
    fun aNewMessage_goesInFrontOfThoseThatAreStillThere() = runTest {
        val messages = Messages(backgroundScope)
        messages.say(done)
        messages.say(saved)
        runCurrent()
        assertEquals("The last one is in front", listOf("Task completed", "Event saved"), messages.texts())
    }

    @Test
    fun itsAction_isDoneOnce_andTheMessageGoes() = runTest {
        val messages = Messages(backgroundScope)
        var undone = 0
        messages.say(done) { undone++ }
        runCurrent()
        val one = messages.shown.single()
        repeat(2) { one.close(isAction = true) }
        runCurrent()
        assertEquals(1, undone)
        assertEquals(emptyList<String>(), messages.texts())
    }

    @Test
    fun aMessageThatGoesByItself_doesNothing() = runTest {
        val messages = Messages(backgroundScope)
        var undone = 0
        messages.say(done) { undone++ }
        runCurrent()
        messages.shown.single().apply {
            close()
            // The finger was late.
            close(isAction = true)
        }
        runCurrent()
        assertEquals(0, undone)
    }

    @Test
    fun aMessageOfAPage_goesWithThePage() = runTest {
        val messages = Messages(backgroundScope)
        messages.say(saved)
        var undone = false
        val page = TestScope(testScheduler)
        val job = page.launch { undone = messages.show(done) }
        runCurrent()
        assertEquals(listOf("Event saved", "Task completed"), messages.texts())
        job.cancel()
        runCurrent()
        assertEquals("Only the page's own", listOf("Event saved"), messages.texts())
        assertFalse(undone)
    }

    /** It leaves the screen first: its host takes it away once it has. */
    @Test
    fun aMessageThatIsOnTheScreen_staysUntilItHasLeft() = runTest {
        val messages = Messages(backgroundScope)
        val undone = async { messages.show(done) }
        runCurrent()
        val one = messages.shown.single()
        one.isDrawn = true
        assertFalse(one.isLeaving)
        one.close(isAction = true)
        runCurrent()
        assertTrue(undone.await())
        assertTrue(one.isLeaving)
        assertEquals(listOf("Task completed"), messages.texts())
    }

    /** As on the web: one that is alone has nothing to be spread out from, and the next one goes in front of it. */
    @Test
    fun onlySeveral_areSpreadOut_andNotTheLastOneLeft() = runTest {
        val messages = Messages(backgroundScope)
        messages.say(done)
        runCurrent()
        messages.spreadOut()
        assertFalse(messages.isSpread)

        messages.say(saved)
        messages.say(saved.copy(text = "Goal saved"))
        runCurrent()
        messages.spreadOut()
        assertTrue(messages.isSpread)

        messages.takeAway("Event saved")
        runCurrent()
        assertTrue("Two are left", messages.isSpread)
        messages.takeAway("Goal saved")
        runCurrent()
        assertFalse("One is left", messages.isSpread)
        messages.say(saved)
        runCurrent()
        assertFalse(messages.isSpread)
    }

    @Test
    fun whatIsntSoAnyMore_isTakenAway() = runTest {
        val messages = Messages(backgroundScope)
        messages.say(done)
        messages.say(saved)
        runCurrent()
        messages.takeAway("Task completed")
        messages.takeAway("Nothing says this")
        runCurrent()
        assertEquals(listOf("Event saved"), messages.texts())
    }
}

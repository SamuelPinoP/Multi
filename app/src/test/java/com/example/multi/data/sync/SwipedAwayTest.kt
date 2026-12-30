package com.example.multi.data.sync

import com.example.multi.Event
import com.example.multi.Note
import com.example.multi.Task
import com.example.multi.testutil.FakeSyncServer
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * What the person changes right before the app ends goes to AI Multi by itself, with a connection too (#1002). An app that
 * is swiped away in Recents ends before it can send anything, so Android has a job for each change from the start. While the
 * app is open, it sends its changes itself, and that job must never lead to one more request. Here the test does what
 * Android does ([SyncedPhone.startJob]), at any moment. [OfflineChangesTest] has what changes without a connection.
 */
@RunWith(RobolectricTestRunner::class)
class SwipedAwayTest {

    private val server = FakeSyncServer()
    private val phones = SyncedPhones(server)
    private val phone = phones.add()

    @After
    fun tearDown() = phones.close()

    private suspend fun openTheApp() {
        phone.sync.onOpen()
        phone.settle()
    }

    private suspend fun addTask(title: String) = phone.tasks.insert(Task(title = title))

    /** The titles on AI Multi. */
    private fun there(kind: String = "task") = server.inUse(kind).map { it["title"] }.toSet()

    private fun changesInLastSync() = server.syncs.last().getJSONArray("changes").length()

    /** During the next request the person adds this task, and the app hears of it before the answer is there. */
    private fun addTaskDuringTheNextRequest(title: String) {
        server.whileAnswering = {
            server.whileAnswering = {}
            runBlocking { addTask(title) }
            phone.noticeChanges()
        }
    }

    @Test
    fun whatChangedRightBefore_goesByItself() = runBlocking {
        openTheApp()
        addTask("Call Mom")
        phone.wait(2_999)
        phone.startAgain()
        assertEquals("The app has ended before it sent anything", emptySet<Any?>(), there())

        phone.startJob()

        assertEquals(setOf("Call Mom"), there())
        assertEquals("One on opening, and this one", 2, server.requests.size)
        assertFalse(phone.outbox.isWaiting)
    }

    /** It waits for the next bundle, up to ten seconds. */
    @Test
    fun whatChangedDuringARequest_goesByItselfToo() = runBlocking {
        openTheApp()
        addTask("Call Mom")
        addTaskDuringTheNextRequest("Buy milk")
        phone.wait(3_000)
        assertEquals(setOf("Call Mom"), there())

        phone.startAgain()
        phone.startJob()

        assertEquals(setOf("Call Mom", "Buy milk"), there())
        assertFalse(phone.outbox.isWaiting)
    }

    /** AI Multi didn't answer before, so this time the request is Android's, with the app open. */
    @Test
    fun whatChangedWhileAndroidWasAtIt_goesByItselfToo() = runBlocking {
        openTheApp()
        server.isReachable = false
        addTask("Call Mom")
        phone.wait(3_000)
        server.isReachable = true
        addTaskDuringTheNextRequest("Buy milk")
        phone.startJob()
        assertEquals(setOf("Call Mom"), there())

        phone.startAgain()
        phone.startJob()

        assertEquals(setOf("Call Mom", "Buy milk"), there())
        assertFalse(phone.outbox.isWaiting)
    }

    @Test
    fun anOrdinaryChange_makesOneRequest_andLeavesAndroidNothingToDo() = runBlocking {
        openTheApp()
        addTask("Call Mom")
        phone.wait(1_000)
        addTask("Buy milk")
        phone.wait(2_999)
        assertEquals("Android was asked once, and hasn't come", 1 to 1, phone.outbox.timesAsked to server.requests.size)

        phone.wait(1)
        assertEquals(2 to 2, server.requests.size to changesInLastSync())
        assertFalse(phone.outbox.isWaiting)

        phone.wait(HOUR)
        phone.startJob()
        phone.sync.onLeave()
        phone.settle()
        assertEquals(2, server.requests.size)
    }

    /** Someone writes for five minutes and never stops for three seconds. Android comes more often than it ever would. */
    private suspend fun writeForMinutes() {
        openTheApp()
        phone.notes.insert(Note(header = "Ideas", content = "A boat."))
        repeat(150) {
            phone.wait(2_000)
            phone.startJob()
            phone.edit(phone.note("Ideas")) { copy(content = "$content A kite.") }
        }
        phone.wait(1_000)
        assertEquals("Only the one on opening", 1, server.requests.size)
    }

    @Test
    fun someoneWhoWritesForMinutes_makesNoRequest_untilTheyStop() = runBlocking {
        writeForMinutes()
        assertEquals("Android stops listening to an app that asks too often", 1, phone.outbox.timesAsked)

        phone.wait(2_000)
        assertEquals(phone.note("Ideas").content, server.inUse("note").single()["content"])
        assertEquals(2, server.requests.size)
        assertFalse(phone.outbox.isWaiting)
    }

    @Test
    fun afterMinutesOfWriting_whatTheyWroteGoesByItselfToo() = runBlocking {
        writeForMinutes()

        phone.startAgain()
        phone.startJob()

        assertEquals(phone.note("Ideas").content, server.inUse("note").single()["content"])
        assertEquals(2, server.requests.size)
        assertFalse(phone.outbox.isWaiting)
    }

    /** A request can take 40 seconds without an answer, and Android may come after 30. */
    @Test
    fun whileARequestIsUnderWay_androidStartsNoOtherOne_alsoWhenItFails() = runBlocking {
        openTheApp()
        val answers = CountDownLatch(1)
        server.whileAnswering = {
            server.whileAnswering = {}
            answers.await(10, TimeUnit.SECONDS)
            server.losesNextAnswer = true
        }
        addTask("Call Mom")
        val request = async { phone.wait(3_000) }
        withTimeout(10_000) { while (server.syncs.size < 2) delay(10) }

        val isDone = async { phone.sync.sendWaiting() }
        yield()
        answers.countDown()
        request.await()

        assertFalse("Android comes back later", isDone.await())
        assertEquals("AI Multi is left alone until then", 2, server.syncs.size)
        assertTrue(phone.outbox.isWaiting)

        phone.startJob()
        assertEquals(setOf("Call Mom") to 3, there() to server.syncs.size)
        assertFalse(phone.outbox.isWaiting)
    }

    /** An event that repeats stays on the phone (#806). */
    @Test
    fun whatDoesntSync_isntLeftToAndroid() = runBlocking {
        openTheApp()
        phone.events.insert(Event(title = "Gym", description = "", date = "Every Monday"))
        phone.wait(1_000)
        assertEquals(false to 0, phone.outbox.isWaiting to phone.outbox.timesAsked)

        phone.wait(HOUR)
        assertEquals(1, server.requests.size)
    }

    private companion object {
        const val HOUR = 3_600_000L
    }
}

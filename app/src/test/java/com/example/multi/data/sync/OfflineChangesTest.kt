package com.example.multi.data.sync

import com.example.multi.Note
import com.example.multi.Task
import com.example.multi.data.account.LogOutStep
import com.example.multi.testutil.FakeAiMultiFiles
import com.example.multi.testutil.FakeSyncServer
import com.example.multi.ui.account.syncLine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
 * What the person changes without a connection goes to AI Multi by itself once there is one (#998). Here the test does
 * what Android does then ([SyncedPhone.connect]). SyncSendServiceTest has how Android is asked to.
 */
@RunWith(RobolectricTestRunner::class)
class OfflineChangesTest {

    private val server = FakeSyncServer()
    private val phones = SyncedPhones(server)
    private val phone = phones.add()

    @After
    fun tearDown() = phones.close()

    private suspend fun openTheApp() {
        phone.sync.onOpen()
        phone.settle()
    }

    private suspend fun leaveTheApp() {
        phone.sync.onLeave()
        phone.settle()
    }

    /** The app has ended, and Android starts it. It knows what the phone keeps, and nobody has asked who is signed in yet. */
    private fun startAgain() {
        phone.end()
        phone.restart()
        phone.account.saved = phone.account.status.value
        phone.account.status.value = null
    }

    private suspend fun addTask(title: String) = phone.tasks.insert(Task(title = title))

    /** The titles on AI Multi. */
    private fun there(kind: String = "task") = server.inUse(kind).map { it["title"] }.toSet()

    private fun changesInLastSync() = server.syncs.last().getJSONArray("changes").length()

    /** What the account sheet says about sync. */
    private suspend fun line() = syncLine(phone.status(), canWrite = true, isPhoneFull = false, lastSynced = null).title

    // When it goes.

    @Test
    fun whatChangedOffline_goesInOneRequest_onceThereIsAConnection() = runBlocking {
        openTheApp()
        phone.isOnline = false
        for (title in listOf("Call Mom", "Buy milk", "Water the plants")) {
            addTask(title)
            phone.wait(10_000)
        }
        assertEquals("Offline: 3 changes waiting", line())
        assertEquals("Only the one on opening", 1, server.requests.size)

        phone.connect()

        assertEquals(setOf("Call Mom", "Buy milk", "Water the plants"), there())
        assertEquals(2 to 3, server.requests.size to changesInLastSync())
        assertEquals("Up to date", line())
        assertFalse(phone.outbox.isWaiting)
    }

    @Test
    fun withNothingToSend_aConnectionLeadsToNoRequest() = runBlocking {
        phone.sync.sync()
        phones.later(HOUR)
        phone.isOnline = false
        openTheApp()
        leaveTheApp()
        assertEquals("Offline", line())
        assertFalse(phone.outbox.isWaiting)

        phone.isOnline = true
        assertTrue("Also if Android starts the app for it all the same", phone.sync.sendWaiting())
        assertEquals(1, server.requests.size)
    }

    @Test
    fun theAppCanBeClosedByThen_alsoRightAfterTheChange() = runBlocking {
        openTheApp()
        phone.isOnline = false
        addTask("Call Mom")
        leaveTheApp()
        startAgain()

        phone.connect()

        assertEquals(setOf("Call Mom"), there())
        assertFalse(phone.outbox.isWaiting)
    }

    /** Swiping it away in Recents ends the app some milliseconds after it says that the person left: too soon for anything. */
    @Test
    fun theAppCanBeSwipedAway_rightAfterTheChange() = runBlocking {
        openTheApp()
        phone.isOnline = false
        for (title in listOf("Call Mom", "Buy milk", "Water the plants")) {
            addTask(title)
            phone.wait(100)
        }
        assertEquals("It hasn't tried yet", null, phone.problem())
        assertEquals("Not for each change", 1, phone.outbox.timesAsked)
        startAgain()

        phone.connect()

        assertEquals(setOf("Call Mom", "Buy milk", "Water the plants"), there())
        assertFalse(phone.outbox.isWaiting)
    }

    @Test
    fun whatChangedDuringTheLastSync_waitsToo() = runBlocking {
        phone.sync.sync()
        addTask("Call Mom")
        server.whileAnswering = {
            server.whileAnswering = {}
            runBlocking { addTask("Buy milk") }
            phone.isOnline = false
        }
        phone.sync.sync()
        assertEquals(setOf("Call Mom"), there())
        startAgain()

        phone.connect()

        assertEquals(setOf("Call Mom", "Buy milk"), there())
        assertFalse(phone.outbox.isWaiting)
    }

    /** A request can take half a minute without an answer, and Android stops most apps before that once the person has left them. */
    @Test
    fun onLeaving_whatIsntThereYet_isLeftToAndroidAtOnce() = runBlocking {
        openTheApp()
        val answers = CountDownLatch(1)
        server.whileAnswering = { answers.await(10, TimeUnit.SECONDS) }
        addTask("Call Mom")
        val sending = async { phone.wait(3_000) }
        withTimeout(10_000) { while (server.syncs.size < 2) delay(10) }
        assertFalse("While the app is open, it sees to that itself", phone.outbox.isWaiting)

        phone.sync.onLeave()
        withTimeout(10_000) { while (!phone.outbox.isWaiting) delay(10) }

        answers.countDown()
        sending.await()
        phone.settle()
        assertFalse("It's there", phone.outbox.isWaiting)
        assertEquals(2, server.syncs.size)
    }

    // When it doesn't work.

    @Test
    fun androidTriesAgain_untilAiMultiHasIt() = runBlocking {
        openTheApp()
        server.isReachable = false
        addTask("Call Mom")
        phone.wait(3_000)
        assertEquals(SyncProblem.Unreachable to true, phone.problem() to phone.outbox.isWaiting)
        phone.connect()
        assertEquals(SyncProblem.Unreachable to true, phone.problem() to phone.outbox.isWaiting)

        server.isReachable = true
        val answers = listOf(
            404 to SyncProblem.Unavailable, 429 to SyncProblem.Busy, 500 to SyncProblem.Failed, 503 to SyncProblem.Unreachable,
        )
        for ((status, problem) in answers) {
            server.broken[SYNC] = status to "{}"
            phone.connect()
            assertEquals(problem to true, phone.problem() to phone.outbox.isWaiting)
        }

        server.broken.clear()
        phone.connect()
        assertEquals(setOf("Call Mom"), there())
        assertEquals("Up to date" to false, line() to phone.outbox.isWaiting)
    }

    @Test
    fun onceAnotherSyncHasTakenItAlong_nothingWaits() = runBlocking {
        openTheApp()
        phone.isOnline = false
        addTask("Call Mom")
        phone.wait(3_000)
        assertTrue(phone.outbox.isWaiting)

        phone.isOnline = true
        phone.sync.onChanged(sentAt = 0)

        assertEquals(setOf("Call Mom"), there())
        assertFalse(phone.outbox.isWaiting)
    }

    /** Files go to a task or a note that AI Multi has, and Android can end the app once this is over. */
    @Test
    fun androidLetsTheAppRun_untilTheFilesAreThereToo() = runBlocking {
        val files = phone.files as FakeAiMultiFiles
        phone.sync.sync()
        phone.isOnline = false
        addTask("Call Mom")
        leaveTheApp()
        phone.isOnline = true
        files.gate = CompletableDeferred()

        val isDone = async { phone.sync.sendWaiting() }
        withTimeout(10_000) { while (there().isEmpty() || files.asked.last() != "settle") delay(10) }

        assertFalse(isDone.isCompleted)
        assertTrue("To say that nothing waits would stop it", phone.outbox.isWaiting)
        files.gate?.complete(Unit)
        assertTrue(isDone.await())
    }

    @Test
    fun whatCouldntGoWhileAndroidWasAtIt_waitsForTheNextTime() = runBlocking {
        val files = phone.files as FakeAiMultiFiles
        openTheApp()
        phone.isOnline = false
        addTask("Call Mom")
        phone.wait(3_000)
        phone.isOnline = true
        files.gate = CompletableDeferred()
        val isDone = async { phone.sync.sendWaiting() }
        withTimeout(10_000) { while (there().isEmpty() || files.asked.last() != "settle") delay(10) }

        phone.isOnline = false
        addTask("Buy milk")
        phone.sync.sendChanges()
        files.gate?.complete(Unit)

        assertFalse(isDone.await())
        phone.connect()
        assertEquals(setOf("Call Mom", "Buy milk"), there())
    }

    // Whose it is, and whether it may go.

    @Test
    fun whatThePersonHasntAgreedTo_staysOnThePhone() = runBlocking {
        server.put("note", "n1", "title" to "In the account")
        phone.notes.insert(Note(header = "From before", content = ""))
        phone.signIn()
        assertEquals(FirstUpload.Offered(ItemCounts(notes = 1)), phone.status().firstUpload)

        phone.isOnline = false
        phones.later(HOUR)
        openTheApp()
        leaveTheApp()
        assertFalse("There's only what the question is about", phone.outbox.isWaiting)
        addTask("Call Mom")
        leaveTheApp()
        phone.connect()
        assertEquals(setOf("Call Mom") to setOf("In the account"), there() to there("note"))

        phone.isOnline = false
        phone.leaveOut()
        addTask("Buy milk")
        leaveTheApp()
        phone.connect()
        assertEquals(setOf("Call Mom", "Buy milk") to setOf("In the account"), there() to there("note"))
        assertEquals(mapOf("From before" to LEFT_OUT), phone.apart())
    }

    @Test
    fun whatTheySaidYesToOffline_goes() = runBlocking {
        server.put("note", "n1", "title" to "In the account")
        phone.notes.insert(Note(header = "From before", content = ""))
        phone.signIn()
        phone.isOnline = false

        phone.upload()
        assertTrue(phone.outbox.isWaiting)
        phone.connect()

        assertEquals(setOf("In the account", "From before"), there("note"))
    }

    @Test
    fun aConnectionThatOnlyReads_hasNothingToSend() = runBlocking {
        phone.signIn(canWrite = false)
        phone.isOnline = false
        phones.later(HOUR)
        openTheApp()
        addTask("Call Mom")
        leaveTheApp()

        assertFalse(phone.outbox.isWaiting)
        phone.isOnline = true
        assertTrue(phone.sync.sendWaiting())
        assertEquals(1, server.requests.size)
    }

    @Test
    fun loggingOut_endsTheWaiting_andTheNextAccountGetsNothing() = runBlocking {
        phone.signIn()
        phone.isOnline = false
        addTask("Call Mom")
        leaveTheApp()
        val logOut = phone.newLogOut()
        logOut.start()
        phone.settle()
        assertEquals(LogOutStep.Asks(LostWork(changes = 1)) to true, logOut.step.value to phone.outbox.isWaiting)

        logOut.goOn()
        phone.settle()
        assertFalse(phone.outbox.isWaiting)

        server.signInAs("person-2")
        phone.isOnline = true
        phone.signIn()
        assertTrue(phone.sync.sendWaiting())
        assertEquals(emptySet<String>(), there())
    }

    @Test
    fun whenAiMultiEndsTheSignIn_nothingWaits_andTheNextAccountGetsNothing() = runBlocking {
        server.put("task", "t1", "title" to "Pay the bill")
        phone.signIn()
        phone.isOnline = false
        phone.edit(phone.task("Pay the bill")) { copy(title = "Pay the electricity bill") }
        leaveTheApp()
        assertTrue(phone.outbox.isWaiting)

        val token = phone.account.accessToken
        phone.account.accessToken = "ended" // AI Multi doesn't take it, and gives no other one.
        phone.connect()
        assertFalse(phone.outbox.isWaiting)
        assertEquals(setOf("Pay the bill"), there())

        phone.endSignIn()
        server.signInAs("person-2")
        phone.account.accessToken = token
        phone.signIn()
        assertTrue(phone.sync.sendWaiting())
        assertEquals(emptySet<String>(), there())
        assertEquals(mapOf("Pay the electricity bill" to OF_ANOTHER_ACCOUNT), phone.apart())
    }

    @Test
    fun aNoteThatAlsoChangedOnTheWeb_losesNoText() = runBlocking {
        server.put("note", "n1", "title" to "List", "content" to "Milk.")
        openTheApp()
        phone.isOnline = false
        phone.edit(phone.note("List")) { copy(content = "Milk. From the phone.") }
        leaveTheApp()
        phones.later(60_000)
        server.put("note", "n1", "content" to "Milk. From the web.")

        phone.connect()

        val both = setOf("List" to "Milk. From the web.", "List (conflict copy)" to "Milk. From the phone.")
        assertEquals(both, phone.notes.getNotes().map { it.header to it.content }.toSet())
        assertEquals(both, server.inUse("note").map { it["title"] to it["content"] }.toSet())
        assertFalse(phone.outbox.isWaiting)
    }

    private companion object {
        const val SYNC = "/api/mobile/sync"
        const val HOUR = 3_600_000L
    }
}

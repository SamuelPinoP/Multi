package com.example.multi.data.chats

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.MILLISECONDS

/**
 * The person sends, edits and deletes messages while an answer about their chat is on its way (#892). AI Multi may have
 * made that answer before it heard of the change, so what the answer says of these messages is old.
 */
internal class ChangedWhileAskingTest : ProjectChatsTestBase() {

    @Test
    fun aMessageDeletedMeanwhile_doesntComeBack() = test { chats ->
        website()
        chats.open()
        val id = chats.sent("Oops")

        whileAnAnswerIsOnItsWay(chats) { chats.delete(id) }

        assertEquals("Gone on AI Multi", emptyList<String>(), server.texts(SITE))
        assertEquals("And here", emptyList<String>(), chats.texts())
        assertNull("In the list of chats too", chats.chat()?.last)
    }

    @Test
    fun aMessageEditedMeanwhile_keepsItsNewText() = test { chats ->
        website()
        chats.open()
        val id = chats.sent("Tusday")

        whileAnAnswerIsOnItsWay(chats) { chats.edit(id, "Tuesday") }

        assertEquals("Edited on AI Multi", listOf("Tuesday"), server.texts(SITE))
        assertEquals("And here", listOf("Tuesday"), chats.texts())
        assertEquals("In the list of chats too", "Tuesday", chats.chat()?.last?.text)
    }

    /** The deletion waits, as after a while without a connection. */
    @Test
    fun aMessageThatMayBeThere_deletedMeanwhile_doesntComeBack() = test { chats ->
        website()
        chats.open()
        val id = chats.sentWithoutAnAnswer("Oops")

        whileAnAnswerIsOnItsWay(chats) {
            chats.delete(id)
            assertTrue(chats.sendWaiting())
        }

        assertEquals(emptyList<String>(), server.texts(SITE))
        assertEquals(emptyList<String>(), chats.texts())
    }

    /** The phone hears that it's gone when it sends it again. */
    @Test
    fun aMessageThatMayBeThere_deletedElsewhereMeanwhile_doesntComeBack() = test { chats ->
        website()
        chats.open()
        chats.sentWithoutAnAnswer("Oops")

        whileAnAnswerIsOnItsWay(chats) {
            server.delete(server.chats.getValue(SITE).messages.single())
            assertTrue(chats.sendWaiting())
        }

        assertEquals(emptyList<String>(), chats.texts())
    }

    @Test
    fun whatOthersDid_showsAllTheSame() = test { chats ->
        website()
        val (first, second) = List(2) { server.post(SITE, "Ana Ruiz", "Message $it") }
        chats.open()
        val oops = chats.sent("Oops")
        val typo = chats.sent("Tusday")
        server.edit(first, "Message 0, corrected")
        server.delete(second)
        server.post(SITE, "Leo Park", "One more")

        whileAnAnswerIsOnItsWay(chats) {
            chats.delete(oops)
            chats.edit(typo, "Tuesday")
        }

        assertEquals(listOf("Message 0, corrected", "Tuesday", "One more"), chats.texts())
        assertEquals("One more", chats.chat()?.last?.text)
    }

    /** The first answer takes the place of all that the phone has of the chat. */
    @Test
    fun whatIsWrittenBeforeTheFirstAnswer_stays() = test { chats ->
        website()
        server.post(SITE, "Ana Ruiz", "Copy is ready")

        whileAnAnswerIsOnItsWay(chats, ask = { chats.open() }) {
            chats.sent("On my way")
            chats.edit(chats.sent("Tusday"), "Tuesday")
            chats.delete(chats.sent("Oops"))
        }

        assertEquals(listOf("Copy is ready", "On my way", "Tuesday"), chats.texts())
        assertEquals("Tuesday", chats.chat()?.last?.text)
        chats.open()
        assertEquals("The next answer has them too", listOf("Copy is ready", "On my way", "Tuesday"), chats.texts())
    }

    /** As when the phone was away for so long that AI Multi doesn't know any more what changed. */
    @Test
    fun whenThePhoneStartsOver_anOldMessageEditedMeanwhile_comesWithItsPage() = test { chats ->
        website()
        server.pageSize = 2
        chats.open()
        val (old, _, _, new) = List(4) { chats.sent("Tusday $it") }
        database.chatDao().run { saveChat(getChat(SITE)!!.copy(cursor = null)) }

        whileAnAnswerIsOnItsWay(chats) {
            chats.edit(old, "Tuesday 0")
            chats.edit(new, "Tuesday 3")
        }

        assertEquals("There's no gap", listOf("Tusday 2", "Tuesday 3"), chats.texts())
        chats.loadOlder(SITE)
        assertEquals(listOf("Tuesday 0", "Tusday 1", "Tusday 2", "Tuesday 3"), chats.texts())
    }

    /** The answer can also be from after the change here, and have another one that came on top of it. */
    @Test
    fun aMessageEditedElsewhereToo_isRightAfterTheNextAnswer() = test { chats ->
        website()
        chats.open()
        val id = chats.sent("Tusday")
        val question = Hold()
        server.beforeBody = { path -> if ("read=1" in path) question.here() }

        val asking = launch { chats.onMessage(SITE, server.now) }
        question.during {
            chats.edit(id, "Tuesday")
            server.edit(server.chats.getValue(SITE).messages.single(), "Wednesday")
        }
        asking.join()

        chats.open()
        assertEquals(listOf("Wednesday"), chats.texts())
    }

    /** The answer to an edit can be late, too. */
    @Test
    fun aMessageDeletedRightAfterItsEdit_doesntComeBack() = test { chats ->
        website()
        chats.open()
        val id = chats.sent("Oops")

        whileAnAnswerIsOnItsWay(chats, ask = { chats.edit(id, "Never mind") }) { chats.delete(id) }

        assertEquals(emptyList<String>(), chats.texts())
        assertNull(chats.chat()?.last)
    }

    /** Sends a message, and returns its ID once AI Multi has it. */
    private suspend fun RoomProjectChats.sent(text: String): String {
        send(SITE, text)
        waitForState(MessageState.SENT, text)
        return messages().last().id
    }

    /** Sends a message and returns its ID, but AI Multi's answer gets lost, so the phone doesn't know whether it's there. */
    private suspend fun RoomProjectChats.sentWithoutAnAnswer(text: String): String {
        server.losesNextAnswer = true
        send(SITE, text)
        waitForState(MessageState.WAITING, text)
        return messages().last().id
    }

    /**
     * Does [work] while an answer of AI Multi's is on its way to the phone. It's ready before that, and arrives after it.
     *
     * @param ask what it answers: the open chat asks what's new, as when someone else writes, unless a test says otherwise.
     */
    private suspend fun CoroutineScope.whileAnAnswerIsOnItsWay(
        chats: RoomProjectChats,
        ask: suspend () -> Unit = { chats.onMessage(SITE, server.now) },
        work: suspend () -> Unit,
    ) {
        val answer = Hold()
        val clock = server.clock
        // The server reads its clock once it has the answer, just before it sends it.
        server.clock = {
            server.clock = clock
            answer.here()
            server.now
        }
        val asking = launch { ask() }
        answer.during(work)
        asking.join()
    }

    /** Where the server stops for a while. */
    private class Hold {
        private val isThere = CountDownLatch(1)
        private val goesOn = CountDownLatch(1)

        fun here() {
            isThere.countDown()
            goesOn.await(WAIT_MS, MILLISECONDS)
        }

        /** Does [work] once the server is there, and lets it go on after that. */
        suspend fun during(work: suspend () -> Unit) {
            try {
                assertTrue(withContext(Dispatchers.IO) { isThere.await(WAIT_MS, MILLISECONDS) })
                work()
            } finally {
                goesOn.countDown()
            }
        }
    }
}

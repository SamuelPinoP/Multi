package com.example.multi.data.chats

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.multi.Project
import com.example.multi.data.EventDatabase
import com.example.multi.data.RoomTasksRepository
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.AuthProblem
import com.example.multi.data.attachments.PrivateAttachedFiles
import com.example.multi.testutil.FakeAiMultiAccount
import com.example.multi.testutil.FakeChatServer
import com.example.multi.testutil.FakeDraftStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/** The project chats (#858), over real HTTP, with a server that answers as AI Multi does. */
@RunWith(RobolectricTestRunner::class)
class RoomProjectChatsTest {

    /** The notifications that show, by chat, and every one that was shown. */
    private class Notifications : ChatNotifications {
        val shown = linkedMapOf<String, String>()
        val all = CopyOnWriteArrayList<String>()
        var hasSwitch = false

        override fun addSwitch() {
            hasSwitch = true
        }

        override fun show(projectId: String, name: String?, unread: Int) {
            shown[projectId] = "$unread in $name"
            all += "$unread in $name"
        }

        override fun cancel(projectId: String) {
            shown.remove(projectId)
        }

        override fun cancelAll() = shown.clear()
    }

    /** Whether Android is to send what waits. */
    private class Outbox : ChatOutbox {
        var isWaiting = false

        override fun sendWhenConnected() {
            isWaiting = true
        }

        override fun cancel() {
            isWaiting = false
        }
    }

    private val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), EventDatabase::class.java).build()
    private val server = FakeChatServer()
    private val account = FakeAiMultiAccount().apply { status.value = AccountStatus.Connected(canWrite = true) }
    private val drafts = FakeDraftStore()
    private val notifications = Notifications()
    private val outbox = Outbox()

    /** Whether Android says that the phone has a network. */
    @Volatile
    private var hasNetwork = true

    /** One thread for all of it, as the app's main thread is. */
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val everything = SupervisorJob()
    private var scope = CoroutineScope(SupervisorJob(everything) + main)

    @After
    fun tearDown() {
        // What still runs would open the database again after it closes, and fail in the middle of another test.
        runBlocking { within { everything.cancelAndJoin() } }
        main.close()
        server.close()
        database.close()
    }

    /** The chats as the app makes them, with what the phone kept: also when the app starts again. */
    private fun newChats() =
        RoomProjectChats(
            database, account, ChatServer(server.origin, isOnline = { hasNetwork }), drafts, notifications, outbox, scope,
            now = { server.now },
        )

    private suspend fun chats(): RoomProjectChats {
        val chats = newChats()
        within { chats.state.first { it.availability != ChatAvailability.UNKNOWN } }
        return chats
    }

    /**
     * The app ends, with all that was under way in it, and Android starts it
     * again, such as for a push message: with no screen, nobody has read the
     * phone's connection yet.
     */
    private fun restarted(): RoomProjectChats {
        scope.cancel()
        scope = CoroutineScope(SupervisorJob(everything) + main)
        account.saved = account.status.value
        account.status.value = null
        return newChats()
    }

    private fun test(block: suspend CoroutineScope.(RoomProjectChats) -> Unit) = runBlocking(main) { block(chats()) }

    private suspend fun <T> within(wait: suspend CoroutineScope.() -> T): T = withTimeout(WAIT_MS, wait)

    private suspend fun ProjectChats.messages(projectId: String = SITE) = observeMessages(projectId).first()
    private suspend fun ProjectChats.texts(projectId: String = SITE) = messages(projectId).map { it.text }
    private suspend fun ProjectChats.chat(projectId: String = SITE) = observeChat(projectId).first()

    /** Waits until the chat has these messages. */
    private suspend fun ProjectChats.waitFor(vararg texts: String, projectId: String = SITE) =
        within { observeMessages(projectId).first { messages -> messages.map { it.text } == texts.toList() } }

    private suspend fun ProjectChats.waitForState(state: MessageState, text: String) =
        within { observeMessages(SITE).first { messages -> messages.any { it.text == text && it.state == state } } }

    /** Opens a chat, as its page does, and waits for the answer. */
    private suspend fun ProjectChats.open(projectId: String = SITE): ShownChat {
        show(projectId)
        return within { shown.first { it?.projectId == projectId && !it.isLoading } }!!
    }

    private suspend fun problemOf(work: suspend () -> Unit): ChatProblem = try {
        work()
        throw AssertionError("It worked")
    } catch (e: ChatException) {
        e.problem
    }

    private fun website() = server.add(SITE, "Website redesign")

    /** Makes a project on the phone, and returns its ID. */
    private suspend fun project(name: String): String {
        val tasks = RoomTasksRepository(database, PrivateAttachedFiles(ApplicationProvider.getApplicationContext<Context>()))
        tasks.insertProject(Project(uuid = "", name = name, color = null))
        return tasks.observeProjects().first().single { it.name == name }.uuid
    }

    /** Every request fails while this runs, as without a connection. */
    private suspend fun offline(block: suspend () -> Unit) {
        account.problem = AuthProblem.Unreachable
        block()
        account.problem = null
    }

    // Opening and reading

    @Test
    fun theList_isTheLatestFirst_andKnowsWhatsNew() = test { chats ->
        website()
        server.add("trip", "Trip")
        server.add("garden", "Garden")
        server.post(SITE, "Ana Ruiz", "Copy is\nready")
        server.post("trip", "Leo Park", "", files = 2)

        chats.refreshChats()

        val list = chats.observeChats().first()
        assertEquals(listOf("Trip", "Website redesign", "Garden"), list.map { it.name })
        assertEquals(listOf(1, 1, 0), list.map { it.unread })
        assertEquals(LastMessage("Ana Ruiz", isMine = false, text = "Copy is ready", files = 0, at = server.now - 1_000), list[1].last)
        assertEquals(2, list[0].last?.files)
        assertNull(list[2].last)
        assertEquals(2, chats.observeUnreadChats().first())
        assertTrue(notifications.hasSwitch)
    }

    @Test
    fun aChat_opensOnItsNewestMessages_andIsReadThen() = test { chats ->
        website()
        server.pageSize = 3
        repeat(7) { server.post(SITE, "Ana Ruiz", "Message $it") }
        chats.refreshChats()
        assertEquals(7, chats.chat()?.unread)

        chats.open()

        assertEquals(listOf("Message 4", "Message 5", "Message 6"), chats.texts())
        assertEquals(0, chats.chat()?.unread)
        assertEquals("On AI Multi, too", server.now, server.chats.getValue(SITE).readUpTo)
        val (first) = chats.messages()
        assertEquals("Ana Ruiz" to false, first.author to first.isMine)

        assertEquals(true, chats.chat()?.hasOlder)
        chats.loadOlder(SITE)
        assertEquals((1..6).map { "Message $it" }, chats.texts())
        chats.loadOlder(SITE)
        assertEquals((0..6).map { "Message $it" }, chats.texts())
        assertEquals(false, chats.chat()?.hasOlder)
        val asked = server.requests.size
        chats.loadOlder(SITE)
        assertEquals("There's nothing before the first one", asked, server.requests.size)
    }

    @Test
    fun aChatOpenedBefore_opensWithWhatItHad_offlineToo() = test { chats ->
        website()
        server.post(SITE, "Ana Ruiz", "Copy is ready")
        chats.open()
        chats.hide(SITE)

        offline {
            val again = restarted()
            assertEquals(listOf("Copy is ready"), again.texts())
            assertEquals(ChatProblem.Unreachable, again.open().problem)
            assertEquals(listOf("Copy is ready"), again.texts())
        }
    }

    @Test
    fun openingItAgain_asksOnlyForWhatChanged() = test { chats ->
        website()
        val (first, second, third) = List(3) { server.post(SITE, "Ana Ruiz", "Message $it") }
        chats.open()
        chats.hide(SITE)
        server.edit(first, "Message 0, corrected")
        server.delete(second)
        server.post(SITE, "Leo Park", "And one more")

        chats.open()

        assertEquals(listOf("Message 0, corrected", third.text, "And one more"), chats.texts())
        assertTrue(chats.messages().first().isEdited)
        assertEquals("GET /$SITE?read=1&since=3", server.asked.last())
    }

    /** A change in a message that the phone doesn't have must not leave a gap between it and the others. */
    @Test
    fun aChangeInAnOlderMessage_waitsForItsPage() = test { chats ->
        website()
        server.pageSize = 2
        val (oldest) = List(4) { server.post(SITE, "Ana Ruiz", "Message $it") }
        chats.open()
        server.edit(oldest, "Message 0, corrected")

        chats.open()
        assertEquals(listOf("Message 2", "Message 3"), chats.texts())

        chats.loadOlder(SITE)
        assertEquals(listOf("Message 0, corrected", "Message 1", "Message 2", "Message 3"), chats.texts())
    }

    @Test
    fun whenAiMultiStartsOver_thePhonesCopyDoesToo_butForWhatIsntSent() = test { chats ->
        website()
        server.pageSize = 2
        repeat(4) { server.post(SITE, "Ana Ruiz", "Message $it") }
        chats.open()
        chats.loadOlder(SITE)
        offline {
            chats.send(SITE, "Not sent yet")
            chats.waitForState(MessageState.WAITING, "Not sent yet")
        }
        chats.hide(SITE)
        // As when the phone was away for so long that AI Multi doesn't know any more what changed.
        database.chatDao().run { saveChat(getChat(SITE)!!.copy(cursor = null)) }
        server.isOn = true
        server.refuses = { 503 to "Try again later." }

        chats.open()

        assertEquals(listOf("Message 2", "Message 3", "Not sent yet"), chats.texts())
    }

    @Test
    fun whatIsNew_isMarked_untilTheChatIsLeft() = test { chats ->
        website()
        server.post(SITE, "Ana Ruiz", "Read already")
        chats.open()
        chats.hide(SITE)
        val new = server.post(SITE, "Ana Ruiz", "New")

        val shown = chats.open()
        assertTrue(new.at in shown.news)
        assertFalse(new.at - 1_000 in shown.news)

        val later = server.post(SITE, "Ana Ruiz", "Arrives while it's open")
        chats.onMessage(SITE, later.at)
        assertEquals("The line stays where it was", shown.news, chats.shown.value?.news)

        chats.hide(SITE)
        assertTrue(chats.open().news.isEmpty())
    }

    // Push messages

    @Test
    fun aMessageInTheChatOnTheScreen_showsInIt_withoutANotification() = test { chats ->
        website()
        chats.open()
        val message = server.post(SITE, "Ana Ruiz", "Copy is ready")

        chats.onMessage(SITE, message.at)

        assertEquals(listOf("Copy is ready"), chats.texts())
        assertEquals(emptyList<String>(), notifications.all)
        assertEquals("Read, on AI Multi too", 0, chats.chat()?.unread)
        assertEquals(server.now, server.chats.getValue(SITE).readUpTo)
    }

    @Test
    fun aMessageInAnotherChat_showsOneNotificationForIt_andAsksNothing() = test { chats ->
        website()
        server.add("trip", "Trip")
        chats.refreshChats()
        chats.open("trip")
        val asked = server.requests.size

        chats.onMessage(SITE, server.post(SITE, "Ana Ruiz", "One").at)
        assertEquals(mapOf(SITE to "1 in Website redesign"), notifications.shown)
        chats.onMessage(SITE, server.post(SITE, "Ana Ruiz", "Two").at)

        assertEquals(mapOf(SITE to "2 in Website redesign"), notifications.shown)
        assertEquals(asked, server.requests.size)
        assertEquals(1, chats.observeUnreadChats().first())
        val (first) = chats.observeChats().first()
        assertEquals("The latest first, with what the phone knows of it", LastMessage("", false, "", 0, server.now), first.last)

        chats.open()
        assertEquals(emptyMap<String, String>(), notifications.shown)
        assertEquals(0, chats.observeUnreadChats().first())
        assertEquals("Two", chats.chat()?.last?.text)
    }

    /** Most messages come while the app is closed. Android then starts it with no screen, and nothing else reads the connection. */
    @Test
    fun aMessageForAClosedApp_showsItsNotification_andAsksNothing() = test { chats ->
        website()
        chats.refreshChats()
        val message = server.post(SITE, "Ana Ruiz", "One")
        val asked = server.requests.size

        within { restarted().onMessage(SITE, message.at) }

        assertEquals(mapOf(SITE to "1 in Website redesign"), notifications.shown)
        assertEquals(asked, server.requests.size)
        assertEquals("Not even for a new access token", emptyList<Boolean>(), account.refreshes)
    }

    @Test
    fun aMessageForAClosedApp_thatIsSignedOut_showsNothing() = test { chats ->
        website()
        chats.refreshChats()
        account.signOut()

        within { restarted().onMessage(SITE, server.now) }

        assertEquals(emptyList<String>(), notifications.all)
    }

    @Test
    fun oncePageIsGone_itsMessagesNotifyAgain() = test { chats ->
        website()
        chats.refreshChats()
        chats.open()
        chats.hide(SITE)

        chats.onMessage(SITE, server.post(SITE, "Ana Ruiz", "One").at)

        assertEquals(mapOf(SITE to "1 in Website redesign"), notifications.shown)
    }

    /** A push message can come late, as after the phone was off. */
    @Test
    fun aMessageThatThePhoneHasAlready_isNoNews() = test { chats ->
        website()
        val message = server.post(SITE, "Ana Ruiz", "One")
        server.now += 5_000
        chats.open()
        chats.hide(SITE)

        chats.onMessage(SITE, message.at)

        assertEquals(emptyList<String>(), notifications.all)
        assertEquals(0, chats.chat()?.unread)
    }

    /** Firebase can start the app for a message in a chat that was never opened on this phone. */
    @Test
    fun aMessageInAChatThatIsNew_hasItsProjectsName_orNone() = test { chats ->
        val project = project("Website redesign")

        chats.onMessage(project, server.now)
        chats.onMessage("unknown", server.now)

        assertEquals(mapOf(project to "1 in Website redesign", "unknown" to "1 in null"), notifications.shown)
        assertEquals(listOf("Website redesign"), chats.observeChats().first().map { it.name })
    }

    @Test
    fun aMessageThatComesWhileTheListDoes_isCounted() = test { chats ->
        website()
        server.whileAnswering = {
            server.whileAnswering = {}
            val answered = server.now
            runBlocking { chats.onMessage(SITE, answered + 1_500) }
        }

        chats.refreshChats()

        assertEquals(1, chats.chat()?.unread)
    }

    /** Several push messages at once need no more than one request after the one that's running. */
    @Test
    fun aBurstOfMessages_takesFewRequests() = test { chats ->
        website()
        chats.open()
        val before = server.requests.size
        repeat(10) { server.post(SITE, "Ana Ruiz", "Message $it") }

        val burst = List(10) { launch { chats.onMessage(SITE, server.now) } }
        burst.forEach { it.join() }
        chats.waitFor(*Array(10) { "Message $it" })
        within { chats.shown.first { it?.isLoading == false } }

        assertTrue("${server.requests.size - before} requests", server.requests.size - before <= 2)
    }

    @Test
    fun onAPhoneThatIsSignedOut_aMessageDoesNothing() = test { chats ->
        account.status.value = AccountStatus.SignedOut

        chats.onMessage(SITE, server.now)

        assertEquals(emptyList<String>(), notifications.all)
        assertEquals(0, server.requests.size)
    }

    // Writing

    @Test
    fun aMessage_showsAtOnce_andGoesOnce() = test { chats ->
        website()
        chats.open()

        chats.send(SITE, "  On my way\nSee you  ")
        assertEquals(listOf("On my way\nSee you"), chats.texts())
        chats.waitForState(MessageState.SENT, "On my way\nSee you")

        assertEquals(listOf("On my way\nSee you"), server.texts(SITE))
        val message = server.sent.single()
        assertTrue("Whoever writes in an open chat has read it", message.getBoolean("read"))
        assertEquals("You see it in the list, too", "On my way See you", chats.chat()?.last?.text)
        assertEquals("Sam", chats.messages().single().author)
        chats.send(SITE, "   ")
        assertEquals("Nothing to send", 1, server.sent.size)
    }

    @Test
    fun aMessageWrittenOffline_waits_andGoesOnce_whenThereIsAConnection() = test { chats ->
        website()
        chats.open()
        var again = chats
        offline {
            chats.send(SITE, "First")
            chats.send(SITE, "Second")
            chats.waitForState(MessageState.WAITING, "First")
            chats.waitForState(MessageState.WAITING, "Second")
            again = restarted()
        }
        assertTrue("Android sends them, also once the app is closed", outbox.isWaiting)
        assertEquals("Second", again.chat()?.last?.text)
        server.post(SITE, "Ana Ruiz", "Meanwhile")

        assertEquals("After what is on AI Multi", listOf("First", "Second"), again.texts())
        assertTrue(within { again.sendWaiting() })

        assertEquals(listOf("Meanwhile", "First", "Second"), server.texts(SITE))
        assertEquals("What came meanwhile isn't read", listOf(false, false), server.sent.map { it.getBoolean("read") })
        assertTrue(again.sendWaiting())
        assertEquals(2, server.sent.size)
    }

    /** A connection from before is of no use then, and waiting for an answer on it would take half a minute. */
    @Test
    fun withoutANetwork_nothingIsAsked_andAMessageWaitsRightAway() = test { chats ->
        website()
        chats.open()
        val asked = server.requests.size
        hasNetwork = false

        chats.send(SITE, "On my way")
        chats.waitForState(MessageState.WAITING, "On my way")
        assertEquals(ChatProblem.Unreachable, chats.open().problem)
        assertEquals(asked, server.requests.size)

        hasNetwork = true
        assertTrue(chats.sendWaiting())
        assertEquals(listOf("On my way"), server.texts(SITE))
    }

    /** The answer can get lost after AI Multi took the message. The phone then sends it again with the same ID. */
    @Test
    fun aMessageWhoseAnswerIsLost_isThereOnlyOnce() = test { chats ->
        website()
        chats.open()
        server.losesNextAnswer = true

        chats.send(SITE, "On my way")
        chats.waitForState(MessageState.WAITING, "On my way")
        assertTrue(chats.sendWaiting())

        assertEquals(listOf("On my way"), server.texts(SITE))
        assertEquals(1, server.sent.map { it.getString("id") }.distinct().size)
        assertEquals(listOf(MessageState.SENT), chats.messages().map { it.state })
    }

    @Test
    fun aMessageThatAiMultiRefuses_saysWhy_andCanGoAgain() = test { chats ->
        website()
        chats.open()
        server.refuses = { text -> (400 to "Messages can be up to 5,000 characters.").takeIf { text == "Too long" } }

        chats.send(SITE, "Too long")
        chats.waitForState(MessageState.REFUSED, "Too long")
        chats.send(SITE, "Short")
        chats.waitForState(MessageState.SENT, "Short")

        val refused = chats.messages().last()
        assertEquals("Messages can be up to 5,000 characters.", refused.problem)
        assertTrue("It doesn't go again by itself", chats.sendWaiting())
        server.refuses = { null }
        chats.sendAgain(refused.id)
        chats.waitForState(MessageState.SENT, "Too long")
        assertEquals(listOf("Short", "Too long"), server.texts(SITE))
    }

    /** A chat that AI Multi is too busy for holds its later messages, which keep their order, and no other chat's. */
    @Test
    fun aBusyServer_getsTheMessagesLater_inTheirOrder() = test { chats ->
        website()
        server.add("trip", "Trip")
        chats.refreshChats()
        server.refuses = { text -> (429 to "Too many messages.").takeIf { text == "First" } }

        chats.send(SITE, "First")
        chats.send(SITE, "Second")
        chats.send("trip", "Elsewhere")
        within { chats.observeMessages("trip").first { it.singleOrNull()?.state == MessageState.SENT } }
        assertFalse(chats.sendWaiting())
        assertEquals(emptyList<String>(), server.texts(SITE))

        server.refuses = { null }
        assertTrue(chats.sendWaiting())
        assertEquals(listOf("First", "Second"), server.texts(SITE))
    }

    @Test
    fun aMessageOfOnesOwn_canBeEdited_andDeleted() = test { chats ->
        website()
        chats.open()
        chats.send(SITE, "On my wya")
        chats.waitForState(MessageState.SENT, "On my wya")
        val id = chats.messages().single().id

        chats.edit(id, " On my way ")
        assertEquals(listOf("On my way"), server.texts(SITE))
        assertEquals("On my way" to true, chats.messages().single().run { text to isEdited })
        assertEquals("On my way", chats.chat()?.last?.text)

        chats.delete(id)
        assertEquals(emptyList<String>(), server.texts(SITE))
        assertEquals(emptyList<String>(), chats.texts())
        assertNull(chats.chat()?.last)
    }

    @Test
    fun anEditThatDoesntWork_saysWhy_andLeavesTheMessage() = test { chats ->
        website()
        chats.open()
        chats.send(SITE, "On my way")
        chats.waitForState(MessageState.SENT, "On my way")
        val id = chats.messages().single().id

        offline {
            assertEquals(ChatProblem.Unreachable, problemOf { chats.edit(id, "Not coming") })
            assertEquals(ChatProblem.Unreachable, problemOf { chats.delete(id) })
        }
        server.refuses = { 400 to "Too long." }
        assertEquals(ChatProblem.Refused("Too long."), problemOf { chats.edit(id, "Not coming") })
        assertEquals(listOf("On my way"), chats.texts())

        server.delete(server.chats.getValue(SITE).messages.single())
        assertEquals("Deleted on another device", ChatProblem.Deleted, problemOf { chats.edit(id, "Not coming") })
        assertEquals(emptyList<String>(), chats.texts())
    }

    @Test
    fun aMessageThatWaits_canBeEdited_orDeleted_beforeItGoes() = test { chats ->
        website()
        chats.open()
        offline {
            chats.send(SITE, "First")
            chats.send(SITE, "Second")
            chats.waitForState(MessageState.WAITING, "Second")
            val (first, second) = chats.messages()
            chats.edit(first.id, "First, corrected")
            chats.delete(second.id)
            assertEquals(listOf("First, corrected"), chats.texts())
        }

        assertTrue(chats.sendWaiting())

        assertEquals(listOf("First, corrected"), server.texts(SITE))
        assertEquals(listOf("First, corrected"), chats.texts())
    }

    /** AI Multi may have a message whose answer was lost, so deleting it here has to delete it there, too. */
    @Test
    fun aMessageThatMayBeThere_isDeletedThere_onceThereIsAConnection() = test { chats ->
        website()
        chats.open()
        server.losesNextAnswer = true
        chats.send(SITE, "Oops")
        chats.waitForState(MessageState.WAITING, "Oops")
        assertEquals(listOf("Oops"), server.texts(SITE))

        offline {
            chats.delete(chats.messages().single().id)
            assertEquals("Gone from the page", emptyList<String>(), chats.texts())
            assertNull(chats.chat()?.last)
        }
        chats.open()
        assertEquals("And it doesn't come back", emptyList<String>(), chats.texts())
        assertTrue(chats.sendWaiting())

        assertEquals(emptyList<String>(), server.texts(SITE))
    }

    @Test
    fun aMessageThatMayBeThere_isReplacedThere_whenItsEdited() = test { chats ->
        website()
        chats.open()
        // Eight of them, since their IDs are random: nobody may see both texts, whichever ID comes first.
        val texts = List(8) { "On my way $it" }
        texts.forEachIndexed { index, text ->
            server.losesNextAnswer = true
            chats.send(SITE, "Oops $index")
            chats.waitForState(MessageState.WAITING, "Oops $index")

            chats.edit(chats.messages().last().id, text)
            chats.waitForState(MessageState.SENT, text)

            assertEquals(texts.take(index + 1), server.texts(SITE))
        }
        assertEquals(texts, chats.texts())
    }

    /** A message that went out after a while without a connection shows that it's back. */
    @Test
    fun onceAWaitingMessageGoes_theChatCatchesUp() = test { chats ->
        website()
        offline {
            assertEquals(ChatProblem.Unreachable, chats.open().problem)
            chats.send(SITE, "Anyone here?")
            chats.waitForState(MessageState.WAITING, "Anyone here?")
        }
        server.post(SITE, "Ana Ruiz", "Copy is ready")

        assertTrue(chats.sendWaiting())

        chats.waitFor("Copy is ready", "Anyone here?")
        within { chats.shown.first { it?.problem == null } }
    }

    // Leaving

    @Test
    fun aProjectThatThePersonLeft_takesItsChatWithIt() = test { chats ->
        website()
        server.add("trip", "Trip")
        server.post(SITE, "Ana Ruiz", "One")
        chats.refreshChats()
        chats.open()
        chats.hide(SITE)
        chats.onMessage(SITE, server.post(SITE, "Ana Ruiz", "Two").at)
        drafts.keep(chatDraftBox(SITE), mapOf("text" to "Half a mess"))
        server.chats.remove(SITE)

        chats.refreshChats()

        assertEquals(listOf("Trip"), chats.observeChats().first().map { it.name })
        assertEquals(emptyList<String>(), chats.texts())
        assertEquals(emptyMap<String, Map<String, String>>(), drafts.drafts)
        assertEquals(emptyMap<String, String>(), notifications.shown)
    }

    @Test
    fun aChatThatThePersonCantOpenAnyMore_saysSo_andIsGone() = test { chats ->
        website()
        server.post(SITE, "Ana Ruiz", "One")
        chats.open()
        server.chats.remove(SITE)

        chats.retry()
        within { chats.shown.first { it?.problem == ChatProblem.Gone } }

        assertEquals(emptyList<String>(), chats.texts())
        assertNull(chats.chat())
    }

    @Test
    fun signingOut_deletesEveryChat_andWhatWaited() = test { chats ->
        website()
        server.post(SITE, "Ana Ruiz", "One")
        chats.open()
        chats.hide(SITE)
        offline {
            chats.send(SITE, "Not sent yet")
            chats.waitForState(MessageState.WAITING, "Not sent yet")
        }
        chats.onMessage(SITE, server.now + 1_000)
        drafts.keep(chatDraftBox(SITE), mapOf("text" to "Half a mess"))
        drafts.keep("event:new", mapOf("title" to "Lunch"))

        account.status.value = AccountStatus.SignedOut
        within { chats.observeChats().first { it.isEmpty() } }

        assertEquals(emptyList<String>(), database.chatDao().getUnsent())
        assertEquals(emptyList<String>(), chats.texts())
        assertEquals("Other pages' text stays", setOf("event:new"), drafts.drafts.keys)
        assertEquals(emptyMap<String, String>(), notifications.shown)
        assertFalse(outbox.isWaiting)
        assertEquals(ChatAvailability.NOT_CONNECTED, chats.state.value.availability)
    }

    /** An answer that is still on its way when the person signs out must not bring a chat back. */
    @Test
    fun anAnswerThatComesAfterSigningOut_isThrownAway() = test { chats ->
        website()
        server.post(SITE, "Ana Ruiz", "One")
        server.whileAnswering = {
            account.status.value = AccountStatus.SignedOut
            runBlocking { within { chats.state.first { it.availability == ChatAvailability.NOT_CONNECTED } } }
        }

        chats.open()

        assertNull(chats.chat())
        assertEquals(emptyList<String>(), chats.texts())
    }

    // Whether there are chats

    @Test
    fun anAiMultiWithoutChats_offersNone_untilItHasThem() = test { chats ->
        website()
        assertTrue(chats.state.value.isOn)
        server.isOn = false

        assertEquals(ChatProblem.Missing, problemOf { chats.refreshChats() })
        assertEquals(ChatAvailability.MISSING, chats.state.value.availability)

        server.isOn = true
        chats.onMessage(SITE, server.now)
        assertTrue("A message says that there are some", chats.state.value.isOn)
    }

    @Test
    fun onlyProjectsThatAiMultiHas_haveAChat() = test { chats ->
        val project = project("On AI Multi")
        project("Only on the phone")
        database.openHelper.writableDatabase.execSQL(
            "INSERT INTO sync_items (kind, uuid, version, rowUpdatedAt, waiting, seen) VALUES ('project', ?, 'v1', 0, 0, 1)", arrayOf(project),
        )

        assertEquals(setOf(project), chats.observeProjectsWithChat().first())
        account.status.value = AccountStatus.SignedOut
        within { chats.observeProjectsWithChat().first { it.isEmpty() } }
    }

    @Test
    fun aRejectedToken_isReplacedOnce() = test { chats ->
        website()
        server.token = "token-2"
        account.nextAccessToken = "token-2"

        chats.refreshChats()

        assertEquals(listOf("Website redesign"), chats.observeChats().first().map { it.name })
        server.token = "token-3"
        account.nextAccessToken = "token-4"
        assertEquals(ChatProblem.Unauthorized, problemOf { chats.refreshChats() })
    }

    @Test
    fun aConnectionThatCanOnlyRead_readsAndSaysSo() = test { chats ->
        website()
        server.post(SITE, "Ana Ruiz", "One")
        account.status.value = AccountStatus.Connected(canWrite = false)
        within { chats.state.first { !it.canWrite } }

        chats.open()

        assertEquals(listOf("One"), chats.texts())
        assertEquals(server.now, server.chats.getValue(SITE).readUpTo)
    }

    /** Whoever writes a message and closes its page at once has sent it. */
    @Test
    fun aPageThatCloses_doesntStopItsMessage() = test { chats ->
        website()
        val page = CoroutineScope(SupervisorJob() + main)
        page.launch(start = CoroutineStart.UNDISPATCHED) { chats.send(SITE, "On my way") }
        page.cancel()

        chats.waitForState(MessageState.SENT, "On my way")
        assertNotEquals(emptyList<String>(), server.texts(SITE))
    }

    @Test
    fun anAnswerThatIsNoChat_isAProblem_andNoCrash() = test { chats ->
        website()
        server.broken[FakeChatServer.PATH] = 200 to "<html>Something else</html>"
        assertEquals(ChatProblem.Busy(null), problemOf { chats.refreshChats() })
        server.broken[FakeChatServer.PATH] = 503 to """{"error":"AI Multi is being updated."}"""
        assertEquals(ChatProblem.Busy("AI Multi is being updated."), problemOf { chats.refreshChats() })
        server.broken[FakeChatServer.PATH] = 502 to "Bad gateway"
        assertEquals(ChatProblem.Unreachable, problemOf { chats.refreshChats() })
    }

    private companion object {
        const val SITE = "site"
        const val WAIT_MS = 10_000L
    }
}

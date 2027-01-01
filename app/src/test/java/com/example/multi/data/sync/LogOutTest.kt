package com.example.multi.data.sync

import com.example.multi.Event
import com.example.multi.Note
import com.example.multi.Project
import com.example.multi.Task
import com.example.multi.WeeklyGoal
import com.example.multi.data.RoomWeeklyGoalsRepository
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.LogOutStep
import com.example.multi.data.attachments.AttachmentServer
import com.example.multi.data.chats.ChatFiles
import com.example.multi.data.chats.ChatNotifications
import com.example.multi.data.chats.ChatOutbox
import com.example.multi.data.chats.ChatServer
import com.example.multi.data.chats.MessageState
import com.example.multi.data.chats.RoomProjectChats
import com.example.multi.data.newUuid
import com.example.multi.testutil.FakeChatServer
import com.example.multi.testutil.FakeMailbox
import com.example.multi.testutil.FakePickedFiles
import com.example.multi.testutil.FakeSyncServer
import com.example.multi.testutil.attach
import com.example.multi.testutil.record
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.random.Random

/**
 * Logging out of AI Multi (#909): what waits goes there first, then all of the account's work leaves the phone, and what was
 * only ever on the phone stays. The tests look at every table of the database, so one that is added later counts too.
 */
@RunWith(RobolectricTestRunner::class)
class LogOutTest {

    private val server = FakeSyncServer().apply { knows = knows + ATTACHMENTS }
    private val phones = SyncedPhones(server, withFiles = true)
    private val phone = phones.add()

    private val photo = Random(1).nextBytes(50_000)
    private val photoId = newUuid()

    /** The chats whose notification shows. */
    private val notified = mutableSetOf<String>()

    /** Whether something goes wrong once the work has left the phone. */
    private var isBroken = false
    private val chatServer = FakeChatServer()
    private val chatFolder = Files.createTempDirectory("chats").toFile()
    private val chatThread = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val chatWork = SupervisorJob()
    private val chats = RoomProjectChats(
        phone.db, phone.account, ChatServer(chatServer.origin, isOnline = { true }), phone.drafts,
        object : ChatNotifications {
            override fun addSwitch() = Unit

            override fun show(projectId: String, name: String?, unread: Int) {
                notified += projectId
            }

            override fun cancel(projectId: String) {
                notified -= projectId
            }

            override fun cancelAll() {
                check(!isBroken)
                notified.clear()
            }
        },
        object : ChatOutbox {
            override fun sendWhenConnected() = Unit
            override fun cancel() = Unit
        },
        ChatFiles(File(chatFolder, "unsent"), File(chatFolder, "copies"), freeSpace = { Long.MAX_VALUE }, now = phone.now),
        FakePickedFiles(), AttachmentServer(chatServer.origin), CoroutineScope(chatWork + chatThread), now = phone.now,
    )
    private val logOut = phone.newLogOut(chats)

    @After
    fun tearDown() {
        runBlocking { chatWork.cancelAndJoin() }
        chatThread.close()
        chatServer.close()
        phones.close()
        chatFolder.deleteRecursively()
    }

    /** The person logs out: how far that is once the phone has done all it can. */
    private suspend fun logOut(): LogOutStep {
        logOut.start()
        phone.settle()
        return logOut.step.value
    }

    private suspend fun goOn() {
        logOut.goOn()
        phone.settle()
    }

    /** The person signs in, to an account with something of every kind, and all of it comes. */
    private suspend fun signInToAFullAccount(vararg stored: String) {
        server.put("project", "p1", "name" to "Garden", "members" to listOf("u1" to "Ana Ruiz"))
        server.put("label", "l1", "name" to "Outside", "projectId" to "p1")
        server.put("task", "t1", "title" to "Plant the tree", "projectId" to "p1", "labelIds" to setOf("l1"), "assigneeId" to "u1")
        server.put("task", "t2", "title" to "Buy a spade", "projectId" to "p1", "parentId" to "t1")
        server.put("note", "n1", "title" to "Roses", "content" to "Red")
        server.put("note", "n2", "title" to "Old")
        server.trash("note", "n2")
        server.put("event", "e1", "title" to "Open garden", "date" to "2027-03-01")
        server.attach("note", "n1", photoId, "roses.jpg", photo)
        phone.signIn()
        assertEquals(everything, phone.listed())
        assertEquals(setOf(photoId, *stored), phone.stored().keys)
    }

    /** The photo is on the person's computer, which sends it again for a phone that doesn't have it. */
    private suspend fun comeWithThePhoto() {
        server.mailbox.bring(photoId, photo)
        phone.syncAll()
        assertEquals(setOf(photoId), phone.stored().keys)
    }

    private val everything = setOf("Garden", "Outside", "Plant the tree", "Buy a spade", "Roses", "Open garden")

    private fun event(title: String, date: String?, hour: Int? = null) = Event(
        title = title, description = "", date = date, notificationHour = hour, notificationMinute = hour?.let { 0 }, notificationEnabled = hour != null,
    )

    private suspend fun addEvent(event: Event) {
        phone.events.insert(event)
        phone.reminders.schedule(phone.event(event.title))
    }

    // What leaves.

    @Test
    fun withEverythingSent_nothingOfTheAccountIsLeftOnThePhone() = runBlocking {
        signInToAFullAccount()
        chatServer.add("p1", "Garden")
        val message = chatServer.post("p1", "Ana Ruiz", "Look", files = listOf("lake.jpg"))
        chats.refreshChats()
        chats.show("p1")
        within { chats.shown.first { it?.isLoading == false } }
        assertTrue(chats.getFile("p1", chats.observeMessages("p1").first().single().files.single()))
        chats.hide("p1")
        chats.onMessage("p1", message.at + 60_000)
        phone.drafts.keep("event:new", mapOf("title" to "Half an event"))
        phone.drafts.setOpenBox("events", "event:new")
        val before = phone.rows()
        assertEquals(
            "The test has something in every table that an account fills",
            setOf(
                "projects", "project_members", "labels", "task_labels", "tasks", "notes", "events", "attachments", "attachment_state",
                "sync_items", "sync_state", "chats", "chat_messages",
            ),
            before.keys,
        )

        assertEquals(LogOutStep.None, logOut())

        assertEquals("Every table", emptyMap<String, Int>(), phone.rows())
        assertTrue("The files", phone.stored().isEmpty())
        assertEquals("The chats' files", emptyList<File>(), chatFolder.walk().filter { it.isFile }.toList())
        assertTrue("The chats' notifications", notified.isEmpty())
        assertTrue("What was typed", phone.drafts.drafts.isEmpty() && phone.drafts.openBoxes.isEmpty())
        assertEquals("The events' notifications", 1, phone.reminders.clears)
        assertNull("The note that the widget opens", phone.notes.getNotes().firstOrNull())
        assertEquals("The assistant's chat", listOf("forget the account"), phone.assistant.asked)
        assertEquals(AccountStatus.SignedOut, phone.account.status.value)
        assertEquals("Google's list starts afresh for whoever signs in next", 1, phone.googleAccounts.forgotten)
        assertEquals("AI Multi's messages stop", "unregister", phone.firebase.asked.last())
        assertEquals(1, logOut.times.value)
        assertFalse(logOut.takeIsStillListed())
        assertEquals("AI Multi keeps all of it", listOf(1, 1, 2, 1, 1), listOf("project", "label", "task", "note", "event").map { server.inUse(it).size })
        assertEquals(setOf(photoId), server.mailbox.files.keys)
    }

    @Test
    fun loggingInAgain_bringsEverythingBack_once() = runBlocking {
        signInToAFullAccount()
        phone.notes.insert(Note(header = "Made here", content = ""))
        assertEquals(LogOutStep.None, logOut())
        assertEquals(emptySet<String>(), phone.listed())

        phone.signIn()

        assertNull(phone.problem())
        assertEquals(everything + "Made here", phone.listed())
        assertEquals("Red", phone.note("Roses").content)
        comeWithThePhoto()
        assertNull("There's nothing to ask about", phone.status().firstUpload)
        assertEquals("Nothing twice", 2, server.inUse("note").size)
    }

    /** The phone is still signed in then, and AI Multi has all that left it. */
    @Test
    fun ifTheAppEndsPartway_theWorkComesBack() = runBlocking {
        signInToAFullAccount()
        assertNull(phone.syncedWork.remove(canWrite = true, filesOnlyHere = emptyList(), anyway = false))
        assertEquals(emptyMap<String, Int>(), phone.rows())

        phone.end()
        phone.restart()
        phone.syncAll()

        assertNull(phone.problem())
        assertEquals(everything, phone.listed())
        comeWithThePhoto()
        assertNull(phone.status().firstUpload)
    }

    @Test
    fun ifItFailsPartway_theWorkComesBackToo_andThePersonCanTryAgain() = runBlocking {
        signInToAFullAccount()
        isBroken = true

        assertEquals(LogOutStep.None, logOut())

        assertEquals("Still logged in", 0, logOut.times.value)
        assertTrue(phone.account.status.value is AccountStatus.Connected)
        assertEquals(everything, phone.listed())

        isBroken = false
        assertEquals(LogOutStep.None, logOut())
        assertEquals(1, logOut.times.value)
        assertEquals(emptyMap<String, Int>(), phone.rows())
    }

    @Test
    fun whenAiMultiCantBeTold_theAppSaysSoOnce() = runBlocking {
        phone.signIn()
        phone.account.canTellServer = false

        assertEquals(LogOutStep.None, logOut())

        assertEquals(AccountStatus.SignedOut, phone.account.status.value)
        assertTrue(logOut.takeIsStillListed())
        assertFalse(logOut.takeIsStillListed())
    }

    // What goes to AI Multi first.

    @Test
    fun whatWaits_goesToAiMultiFirst() = runBlocking {
        signInToAFullAccount()
        phone.edit(phone.note("Roses")) { copy(content = "White") }
        phone.tasks.moveToTrash(phone.task("Buy a spade").id)
        phone.tasks.insert(Task(title = "Water it", projectUuid = "p1", labelUuids = setOf("l1")))
        val note = phone.notes.insert(Note(header = "Seeds", content = ""))
        phone.db.attach(phone.attachedFiles, "note", phone.uuid("notes", note), "seeds.jpg")
        val changedMind = phone.uuid("notes", phone.notes.insert(Note(header = "Changed my mind", content = "")))
        phone.notes.moveToTrash(listOf(phone.note("Changed my mind")))

        assertEquals(LogOutStep.None, logOut())

        assertEquals("White", server.item("note", "n1")!!["content"])
        assertNotNull(server.item("task", "t2")!!.deletedAt)
        assertEquals(setOf("Plant the tree", "Water it"), server.inUse("task").map { it["title"] }.toSet())
        assertEquals(setOf("Roses", "Seeds"), server.inUse("note").map { it["title"] }.toSet())
        assertEquals(setOf("roses.jpg", "seeds.jpg"), server.mailbox.files.values.map { it.name }.toSet())
        assertNotNull("In its trash, as it was in the phone's", server.item("note", changedMind)!!.deletedAt)
        assertEquals(emptyMap<String, Int>(), phone.rows())
    }

    @Test
    fun whatCantBeSent_isCounted_andNothingLeavesBeforeItIsThere() = runBlocking {
        signInToAFullAccount()
        phone.edit(phone.note("Roses")) { copy(content = "White") }
        phone.tasks.moveToTrash(phone.task("Buy a spade").id)
        phone.events.insert(event("Harvest", "2027-09-01"))
        server.isReachable = false
        val before = phone.rows()

        assertEquals(LogOutStep.Asks(LostWork(changes = 3, unsureFiles = listOf("roses.jpg"))), logOut())

        assertEquals("But for a note that the event has been sent", before - "sync_items", phone.rows() - "sync_items")
        assertEquals(setOf(photoId), phone.stored().keys)
        assertEquals(AccountStatus.Connected(canWrite = true), phone.account.status.value)
        assertEquals(0, logOut.times.value)

        logOut.stay()
        assertEquals(LogOutStep.None, logOut.step.value)
        server.isReachable = true
        phone.syncAll()
        assertEquals("White", server.item("note", "n1")!!["content"])
        assertEquals(setOf("Open garden", "Harvest"), server.inUse("event").map { it["title"] }.toSet())

        assertEquals(LogOutStep.None, logOut())
        assertEquals(emptyMap<String, Int>(), phone.rows())
    }

    @Test
    fun loggingOutAllTheSame_losesWhatAiMultiDoesntHave() = runBlocking {
        signInToAFullAccount()
        phone.edit(phone.note("Roses")) { copy(content = "White") }
        phone.notes.insert(Note(header = "Made here", content = ""))
        server.isReachable = false
        assertTrue(logOut() is LogOutStep.Asks)

        goOn()

        assertEquals(LogOutStep.None, logOut.step.value)
        assertEquals(emptyMap<String, Int>(), phone.rows())
        assertTrue(phone.stored().isEmpty())
        assertEquals(AccountStatus.SignedOut, phone.account.status.value)
        server.isReachable = true
        phone.signIn()
        assertEquals("Red", phone.note("Roses").content)
        assertEquals(everything, phone.listed())
    }

    @Test
    fun whatAiMultiRefuses_counts_andSoDoesWhatItNeverAnsweredAbout() = runBlocking {
        phone.signIn()
        server.refusal = { _, fields -> if (fields["title"] == "Too long") "The title is too long." else null }
        phone.tasks.insert(Task(title = "Too long"))
        assertEquals(LogOutStep.Asks(LostWork(changes = 1)), logOut())
        logOut.stay()
        phone.edit(phone.task("Too long")) { copy(title = "Short") }
        phone.syncAll()

        phone.notes.insert(Note(header = "Groceries", content = ""))
        server.losesNextAnswer = true
        assertEquals("Nobody knows whether it's there", LogOutStep.Asks(LostWork(changes = 1)), logOut())
        logOut.stay()

        assertEquals(LogOutStep.None, logOut())
        assertEquals("Not twice", 1, server.inUse("note").size)
    }

    /** AI Multi has it on one day and here it's every Monday, which doesn't go there. */
    @Test
    fun anEventThatOnlyRepeatsHere_counts() = runBlocking {
        server.put("event", "e1", "title" to "Gym", "date" to "2027-03-01")
        phone.signIn()
        phone.edit(phone.event("Gym")) { copy(date = "Every Monday") }

        assertEquals(LogOutStep.Asks(LostWork(changes = 1)), logOut())
    }

    @Test
    fun reminders_areNeverOnAiMulti_soThePersonIsAsked() = runBlocking {
        phone.signIn()
        addEvent(event("Dentist", "2027-03-01", hour = 9))
        addEvent(event("Last week", "2027-01-02", hour = 9))
        addEvent(event("Party", "2027-03-02"))

        assertEquals(LogOutStep.Asks(LostWork(reminders = 1)), logOut())
        assertTrue(phone.event("Dentist").id in phone.reminders.scheduled)

        goOn()

        assertTrue(phone.reminders.scheduled.isEmpty())
        assertEquals(emptyMap<String, Int>(), phone.rows())
        assertEquals(3, server.inUse("event").size)
    }

    /** A voice note's sound is one of its files (#907). */
    @Test
    fun aRecordingThatOnlyThisPhoneHas_isNamed_untilItIsOnItsWay() = runBlocking {
        server.knows += setOf(FakeSyncServer.ATTACHMENTS, FakeSyncServer.RECORDINGS)
        phone.signIn()
        val recording = phone.notes.record(phone.attachedFiles, words = "Ask Leo")
        server.broken["/api/mobile/attachments"] = 503 to ""
        assertEquals(LogOutStep.Asks(LostWork(files = listOf("Voice note.m4a"))), logOut())
        assertEquals(setOf(recording), phone.stored().keys)
        logOut.stay()

        server.broken.clear()
        phone.syncAll()
        assertEquals("It waits in the cloud for the other devices", setOf(recording), server.storage.files.keys)
        assertEquals(LogOutStep.None, logOut())
        assertEquals(emptyMap<String, Int>(), phone.rows())
        assertEquals(emptySet<String>(), phone.stored().keys)
        assertEquals("Ask Leo", server.inUse("note").single()["content"])
    }

    /** AI Multi only passes files on, so the last device that has one has the only one. */
    @Test
    fun filesThatNoOtherDeviceHas_areNamed() = runBlocking {
        signInToAFullAccount()
        server.mailbox.files.getValue(photoId).holders -= FakeMailbox.WEB
        assertEquals(LogOutStep.Asks(LostWork(files = listOf("roses.jpg"))), logOut())
        assertEquals(setOf(photoId), phone.stored().keys)
        logOut.stay()

        server.isReachable = false
        assertEquals("Another one may have it", LogOutStep.Asks(LostWork(unsureFiles = listOf("roses.jpg"))), logOut())
        logOut.stay()
        phone.db.attach(phone.attachedFiles, "note", "n1", "tulips.jpg")
        assertEquals(LogOutStep.Asks(LostWork(files = listOf("tulips.jpg"), unsureFiles = listOf("roses.jpg"))), logOut())
        logOut.stay()

        server.isReachable = true
        server.mailbox.files.getValue(photoId).holders += FakeMailbox.WEB
        phone.db.attachmentDao().setDeleted(phone.db.attachmentDao().getFilesOf("note", "n1").single { it.name == "tulips.jpg" }.uuid)
        assertEquals(LogOutStep.None, logOut())
        assertTrue(phone.stored().isEmpty())
    }

    @Test
    fun aChatMessageThatDidntGo_counts_andGoesFirstOnceItCan() = runBlocking {
        chatServer.add("p1", "Garden")
        phone.signIn()
        chats.refreshChats()
        chatServer.isReachable = false
        chats.send("p1", "On my way")
        within { chats.observeMessages("p1").first { messages -> messages.any { it.state == MessageState.WAITING } } }

        assertEquals(LogOutStep.Asks(LostWork(changes = 1)), logOut())
        logOut.stay()
        chatServer.isReachable = true

        assertEquals(LogOutStep.None, logOut())
        assertEquals(listOf("On my way"), chatServer.texts("p1"))
        assertEquals(emptyMap<String, Int>(), phone.rows())
    }

    @Test
    fun whatThePersonChangesMeanwhile_isAskedAbout() = runBlocking {
        phone.signIn()
        phone.sync.onOpen()
        phone.settle()
        phone.notes.insert(Note(header = "First", content = ""))
        server.whileAnswering = {
            server.whileAnswering = {}
            runBlocking { phone.notes.insert(Note(header = "Second", content = "")) }
        }

        assertEquals(LogOutStep.Asks(LostWork(changes = 1)), logOut())

        assertEquals(setOf("First", "Second"), phone.listed())
        assertEquals(listOf("First"), server.inUse("note").map { it["title"] })
    }

    @Test
    fun aSlowAiMulti_isntWaitedForWithoutEnd() = runBlocking {
        phone.signIn()
        phone.notes.insert(Note(header = "Groceries", content = ""))
        val answers = CountDownLatch(1)
        server.whileAnswering = { answers.await() }
        val logOut = phone.newLogOut(chats, sendingLimit = 100)

        logOut.start()
        assertEquals(LogOutStep.UnderWay, logOut.step.value)
        assertEquals(LogOutStep.Asks(LostWork(changes = 1)), within { logOut.step.first { it != LogOutStep.UnderWay } })
        assertEquals(setOf("Groceries"), phone.listed())

        logOut.goOn()
        answers.countDown()
        within { logOut.times.first { it == 1 } }
        phone.settle()
        assertEquals(emptyMap<String, Int>(), phone.rows())
        assertEquals(LogOutStep.None, logOut.step.value)
    }

    // What stays.

    @Test
    fun whatThePersonLeftOut_isBackInTheLists_withAllThatBelongsToIt() = runBlocking {
        val note = phone.notes.insert(Note(header = "Groceries", content = ""))
        val recording = phone.notes.record(phone.attachedFiles, on = note)
        val file = phone.db.attach(phone.attachedFiles, "note", phone.uuid("notes", note))
        val home = phone.tasks.insertProject(Project(uuid = "", name = "Home", color = null))
        val kitchen = phone.tasks.createLabel("Kitchen", home.uuid)
        phone.tasks.insert(Task(title = "Paint the door", projectUuid = home.uuid, labelUuids = setOf(kitchen.uuid)))
        addEvent(event("Dentist", "2027-03-01", hour = 9))
        val goals = RoomWeeklyGoalsRepository(phone.db, Dispatchers.Unconfined)
        goals.insert(WeeklyGoal(header = "Run", frequency = 3))
        phone.drafts.keep("goal:new", mapOf("header" to "Swim"))
        signInToAFullAccount(file, recording)
        phone.leaveOut()
        assertEquals(everything, phone.listed())
        assertTrue(phone.reminders.scheduled.isEmpty())

        assertEquals(LogOutStep.None, logOut())

        assertEquals(setOf("Groceries", "Home", "Kitchen", "Paint the door", "Dentist"), phone.listed())
        assertEquals(home.uuid to setOf(kitchen.uuid), phone.task("Paint the door").run { projectUuid to labelUuids })
        assertEquals(setOf(file, recording), phone.stored().keys)
        assertTrue(phone.note("Groceries").hasRecording)
        assertEquals("It rings again", listOf("Dentist"), phone.reminders.scheduled.values.map { it.title })
        assertEquals(setOf("goal:new"), phone.drafts.drafts.keys)
        assertEquals("Groceries", phone.notes.getNotes().first().header)
        assertEquals(
            "And nothing else", mapOf(
                "projects" to 1, "labels" to 1, "task_labels" to 1, "tasks" to 1, "notes" to 1, "events" to 1, "attachments" to 2, "weekly_goals" to 1,
            ), phone.rows(),
        )
        assertEquals("Nobody added it", 1, server.inUse("project").size)
    }

    @Test
    fun whatNobodyHasAnsweredAbout_stays_andIsAskedAboutAgain() = runBlocking {
        phone.notes.insert(Note(header = "Groceries", content = ""))
        signInToAFullAccount()
        assertEquals(mapOf("Groceries" to ASKED), phone.apart())

        assertEquals(LogOutStep.None, logOut())
        assertEquals(setOf("Groceries"), phone.listed())
        assertEquals(mapOf("notes" to 1), phone.rows())

        phone.signIn()
        assertEquals(FirstUpload.Offered(ItemCounts(notes = 1)), phone.status().firstUpload)
    }

    @Test
    fun whatAiMultiCantHave_stays() = runBlocking {
        signInToAFullAccount()
        phone.events.insert(event("Gym", "Every Monday"))
        phone.events.insert(event("Some day", null))
        phone.notes.insert(Note(header = "", content = " "))

        assertEquals(LogOutStep.None, logOut())

        assertEquals(mapOf("notes" to 1, "events" to 2), phone.rows())
        assertEquals(setOf("Gym", "Some day", " "), phone.listed())
    }

    @Test
    fun whatWasInThePhonesTrashBefore_staysThere() = runBlocking {
        phone.notes.insert(Note(header = "Mine", content = ""))
        phone.notes.moveToTrash(listOf(phone.note("Mine")))
        signInToAFullAccount()

        assertEquals(LogOutStep.None, logOut())

        assertEquals(listOf("Mine"), phone.notes.observeTrash().first().map { it.header })
        assertEquals(mapOf("notes" to 1), phone.rows())
        assertEquals("Nobody asked whether it may go to AI Multi", 0, server.syncs.sumOf { it.getJSONArray("changes").length() })
    }

    @Test
    fun aConnectionThatMayOnlyLook_leavesWhatWasMadeHere_butNotWhatItIsIn() = runBlocking {
        server.put("project", "p1", "name" to "Garden", "members" to listOf("u1" to "Ana Ruiz"))
        server.put("label", "l1", "name" to "Outside", "projectId" to "p1")
        server.put("note", "n1", "title" to "Roses", "content" to "Red")
        phone.signIn(canWrite = false)
        phone.tasks.insert(Task(title = "Made here", projectUuid = "p1", labelUuids = setOf("l1"), assigneeId = "u1"))
        phone.edit(phone.note("Roses")) { copy(content = "White") }
        assertEquals("AI Multi doesn't take it", LogOutStep.Asks(LostWork(changes = 1)), logOut())

        goOn()

        assertEquals(mapOf("tasks" to 1), phone.rows())
        val task = phone.task("Made here")
        assertEquals(listOf(null, null, emptySet<String>()), listOf(task.projectUuid, task.assigneeId, task.labelUuids))
    }

    @Test
    fun anotherAccountsWork_staysApart_untilThatOneIsBack() = runBlocking {
        server.put("note", "n1", "title" to "The first one's")
        phone.signIn()
        phone.endSignIn()
        server.signInAs("person-2")
        server.put("note", "n9", "title" to "The second one's")
        phone.signIn()
        assertEquals(setOf("The second one's"), phone.listed())

        assertEquals(LogOutStep.None, logOut())
        assertEquals(emptySet<String>(), phone.listed())
        assertEquals(mapOf("The first one's" to OF_ANOTHER_ACCOUNT), phone.apart())
        assertEquals(mapOf("notes" to 1, "apart_items" to 1), phone.rows())

        server.signInAs("person-1")
        phone.signIn()
        assertEquals(setOf("The first one's"), phone.listed())
        assertEquals(emptyMap<String, Int>(), phone.apart())
    }

    // Not logging out.

    @Test
    fun whenAiMultiEndsTheSignIn_everythingStays_andGoesOnOnceThePersonIsBack() = runBlocking {
        signInToAFullAccount()
        val before = phone.rows()

        phone.endSignIn()
        assertEquals("There's nobody to log out", LogOutStep.None, logOut())

        assertEquals("But for how far the files are", before - "attachment_state", phone.rows())
        assertEquals(everything, phone.listed())
        assertEquals(setOf(photoId), phone.stored().keys)
        assertEquals(0, logOut.times.value)
        assertEquals(AccountStatus.Disconnected, phone.account.status.value)

        phone.edit(phone.note("Roses")) { copy(content = "White") }
        phone.notes.insert(Note(header = "Meanwhile", content = ""))
        phone.signIn()

        assertNull(phone.problem())
        assertNull("Nobody has to say whose it is", phone.status().firstUpload)
        assertEquals("White", server.item("note", "n1")!!["content"])
        assertEquals(everything + "Meanwhile", phone.listed())
        assertEquals("Nothing twice", setOf("Roses", "Meanwhile"), server.inUse("note").map { it["title"] }.toSet())
        assertEquals(2, server.inUse("note").size)
    }

    private suspend fun <T> within(wait: suspend () -> T): T = withTimeout(10_000) { wait() }
}

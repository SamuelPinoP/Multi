package com.example.multi.data.sync

import com.example.multi.Event
import com.example.multi.Note
import com.example.multi.Project
import com.example.multi.Task
import com.example.multi.data.account.AccountStatus
import com.example.multi.testutil.FakeSyncServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

/** What was on the phone before it was connected goes to AI Multi once, and only if the person says yes (#743). */
@RunWith(RobolectricTestRunner::class)
class FirstUploadTest {

    private val server = FakeSyncServer()
    private val phones = SyncedPhones(server)
    private val phone = phones.add()

    @After
    fun tearDown() = phones.close()

    /** How many changes each request so far had. */
    private fun sent(): List<Int> = server.syncs.map { it.getJSONArray("changes").length() }

    private suspend fun offered(): ItemCounts? = (phone.status().firstUpload as? FirstUpload.Offered)?.items

    private suspend fun addNotes(count: Int) = repeat(count) { phone.notes.insert(Note(header = "Note $it", content = "")) }

    // Asking.

    @Test
    fun theFirstSync_saysWhatCanGoUp_andSendsNothing() = runBlocking {
        phone.notes.insert(Note(header = "Groceries", content = "Milk"))
        phone.notes.insert(Note(header = "", content = "A boat"))
        phone.notes.insert(Note(header = "Old", content = ""))
        phone.notes.moveToTrash(listOf(phone.note("Old")))
        phone.notes.insert(Note(header = "Gone", content = ""))
        phone.notes.delete(phone.note("Gone"))
        phone.notes.insert(Note(header = " ", content = "\n", audioFile = "memo.m4a")) // An audio note without words.
        phone.events.insert(Event(title = "Dentist", description = "", date = "2026-12-20"))
        phone.events.insert(Event(title = "Gym", description = "", date = "Every Monday"))
        phone.events.insert(Event(title = "Some day", description = ""))
        val home = phone.tasks.insertProject(Project(uuid = "", name = "Home", color = null))
        phone.tasks.createLabel("Garden", home.uuid)
        phone.tasks.createLabel("bills", null)
        listOf("Pay the bill", "Plant the tree", "Call Ana").forEach { phone.tasks.insert(Task(title = it)) }
        phone.tasks.moveToTrash(phone.task("Call Ana").id)
        server.put("label", "l1", "name" to "Bills")

        phone.sync.sync()

        assertEquals(ItemCounts(notes = 3, events = 1, tasks = 3, projects = 1, labels = 1, inTrash = 2), offered())
        phone.sync.sync()
        assertEquals("Not before the person's yes", listOf(0, 0), sent())
    }

    @Test
    fun aPhoneWithNothingThatCanGoUp_isAskedNothing() = runBlocking {
        phone.events.insert(Event(title = "Gym", description = "", date = "Every Monday"))
        phone.sync.sync()
        phone.notes.insert(Note(header = "New", content = ""))
        phone.sync.sync()

        assertNull(phone.status().firstUpload)
        assertEquals(listOf("New"), server.inUse("note").map { it["title"] })
    }

    @Test
    fun whatWaits_canStillChange_orGo_beforeTheYes() = runBlocking {
        addNotes(3)
        phone.events.insert(Event(title = "Some day", description = ""))
        phone.sync.sync()

        phone.notes.delete(phone.note("Note 0"))
        phone.notes.moveToTrash(listOf(phone.note("Note 1")))
        phone.edit(phone.note("Note 2")) { copy(content = "More") }
        phone.edit(phone.event("Some day")) { copy(date = "2026-12-24") }
        val left = ItemCounts(notes = 2, events = 1, inTrash = 1)
        assertEquals("At once", left, offered())
        phone.sync.sync()
        assertEquals(left, offered())
        assertEquals(listOf(0, 0), sent())

        phone.upload()
        assertEquals("More", server.inUse("note").single()["content"])
        assertEquals("2026-12-24", server.inUse("event").single()["date"])
    }

    @Test
    fun whatIsDeletedForGoodHere_isntOfferedAnyMore() = runBlocking {
        phone.notes.insert(Note(header = "Groceries", content = ""))
        phone.events.insert(Event(title = "Dentist", description = "", date = "2026-12-20"))
        phone.tasks.insert(Task(title = "Call Ana"))
        val bills = phone.tasks.createLabel("Bills", null)
        phone.sync.sync()
        assertEquals(ItemCounts(notes = 1, events = 1, tasks = 1, labels = 1), offered())

        phone.tasks.deleteLabel(bills.uuid)
        assertEquals(ItemCounts(notes = 1, events = 1, tasks = 1), offered())
        phone.tasks.moveToTrash(phone.task("Call Ana").id)
        phone.tasks.purgeExpiredTrash(retentionMillis = 0)
        assertEquals(ItemCounts(notes = 1, events = 1), offered())
        phone.events.delete(phone.event("Dentist"))
        assertEquals(ItemCounts(notes = 1), offered())
        phone.notes.delete(phone.note("Groceries"))
        assertNull(phone.status().firstUpload)
    }

    @Test
    fun whatAiMultiDeletedForGood_waitsToo() = runBlocking {
        // The phone was connected to this account before, and AI Multi has deleted the note since.
        phone.notes.insert(Note(header = "Groceries", content = "Milk"))
        val uuid = phone.uuid("notes", phone.note("Groceries").id)
        server.put("note", uuid, "title" to "Groceries", "content" to "Milk")
        server.purge("note", uuid)

        phone.sync.sync()
        assertEquals("Milk", phone.note("Groceries").content)
        assertEquals(ItemCounts(notes = 1), offered())
        assertEquals(listOf(0), sent())

        phone.upload()
        assertEquals("Milk", server.item("note", uuid)!!["content"])
        assertEquals(FirstUpload.Done, phone.status().firstUpload)
    }

    // Uploading.

    @Test
    fun theYes_addsItAllBesideWhatIsThereAlready() = runBlocking {
        server.put("note", "n1", "title" to "Groceries", "content" to "Theirs")
        server.put("label", "l1", "name" to "Bills", "color" to "#2563eb")
        server.put("task", "t1", "title" to "Pay the bill", "labelIds" to setOf("l1"))
        val before = listOf("note" to "n1", "label" to "l1", "task" to "t1").associateWith { (kind, id) -> server.item(kind, id)!!.version }
        phone.notes.insert(Note(header = "Groceries", content = "Mine"))
        val home = phone.tasks.insertProject(Project(uuid = "", name = "Home", color = null))
        val garden = phone.tasks.createLabel("Garden", home.uuid)
        val bills = phone.tasks.createLabel("bills", null)
        phone.tasks.insert(Task(title = "Plant the tree", projectUuid = home.uuid, labelUuids = setOf(garden.uuid)))
        phone.tasks.insert(Task(title = "Pay the rent", labelUuids = setOf(bills.uuid)))
        phone.events.insert(Event(title = "Dentist", description = "", date = "2026-12-20"))
        phone.sync.sync()

        phone.upload()

        assertEquals(FirstUpload.Done, phone.status().firstUpload)
        assertEquals(setOf("Theirs", "Mine"), server.inUse("note").map { it["content"] }.toSet())
        assertEquals(setOf("Bills", "Garden"), server.inUse("label").map { it["name"] }.toSet())
        val tasks = server.inUse("task").associateBy { it["title"] }
        assertEquals(home.uuid to setOf(garden.uuid), tasks.getValue("Plant the tree").let { it["projectId"] to it["labelIds"] })
        assertEquals("AI Multi's label of that name", setOf("l1"), tasks.getValue("Pay the rent")["labelIds"])
        assertEquals(listOf("Dentist"), server.inUse("event").map { it["title"] })
        assertEquals("Nothing that was there changed", before, before.mapValues { (id, _) -> server.item(id.first, id.second)!!.version })

        phone.upload()
        assertEquals("Once", 0, sent().last())
        assertEquals(2, phone.notes.getNotes().size)
    }

    @Test
    fun whatIsInTheTrash_goesToAiMultisTrash_andComesBackOnEitherSide() = runBlocking {
        phone.notes.insert(Note(header = "Old note", content = "Words"))
        phone.notes.moveToTrash(listOf(phone.note("Old note")))
        phones.later(3_600_000)
        phone.tasks.insert(Task(title = "Old task"))
        phone.tasks.moveToTrash(phone.task("Old task").id)
        phone.events.insert(Event(title = "Old event", description = "", date = "2026-12-20"))
        phone.events.moveToTrash(phone.event("Old event"))
        val deleted = listOf("note" to "notes", "task" to "tasks", "event" to "events").associate { (kind, table) ->
            phone.db.query("SELECT uuid, deletedAt FROM $table", null).use {
                it.moveToFirst()
                (kind to it.getString(0)) to Instant.ofEpochMilli(it.getLong(1)).toString()
            }
        }
        phones.later(86_400_000)
        phone.sync.sync()

        phone.upload()

        assertEquals(deleted, deleted.mapValues { (id, _) -> server.item(id.first, id.second)?.deletedAt })
        assertEquals("Old note", server.item("note", deleted.keys.first().second)!!["title"])
        assertEquals(1, phone.notes.observeTrash().first().size)
        assertEquals(1, phone.events.observeTrash().first().size)

        phone.notes.restore(phone.notes.observeTrash().first().single())
        deleted.keys.filter { (kind, _) -> kind != "note" }.forEach { (kind, uuid) -> server.restore(kind, uuid) }
        phone.sync.sync()
        assertEquals(listOf("Old note"), server.inUse("note").map { it["title"] })
        assertEquals("Old note", phone.note("Old note").header)
        assertEquals("Old task", phone.task("Old task").title)
        assertEquals("Old event", phone.event("Old event").title)
    }

    @Test
    fun aLongUpload_saysHowFarItIs() = runBlocking {
        addNotes(250)
        phone.sync.sync()
        val seen = mutableListOf<SyncStatus>()
        server.whileAnswering = { seen += runBlocking { phone.status() } }

        phone.upload()

        assertEquals(listOf(0, 100, 100, 50), sent())
        assertEquals(listOf(250, 150, 50).map { FirstUpload.Started(ItemCounts(notes = it), total = 250) }, seen.map { it.firstUpload })
        assertTrue(seen.all { it.running })
        assertEquals(FirstUpload.Done, phone.status().firstUpload)
        assertEquals(250, server.inUse("note").size)
    }

    @Test
    fun theYes_isSeenAtOnce_alsoWhileThePhoneStillGetsAToken() = runBlocking {
        addNotes(1)
        phone.sync.sync()
        phone.account.tokenGate = CompletableDeferred()

        phone.sync.onUpload()
        assertTrue(phone.status().running)

        phone.account.tokenGate?.complete(Unit)
        phone.settle()
        assertEquals(FirstUpload.Done, phone.status().firstUpload)
        assertFalse(phone.status().running)
    }

    @Test
    fun theYesDuringASync_goesUpWithIt() = runBlocking {
        addNotes(1)
        phone.sync.sync()
        var said = false
        server.whileAnswering = {
            if (!said) phone.sync.onUpload()
            said = true
        }

        phone.sync.sync()
        phone.settle()

        assertEquals(1, server.inUse("note").size)
        assertEquals(FirstUpload.Done, phone.status().firstUpload)
        assertEquals(1, sent().sum())
    }

    // When it stops.

    @Test
    fun anUploadThatStops_goesOnInTheNextRunOfTheApp_andMakesNothingTwice() = runBlocking {
        addNotes(250)
        phone.sync.sync()
        var answers = 0
        server.whileAnswering = { if (++answers == 2) server.losesNextAnswer = true }
        phone.upload()
        assertEquals(SyncProblem.Unreachable, phone.problem())
        assertEquals("AI Multi has them, but the phone didn't hear it", 200, server.inUse("note").size)
        assertEquals(FirstUpload.Started(ItemCounts(notes = 150), total = 250), phone.status().firstUpload)

        val nextRun = phone.newSync()
        assertEquals(FirstUpload.Started(ItemCounts(notes = 150), total = 150), nextRun.status.first().firstUpload)
        nextRun.onOpen()
        phone.settle()

        assertEquals(FirstUpload.Done, nextRun.status.first().firstUpload)
        assertEquals((0 until 250).map { "Note $it" }.toSet(), server.inUse("note").map { it["title"] }.toSet())
        assertEquals(250, server.inUse("note").size)
        assertEquals("No conflict copies", 250, phone.notes.getNotes().size)
        assertEquals(listOf(0, 100, 100, 100, 50), sent())
    }

    @Test
    fun tryingAgain_goesOnWhereItStopped() = runBlocking {
        addNotes(150)
        phone.sync.sync()
        val path = "/api/mobile/sync"
        server.whileAnswering = { server.broken[path] = 503 to "<html>No</html>" }
        phone.upload()
        assertEquals(SyncProblem.Unreachable, phone.problem())
        phone.upload()
        assertEquals(FirstUpload.Started(ItemCounts(notes = 50), total = 150), phone.status().firstUpload)

        server.broken.clear()
        server.whileAnswering = {}
        phone.upload()

        assertNull(phone.problem())
        assertEquals(FirstUpload.Done, phone.status().firstUpload)
        assertEquals(150, server.inUse("note").size)
    }

    @Test
    fun whatAiMultiCantHave_isListed_andTheRestGoes() = runBlocking {
        server.refusal = { _, fields -> if ((fields["title"] as? String).orEmpty().length > 10) "The title is too long." else null }
        phone.tasks.insert(Task(title = "Pay the bill in December"))
        phone.tasks.insert(Task(title = "Plant the tree in spring"))
        phone.tasks.moveToTrash(phone.task("Plant the tree in spring").id)
        phone.tasks.insert(Task(title = "Call Ana"))
        phone.notes.insert(Note(header = "A book", content = "Word. ".repeat(200_000)))
        phone.sync.sync()
        assertEquals(ItemCounts(notes = 1, tasks = 3, inTrash = 1), offered())

        phone.upload()

        assertEquals(FirstUpload.Done, phone.status().firstUpload)
        assertEquals(listOf("Call Ana"), server.inUse("task").map { it["title"] })
        val refused = listOf(
            RefusedItem("A book", "It's too long to sync."),
            RefusedItem("Pay the bill in December", "The title is too long."),
            RefusedItem("Plant the tree in spring", "The title is too long."),
        )
        assertEquals(refused, phone.status().refused)
        phone.sync.sync()
        assertEquals("Not again as they are", 0, sent().last())

        phone.edit(phone.task("Pay the bill in December")) { copy(title = "Pay") }
        phone.sync.sync()
        assertEquals(setOf("Call Ana", "Pay"), server.inUse("task").map { it["title"] }.toSet())
        assertEquals(refused.filter { it.title != "Pay the bill in December" }, phone.status().refused)
    }

    @Test
    fun whatCouldntGo_syncsOnceItCan() = runBlocking {
        addNotes(1)
        phone.events.insert(Event(title = "Some day", description = ""))
        phone.sync.sync()
        assertEquals(ItemCounts(notes = 1), offered())
        phone.upload()
        assertEquals(FirstUpload.Done, phone.status().firstUpload)

        phone.edit(phone.event("Some day")) { copy(date = "2026-12-24") }
        assertEquals("It's like any new event now", FirstUpload.Done, phone.status().firstUpload)
        phone.sync.sync()
        assertEquals("2026-12-24", server.inUse("event").single()["date"])
    }

    // The connection.

    @Test
    fun anotherAccount_isAskedAboutAgain_andGetsNothingBefore() = runBlocking {
        addNotes(150)
        phone.sync.sync()
        server.whileAnswering = { server.losesNextAnswer = sent().size == 3 }
        phone.upload()
        assertEquals(FirstUpload.Started(ItemCounts(notes = 50), total = 150), phone.status().firstUpload)

        server.whileAnswering = {}
        server.signInAs("person-2")
        phone.sync.sync()

        assertNull(phone.problem())
        assertEquals(ItemCounts(notes = 150), offered())
        assertTrue(server.inUse("note").isEmpty())

        phone.notes.delete(phone.note("Note 0"))
        val seen = mutableListOf<FirstUpload?>()
        server.whileAnswering = { seen += runBlocking { phone.status().firstUpload } }
        phone.upload()
        assertEquals(listOf(149, 49).map { FirstUpload.Started(ItemCounts(notes = it), total = 149) }, seen)
        assertEquals(149, server.inUse("note").size)
    }

    @Test
    fun theSameAccountAgain_goesOnWithoutAskingAgain() = runBlocking {
        addNotes(150)
        phone.sync.sync()
        server.whileAnswering = { server.losesNextAnswer = sent().size == 3 }
        phone.upload()
        phone.account.status.value = AccountStatus.SignedOut
        phone.sync.onSignOut()
        phone.settle()
        assertNull("That isn't said to the next person who signs in", phone.problem())

        phone.account.status.value = AccountStatus.Connected(canWrite = true)
        phone.sync.onConnect()
        phone.settle()

        assertEquals(FirstUpload.Done, phone.status().firstUpload)
        assertEquals(150, server.inUse("note").size)

        phone.account.status.value = AccountStatus.SignedOut
        phone.sync.onSignOut()
        phone.settle()
        assertNull(phone.status().firstUpload)
    }

    @Test
    fun aConnectionThatMayOnlyLook_uploadsNothing_untilItMayChangeThings() = runBlocking {
        phone.account.status.value = AccountStatus.Connected(canWrite = false)
        addNotes(1)
        phone.sync.sync()
        assertEquals(ItemCounts(notes = 1), offered())
        phone.upload()
        assertEquals(0, sent().sum())

        phone.account.status.value = AccountStatus.Connected(canWrite = true)
        phone.sync.sync()
        assertEquals(1, server.inUse("note").size)
    }
}

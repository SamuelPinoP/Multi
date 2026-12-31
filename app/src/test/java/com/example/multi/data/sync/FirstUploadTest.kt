package com.example.multi.data.sync

import com.example.multi.Event
import com.example.multi.Note
import com.example.multi.Project
import com.example.multi.Task
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.attachments.NewRecording
import com.example.multi.data.newUuid
import com.example.multi.testutil.FakeSyncServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

/**
 * What was on the phone before the person signed in (#743, #908): they are asked about it once, and it goes to their
 * account if they say yes, or without asking if that's a new one. [ApartWorkTest] has what they leave out.
 */
@RunWith(RobolectricTestRunner::class)
class FirstUploadTest {

    private val server = FakeSyncServer()
    private val phones = SyncedPhones(server)
    private val phone = phones.add()

    /** The account has something in it already: with an empty one, there's nothing to ask. */
    @Before
    fun setUp() {
        server.put("project", "theirs", "name" to "Their project")
    }

    @After
    fun tearDown() = phones.close()

    /** How many changes each request so far had. */
    private fun sent(): List<Int> = server.syncs.map { it.getJSONArray("changes").length() }

    private suspend fun offered(): ItemCounts? = (phone.status().firstUpload as? FirstUpload.Offered)?.items

    private suspend fun addNotes(count: Int) = repeat(count) { phone.notes.insert(Note(header = "Note $it", content = "")) }

    // Asking.

    @Test
    fun theFirstSync_countsWhatIsOnlyOnThePhone_andSendsNothing() = runBlocking {
        phone.notes.insert(Note(header = "Groceries", content = "Milk"))
        phone.notes.insert(Note(header = "", content = "A boat"))
        phone.notes.insert(Note(header = "Old", content = ""))
        phone.notes.moveToTrash(listOf(phone.note("Old")))
        phone.notes.insert(Note(header = "Gone", content = ""))
        phone.notes.delete(phone.note("Gone"))
        phone.notes.addVoiceNote(null, "", NewRecording(newUuid(), seconds = 36, madeAt = 5)) // Its words are still coming in.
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

        assertEquals(ItemCounts(notes = 2, events = 1, tasks = 2, projects = 1, labels = 1, inTrash = 2), offered())
        assertEquals(
            "The lists have the account's work, and what AI Multi can't have",
            setOf("Their project", "Bills", "", "Gym", "Some day"), phone.listed(),
        )
        assertEquals("The phone's trash is as it was", listOf("Old"), phone.notes.observeTrash().first().map { it.header })
        phone.sync.sync()
        assertEquals("Not before the person's yes", listOf(0, 0), sent())
    }

    @Test
    fun untilTheFirstSyncIsDone_theListsStayAsTheyWere_andNothingIsAsked() = runBlocking {
        phone.notes.insert(Note(header = "Groceries", content = ""))
        server.put("project", "p2", "name" to "Their other project")
        server.pageSize = 1
        server.whileAnswering = { server.broken["/api/mobile/sync"] = 503 to "<html>No</html>" }

        phone.sync.sync()

        assertEquals(setOf("Groceries", "Their project"), phone.listed())
        assertNull(phone.status().firstUpload)
        assertTrue("It goes on being on its way", phone.status().isArriving)

        server.broken.clear()
        server.whileAnswering = {}
        phone.sync.sync()
        assertEquals(setOf("Their project", "Their other project"), phone.listed())
        assertEquals(ItemCounts(notes = 1), offered())
        assertFalse(phone.status().isArriving)
        assertEquals(0, sent().sum())
    }

    @Test
    fun signingIn_isArriving_fromTheTapUntilTheFirstSyncIsDone() = runBlocking {
        phone.account.status.value = AccountStatus.SignedOut
        assertFalse(phone.status().isArriving)
        phone.account.tokenGate = CompletableDeferred()
        phone.account.status.value = AccountStatus.Connected(canWrite = true)
        phone.sync.onConnect()
        assertTrue(phone.status().let { it.isArriving && it.running })

        phone.account.tokenGate?.complete(Unit)
        phone.settle()
        assertFalse(phone.status().isArriving)
        phone.sync.sync()
        assertFalse(phone.status().isArriving)
    }

    @Test
    fun aPhoneWithNothingThatCanGoUp_isAskedNothing() = runBlocking {
        phone.events.insert(Event(title = "Gym", description = "", date = "Every Monday"))
        phone.sync.sync()
        phone.notes.insert(Note(header = "New", content = ""))
        phone.sync.sync()

        assertNull(phone.status().firstUpload)
        assertEquals(listOf("New"), server.inUse("note").map { it["title"] })
        assertEquals(setOf("Their project", "Gym", "New"), phone.listed())
    }

    @Test
    fun aPhoneWithOnlyItsTrash_isAskedNothing_andWhatComesBackFromThereSyncs() = runBlocking {
        phone.notes.insert(Note(header = "Old", content = ""))
        phone.notes.moveToTrash(listOf(phone.note("Old")))
        phone.sync.sync()
        assertNull(phone.status().firstUpload)

        phone.notes.restore(phone.notes.observeTrash().first().single())
        phone.sync.sync()
        assertEquals(listOf("Old"), server.inUse("note").map { it["title"] })
    }

    @Test
    fun whatAnOpenPageDoesToIt_beforeTheYes_goesAlong() = runBlocking {
        addNotes(3)
        val (zero, one, two) = (0..2).map { phone.note("Note $it") }
        phone.sync.sync()
        assertEquals(ItemCounts(notes = 3), offered())

        phone.notes.delete(zero)
        phone.notes.moveToTrash(listOf(one))
        phone.edit(two) { copy(content = "More") }
        assertEquals("At once", 1, offered()?.notes)
        assertEquals("Deleted, as anything else", listOf("Note 1"), phone.notes.observeTrash().first().map { it.header })
        phone.sync.sync()
        assertEquals(1, offered()?.notes)
        assertEquals(listOf(0, 0), sent())

        phone.upload()
        assertEquals("More", server.inUse("note").single()["content"])
    }

    @Test
    fun aTaskSavedInItsSheet_whileItIsAskedAbout_keepsItsProjectAndLabels() = runBlocking {
        val home = phone.tasks.insertProject(Project(uuid = "", name = "Home", color = null))
        val garden = phone.tasks.createLabel("Garden", home.uuid)
        phone.tasks.insert(Task(title = "Plant the tree", projectUuid = home.uuid, labelUuids = setOf(garden.uuid)))
        val open = phone.task("Plant the tree")
        phone.sync.sync()

        phone.edit(open) { copy(title = "Plant two trees") }
        phone.upload()

        val task = server.inUse("task").single()
        assertEquals("Plant two trees", task["title"])
        assertEquals(home.uuid to setOf(garden.uuid), task["projectId"] to task["labelIds"])
    }

    @Test
    fun whatAiMultiDeletedForGood_isAskedAboutToo() = runBlocking {
        // The phone was connected to this account before, and AI Multi has deleted the note since.
        phone.notes.insert(Note(header = "Groceries", content = "Milk"))
        val uuid = phone.uuid("notes", phone.note("Groceries").id)
        server.put("note", uuid, "title" to "Groceries", "content" to "Milk")
        server.purge("note", uuid)

        phone.sync.sync()
        assertEquals(ItemCounts(notes = 1), offered())
        assertEquals(listOf(0), sent())

        phone.upload()
        assertEquals("Milk", server.item("note", uuid)!!["content"])
        assertEquals("Milk", phone.note("Groceries").content)
        assertEquals(FirstUpload.Done(1), phone.status().firstUpload)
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

        assertEquals(FirstUpload.Done(6), phone.status().firstUpload)
        assertEquals(emptyMap<String, Int>(), phone.apart())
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

        phone.sync.onAddedTold()
        phone.settle()
        assertNull(phone.status().firstUpload)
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
        phone.notes.insert(Note(header = "New note", content = ""))
        phone.sync.sync()
        assertEquals(ItemCounts(notes = 1, inTrash = 3), offered())

        phone.upload()

        assertEquals(FirstUpload.Done(1), phone.status().firstUpload)
        assertEquals(deleted, deleted.mapValues { (id, _) -> server.item(id.first, id.second)?.deletedAt })
        assertEquals("Old note", server.item("note", deleted.keys.first().second)!!["title"])
        assertEquals(1, phone.notes.observeTrash().first().size)
        assertEquals(1, phone.events.observeTrash().first().size)

        phone.notes.restore(phone.notes.observeTrash().first().single())
        deleted.keys.filter { (kind, _) -> kind != "note" }.forEach { (kind, uuid) -> server.restore(kind, uuid) }
        phone.sync.sync()
        assertEquals(setOf("New note", "Old note"), server.inUse("note").map { it["title"] }.toSet())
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
        assertEquals(FirstUpload.Done(250), phone.status().firstUpload)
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
        assertEquals(FirstUpload.Done(1), phone.status().firstUpload)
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
        assertEquals(FirstUpload.Done(1), phone.status().firstUpload)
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
        assertEquals(FirstUpload.Started(ItemCounts(notes = 150), total = 250), nextRun.status.first().firstUpload)
        nextRun.onOpen()
        phone.settle()

        assertEquals(FirstUpload.Done(250), nextRun.status.first().firstUpload)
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
        assertEquals(FirstUpload.Done(150), phone.status().firstUpload)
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
        assertEquals(ItemCounts(notes = 1, tasks = 2, inTrash = 1), offered())

        phone.upload()

        assertEquals(FirstUpload.Done(1, refused = 3), phone.status().firstUpload)
        assertTrue("They are back in the lists", phone.listed().containsAll(setOf("A book", "Pay the bill in December")))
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
        assertEquals(FirstUpload.Done(1), phone.status().firstUpload)

        phone.edit(phone.event("Some day")) { copy(date = "2026-12-24") }
        assertEquals("It's like any new event now", FirstUpload.Done(1), phone.status().firstUpload)
        phone.sync.sync()
        assertEquals("2026-12-24", server.inUse("event").single()["date"])
    }

    // A new account.

    @Test
    fun aNewAccount_getsThePhonesWork_withoutAsking() = runBlocking {
        server.signInAs("person-new")
        phone.notes.insert(Note(header = "Groceries", content = "Milk"))
        phone.tasks.insert(Task(title = "Call Ana"))
        phone.events.insert(Event(title = "Gym", description = "", date = "Every Monday"))
        phone.notes.insert(Note(header = "Old", content = ""))
        phone.notes.moveToTrash(listOf(phone.note("Old")))

        phone.signIn()

        assertEquals(FirstUpload.Done(2), phone.status().firstUpload)
        assertEquals(listOf("Groceries"), server.inUse("note").map { it["title"] })
        assertEquals(listOf("Call Ana"), server.inUse("task").map { it["title"] })
        assertEquals(setOf("Groceries", "Call Ana", "Gym"), phone.listed())
        assertEquals("In the one sync", listOf(0, 3), sent())
        assertFalse(phone.status().isArriving)
    }

    @Test
    fun aNewAccount_whoseUploadStops_getsTheRestLater_andNothingTwice() = runBlocking {
        server.signInAs("person-new")
        addNotes(150)
        var answers = 0
        server.whileAnswering = { if (++answers == 3) server.losesNextAnswer = true }

        phone.signIn()
        assertEquals(SyncProblem.Unreachable, phone.problem())
        assertEquals("Not in their account yet, but in the lists", 150, phone.notes.getNotes().size)
        phone.restart()
        phone.sync.onOpen()
        phone.settle()

        assertEquals(FirstUpload.Done(150), phone.status().firstUpload)
        assertEquals(150, server.inUse("note").size)
        assertEquals(150, phone.notes.getNotes().size)
    }

    @Test
    fun anAccountThatHasOnlyATrash_isNotANewOne() = runBlocking {
        server.signInAs("person-2")
        server.put("note", "n1", "title" to "Theirs")
        server.trash("note", "n1")
        addNotes(1)
        phone.signIn()
        assertEquals(ItemCounts(notes = 1), offered())
        assertEquals(0, sent().sum())
    }

    // The connection.

    @Test
    fun anUploadThatStopped_isAskedAboutAgain_inAnotherAccount_whichGetsNothingBefore() = runBlocking {
        addNotes(150)
        phone.sync.sync()
        server.whileAnswering = { server.losesNextAnswer = sent().size == 3 }
        phone.upload()
        assertEquals(FirstUpload.Started(ItemCounts(notes = 50), total = 150), phone.status().firstUpload)

        server.whileAnswering = {}
        server.signInAs("person-2")
        server.put("project", "p2", "name" to "Their own")
        phone.sync.sync()

        assertNull(phone.problem())
        assertEquals("What the first account has isn't theirs", ItemCounts(notes = 50), offered())
        assertEquals(setOf("Their own"), phone.listed())
        assertTrue(server.inUse("note").isEmpty())

        phone.upload()
        assertEquals(FirstUpload.Done(50), phone.status().firstUpload)
        assertEquals(50, server.inUse("note").size)
        assertEquals(50, phone.notes.getNotes().size)
    }

    @Test
    fun theSameAccountAgain_goesOnWithoutAskingAgain() = runBlocking {
        addNotes(150)
        phone.sync.sync()
        server.whileAnswering = { server.losesNextAnswer = sent().size == 3 }
        phone.upload()
        phone.loseSignIn()
        assertNull("That isn't said to the next person who signs in", phone.problem())
        assertEquals(150, phone.notes.getNotes().size)

        phone.signIn()

        assertEquals(FirstUpload.Done(50), phone.status().firstUpload)
        assertEquals(150, server.inUse("note").size)
        assertEquals(150, phone.notes.getNotes().size)

        phone.loseSignIn()
        assertNull(phone.status().firstUpload)
    }

    @Test
    fun whatIsMadeWhileSignedOut_isAskedAbout_andWhatChangedGoesOn() = runBlocking {
        server.put("note", "n1", "title" to "Groceries", "content" to "Milk")
        phone.sync.sync()
        phone.loseSignIn()
        phone.edit(phone.note("Groceries")) { copy(content = "Milk and eggs") }
        phone.notes.insert(Note(header = "New", content = ""))

        phone.signIn()

        assertEquals("Milk and eggs", server.item("note", "n1")!!["content"])
        assertEquals(ItemCounts(notes = 1), offered())
        assertEquals(setOf("Their project", "Groceries"), phone.listed())
        assertEquals(1, server.inUse("note").size)
    }

    @Test
    fun whatAnOlderVersionStillAskedAbout_isAskedAboutAfterTheUpdate() = runBlocking {
        phone.sync.sync()
        // Until #908, it waited for the answer in the lists, and the question was on the AI Multi page.
        addNotes(2)
        phone.notes.getNotes().forEach { phone.db.syncDao().saveItem(SyncItemEntity("note", phone.uuid("notes", it.id), waiting = WAITING)) }

        phone.sync.sync()

        assertEquals(ItemCounts(notes = 2), offered())
        assertEquals(setOf("Their project"), phone.listed())
        assertEquals(0, sent().sum())
        phone.upload()
        assertEquals(FirstUpload.Done(2), phone.status().firstUpload)
        assertEquals(2, server.inUse("note").size)
    }

    @Test
    fun aConnectionThatMayOnlyLook_isAskedNothing_untilItMayChangeThings() = runBlocking {
        phone.account.status.value = AccountStatus.Connected(canWrite = false)
        addNotes(1)
        phone.sync.sync()
        assertNull(phone.status().firstUpload)
        assertEquals("It can't go anywhere, so it stays in the lists", setOf("Their project", "Note 0"), phone.listed())
        assertEquals(0, sent().sum())

        phone.loseSignIn()
        phone.signIn()
        assertEquals(ItemCounts(notes = 1), offered())
        phone.upload()
        assertEquals(1, server.inUse("note").size)
    }
}

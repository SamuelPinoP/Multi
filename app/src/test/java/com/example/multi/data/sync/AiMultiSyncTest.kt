package com.example.multi.data.sync

import com.example.multi.Event
import com.example.multi.Note
import com.example.multi.Project
import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.TaskStatus
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.AuthProblem
import com.example.multi.data.attachments.NewRecording
import com.example.multi.data.newUuid
import com.example.multi.testutil.FakeSyncServer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalTime
import kotlin.system.measureTimeMillis

/** The phone's database and repositories, kept the same as AI Multi's side by the real sync over real HTTP. */
@RunWith(RobolectricTestRunner::class)
class AiMultiSyncTest {

    private val server = FakeSyncServer()
    private val phones = SyncedPhones(server)
    private val phone = phones.add()

    @After
    fun tearDown() = phones.close()

    private fun changesIn(sync: JSONObject) = sync.getJSONArray("changes").length()

    /** What the last request sent: each item's kind and fields. */
    private fun lastSent(): List<Pair<String, Set<String>>> {
        val changes = server.syncs.last().getJSONArray("changes")
        return (0 until changes.length()).map { changes.getJSONObject(it) }
            .map { it.getString("kind") to it.getJSONObject("fields").keys().asSequence().toSet() }
    }

    // What moves, and how much.

    @Test
    fun theFirstSync_bringsWhatAiMultiHas_andSendsNothingThatWasOnThePhone() = runBlocking {
        phone.notes.insert(Note(header = "From before", content = "Only on this phone"))
        server.put("project", "p1", "name" to "Home", "color" to "#0f9488", "description" to "The house", "priority" to "HIGH")
        server.put("label", "l1", "name" to "Bills", "color" to "#2563eb")
        server.put("label", "l2", "name" to "Garden", "projectId" to "p1")
        server.put(
            "task", "t1", "title" to "Pay the electricity bill", "description" to "Before the 10th", "status" to "IN_PROGRESS",
            "priority" to "URGENT", "dueDate" to "2026-12-10", "labelIds" to setOf("l1"),
        )
        server.put(
            "task", "t2", "title" to "Plant the tree", "status" to "DONE", "completedAt" to "2026-12-05T10:00:00.000Z",
            "projectId" to "p1", "labelIds" to setOf("l2"),
        )
        server.put("note", "n1", "title" to "Groceries", "content" to "milk. eggs")
        server.put("event", "e1", "title" to "Dentist", "location" to "1 Main Street", "date" to "2026-12-20", "startTime" to "09:30")

        phone.sync.sync()

        assertNull(phone.problem())
        val bill = phone.task("Pay the electricity bill")
        assertEquals("Before the 10th" to LocalDate.of(2026, 12, 10), bill.description to bill.dueDate)
        assertEquals(TaskStatus.IN_PROGRESS to TaskPriority.URGENT, bill.status to bill.priority)
        assertEquals(setOf("l1"), bill.labelUuids)
        val tree = phone.task("Plant the tree")
        assertEquals("p1" to setOf("l2"), tree.projectUuid to tree.labelUuids)
        assertEquals(1_796_464_800_000L, tree.completedAt)
        assertEquals("#0f9488", phone.project("Home").color)
        assertEquals("p1", phone.label("Garden").projectUuid)
        assertEquals("milk. eggs", phone.note("Groceries").content)
        val dentist = phone.event("Dentist")
        assertEquals("2026-12-20" to "1 Main Street", dentist.date to dentist.address)
        assertEquals(LocalTime.of(9, 30), dentist.startTime)
        assertFalse(dentist.notificationEnabled)

        assertEquals("Only one note is on AI Multi", listOf("n1"), server.inUse("note").map { it.id })
        assertEquals("The other one waits", FirstUpload.Offered(ItemCounts(notes = 1)), phone.status().firstUpload)
        assertEquals(1, server.syncs.size)
    }

    @Test
    fun whatIsMadeOnThePhone_isSentWhole_andLaterOnlyWhatChanged() = runBlocking {
        phone.sync.sync()
        val home = phone.tasks.insertProject(Project(uuid = "", name = "Home", color = "#0f9488"))
        val garden = phone.tasks.createLabel("Garden", home.uuid)
        val id = phone.tasks.insert(
            Task(title = "Plant the tree", projectUuid = home.uuid, labelUuids = setOf(garden.uuid), dueDate = LocalDate.of(2026, 12, 21))
        )
        val noteId = phone.notes.insert(Note(header = "Groceries", content = "Milk. Eggs.", created = 1_790_000_000_000L))
        val eventId = phone.events.insert(Event(title = "Dentist", description = "", date = "2026-12-20", address = "1 Main Street"))

        phone.sync.sync()

        assertEquals(2, server.syncs.size)
        val tree = server.item("task", phone.uuid("tasks", id))!!
        assertEquals("Plant the tree" to "2026-12-21", tree["title"] to tree["dueDate"])
        assertEquals(home.uuid to setOf(garden.uuid), tree["projectId"] to tree["labelIds"])
        val groceries = server.item("note", phone.uuid("notes", noteId))!!
        assertEquals("Groceries" to "Milk. Eggs.", groceries["title"] to groceries["content"])
        assertEquals("2026-09-21T14:13:20Z", groceries["createdAt"])
        val dentist = server.item("event", phone.uuid("events", eventId))!!
        assertEquals("2026-12-20" to "1 Main Street", dentist["date"] to dentist["location"])

        phone.edit(phone.task("Plant the tree")) { copy(title = "Plant the apple tree") }
        phone.edit(phone.note("Groceries")) { copy(content = "Milk. Eggs. Bread.") }
        phone.sync.sync()

        assertEquals(listOf("task" to setOf("title"), "note" to setOf("content")), lastSent())
        assertEquals("Plant the apple tree", server.item("task", phone.uuid("tasks", id))!!["title"])
        assertEquals("Milk. Eggs. Bread.", server.item("note", phone.uuid("notes", noteId))!!["content"])
    }

    /** Before a question to the assistant (#766), which reads what AI Multi has. */
    @Test
    fun onlyWhatChangedOnThePhone_isWorthARequestBeforeAQuestion() = runBlocking {
        phone.sync.sync()
        assertNull(phone.sync.sendChanges())
        assertEquals("There was nothing to send", 1, server.syncs.size)

        phone.tasks.insert(Task(title = "Call Mom"))
        assertNull(phone.sync.sendChanges())
        assertEquals(2 to 1, server.syncs.size to changesIn(server.syncs.last()))

        phone.tasks.insert(Task(title = "Buy milk"))
        server.isOn = false
        assertEquals(SyncProblem.Unavailable, phone.sync.sendChanges())
        assertEquals(SyncProblem.Unavailable, phone.problem())
    }

    @Test
    fun aSyncWithNothingNew_isOneRequest_withNothingInIt() = runBlocking {
        server.put("note", "n1", "title" to "Groceries", "content" to "milk")
        phone.sync.sync()
        // Opening a note saves it, with its sentences starting with a capital.
        val groceries = phone.note("Groceries")
        phone.notes.markOpened(groceries.id, phone.now())
        phone.edit(groceries) { copy(content = "Milk", cursor = 2) }

        phone.sync.sync()

        assertEquals(2, server.syncs.size)
        assertEquals(0, changesIn(server.syncs.last()))
        assertEquals("milk", server.item("note", "n1")!!["content"])
        assertEquals("Milk", phone.note("Groceries").content)
    }

    /** Before #1004, opening a note also put capitals in its links, which AI Multi never heard of. */
    @Test
    fun aLinkFromTheWeb_staysWholeThere_whenItsNoteWasOpenedBefore1004_andChangesNow() = runBlocking {
        server.put("note", "n1", "title" to "Paths", "content" to "see https://docs.python.org/3/library/os.path.html")
        phone.sync.sync()
        phone.edit(phone.note("Paths")) { copy(content = "See https://docs.Python.Org/3/library/os.Path.Html") }

        phone.edit(phone.note("Paths")) { copy(header = "Paths in Python") }
        phone.sync.sync()

        assertEquals(listOf("note" to setOf("title")), lastSent())
        assertEquals("see https://docs.python.org/3/library/os.path.html", server.item("note", "n1")!!["content"])
    }

    @Test
    fun aLinkThatIsPutRightOnOneSide_isRightOnTheOther() = runBlocking {
        server.put("note", "n1", "title" to "Map", "content" to "See https://example.Com/map.Html")
        phone.sync.sync()

        phone.edit(phone.note("Map")) { copy(content = "See https://example.com/map.Html") }
        phone.sync.sync()
        assertEquals("See https://example.com/map.Html", server.item("note", "n1")!!["content"])

        server.put("note", "n1", "content" to "See https://example.com/map.html")
        phone.sync.sync()
        assertEquals("See https://example.com/map.html", phone.note("Map").content)
    }

    @Test
    fun whatChangesOnAiMulti_arrives_andWhatOnlyThePhoneKnowsStays() = runBlocking {
        server.put("note", "n1", "title" to "Groceries", "content" to "Milk")
        server.put("event", "e1", "title" to "Dentist", "date" to "2026-12-20")
        phone.sync.sync()
        val groceries = phone.note("Groceries")
        phone.edit(groceries) { copy(scroll = 40, cursor = 3, attachmentUri = "content://docs/7") }
        val dentist = phone.event("Dentist")

        server.put("note", "n1", "content" to "Milk. Eggs.")
        server.put("event", "e1", "title" to "Dentist, Dr. Lee")
        phone.sync.sync()

        val updated = phone.note("Groceries")
        assertEquals(groceries.id, updated.id)
        assertEquals("Milk. Eggs.", updated.content)
        assertEquals(Triple(40, 3, "content://docs/7"), Triple(updated.scroll, updated.cursor, updated.attachmentUri))
        assertTrue("It is among the last notes the person had open", updated.lastOpened > groceries.lastOpened)
        assertEquals(dentist.id, phone.event("Dentist, Dr. Lee").id)
        assertEquals(0, changesIn(server.syncs.last()))
    }

    @Test
    fun whatTwoPhonesMake_reachesBoth() = runBlocking {
        val other = phones.add()
        phone.sync.sync()
        other.sync.sync()
        phone.notes.insert(Note(header = "From one", content = "1"))
        other.tasks.insert(Task(title = "From the other"))

        phone.sync.sync()
        other.sync.sync()
        phone.sync.sync()

        assertEquals("1", other.note("From one").content)
        assertNotNull(phone.task("From the other"))
    }

    @Test
    fun manyChanges_goInSeveralRequests_andComeInSeveralPages() = runBlocking {
        phone.sync.sync()
        repeat(250) { phone.notes.insert(Note(header = "Note $it", content = "")) }

        phone.sync.sync()

        assertEquals(listOf(0, 100, 100, 50), server.syncs.map(::changesIn))
        assertEquals(250, server.inUse("note").size)

        val other = phones.add()
        server.pageSize = 60
        server.requests.clear()
        other.sync.sync()
        assertEquals(5, server.syncs.size)
        assertEquals(250, other.notes.getNotes().map { it.header }.distinct().size)
    }

    @Test
    fun aLongNote_goesInARequestOfItsOwn() = runBlocking {
        phone.sync.sync()
        val long = "A".repeat(900_000)
        repeat(3) { phone.notes.insert(Note(header = "Long $it", content = long)) }

        phone.sync.sync()

        assertEquals(listOf(0, 1, 1, 1), server.syncs.map(::changesIn))
        assertEquals(3, server.inUse("note").count { it["content"] == long })
    }

    // Deletes.

    @Test
    fun deletesOnThePhone_reachAiMulti_andTombstonesGo() = runBlocking {
        phone.sync.sync()
        phone.notes.insert(Note(header = "Groceries", content = "Milk"))
        phone.notes.insert(Note(header = "Ideas", content = "A boat"))
        val label = phone.tasks.createLabel("Bills", null)
        phone.tasks.insert(Task(title = "Pay the bill", labelUuids = setOf(label.uuid)))
        phone.sync.sync()
        val groceries = phone.uuid("notes", phone.note("Groceries").id)
        val ideas = phone.uuid("notes", phone.note("Ideas").id)

        phone.notes.moveToTrash(listOf(phone.note("Groceries")))
        phone.notes.delete(phone.note("Ideas"))
        phone.tasks.deleteLabel(label.uuid)
        phone.sync.sync()

        assertNotNull(server.item("note", groceries)!!.deletedAt)
        assertNotNull(server.item("note", ideas)!!.deletedAt)
        assertNull("AI Multi has no trash for labels", server.item("label", label.uuid))
        assertEquals(emptySet<String>(), server.inUse("task").single()["labelIds"])
        assertEquals("Ideas' row is gone, and Groceries is in the trash", 1, phone.count("notes"))
        assertEquals(0, phone.count("labels"))

        // Taken out of the trash, and then deleted for good.
        phone.notes.restore(phone.notes.observeTrash().first().single())
        phone.sync.sync()
        assertTrue(server.item("note", groceries)!!.isInUse)
        phone.notes.moveToTrash(listOf(phone.note("Groceries")))
        phone.sync.sync()
        phone.notes.emptyTrash()
        phone.sync.sync()
        assertEquals("AI Multi knew already", 0, changesIn(server.syncs.last()))
        assertEquals(0, phone.count("notes"))
        assertEquals("Only the task is left", 1, phone.count("sync_items"))
    }

    @Test
    fun deletesOnAiMulti_goToThePhonesTrash_andComeBackFromIt() = runBlocking {
        server.put("note", "n1", "title" to "Groceries", "content" to "Milk")
        server.put("task", "t1", "title" to "Pay the bill")
        server.put("event", "e1", "title" to "Dentist")
        phone.sync.sync()

        server.trash("note", "n1")
        server.trash("task", "t1")
        server.trash("event", "e1")
        phone.sync.sync()

        assertEquals("Groceries", phone.notes.observeTrash().first().single().header)
        assertEquals("Dentist", phone.events.observeTrash().first().single().title)
        assertTrue(phone.tasks.observeTasks().first().isEmpty())
        assertEquals(0, phone.notes.getNotes().size + phone.events.getEvents().size)

        server.restore("note", "n1")
        server.restore("task", "t1")
        phone.sync.sync()
        assertEquals("Milk", phone.note("Groceries").content)
        assertNotNull(phone.task("Pay the bill"))
    }

    @Test
    fun whatAiMultiDeletesForGood_goesToThePhonesTrash_whereItCanStillComeBack() = runBlocking {
        server.put("note", "n1", "title" to "Groceries", "content" to "Milk")
        server.put("note", "n2", "title" to "Ideas", "content" to "A boat")
        phone.sync.sync()

        server.purge("note", "n1")
        server.purge("note", "n2")
        phone.sync.sync()
        assertEquals(setOf("Groceries", "Ideas"), phone.notes.observeTrash().first().map { it.header }.toSet())

        phone.notes.restore(phone.notes.observeTrash().first().single { it.header == "Ideas" })
        phone.sync.sync()
        assertEquals("It went back as a new note", "A boat", server.item("note", "n2")!!["content"])
        assertNull(server.item("note", "n1"))
    }

    @Test
    fun aDeletedLabelAndProject_goOffTheirTasks_withoutAChangeToSend() = runBlocking {
        server.put("project", "p1", "name" to "Home")
        server.put("label", "l1", "name" to "Garden", "projectId" to "p1")
        server.put("label", "l2", "name" to "Bills")
        server.put("task", "t1", "title" to "Plant the tree", "projectId" to "p1", "labelIds" to setOf("l1"))
        server.put("task", "t2", "title" to "Pay the bill", "labelIds" to setOf("l2"))
        phone.sync.sync()

        server.purge("project", "p1")
        server.purge("label", "l2")
        server.put("project", "p2", "name" to "Allotment")
        server.put("task", "t1", "projectId" to "p2")
        phone.sync.sync()

        assertEquals(listOf("Allotment"), phone.tasks.observeProjects().first().map { it.name })
        assertTrue(phone.tasks.observeLabels().first().isEmpty())
        assertEquals("p2" to emptySet<String>(), phone.task("Plant the tree").let { it.projectUuid to it.labelUuids })
        assertEquals(emptySet<String>(), phone.task("Pay the bill").labelUuids)
        phone.sync.sync()
        assertEquals(0, server.syncs.sumOf(::changesIn))
    }

    @Test
    fun aTaskMovedToAProjectThatTurnsOutToBeDeleted_isInNoProject_onBothSides() = runBlocking {
        server.put("project", "p1", "name" to "Home")
        server.put("project", "p2", "name" to "Allotment")
        server.put("task", "t1", "title" to "Plant the tree", "projectId" to "p1")
        phone.sync.sync()
        server.purge("project", "p2")
        server.whileAnswering = {
            server.whileAnswering = {}
            runBlocking { phone.edit(phone.task("Plant the tree")) { copy(projectUuid = "p2") } }
        }

        phone.sync.sync()

        assertNull(phone.task("Plant the tree").projectUuid)
        assertNull("AI Multi had it in Home", server.item("task", "t1")!!["projectId"])
    }

    @Test
    fun aLabelMadeInAProjectThatAiMultiHasForgotten_goesWithIt() = runBlocking {
        server.put("project", "p1", "name" to "Home")
        phone.sync.sync()
        val garden = phone.tasks.createLabel("Garden", "p1")
        phone.tasks.insert(Task(title = "Plant the tree", projectUuid = "p1", labelUuids = setOf(garden.uuid)))
        server.purge("project", "p1")
        server.forgetOldChanges()

        phone.sync.sync()

        assertTrue("AI Multi doesn't take it", server.inUse("label").isEmpty())
        assertTrue(phone.tasks.observeLabels().first().isEmpty())
        assertEquals(null to emptySet<String>(), phone.task("Plant the tree").let { it.projectUuid to it.labelUuids })
        assertTrue(phone.status().refused.isEmpty())
        phone.sync.sync()
        assertEquals(null to emptySet<String>(), server.inUse("task").single().let { it["projectId"] to it["labelIds"] })
        assertNull(phone.problem())
    }

    @Test
    fun whatIsDeletedBeforeAiMultiHasIt_isNeverSent() = runBlocking {
        phone.sync.sync()
        val id = phone.notes.insert(Note(header = "Typo", content = "x"))
        phone.notes.moveToTrash(listOf(phone.note("Typo")))
        phone.notes.insert(Note(header = "Gone", content = "y"))
        phone.notes.delete(phone.note("Gone"))

        phone.sync.sync()
        assertEquals(0, server.syncs.sumOf(::changesIn))
        assertEquals("Only the one in the trash is left", 1, phone.count("notes"))

        phone.notes.restore(phone.notes.observeTrash().first().single())
        phone.sync.sync()
        assertTrue(server.item("note", phone.uuid("notes", id))!!.isInUse)
    }

    // Both sides change the same thing. SyncMergeTest has every case; these show that both sides end up the same.

    @Test
    fun bothSidesChangeDifferentThings_andKeepBoth() = runBlocking {
        server.put("task", "t1", "title" to "Pay the bill")
        phone.sync.sync()

        phone.edit(phone.task("Pay the bill")) { copy(dueDate = LocalDate.of(2026, 12, 21)) }
        server.put("task", "t1", "title" to "Pay the electricity bill")
        phone.sync.sync()

        assertEquals(LocalDate.of(2026, 12, 21), phone.task("Pay the electricity bill").dueDate)
        val task = server.item("task", "t1")!!
        assertEquals("Pay the electricity bill" to "2026-12-21", task["title"] to task["dueDate"])
    }

    @Test
    fun bothSidesWriteTheSameNote_theLaterTextStays_andTheOtherIsANoteOfItsOwnOnBothSides() = runBlocking {
        for (phoneIsLater in listOf(true, false)) {
            val id = "n$phoneIsLater"
            val title = "List $phoneIsLater"
            server.put("note", id, "title" to title, "content" to "Milk.")
            phone.sync.sync()

            suspend fun onPhone() = phone.edit(phone.note(title)) { copy(content = "Milk. From the phone.") }
            if (!phoneIsLater) onPhone()
            phones.later(60_000)
            server.put("note", id, "content" to "Milk. From AI Multi.")
            phones.later(60_000)
            if (phoneIsLater) onPhone()
            phone.sync.sync()

            val (kept, lost) = listOf("Milk. From the phone.", "Milk. From AI Multi.").let { if (phoneIsLater) it else it.reversed() }
            assertEquals(kept, phone.note(title).content)
            assertEquals(kept, server.item("note", id)!!["content"])
            assertEquals(lost, phone.note("$title (conflict copy)").content)
            assertEquals(lost, server.inUse("note").single { it["title"] == "$title (conflict copy)" }["content"])
            assertEquals("The copy is right under the note", listOf(title, "$title (conflict copy)"), phone.notes.getNotes().take(2).map { it.header })
        }
    }

    @Test
    fun openingANote_orSettingAReminder_doesntMakeAnOlderChangeLater() = runBlocking {
        server.put("note", "n1", "title" to "List", "content" to "Milk.")
        server.put("event", "e1", "title" to "Dentist", "date" to "2026-12-20")
        phone.sync.sync()
        phone.edit(phone.note("List")) { copy(content = "From the phone.") }
        phone.edit(phone.event("Dentist")) { copy(title = "From the phone") }
        phones.later(60_000)
        server.put("note", "n1", "content" to "From AI Multi.")
        server.put("event", "e1", "title" to "From AI Multi")
        phones.later(60_000)

        // What the editor saves when the person opens the note, and the events page when they set a reminder.
        phone.notes.markOpened(phone.note("List").id, time = 5)
        phone.edit(phone.note("List")) { copy(cursor = 3, scroll = 20) }
        phone.edit(phone.event("From the phone")) { copy(notificationHour = 9, notificationMinute = 0, notificationEnabled = true) }
        phone.sync.sync()

        assertEquals("From AI Multi.", phone.note("List").content)
        assertEquals("From the phone.", phone.note("List (conflict copy)").content)
        assertEquals(9, phone.event("From AI Multi").notificationHour)
    }

    @Test
    fun aPhoneWithAWrongClock_stillTellsWhichChangeWasLater() = runBlocking {
        val anHour = 3_600_000L
        val ahead = phones.add(clockError = anHour)
        val behind = phones.add(clockError = -anHour)
        server.put("task", "t1", "title" to "Pay the bill")
        server.put("task", "t2", "title" to "Plant the tree")
        ahead.sync.sync()
        behind.sync.sync()

        ahead.edit(ahead.task("Pay the bill")) { copy(title = "Earlier") }
        phones.later(60_000)
        server.put("task", "t1", "title" to "Later")
        server.put("task", "t2", "title" to "Earlier")
        phones.later(60_000)
        behind.edit(behind.task("Plant the tree")) { copy(title = "Later") }
        ahead.sync.sync()
        behind.sync.sync()

        assertEquals("Later" to "Later", server.item("task", "t1")!!["title"] to server.item("task", "t2")!!["title"])
    }

    @Test
    fun anItemDeletedOnOneSide_andChangedOnTheOther_comesBack() = runBlocking {
        server.put("note", "n1", "title" to "Groceries", "content" to "Milk")
        server.put("note", "n2", "title" to "Ideas", "content" to "A boat")
        server.put("note", "n3", "title" to "Recipe", "content" to "Flour")
        phone.sync.sync()

        phone.edit(phone.note("Groceries")) { copy(content = "Milk. Eggs.") }
        server.trash("note", "n1")
        phone.notes.delete(phone.note("Ideas"))
        server.put("note", "n2", "content" to "A boat. A kite.")
        phone.edit(phone.note("Recipe")) { copy(content = "Flour. Butter.") }
        server.purge("note", "n3")
        phone.sync.sync()

        assertEquals("Milk. Eggs." to true, server.item("note", "n1")!!.let { it["content"] to it.isInUse })
        assertEquals("A boat. A kite.", phone.note("Ideas").content)
        assertTrue(server.item("note", "n2")!!.isInUse)
        assertEquals("Flour. Butter.", server.item("note", "n3")!!["content"])
        assertEquals(3, phone.notes.getNotes().size)
    }

    @Test
    fun theSameLabelOnBothSides_becomesAiMultisOne_onItsTasksToo() = runBlocking {
        phone.sync.sync()
        val mine = phone.tasks.createLabel("Bills", null)
        phone.tasks.insert(Task(title = "Pay the bill", labelUuids = setOf(mine.uuid)))
        server.put("label", "l1", "name" to "bills", "color" to "#e11d48")

        phone.sync.sync()

        val label = phone.tasks.observeLabels().first().single()
        assertEquals("l1" to "bills", label.uuid to label.name)
        assertEquals(setOf("l1"), phone.task("Pay the bill").labelUuids)
        assertEquals(setOf("l1"), server.inUse("task").single()["labelIds"])
        assertEquals(listOf("l1"), server.inUse("label").map { it.id })
    }

    @Test
    fun aLabelWhoseNameWasTaken_andThatHasAnotherNow_goesWithThatOne() = runBlocking {
        phone.sync.sync()
        server.put("label", "l1", "name" to "Bills")
        val bills = phone.tasks.createLabel("bills", null)
        server.losesNextAnswer = true
        phone.sync.sync()
        phone.tasks.renameLabel(bills.uuid, "Taxes")

        phone.sync.sync()

        assertEquals(setOf("Bills", "Taxes"), server.inUse("label").map { it["name"] }.toSet())
        assertEquals(setOf("Bills", "Taxes"), phone.tasks.observeLabels().first().map { it.name }.toSet())
        phone.sync.sync()
        assertEquals(0, changesIn(server.syncs.last()))
    }

    @Test
    fun aLabelRenamedToANameAiMultiHasAlready_keepsItsName() = runBlocking {
        server.put("label", "l1", "name" to "Bills")
        phone.sync.sync()
        server.put("label", "l2", "name" to "Money")
        phone.tasks.renameLabel("l1", "Money")

        phone.sync.sync()

        assertEquals(listOf("Bills", "Money"), phone.tasks.observeLabels().first().map { it.name })
        assertEquals("Bills", server.item("label", "l1")!!["name"])
        phone.sync.sync()
        assertEquals(0, changesIn(server.syncs.last()))
    }

    @Test
    fun labelsAddedOnBothSides_areAllKept_unlessTheTaskMovedToAnotherProject() = runBlocking {
        server.put("project", "p1", "name" to "Home")
        server.put("label", "l1", "name" to "Bills")
        server.put("label", "l2", "name" to "Urgent")
        server.put("label", "l3", "name" to "Garden", "projectId" to "p1")
        server.put("task", "t1", "title" to "Pay the bill")
        server.put("task", "t2", "title" to "Plant the tree")
        phone.sync.sync()

        phone.edit(phone.task("Pay the bill")) { copy(labelUuids = setOf("l1")) }
        server.put("task", "t1", "labelIds" to setOf("l2"))
        phone.edit(phone.task("Plant the tree")) { copy(projectUuid = "p1", labelUuids = setOf("l3")) }
        server.put("task", "t2", "labelIds" to setOf("l2"))
        phone.sync.sync()

        assertEquals(setOf("l1", "l2"), phone.task("Pay the bill").labelUuids)
        assertEquals(setOf("l1", "l2"), server.item("task", "t1")!!["labelIds"])
        assertEquals(setOf("l3"), phone.task("Plant the tree").labelUuids)
        assertEquals("p1" to setOf("l3"), server.item("task", "t2")!!.let { it["projectId"] to it["labelIds"] })
    }

    // Interruptions.

    @Test
    fun aSyncWithoutAnAnswer_losesNothing_andMakesNothingTwice() = runBlocking {
        server.put("note", "n1", "title" to "Groceries", "content" to "Milk.")
        phone.sync.sync()
        phone.edit(phone.note("Groceries")) { copy(content = "Milk. Eggs.") }
        phone.notes.insert(Note(header = "Ideas", content = "A boat."))

        server.losesNextAnswer = true
        phone.sync.sync()
        assertEquals(SyncProblem.Unreachable, phone.problem())

        // The person writes on, then the app is closed and opened again.
        phone.edit(phone.note("Groceries")) { copy(content = "Milk. Eggs. Bread.") }
        phone.edit(phone.note("Ideas")) { copy(content = "A boat. A kite.") }
        phone.newSync().sync()

        assertEquals("Milk. Eggs. Bread.", server.item("note", "n1")!!["content"])
        assertEquals(listOf("A boat. A kite."), server.inUse("note").filter { it.id != "n1" }.map { it["content"] })
        assertEquals("No conflict copies", 2, phone.notes.getNotes().size)
    }

    @Test
    fun aSyncThatStopsBetweenPages_goesOnFromTheLastOne() = runBlocking {
        server.pageSize = 2
        repeat(6) { server.put("note", "n$it", "title" to "Note $it") }
        var answers = 0
        server.whileAnswering = { if (++answers == 2) server.losesNextAnswer = true }

        phone.sync.sync()
        assertEquals(2, phone.count("notes"))
        assertEquals(SyncProblem.Unreachable, phone.problem())

        phone.newSync().sync()
        assertEquals(6, phone.count("notes"))
        assertEquals(
            "Only the lost page came again",
            listOf(null, "2", "2", "4"),
            server.syncs.map { if (it.isNull("cursor")) null else it.getString("cursor").substringBefore("@") },
        )
    }

    @Test
    fun whatThePersonWritesDuringASync_isSentInTheSameSync() = runBlocking {
        server.put("note", "n1", "title" to "Groceries", "content" to "Milk.")
        phone.sync.sync()
        phone.edit(phone.note("Groceries")) { copy(content = "Milk. Eggs.") }
        var typed = false
        server.whileAnswering = {
            if (!typed) runBlocking { phone.edit(phone.note("Groceries")) { copy(content = "Milk. Eggs. Bread.") } }
            typed = true
        }

        phone.sync.sync()

        assertEquals("Milk. Eggs. Bread.", phone.note("Groceries").content)
        assertEquals("Milk. Eggs. Bread.", server.item("note", "n1")!!["content"])
        assertEquals(1, phone.notes.getNotes().size)
    }

    @Test
    fun aPersonWhoKeepsWriting_doesntKeepTheSyncGoing() = runBlocking {
        server.put("note", "n1", "title" to "Groceries", "content" to "Milk.")
        phone.sync.sync()
        var words = 0
        server.requests.clear()
        server.whileAnswering = { runBlocking { phone.edit(phone.note("Groceries")) { copy(content = "Milk. ${++words}") } } }

        phone.sync.sync()

        assertEquals(4, server.syncs.size)
        assertNull(phone.problem())
        server.whileAnswering = {}
        phone.sync.sync()
        assertEquals("Milk. $words", server.item("note", "n1")!!["content"])
    }

    @Test
    fun problems_areSaid_andTheNextSyncClearsThem() = runBlocking {
        val path = "/api/mobile/sync"
        for ((status, problem) in listOf(
            404 to SyncProblem.Unavailable, 429 to SyncProblem.Busy, 503 to SyncProblem.Unreachable, 500 to SyncProblem.Failed,
        )) {
            server.broken[path] = status to "<html>No</html>"
            phone.sync.sync()
            assertEquals("$status", problem, phone.problem())
        }
        server.broken[path] = 200 to "<html>A login page</html>"
        phone.sync.sync()
        assertEquals(SyncProblem.Failed, phone.problem())
        assertNull(phone.status().syncedAt)

        server.broken.clear()
        phone.account.problem = AuthProblem.Unreachable
        phone.sync.sync()
        assertEquals(SyncProblem.Unreachable, phone.problem())
        phone.account.problem = null

        phone.sync.sync()
        assertNull(phone.problem())
        assertNotNull(phone.status().syncedAt)
    }

    @Test
    fun aCursorThatNeverMoves_endsTheSync() = runBlocking {
        server.broken["/api/mobile/sync"] =
            200 to """{"account":"person-1","time":"2026-12-13T10:00:00.000Z","results":[],"items":[],"cursor":"c1","more":true}"""

        phone.sync.sync()

        assertEquals(SyncProblem.Failed, phone.problem())
        assertEquals(2, server.syncs.size)
    }

    // The connection.

    @Test
    fun aTokenThatStopsWorking_isRenewedOnce() = runBlocking {
        server.token = "new token"
        phone.account.nextAccessToken = "new token"
        phone.sync.sync()
        assertNull(phone.problem())
        assertEquals(2, server.syncs.size)

        server.token = "nobody has this one"
        phone.account.nextAccessToken = "another"
        phone.sync.sync()
        assertEquals(SyncProblem.Unauthorized, phone.problem())
        assertEquals(4, server.syncs.size)

        phone.account.nextAccessToken = null // AI Multi ended the connection.
        phone.sync.sync()
        assertNull("The account says so", phone.problem())
        assertEquals(5, server.syncs.size)
    }

    @Test
    fun aPhoneThatIsntConnected_asksNothing() = runBlocking {
        phone.account.status.value = AccountStatus.SignedOut
        phone.notes.insert(Note(header = "Groceries", content = "Milk"))

        phone.sync.sync()

        assertEquals(0, server.requests.size)
        assertEquals(SyncStatus(), phone.status())
        assertFalse("Firebase doesn't get to know the phone either", "register" in phone.firebase.asked)
    }

    @Test
    fun aConnectionThatMayOnlyLook_fetches_andSendsNothing() = runBlocking {
        server.put("note", "n1", "title" to "Groceries", "content" to "Milk")
        phone.account.status.value = AccountStatus.Connected(canWrite = false)
        phone.sync.sync()
        phone.edit(phone.note("Groceries")) { copy(header = "Shopping") }
        server.put("note", "n1", "content" to "Milk. Eggs.")

        phone.sync.sync()

        assertEquals("Milk. Eggs.", phone.note("Shopping").content)
        assertEquals(0, server.syncs.sumOf(::changesIn))
        assertNull(phone.problem())
    }

    @Test
    fun anotherAccount_getsNothingOfWhatSyncedWithTheFirst() = runBlocking {
        server.put("note", "n1", "title" to "Groceries", "content" to "Milk")
        phone.sync.sync()
        phone.notes.insert(Note(header = "Ideas", content = "A boat"))
        phone.sync.sync()

        server.signInAs("person-2")
        server.put("note", "n9", "title" to "Theirs", "content" to "Hello")
        phone.sync.sync()

        assertNull(phone.problem())
        assertEquals(listOf("Theirs"), phone.notes.getNotes().map { it.header })
        assertEquals(listOf("Theirs"), server.inUse("note").map { it["title"] })
        assertNull(phone.status().firstUpload)
        assertEquals(mapOf("Groceries" to OF_ANOTHER_ACCOUNT, "Ideas" to OF_ANOTHER_ACCOUNT), phone.apart())

        phone.notes.insert(Note(header = "New", content = "!"))
        phone.sync.sync()
        assertEquals(listOf("Theirs", "New"), server.inUse("note").map { it["title"] })
    }

    /** The top bar's picture has the color of that account (#895). */
    @Test
    fun theAccountsId_isKnownFromTheFirstSyncOn_andIsTheLastOnesToSync() = runBlocking {
        assertNull(phone.sync.accountId.first())
        phone.sync.sync()
        assertEquals("person-1", phone.sync.accountId.first())
        assertEquals("In the next run of the app", "person-1", phone.newSync().accountId.first())

        server.signInAs("person-2")
        phone.sync.sync()
        assertEquals("person-2", phone.sync.accountId.first())
    }

    @Test
    fun anExpiredCursor_readsEverythingAgain_andFindsWhatIsGone() = runBlocking {
        server.put("note", "n1", "title" to "Kept", "content" to "1")
        server.put("note", "n2", "title" to "Gone", "content" to "2")
        server.put("note", "n3", "title" to "Gone, but changed here", "content" to "3")
        server.put("label", "l1", "name" to "Bills")
        phone.sync.sync()
        phone.edit(phone.note("Gone, but changed here")) { copy(content = "3 and more") }
        phone.notes.insert(Note(header = "New here", content = "4"))

        server.purge("note", "n2")
        server.purge("note", "n3")
        server.purge("label", "l1")
        server.put("note", "n1", "content" to "1 and more")
        server.forgetOldChanges()
        server.pageSize = 1
        phone.sync.sync()

        assertNull(phone.problem())
        assertEquals("1 and more", phone.note("Kept").content)
        assertEquals("Gone", phone.notes.observeTrash().first().single().header)
        assertEquals("3 and more", server.item("note", "n3")!!["content"])
        assertEquals("4", server.inUse("note").single { it["title"] == "New here" }["content"])
        assertEquals(0, phone.count("labels"))
        assertEquals(3, phone.notes.getNotes().size)
    }

    // What doesn't sync.

    @Test
    fun eventsThatAreNotOnOneDay_stayWhereTheyWereMade() = runBlocking {
        phone.sync.sync()
        phone.events.insert(Event(title = "Gym", description = "", date = "Every Monday and Wednesday"))
        phone.events.insert(Event(title = "Some day", description = ""))
        server.put("event", "e1", "title" to "Stand-up", "date" to "2026-12-14", "repeats" to "DAILY")
        server.put("event", "e2", "title" to "Trip", "date" to "2026-12-20", "endDate" to "2026-12-23")

        phone.sync.sync()

        assertEquals(0, server.syncs.sumOf(::changesIn))
        assertEquals(setOf("Gym", "Some day"), phone.events.getEvents().map { it.title }.toSet())
        assertEquals(listOf("Stand-up", "Trip"), server.inUse("event").map { it["title"] })

        // Once they are, they sync.
        phone.edit(phone.event("Some day")) { copy(date = "2026-12-24") }
        server.put("event", "e1", "repeats" to "NONE")
        server.put("event", "e2", "endDate" to null)
        phone.sync.sync()
        assertEquals("2026-12-24", server.inUse("event").single { it["title"] == "Some day" }["date"])
        assertEquals("2026-12-14", phone.event("Stand-up").date)
        assertEquals("2026-12-20", phone.event("Trip").date)
    }

    @Test
    fun anEventThatStartsToRepeat_keepsItsDayOnTheOtherSide() = runBlocking {
        server.put("event", "e1", "title" to "Gym", "date" to "2026-12-14", "startTime" to "18:00")
        server.put("event", "e2", "title" to "Stand-up", "date" to "2026-12-15")
        phone.sync.sync()

        phone.edit(phone.event("Gym")) { copy(date = "Every Monday", title = "Gym with Ana") }
        server.put("event", "e2", "repeats" to "DAILY", "title" to "Daily stand-up")
        phone.sync.sync()

        val gym = server.item("event", "e1")!!
        assertEquals(Triple("Gym with Ana", "2026-12-14", "18:00"), Triple(gym["title"], gym["date"], gym["startTime"]))
        assertEquals("2026-12-15", phone.event("Daily stand-up").date)

        server.put("event", "e1", "date" to "2026-12-16")
        phone.sync.sync()
        assertEquals("Every Monday", phone.event("Gym with Ana").date)
    }

    @Test
    fun whatIsMadeWhileSignedOut_isAskedAbout_exceptTheProjectAndLabelsOfATaskThatSyncs() = runBlocking {
        server.put("task", "t1", "title" to "Plant the tree")
        phone.sync.sync()
        phone.loseSignIn()
        val home = phone.tasks.insertProject(Project(uuid = "", name = "Home", color = null))
        phone.tasks.insertProject(Project(uuid = "", name = "Work", color = null))
        val garden = phone.tasks.createLabel("Garden", home.uuid)
        phone.tasks.createLabel("Kitchen", home.uuid)
        phone.edit(phone.task("Plant the tree")) { copy(projectUuid = home.uuid, labelUuids = setOf(garden.uuid)) }

        phone.signIn()

        assertEquals(listOf("project", "label", "task"), lastSent().map { it.first })
        assertEquals(listOf("Home"), server.inUse("project").map { it["name"] })
        assertEquals(listOf("Garden"), server.inUse("label").map { it["name"] })
        assertEquals(home.uuid to setOf(garden.uuid), server.inUse("task").single().let { it["projectId"] to it["labelIds"] })
        assertEquals(FirstUpload.Offered(ItemCounts(projects = 1, labels = 1)), phone.status().firstUpload)
        assertEquals(setOf("Plant the tree", "Home", "Garden"), phone.listed())
    }

    @Test
    fun whatAiMultiRefuses_staysOnThePhone_andIsSentAgainOnceItChanges() = runBlocking {
        phone.sync.sync()
        server.refusal = { _, fields -> if ((fields["title"] as? String).orEmpty().length > 10) "The title is too long." else null }
        phone.tasks.insert(Task(title = "A very long title"))

        phone.sync.sync()
        assertNull(phone.problem())
        assertEquals(listOf(RefusedItem("A very long title", "The title is too long.")), phone.status().refused)
        phone.sync.sync()
        assertEquals("Not again as it is", 0, changesIn(server.syncs.last()))

        phone.edit(phone.task("A very long title")) { copy(title = "Short") }
        phone.sync.sync()
        assertEquals(listOf("Short"), server.inUse("task").map { it["title"] })
        assertTrue(phone.status().refused.isEmpty())
    }

    @Test
    fun whatAiMultiRefused_isntToldAnyMore_onceItIsDeletedHere() = runBlocking {
        phone.sync.sync()
        server.refusal = { _, _ -> "Not today." }
        phone.tasks.insert(Task(title = "Call"))
        phone.sync.sync()
        assertEquals(listOf(RefusedItem("Call", "Not today.")), phone.status().refused)

        phone.tasks.moveToTrash(phone.task("Call").id)
        assertTrue(phone.status().refused.isEmpty())
    }

    @Test
    fun whatAiMultiRefused_isntToldAnyMore_onceItIsAsAiMultiHasIt() = runBlocking {
        server.put("task", "t1", "title" to "Call")
        phone.sync.sync()
        server.refusal = { _, _ -> "Not today." }
        phone.edit(phone.task("Call")) { copy(title = "Call Ana") }
        phone.sync.sync()
        assertEquals(listOf(RefusedItem("Call Ana", "Not today.")), phone.status().refused)

        phone.edit(phone.task("Call Ana")) { copy(title = "Call") }
        phone.sync.sync()
        assertTrue(phone.status().refused.isEmpty())
    }

    @Test
    fun aNoteWithoutATitle_thatAiMultiRefuses_isToldByItsFirstWords() = runBlocking {
        phone.sync.sync()
        server.refusal = { _, _ -> "Not today." }
        phone.notes.insert(Note(header = "", content = "A".repeat(50_000)))
        phone.sync.sync()
        assertEquals(listOf(RefusedItem("A".repeat(100), "Not today.")), phone.status().refused)
    }

    // What waits to go to AI Multi (#900).

    @Test
    fun whatChangesHere_waitsUntilAiMultiHasIt_theLatestFirst() = runBlocking {
        server.put("note", "n1", "title" to "Diary", "content" to "Monday.")
        server.put("task", "t1", "title" to "Pay the bill")
        server.put("note", "n2", "title" to "Old")
        phone.tasks.insert(Task(title = "From before"))
        assertTrue("Before the first sync, nobody knows", phone.status().waiting.isEmpty())
        phone.sync.sync()
        assertTrue("What was here before waits for the person's yes instead", phone.status().waiting.isEmpty())

        phone.account.problem = AuthProblem.Unreachable
        phone.edit(phone.note("Diary")) { copy(content = "Monday. Tuesday.") }
        phone.tasks.moveToTrash(phone.task("Pay the bill").id)
        phone.notes.delete(phone.note("Old"))
        phone.notes.insert(Note(header = " ", content = "Buy milk"))
        phone.events.insert(Event(title = "Dentist", description = "", date = "2026-12-20"))
        phone.tasks.createLabel("Garden", null)
        phone.sync.sync()

        assertEquals(SyncProblem.Unreachable, phone.problem())
        val waiting = listOf(
            WaitingItem("label", "Garden", isNew = true),
            WaitingItem("event", "Dentist", isNew = true),
            WaitingItem("note", "Buy milk", isNew = true),
            WaitingItem("note", "", isDeleted = true),
            WaitingItem("task", "Pay the bill", isDeleted = true),
            WaitingItem("note", "Diary"),
        )
        assertEquals(waiting, phone.status().waiting)

        phone.account.problem = null
        phone.sync.sync()
        assertEquals("As many as were waiting", waiting.size, changesIn(server.syncs.last()))
        assertTrue(phone.status().waiting.isEmpty())
    }

    @Test
    fun whatNeverGoesToAiMulti_doesntWait() = runBlocking {
        server.knows = emptySet()
        phone.sync.sync()
        phone.account.problem = AuthProblem.Unreachable

        phone.events.insert(Event(title = "Gym", description = "", date = "Every Monday"))
        phone.events.insert(Event(title = "Some day", description = ""))
        phone.notes.addVoiceNote(null, "", NewRecording(newUuid(), seconds = 36, madeAt = 5)) // Its words are still coming in.
        phone.tasks.insert(Task(title = "Never mind"))
        phone.tasks.moveToTrash(phone.task("Never mind").id)
        assertEquals(emptyList<WaitingItem>(), phone.status().waiting)

        // This AI Multi is from before subtasks (#855).
        phone.tasks.insert(Task(title = "Trip"))
        phone.tasks.insert(Task(title = "Book the hotel", parentUuid = phone.task("Trip").uuid))
        assertEquals(listOf(WaitingItem("task", "Trip", isNew = true)), phone.status().waiting)
    }

    @Test
    fun whatAiMultiRefused_doesntWaitAnyMore() = runBlocking {
        phone.sync.sync()
        server.refusal = { _, _ -> "Not today." }
        phone.tasks.insert(Task(title = "Call"))
        assertEquals(listOf(WaitingItem("task", "Call", isNew = true)), phone.status().waiting)

        phone.sync.sync()
        assertTrue(phone.status().waiting.isEmpty())
        phone.edit(phone.task("Call")) { copy(title = "Call Ana") }
        assertEquals("It goes again as it is now", listOf(WaitingItem("task", "Call Ana", isNew = true)), phone.status().waiting)
    }

    @Test
    fun aNoteTooLongToSync_staysWhereItWasMade_andKeepsNothingElseFromSyncing() = runBlocking {
        val book = "Word. ".repeat(200_000)
        server.put("note", "n1", "title" to "A book", "content" to book)
        server.put("note", "n2", "title" to "Diary", "content" to "Monday.")
        phone.sync.sync()
        assertEquals(listOf("Diary"), phone.notes.getNotes().map { it.header })

        phone.notes.insert(Note(header = "Another book", content = book))
        phone.tasks.insert(Task(title = "Read them"))
        phone.sync.sync()
        assertNull(phone.problem())
        assertEquals(listOf("Read them"), server.inUse("task").map { it["title"] })
        assertEquals(setOf("A book", "Diary"), server.inUse("note").map { it["title"] }.toSet())
        assertEquals(listOf(RefusedItem("Another book", "It's too long to sync.")), phone.status().refused)

        // One that both have, and that gets too long on AI Multi.
        server.put("note", "n2", "content" to book)
        phone.sync.sync()
        assertEquals("Monday.", phone.note("Diary").content)
        assertEquals(listOf("Another book", "Diary"), phone.status().refused.map { it.title })
        phone.edit(phone.note("Diary")) { copy(content = "Monday. Tuesday.") }
        phone.sync.sync()
        assertEquals("Monday. Tuesday.", phone.note("Diary").content)
        assertEquals(book, server.item("note", "n2")!!["content"])
        assertEquals(listOf("Another book", "Diary"), phone.status().refused.map { it.title })
        phone.sync.sync()
        assertEquals("Not again as it is", 0, changesIn(server.syncs.last()))

        phone.edit(phone.note("Another book")) { copy(content = "Its first page.") }
        phone.sync.sync()
        assertEquals("Its first page.", server.inUse("note").single { it["title"] == "Another book" }["content"])
        assertEquals(listOf("Diary"), phone.status().refused.map { it.title })
    }

    @Test
    fun aLabelAiMultiRefuses_staysOnThePhonesTask() = runBlocking {
        phone.sync.sync()
        server.refusal = { kind, _ -> if (kind == "label") "There are already 100 labels here." else null }
        val label = phone.tasks.createLabel("One more", null)
        phone.tasks.insert(Task(title = "Pay the bill", labelUuids = setOf(label.uuid)))

        phone.sync.sync()
        phone.sync.sync()

        assertEquals("Sent once", 0, changesIn(server.syncs.last()))
        assertEquals(setOf(label.uuid), phone.task("Pay the bill").labelUuids)
        assertEquals(emptySet<String>(), server.inUse("task").single()["labelIds"])
    }

    // Reminders, which only the phone has.

    @Test
    fun anEventThatMovesOnAiMulti_takesItsReminderAlong() = runBlocking {
        server.put("event", "e1", "title" to "Dentist", "date" to "2027-12-20")
        phone.sync.sync()
        val dentist = phone.event("Dentist").copy(notificationHour = 9, notificationMinute = 30, notificationEnabled = true)
        phone.events.update(dentist, from = phone.event("Dentist"))
        phone.reminders.schedule(dentist)

        server.put("event", "e1", "date" to "2027-12-21")
        phone.sync.sync()
        assertEquals("2027-12-21", phone.reminders.scheduled.getValue(dentist.id).date)

        server.trash("event", "e1")
        phone.sync.sync()
        assertTrue(phone.reminders.scheduled.isEmpty())

        server.restore("event", "e1")
        phone.sync.sync()
        assertEquals(9 to 30, phone.reminders.scheduled.getValue(dentist.id).let { it.notificationHour to it.notificationMinute })

        // A day that has passed: a reminder set now would go off at once.
        server.put("event", "e1", "date" to "2020-01-01")
        phone.sync.sync()
        assertTrue(phone.reminders.scheduled.isEmpty())
    }

    // When it runs.

    @Test
    fun openingTheApp_syncsOnceForEachVisit() = runBlocking {
        phone.sync.onOpen()
        phone.settle()
        assertEquals(1, server.syncs.size)
        phones.later(600_000)
        phone.sync.onOpen() // The screen turned: it's still the same visit.
        phone.settle()
        assertEquals(1, server.syncs.size)

        phone.sync.onLeave()
        phone.settle()
        assertEquals("There was nothing to send", 1, server.syncs.size)
        phone.sync.onOpen()
        phone.settle()
        assertEquals(2, server.syncs.size)

        phone.sync.onLeave()
        phones.later(2_000)
        phone.sync.onOpen() // Back in a moment, as from signing in.
        phone.settle()
        assertEquals(2, server.syncs.size)
    }

    /** Someone who deletes a task on the web looks at the phone, deletes another one and looks again (#1006). */
    @Test
    fun aTaskDeletedOnTheWeb_isGoneWhenTheAppOpens_alsoSecondsAfterTheLastSync() = runBlocking {
        server.put("task", "t1", "title" to "Pay the bill")
        phone.sync.onOpen()
        phone.settle()
        assertNotNull(phone.task("Pay the bill"))
        phone.sync.onLeave()
        phone.settle()

        server.trash("task", "t1")
        phones.later(5_000)
        phone.sync.onOpen()
        phone.settle()

        assertTrue(phone.tasks.observeTasks().first().isEmpty())
    }

    @Test
    fun leavingTheApp_sendsWhatChanged() = runBlocking {
        server.put("project", "p1", "name" to "Theirs")
        phone.notes.insert(Note(header = "From before", content = ""))
        phone.sync.onLeave()
        phone.settle()
        assertEquals("Not before the first sync", 0, server.syncs.size)
        phone.sync.onOpen()
        phone.settle()
        phone.notes.insert(Note(header = "Groceries", content = "Milk"))

        phone.sync.onLeave()
        phone.settle()

        assertEquals(listOf("Groceries"), server.inUse("note").map { it["title"] })
        assertEquals(2, server.syncs.size)
    }

    @Test
    fun connecting_syncsAtOnce() = runBlocking {
        phone.account.status.value = AccountStatus.SignedOut
        phone.sync.onOpen()
        phone.settle()
        assertEquals(0, server.syncs.size)

        phone.account.status.value = AccountStatus.Connected(canWrite = true)
        phone.sync.onConnect()
        phone.settle()
        assertEquals(1, server.syncs.size)
    }

    // What changes while the app is open (#856).

    @Test
    fun whatChangesWhileTheAppIsOpen_goesOutAFewSecondsLater_inOneRequest() = runBlocking {
        phone.sync.onOpen()
        phone.settle()
        val id = phone.tasks.insert(Task(title = "Call Mom"))
        phone.wait(2_000)
        phone.tasks.setStatus(id, TaskStatus.DONE)
        phone.wait(2_999)
        assertEquals("Only the one on opening", 1, server.syncs.size)

        phone.wait(1)
        assertEquals(2 to 1, server.syncs.size to changesIn(server.syncs.last()))
        assertEquals("DONE", server.item("task", phone.uuid("tasks", id))!!["status"])

        phone.wait(HOUR)
        phone.sync.onLeave()
        phone.settle()
        assertEquals("There was nothing left to send", 2, server.syncs.size)
    }

    @Test
    fun readingAndReminders_andWhatASyncBrings_startNoRequest() = runBlocking {
        server.put("note", "n1", "title" to "Groceries", "content" to "Milk")
        server.put("event", "e1", "title" to "Dentist", "date" to "2027-01-20")
        phone.sync.onOpen()
        phone.settle()
        phone.wait(HOUR)

        phone.notes.markOpened(phone.note("Groceries").id, phone.now())
        phone.edit(phone.note("Groceries")) { copy(scroll = 120, cursor = 3) }
        phone.edit(phone.event("Dentist")) { copy(notificationHour = 9, notificationMinute = 0, notificationEnabled = true) }
        phone.wait(HOUR)
        assertEquals(1, server.syncs.size)

        server.put("note", "n1", "content" to "Milk. Eggs.")
        phone.sync.onChanged(phone.now())
        phone.wait(HOUR)
        assertEquals("Milk. Eggs.", phone.note("Groceries").content)
        assertEquals("Only the one that the message started", 2, server.syncs.size)
    }

    @Test
    fun aRequestThatFails_isntTriedAgain_untilTheNextChange() = runBlocking {
        phone.sync.onOpen()
        phone.settle()
        server.isOn = false
        phone.tasks.insert(Task(title = "Call Mom"))
        phone.wait(HOUR)
        assertEquals(2, server.syncs.size)
        assertEquals(SyncProblem.Unavailable, phone.problem())

        server.isOn = true
        phone.wait(HOUR)
        assertEquals(2, server.syncs.size)

        phone.tasks.insert(Task(title = "Buy milk"))
        phone.wait(3_000)
        assertEquals(3 to 2, server.syncs.size to changesIn(server.syncs.last()))
        assertNull(phone.problem())
    }

    @Test
    fun leavingTheApp_sendsWhatWasStillWaiting_atOnce() = runBlocking {
        phone.sync.onOpen()
        phone.settle()
        phone.tasks.insert(Task(title = "Call Mom"))
        phone.wait(1_000)

        phone.sync.onLeave()
        phone.settle()
        assertEquals(listOf("Call Mom"), server.inUse("task").map { it["title"] })

        phone.notes.insert(Note(header = "A recording that ends now", content = ""))
        phone.wait(HOUR)
        assertEquals("What changes while the app isn't open waits until it is", 2, server.syncs.size)
        phone.sync.onOpen()
        phone.settle()
        assertEquals(1, server.inUse("note").size)
    }

    @Test
    fun someoneWhoWritesOnDuringARequest_startsTheNextOneTenSecondsAfterIt() = runBlocking {
        phone.sync.onOpen()
        phone.settle()
        val noteId = phone.notes.insert(Note(header = "Ideas", content = "A boat."))
        val uuid = phone.uuid("notes", noteId)
        writeOnce("A boat. A kite.")

        phone.wait(3_000)
        assertEquals("A boat. A kite.", phone.note("Ideas").content)
        assertEquals("A boat.", server.item("note", uuid)!!["content"])
        phone.wait(9_999)
        assertEquals(2, server.syncs.size)

        phone.wait(1)
        assertEquals("A boat. A kite.", server.item("note", uuid)!!["content"])
        assertEquals(3, server.syncs.size)
    }

    @Test
    fun leavingDuringARequest_sendsWhatChangedSinceItWentOut() = runBlocking {
        phone.sync.onOpen()
        phone.settle()
        val noteId = phone.notes.insert(Note(header = "Ideas", content = "A boat."))
        writeOnce("A boat. A kite.") { phone.sync.onLeave() }

        phone.wait(3_000)

        assertEquals("A boat. A kite.", server.item("note", phone.uuid("notes", noteId))!!["content"])
        assertEquals(3, server.syncs.size)
    }

    /** During the next request the person changes their only note, [then] something else happens. */
    private fun writeOnce(content: String, then: () -> Unit = {}) {
        server.whileAnswering = {
            server.whileAnswering = {}
            runBlocking { phone.edit(phone.notes.getNotes().single()) { copy(content = content) } }
            then()
        }
    }

    @Test
    fun changesOnAPhoneThatMaySendNothing_startNoRequest() = runBlocking {
        phone.account.status.value = AccountStatus.SignedOut
        phone.sync.onOpen()
        phone.tasks.insert(Task(title = "Call Mom"))
        phone.wait(HOUR)
        assertEquals("Not connected", 0, server.requests.size)

        phone.account.status.value = AccountStatus.Connected(canWrite = false)
        phone.sync.onConnect()
        phone.settle()
        phone.tasks.insert(Task(title = "Buy milk"))
        phone.wait(HOUR)
        assertEquals("Only the one on connecting", 1, server.requests.size)
    }

    @Test
    fun onceConnected_whatIsMadeGoesOut_andWhatWasThereBeforeWaits() = runBlocking {
        server.put("project", "p1", "name" to "Theirs")
        phone.account.status.value = AccountStatus.SignedOut
        phone.sync.onOpen()
        phone.tasks.insert(Task(title = "Call Mom"))
        phone.account.status.value = AccountStatus.Connected(canWrite = true)
        phone.sync.onConnect()
        phone.settle()

        phone.wait(HOUR)
        assertEquals("It waits for the person's yes", 1, server.syncs.size)

        phone.tasks.insert(Task(title = "Buy milk"))
        phone.wait(3_000)
        assertEquals(2, server.syncs.size)
        assertEquals(listOf("Buy milk"), server.inUse("task").map { it["title"] })
        assertEquals(FirstUpload.Offered(ItemCounts(tasks = 1)), phone.status().firstUpload)
    }

    // AI Multi's push messages (#742).

    @Test
    fun connecting_tellsAiMultiWhereToSendMessages_withoutWaitingForFirebase() = runBlocking {
        server.put("note", "n1", "title" to "Groceries", "content" to "Milk")
        phone.sync.onConnect()
        phone.settle()
        assertEquals(listOf("register"), phone.firebase.asked)
        assertEquals("Milk", phone.note("Groceries").content)
        assertFalse(server.syncs.single().has("push"))
        assertFalse(phone.status().push)

        phone.sync.onPushAddress("phone-1")
        phone.settle()

        assertEquals(2, server.syncs.size)
        assertEquals("phone-1", server.syncs.last().getString("push"))
        assertTrue(phone.status().push)
    }

    @Test
    fun theNextRunOfTheApp_takesNoMoreRequests_unlessTheAddressChanged() = runBlocking {
        phone.sync.onPushAddress("phone-1")
        phone.settle()
        server.requests.clear()
        phone.firebase.asked.clear()

        val nextRun = phone.newSync()
        nextRun.sync()
        assertEquals(listOf("register"), phone.firebase.asked)
        nextRun.onPushAddress("phone-1") // Firebase says the same as before.
        nextRun.sync()
        phone.settle()
        assertEquals(listOf("phone-1", "phone-1"), server.syncs.map { it.getString("push") })
        assertEquals("Once in each run", listOf("register"), phone.firebase.asked)

        nextRun.onPushAddress("phone-1, renewed")
        phone.settle()
        assertEquals(3, server.syncs.size)
        assertEquals("phone-1, renewed", server.pushAddress)
    }

    @Test
    fun anAiMultiThatSendsNoMessagesYet_isntSaidTo() = runBlocking {
        server.sendsMessages = false

        phone.sync.onPushAddress("phone-1")
        phone.settle()

        assertNull(phone.problem())
        assertFalse(phone.status().push)
    }

    /** AI Multi has bundled what changed close together by then, so there is nothing to wait for (#1006). */
    @Test
    fun aTaskDeletedOnTheWeb_leavesThePhone_asSoonAsItsMessageComes() = runBlocking {
        server.put("task", "t1", "title" to "Pay the bill")
        phone.sync.sync()
        assertNotNull(phone.task("Pay the bill"))

        server.trash("task", "t1")
        val took = measureTimeMillis { phone.sync.onChanged(phone.now()) }

        assertTrue(phone.tasks.observeTasks().first().isEmpty())
        assertTrue("It took $took ms, and used to wait 2 seconds", took < 2_000)
    }

    @Test
    fun severalMessagesInARow_leadToOneSync() = runBlocking {
        phone.sync.sync()
        for (word in listOf("Milk", "Milk. Eggs")) {
            server.requests.clear()
            server.put("note", "n1", "title" to "Groceries", "content" to word)
            val sent = List(5) { phone.now() }

            if (word == "Milk") sent.forEach { phone.sync.onChanged(it) } else sent.map { launch { phone.sync.onChanged(it) } }.joinAll()

            assertEquals(1, server.syncs.size)
            assertEquals(word, phone.note("Groceries").content)
        }
    }

    @Test
    fun aMessageAboutWhatThePhoneHasAlready_startsNoSync() = runBlocking {
        server.put("note", "n1", "title" to "Groceries", "content" to "Milk")
        val sent = phone.now()
        phone.sync.sync() // The person opened the app before the message came.

        phone.sync.onChanged(sent)
        assertEquals(1, server.syncs.size)

        var sentMeanwhile = 0L
        server.whileAnswering = { sentMeanwhile = phone.now() }
        phone.sync.onChanged(phone.now())
        assertEquals(2, server.syncs.size)
        phone.sync.onChanged(sentMeanwhile)
        assertEquals("AI Multi was answering already, so that may not have been in it", 3, server.syncs.size)

        phone.sync.onChanged(0) // Firebase doesn't say when.
        assertEquals(4, server.syncs.size)
    }

    @Test
    fun signingOut_endsTheMessages_untilThePhoneIsConnectedAgain() = runBlocking {
        phone.sync.onPushAddress("phone-1")
        phone.settle()

        phone.account.status.value = AccountStatus.SignedOut
        phone.sync.onSignOut()
        phone.settle()
        assertEquals(listOf("unregister"), phone.firebase.asked)
        assertNull(phone.firebase.address)
        assertFalse(phone.status().push)

        phone.firebase.asked.clear()
        phone.sync.onPushAddress("phone-1") // Firebase was still at it.
        phone.settle()
        phone.sync.onChanged(phone.now()) // The phone was offline when it signed out, so Firebase didn't hear of it.
        assertEquals(listOf("unregister", "unregister"), phone.firebase.asked)
        assertNull(phone.firebase.address)
        assertEquals(1, server.requests.size)

        phone.account.status.value = AccountStatus.Connected(canWrite = true)
        phone.sync.onConnect()
        phone.settle()
        assertEquals("register", phone.firebase.asked.last())
        assertFalse("It may be another person's account now", server.syncs.last().has("push"))
    }

    private companion object {
        const val HOUR = 3_600_000L
    }
}

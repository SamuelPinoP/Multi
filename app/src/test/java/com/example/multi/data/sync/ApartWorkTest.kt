package com.example.multi.data.sync

import com.example.multi.Event
import com.example.multi.Note
import com.example.multi.Project
import com.example.multi.Task
import com.example.multi.testutil.FakeSyncServer
import com.example.multi.testutil.record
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

/**
 * What is on the phone but not in the account (#908): what the person leaves out when they sign in, which they can add
 * later or delete, and what is in the account that the phone synced with before.
 */
@RunWith(RobolectricTestRunner::class)
class ApartWorkTest {

    private val server = FakeSyncServer()
    private val phones = SyncedPhones(server)
    private val phone = phones.add()

    @Before
    fun setUp() {
        server.put("project", "theirs", "name" to "Their project")
    }

    @After
    fun tearDown() = phones.close()

    private fun sent(): Int = server.syncs.sumOf { it.getJSONArray("changes").length() }

    private suspend fun uuidOf(title: String): String = phone.sync.apart.first().single { it.title == title }.uuid

    // Leaving it out.

    @Test
    fun theNo_keepsItOnThePhone_outOfTheLists_andNobodyAsksAgain() = runBlocking {
        phone.notes.insert(Note(header = "Groceries", content = "Milk"))
        phone.tasks.insert(Task(title = "Call Ana"))
        phone.notes.insert(Note(header = "Old", content = ""))
        phone.notes.moveToTrash(listOf(phone.note("Old")))
        phone.sync.sync()

        phone.leaveOut()

        val leftOut = mapOf("Call Ana" to LEFT_OUT, "Groceries" to LEFT_OUT)
        repeat(2) {
            assertNull(phone.status().firstUpload)
            assertEquals(leftOut, phone.apart())
            assertEquals(setOf("Their project"), phone.listed())
            assertEquals("The phone's trash stays the phone's", listOf("Old"), phone.notes.observeTrash().first().map { it.header })
            phone.restart()
            phone.sync.sync()
        }
        assertEquals(0, sent())
        assertEquals("Milk", phone.apartWork.read(uuidOf("Groceries"))?.note?.content)
    }

    @Test
    fun whatIsMadeAfterwards_syncsAsEver() = runBlocking {
        phone.notes.insert(Note(header = "Groceries", content = ""))
        phone.sync.sync()
        phone.leaveOut()

        phone.notes.insert(Note(header = "New", content = ""))
        phone.sync.sync()

        assertEquals(listOf("New"), server.inUse("note").map { it["title"] })
        assertEquals(mapOf("Groceries" to LEFT_OUT), phone.apart())
        assertNull("Nothing was added", phone.status().firstUpload)
    }

    @Test
    fun itsReminders_areOffWhileItIsLeftOut_andOnAgainOnceItIsAdded() = runBlocking {
        phone.events.insert(
            Event(title = "Dentist", description = "", date = "2027-03-01", notificationHour = 9, notificationMinute = 0, notificationEnabled = true),
        )
        val dentist = phone.event("Dentist")
        phone.reminders.schedule(dentist)
        phone.sync.sync()
        assertEquals("It rings while they haven't answered", setOf(dentist.id), phone.reminders.scheduled.keys)

        phone.leaveOut()
        assertTrue(phone.reminders.scheduled.isEmpty())

        phone.upload()
        assertEquals(setOf(dentist.id), phone.reminders.scheduled.keys)
    }

    // Adding it later.

    @Test
    fun oneItem_goesWithWhatItNeedsThere_andTheRestStays() = runBlocking {
        val home = phone.tasks.insertProject(Project(uuid = "", name = "Home", color = null))
        val garden = phone.tasks.createLabel("Garden", home.uuid)
        phone.tasks.createLabel("Kitchen", home.uuid)
        phone.tasks.insert(Task(title = "Plant the tree", projectUuid = home.uuid, labelUuids = setOf(garden.uuid)))
        val tree = phone.task("Plant the tree")
        phone.tasks.insert(Task(title = "Buy a spade", parentUuid = tree.uuid))
        phone.tasks.insert(Task(title = "Call Ana"))
        phone.notes.insert(Note(header = "Groceries", content = ""))
        phone.sync.sync()
        phone.leaveOut()
        assertEquals(7, phone.apart().size)

        phone.upload(tree.uuid)

        assertEquals(setOf("Call Ana", "Groceries", "Kitchen"), phone.apart().keys)
        assertEquals(FirstUpload.Done(4), phone.status().firstUpload)
        val tasks = server.inUse("task").associateBy { it["title"] }
        assertEquals(setOf("Plant the tree", "Buy a spade"), tasks.keys)
        assertEquals(home.uuid to setOf(garden.uuid), tasks.getValue("Plant the tree").let { it["projectId"] to it["labelIds"] })
        assertEquals(tree.uuid, tasks.getValue("Buy a spade")["parentId"])

        phone.upload()
        assertEquals(emptyMap<String, Int>(), phone.apart())
        assertEquals("They weren't told in between", FirstUpload.Done(7), phone.status().firstUpload)
        assertEquals(listOf("Groceries"), server.inUse("note").map { it["title"] })
        assertEquals(3, server.inUse("task").size)
    }

    @Test
    fun aLabelNamedLikeOneInTheAccountMeanwhile_becomesThatOne() = runBlocking {
        val bills = phone.tasks.createLabel("bills", null)
        phone.tasks.insert(Task(title = "Pay the rent", labelUuids = setOf(bills.uuid)))
        phone.sync.sync()
        phone.leaveOut()
        server.put("label", "l1", "name" to "Bills")
        phone.sync.sync()

        phone.upload()
        phone.sync.sync()

        assertNull(phone.problem())
        assertEquals(listOf("Bills"), server.inUse("label").map { it["name"] })
        assertEquals(setOf("l1"), server.inUse("task").single()["labelIds"])
        assertEquals(setOf("l1"), phone.task("Pay the rent").labelUuids)
        assertEquals(emptyMap<String, Int>(), phone.apart())
        assertEquals(FirstUpload.Done(2), phone.status().firstUpload)
    }

    @Test
    fun withoutAConnection_itWaitsInTheLists_andGoesLater() = runBlocking {
        phone.notes.insert(Note(header = "Groceries", content = ""))
        phone.sync.sync()
        phone.leaveOut()
        server.isReachable = false

        phone.upload()
        assertEquals(SyncProblem.Unreachable, phone.problem())
        assertEquals(FirstUpload.Started(ItemCounts(notes = 1), total = 1), phone.status().firstUpload)
        assertEquals(setOf("Their project", "Groceries"), phone.listed())

        server.isReachable = true
        phone.restart()
        phone.sync.onOpen()
        phone.settle()
        assertEquals(FirstUpload.Done(1), phone.status().firstUpload)
        assertEquals(1, server.inUse("note").size)
    }

    @Test
    fun whatAiMultiRefuses_isBackInTheLists_andThePersonHears() = runBlocking {
        server.refusal = { _, fields -> if (fields["title"] == "Too long") "The title is too long." else null }
        phone.notes.insert(Note(header = "Too long", content = ""))
        phone.sync.sync()
        phone.leaveOut()

        phone.upload(uuidOf("Too long"))

        assertEquals(FirstUpload.Done(0, refused = 1), phone.status().firstUpload)
        assertEquals(setOf("Their project", "Too long"), phone.listed())
        assertEquals(emptyMap<String, Int>(), phone.apart())

        phone.sync.onAddedTold()
        assertNull("Once", phone.status().firstUpload)
        assertEquals(1, phone.status().refused.size)
    }

    // Deleting it.

    @Test
    fun deleting_takesItOffThePhone_andAiMultiNeverHearsOfIt() = runBlocking {
        val groceries = phone.notes.insert(Note(header = "Groceries", content = ""))
        phone.notes.record(phone.attachedFiles, on = groceries)
        assertEquals(1, phone.stored().size)
        phone.notes.insert(Note(header = "Ideas", content = ""))
        phone.events.insert(
            Event(title = "Dentist", description = "", date = "2027-03-01", notificationHour = 9, notificationMinute = 0, notificationEnabled = true),
        )
        phone.reminders.schedule(phone.event("Dentist"))
        phone.sync.sync()

        phone.apartWork.delete(listOf(uuidOf("Groceries"), uuidOf("Dentist"), "unknown"))

        assertEquals(mapOf("Ideas" to ASKED), phone.apart())
        assertEquals("Its recording went with it", emptySet<String>(), phone.stored().keys)
        assertTrue(phone.reminders.scheduled.isEmpty())
        assertEquals("Nothing is left of them", 1 to 0, phone.count("notes") to phone.count("events"))
        phone.upload()
        assertEquals(listOf("Ideas"), server.inUse("note").map { it["title"] })
        assertEquals(1, sent())
    }

    @Test
    fun deletingAProject_takesItsLabelsAlong_andLeavesItsTasks() = runBlocking {
        val home = phone.tasks.insertProject(Project(uuid = "", name = "Home", color = null))
        val garden = phone.tasks.createLabel("Garden", home.uuid)
        phone.tasks.insert(Task(title = "Plant the tree", projectUuid = home.uuid, labelUuids = setOf(garden.uuid)))
        phone.tasks.insert(Task(title = "Buy a spade", parentUuid = phone.task("Plant the tree").uuid))
        phone.sync.sync()

        phone.apartWork.delete(listOf(home.uuid))
        assertEquals(setOf("Plant the tree", "Buy a spade"), phone.apart().keys)
        phone.apartWork.delete(listOf(uuidOf("Plant the tree")))
        assertEquals("A subtask is a task of its own then", setOf("Buy a spade"), phone.apart().keys)

        phone.upload()
        assertEquals(listOf(null, null), server.inUse("task").single().let { listOf(it["projectId"], it["parentId"]) })
    }

    @Test
    fun whatIsInTheAccountByNow_isntDeleted() = runBlocking {
        phone.notes.insert(Note(header = "Groceries", content = ""))
        phone.sync.sync()
        val uuid = uuidOf("Groceries")
        phone.upload()

        phone.apartWork.delete(listOf(uuid))

        assertEquals("Groceries", phone.note("Groceries").header)
        assertNull(phone.apartWork.read(uuid))
    }

    @Test
    fun aTask_isReadWithItsProjectAndLabels() = runBlocking {
        val home = phone.tasks.insertProject(Project(uuid = "", name = "Home", color = null))
        val garden = phone.tasks.createLabel("Garden", home.uuid)
        phone.tasks.insert(Task(title = "Plant the tree", description = "Deep", projectUuid = home.uuid, labelUuids = setOf(garden.uuid)))
        phone.sync.sync()

        val task = checkNotNull(phone.apartWork.read(uuidOf("Plant the tree")))
        assertEquals(listOf("Deep", "Home", listOf("Garden")), listOf(task.task?.description, task.project?.name, task.labels.map { it.name }))
        assertEquals(ApartDetails(), phone.apartWork.read(uuidOf("Garden")))
    }

    // Signing out and in.

    @Test
    fun aPhoneThatLosesItsSignIn_hasEverythingInTheLists_andSigningInAsksAgain() = runBlocking {
        phone.notes.insert(Note(header = "Groceries", content = ""))
        phone.sync.sync()
        phone.leaveOut()

        phone.loseSignIn()
        assertEquals(setOf("Their project", "Groceries"), phone.listed())
        assertEquals(emptyMap<String, Int>(), phone.apart())

        phone.signIn()
        assertEquals(FirstUpload.Offered(ItemCounts(notes = 1)), phone.status().firstUpload)
        assertEquals(0, sent())
    }

    @Test
    fun whenAiMultiEndsTheSignIn_itStaysApart_andNobodyAsksAgain() = runBlocking {
        phone.notes.insert(Note(header = "Groceries", content = ""))
        phone.sync.sync()
        phone.leaveOut()

        phone.endSignIn()
        assertEquals(setOf("Their project"), phone.listed())
        phone.signIn()

        assertNull(phone.status().firstUpload)
        assertEquals(mapOf("Groceries" to LEFT_OUT), phone.apart())
        assertEquals(0, sent())
    }

    // Another account.

    @Test
    fun anotherAccount_getsNothingOfTheFirst_whichIsAllBackOnceThatOneIs() = runBlocking {
        server.put("note", "n1", "title" to "Groceries", "content" to "Milk")
        server.put("note", "n2", "title" to "Old")
        phone.events.insert(
            Event(title = "Dentist", description = "", date = "2027-03-01", notificationHour = 9, notificationMinute = 0, notificationEnabled = true),
        )
        phone.reminders.schedule(phone.event("Dentist"))
        phone.notes.insert(Note(header = "Left out", content = ""))
        phone.sync.sync()
        phone.upload(uuidOf("Dentist"))
        phone.leaveOut()
        phone.notes.moveToTrash(listOf(phone.note("Old")))
        phone.sync.sync()
        phone.sync.onAddedTold()

        server.signInAs("person-2")
        server.put("note", "n9", "title" to "Hers")
        phone.endSignIn()
        phone.signIn()

        assertNull(phone.problem())
        assertEquals(setOf("Hers"), phone.listed())
        val ofTheFirst = listOf("Their project", "Groceries", "Dentist").associateWith { OF_ANOTHER_ACCOUNT }
        assertEquals(ofTheFirst + ("Left out" to ASKED), phone.apart())
        assertEquals("Only what isn't the first one's", FirstUpload.Offered(ItemCounts(notes = 1)), phone.status().firstUpload)
        assertTrue("Nor its trash", phone.notes.observeTrash().first().isEmpty())
        assertTrue("Nor its reminders", phone.reminders.scheduled.isEmpty())
        phone.upload()
        phone.sync.onAddedTold()
        assertEquals(setOf("Hers", "Left out"), server.inUse("note").map { it["title"] }.toSet())
        assertEquals(ofTheFirst, phone.apart())

        server.signInAs("person-1")
        server.put("note", "n1", "content" to "Milk and eggs")
        phone.endSignIn()
        phone.signIn()

        assertNull(phone.problem())
        assertEquals(setOf("Their project", "Groceries", "Dentist"), phone.listed())
        assertEquals("Milk and eggs", phone.note("Groceries").content)
        assertEquals(1, phone.reminders.scheduled.size)
        assertEquals(listOf("Old"), phone.notes.observeTrash().first().map { it.header })
        assertEquals(mapOf("Hers" to OF_ANOTHER_ACCOUNT, "Left out" to OF_ANOTHER_ACCOUNT), phone.apart())
        assertNull(phone.status().firstUpload)
        assertEquals("Nothing twice", listOf("Groceries"), server.inUse("note").map { it["title"] })
    }

    @Test
    fun whatTheFirstAccountDeletedMeanwhile_staysDeletedThere_andStaysOnThePhone() = runBlocking {
        server.put("note", "n1", "title" to "Groceries", "content" to "Milk")
        phone.sync.sync()
        server.signInAs("person-2")
        phone.signIn()

        server.signInAs("person-1")
        server.purge("note", "n1")
        server.forgetOldChanges()
        phone.signIn()

        assertNull(phone.status().firstUpload)
        phone.upload()
        assertTrue(server.inUse("note").isEmpty())
        assertEquals(setOf("Their project"), phone.listed())
        assertEquals(mapOf("Groceries" to OF_ANOTHER_ACCOUNT), phone.apart())
    }

    @Test
    fun anotherAccountsWork_canBeDeleted_butNotAdded() = runBlocking {
        server.put("note", "n1", "title" to "Groceries")
        phone.sync.sync()
        server.signInAs("person-2")
        server.put("note", "n9", "title" to "Hers")
        phone.signIn()

        phone.upload("n1")
        assertEquals(listOf("Hers"), server.inUse("note").map { it["title"] })
        assertEquals(OF_ANOTHER_ACCOUNT, phone.apart()["Groceries"])

        phone.apartWork.delete(listOf("n1"))
        assertFalse("Groceries" in phone.apart())
        server.signInAs("person-1")
        phone.signIn()
        assertEquals("It's still there", "Groceries", phone.note("Groceries").header)
    }
}

package com.example.multi.data.sync

import com.example.multi.Project
import com.example.multi.ProjectMember
import com.example.multi.Task
import com.example.multi.TaskStatus
import com.example.multi.testutil.FakeSyncServer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Subtasks and assignees (#855) go both ways, also when AI Multi learns about them later than the phone. */
@RunWith(RobolectricTestRunner::class)
class SubtaskSyncTest {

    private val server = FakeSyncServer()
    private val phones = SyncedPhones(server)
    private val phone = phones.add()

    @After
    fun tearDown() = phones.close()

    /** The changes in the last request that had any, in their order. */
    private fun lastSent(): List<JSONObject> {
        val changes = server.syncs.map { it.getJSONArray("changes") }.last { it.length() > 0 }
        return (0 until changes.length()).map { changes.getJSONObject(it) }
    }

    private fun JSONObject.fieldNames(): Set<String> = getJSONObject("fields").keys().asSequence().toSet()

    private suspend fun add(task: Task): Task = checkNotNull(phone.tasks.getTask(phone.tasks.insert(task)))
    private suspend fun titles() = phone.tasks.observeTasks().first().map { it.title }.toSet()
    private suspend fun trashed() = phone.tasks.observeTrash().first().map { it.task.title }.toSet()
    private fun onAiMulti(task: Task) = checkNotNull(server.item("task", task.uuid)) { "AI Multi has no ${task.title}" }

    private fun sharedTrip() {
        server.put("project", "p1", "name" to "Summer")
        server.setMembers("p1", "m2" to "Leo", "m1" to "Ana")
        server.put("task", "t1", "title" to "Plan the trip", "projectId" to "p1", "assigneeId" to "m1")
        server.put("task", "t2", "title" to "Book the hotel", "projectId" to "p1", "parentId" to "t1", "assigneeId" to "m2")
    }

    @Test
    fun whatAiMultiHas_comesWithItsParents_itsPeople_andWhoDoesWhat() = runBlocking {
        sharedTrip()

        phone.sync.sync()

        assertNull(phone.problem())
        assertEquals(listOf(ProjectMember("m1", "Ana"), ProjectMember("m2", "Leo")), phone.project("Summer").members)
        val trip = phone.task("Plan the trip")
        val hotel = phone.task("Book the hotel")
        assertEquals("t1" to "m1", trip.uuid to trip.assigneeId)
        assertEquals(Triple("t1", "p1", "m2"), Triple(hotel.parentUuid, hotel.projectUuid, hotel.assigneeId))
        assertEquals(
            "It says what it knows",
            "[\"subtasks\",\"assignees\",\"attachments\",\"startTimes\",\"recordings\"]", server.syncs.single().getJSONArray("knows").toString(),
        )
    }

    @Test
    fun whatIsMadeOnThePhone_goesInOneRequest_theParentFirst() = runBlocking {
        sharedTrip()
        phone.sync.sync()
        val party = add(Task(title = "Plan the party", projectUuid = "p1", assigneeId = "m2"))
        val cake = add(Task(title = "Order the cake", parentUuid = party.uuid, assigneeId = "m1"))
        // Its change is older than its parent's.
        phone.edit(phone.task("Plan the party")) { copy(description = "On the beach") }

        phone.sync.sync()

        assertEquals(listOf(party.uuid, cake.uuid), lastSent().map { it.getString("id") })
        assertEquals(null to "m2", onAiMulti(party)["parentId"] to onAiMulti(party)["assigneeId"])
        assertEquals(listOf(party.uuid, "p1", "m1"), listOf("parentId", "projectId", "assigneeId").map { onAiMulti(cake)[it] })

        phone.tasks.setStatus(cake.id, TaskStatus.DONE)
        phone.edit(phone.task("Plan the party")) { copy(assigneeId = null) }
        phone.sync.sync()

        assertEquals(listOf(setOf("assigneeId"), setOf("status", "completedAt")), lastSent().map { it.fieldNames() })
        assertNull(onAiMulti(party)["assigneeId"])
        assertEquals("DONE", onAiMulti(cake)["status"])
        val before = server.syncs.size
        phone.sync.sync()
        assertEquals("Nothing is left to send", 0, server.syncs.drop(before).single().getJSONArray("changes").length())
    }

    @Test
    fun anAssigneeChangedOnBothSides_isTheLaterOne_andOtherChangesStay() = runBlocking {
        sharedTrip()
        phone.sync.sync()
        phone.edit(phone.task("Plan the trip")) { copy(assigneeId = null, description = "Two weeks") }
        server.put("task", "t1", "assigneeId" to "m2")
        server.put("task", "t2", "assigneeId" to "m1")
        phone.edit(phone.task("Book the hotel")) { copy(assigneeId = null) }

        phone.sync.sync()

        val trip = phone.task("Plan the trip")
        assertEquals("AI Multi's is later", "m2" to "Two weeks", trip.assigneeId to trip.description)
        assertEquals("m2" to "Two weeks", server.item("task", "t1")!!.let { it["assigneeId"] to it["description"] })
        assertNull("The phone's is later", phone.task("Book the hotel").assigneeId)
        assertNull(server.item("task", "t2")!!["assigneeId"])
    }

    @Test
    fun aTaskThatMovesToAnotherProject_takesItsSubtasks_onBothSides() = runBlocking {
        sharedTrip()
        server.put("label", "l1", "name" to "Travel", "projectId" to "p1")
        server.put("task", "t2", "labelIds" to setOf("l1"))
        server.put("project", "p2", "name" to "Work")
        phone.sync.sync()

        phone.edit(phone.task("Plan the trip")) { copy(projectUuid = "p2") }
        phone.sync.sync()

        fun hotel() = server.item("task", "t2")!!
        assertEquals(listOf("p2", null, emptySet<String>()), listOf("projectId", "assigneeId", "labelIds").map { hotel()[it] })
        assertEquals("p2", phone.task("Book the hotel").projectUuid)

        // And back on AI Multi, while the phone adds a subtask to it.
        val pack = add(Task(title = "Pack", parentUuid = "t1"))
        assertEquals("p2", pack.projectUuid)
        server.put("task", "t2", "projectId" to "p1", "labelIds" to setOf("l1"))
        server.put("task", "t1", "projectId" to "p1")
        phone.sync.sync()

        assertEquals("p1", onAiMulti(pack)["projectId"])
        assertEquals("p1", phone.task("Pack").projectUuid)
        assertEquals("p1" to setOf("l1"), phone.task("Book the hotel").let { it.projectUuid to it.labelUuids })
        assertNull(phone.problem())
    }

    @Test
    fun aTaskDeletedForGoodOnAiMulti_takesItsSubtasksToThePhonesTrash_butNotWhatWasAddedMeanwhile() = runBlocking {
        sharedTrip()
        phone.sync.sync()
        val pack = add(Task(title = "Pack", parentUuid = "t1", assigneeId = "m1"))
        server.trash("task", "t1")
        server.purge("task", "t1")

        phone.sync.sync()

        assertEquals(setOf("Plan the trip", "Book the hotel"), trashed())
        assertEquals(setOf("Pack"), titles())
        assertEquals("By itself, where it was", listOf(null, "p1", "m1"), listOf("parentId", "projectId", "assigneeId").map { onAiMulti(pack)[it] })
        assertEquals("AI Multi has it after all", emptyList<RefusedItem>(), phone.status().refused)
    }

    @Test
    fun aTaskInAiMultisTrash_keepsItsSubtasks_andGetsNewOnes() = runBlocking {
        sharedTrip()
        phone.sync.sync()
        val pack = add(Task(title = "Pack", parentUuid = "t1"))
        phone.tasks.moveToTrash(phone.task("Plan the trip").id)

        phone.sync.sync()

        assertFalse(server.item("task", "t1")!!.isInUse)
        assertTrue(server.item("task", "t2")!!.isInUse)
        assertEquals("t1", onAiMulti(pack)["parentId"])
        assertEquals(setOf("Book the hotel", "Pack"), titles())
        assertEquals(emptyList<RefusedItem>(), phone.status().refused)
    }

    // Whatever changes during a sync, a subtask ends up in the same place on both sides (#861).

    /** [happens] while AI Multi answers the next request. */
    private fun whileAnswering(happens: suspend () -> Unit) {
        server.whileAnswering = {
            server.whileAnswering = {}
            runBlocking { happens() }
        }
    }

    @Test
    fun aSubtaskThatArrivesWhileItsTaskMoves_goesWithIt_onBothSides() = runBlocking {
        sharedTrip()
        server.put("project", "p2", "name" to "Work")
        phone.sync.sync()
        phones.later(20_000)
        server.put("task", "t3", "title" to "Pack", "projectId" to "p1", "parentId" to "t1")
        whileAnswering { phone.edit(phone.task("Plan the trip")) { copy(projectUuid = "p2") } }

        phone.sync.onOpen()
        phone.settle()

        assertEquals("AI Multi hears of the move a few seconds later", "p1", server.item("task", "t1")!!["projectId"])
        assertEquals("p2", phone.task("Pack").projectUuid)

        phone.wait(20_000)

        assertEquals(listOf("p2", "p2", "p2"), listOf("t1", "t2", "t3").map { server.item("task", it)!!["projectId"] })
        assertEquals(listOf("p2", "p2", "p2"), listOf("Plan the trip", "Book the hotel", "Pack").map { phone.task(it).projectUuid })
        assertNull(phone.problem())
    }

    @Test
    fun aSubtaskThatWentWithoutItsTask_isATaskOfItsOwn_onBothSides_alsoOnceTheTaskIsBack() = runBlocking {
        sharedTrip()
        phone.sync.sync()
        val pack = add(Task(title = "Pack", parentUuid = "t1"))
        server.purge("task", "t1")
        phone.sync.sync()
        phone.tasks.restore(phone.tasks.observeTrash().first().single { it.task.title == "Plan the trip" }.task.id)
        server.losesNextAnswer = true
        phone.sync.sync()
        assertTrue("AI Multi has the task again", server.item("task", "t1")!!.isInUse)
        assertEquals("The phone hasn't heard of that", SyncProblem.Unreachable, phone.problem())

        phone.sync.sync()

        assertNull("AI Multi never puts a task that it has inside another one", onAiMulti(pack)["parentId"])
        assertNull(phone.task("Pack").parentUuid)

        phone.edit(phone.task("Pack")) { copy(projectUuid = null) }
        phone.sync.sync()

        assertNull("It goes where it likes", onAiMulti(pack)["projectId"])
        assertEquals(null to "p1", phone.task("Pack").projectUuid to phone.task("Plan the trip").projectUuid)
        assertNull(phone.problem())
    }

    @Test
    fun aSubtaskRefusedWithItsTask_goesOnceAiMultiHasTheTask_evenIfThePhoneHearsOfItLater() = runBlocking {
        phone.sync.sync()
        server.refusal = { _, fields -> "No parties.".takeIf { "party" in fields["title"].toString() } }
        val party = add(Task(title = "Plan the party"))
        val cake = add(Task(title = "Order the cake", parentUuid = party.uuid))
        phone.sync.sync()
        assertEquals(listOf("Order the cake", "Plan the party"), phone.status().refused.map { it.title })

        phone.edit(phone.task("Plan the party")) { copy(title = "Plan the meeting") }
        server.losesNextAnswer = true
        phone.sync.sync()
        assertTrue(onAiMulti(party).isInUse)
        phone.sync.sync()

        assertEquals(party.uuid, onAiMulti(cake)["parentId"])
        assertEquals(emptyList<RefusedItem>(), phone.status().refused)
    }

    @Test
    fun aTaskDeletedForGoodWhileItGoesUp_keepsItsNewSubtask_onBothSides() = runBlocking {
        sharedTrip()
        phone.sync.sync()
        val trip = phone.task("Plan the trip")
        val pack = add(Task(title = "Pack", parentUuid = trip.uuid))
        phone.tasks.moveToTrash(trip.id)
        whileAnswering { phone.tasks.deleteForever(trip.id) }

        phone.sync.sync()

        assertFalse(server.item("task", "t1")!!.isInUse)
        assertEquals("t1" to "p1", onAiMulti(pack).let { it["parentId"] to it["projectId"] })
        assertEquals("t1" to "p1", phone.task("Pack").let { it.parentUuid to it.projectUuid })

        server.purge("task", "t1")
        phone.sync.sync()

        assertEquals("Like the subtask that AI Multi had", setOf("Book the hotel", "Pack"), trashed())
        assertNull(server.item("task", pack.uuid))
        assertNull(phone.problem())
    }

    @Test
    fun aTaskMovedToAProjectThatIsGone_isInNoProject_withItsSubtasks_onBothSides() = runBlocking {
        sharedTrip()
        server.put("project", "p2", "name" to "Work")
        phone.sync.sync()
        server.purge("project", "p2")
        phone.edit(phone.task("Plan the trip")) { copy(projectUuid = "p2") }

        phone.sync.sync()

        assertEquals(listOf(null, null), listOf("t1", "t2").map { server.item("task", it)!!["projectId"] })
        assertEquals(listOf(null, null), listOf("Plan the trip", "Book the hotel").map { phone.task(it).projectUuid })
        assertNull(phone.problem())
    }

    @Test
    fun someoneWhoLeftTheProject_isAssignedNothing_andTheRestOfTheChangeArrives() = runBlocking {
        sharedTrip()
        phone.sync.sync()
        phone.edit(phone.task("Plan the trip")) { copy(title = "Plan the summer trip", assigneeId = "m2") }
        server.setMembers("p1", "m1" to "Ana")

        phone.sync.sync()

        assertEquals("Plan the summer trip" to null, server.item("task", "t1")!!.let { it["title"] to it["assigneeId"] })
        assertNull(phone.task("Plan the summer trip").assigneeId)
        assertNull("Neither is what they had before", phone.task("Book the hotel").assigneeId)
        assertEquals(listOf(ProjectMember("m1", "Ana")), phone.project("Summer").members)
        assertEquals(emptyList<RefusedItem>(), phone.status().refused)
        assertNull(phone.problem())
    }

    @Test
    fun aProjectDeletedForGood_leavesItsTasksToNobody_withoutAChangeToSend() = runBlocking {
        sharedTrip()
        phone.sync.sync()
        server.purge("project", "p1")

        phone.sync.sync()

        for (title in listOf("Plan the trip", "Book the hotel")) {
            assertEquals(title, null to null, phone.task(title).let { it.projectUuid to it.assigneeId })
        }
        assertEquals("t1", phone.task("Book the hotel").parentUuid)
        assertEquals(0, phone.count("project_members"))
        assertTrue(server.syncs.all { it.getJSONArray("changes").length() == 0 })
    }

    // An AI Multi that doesn't know subtasks and assignees yet, and learns.

    @Test
    fun anAiMultiFromBefore_getsNoSubtasks_andEverythingOnceItKnowsThem() = runBlocking {
        server.knows = emptySet()
        sharedTrip()
        phone.sync.sync()
        assertEquals("It says nothing about its subtasks", setOf("Plan the trip"), titles())
        assertEquals(null to emptyList<ProjectMember>(), phone.task("Plan the trip").assigneeId to phone.project("Summer").members)

        val pack = add(Task(title = "Pack", parentUuid = "t1"))
        val party = add(Task(title = "Plan the party"))
        phone.edit(phone.task("Plan the trip")) { copy(description = "Two weeks") }
        phone.sync.sync()

        assertNull(server.item("task", pack.uuid))
        assertEquals(setOf("t1", party.uuid), lastSent().map { it.getString("id") }.toSet())
        for (change in lastSent()) assertEquals(emptySet<String>(), change.fieldNames() intersect setOf("parentId", "assigneeId"))
        val before = server.syncs.size
        phone.sync.onLeave()
        phone.settle()
        assertEquals("It isn't worth a request", before, server.syncs.size)

        server.knows = setOf(FakeSyncServer.SUBTASKS, FakeSyncServer.ASSIGNEES)
        phone.sync.sync()

        assertEquals(setOf("Plan the trip", "Book the hotel", "Pack", "Plan the party"), titles())
        assertEquals("t1" to "m2", phone.task("Book the hotel").let { it.parentUuid to it.assigneeId })
        assertEquals("m1" to "Two weeks", phone.task("Plan the trip").let { it.assigneeId to it.description })
        assertEquals(2, phone.project("Summer").members.size)
        assertEquals("t1" to "p1", onAiMulti(pack).let { it["parentId"] to it["projectId"] })
        assertEquals(emptySet<String>(), trashed())
        val learned = server.syncs.size
        phone.sync.sync()
        assertEquals("It read everything again only once", learned + 1, server.syncs.size)
        assertFalse(server.syncs.last().isNull("cursor"))
    }

    @Test
    fun anAiMultiThatForgetsAgain_leavesWhatThePhoneHas() = runBlocking {
        sharedTrip()
        phone.sync.sync()
        server.knows = emptySet()
        phone.edit(phone.task("Plan the trip")) { copy(title = "Plan the summer trip", assigneeId = "m2") }

        phone.sync.sync()

        assertEquals("Plan the summer trip" to "m1", server.item("task", "t1")!!.let { it["title"] to it["assigneeId"] })
        assertEquals("m2", phone.task("Plan the summer trip").assigneeId)
        assertEquals(2, phone.project("Summer").members.size)

        server.knows = setOf(FakeSyncServer.SUBTASKS, FakeSyncServer.ASSIGNEES)
        phone.sync.sync()

        assertEquals("m2", server.item("task", "t1")!!["assigneeId"])
        assertEquals("m2", phone.task("Plan the summer trip").assigneeId)
        assertEquals("t1", phone.task("Book the hotel").parentUuid)
    }

    // What was on the phone before it was connected (#743), and parents that AI Multi doesn't have.

    /** AI Multi can go back to a version from before, and the phone only hears of it in the answer to what it sent. */
    @Test
    fun aSubtaskSentToAnAiMultiThatForgotThem_isATaskOfItsOwn_onceItKnowsThemAgain() = runBlocking {
        sharedTrip()
        phone.sync.sync()
        server.knows = emptySet()
        val pack = add(Task(title = "Pack", parentUuid = "t1", assigneeId = "m1"))

        phone.sync.sync()

        assertEquals("t1" to "m1", phone.task("Pack").let { it.parentUuid to it.assigneeId })

        server.knows = setOf(FakeSyncServer.SUBTASKS, FakeSyncServer.ASSIGNEES)
        server.put("task", pack.uuid, "title" to "Pack the bags")
        phone.sync.sync()

        val byItself = Triple(null, null, null)
        assertEquals("AI Multi took it for one", byItself, onAiMulti(pack).let { Triple(it["parentId"], it["projectId"], it["assigneeId"]) })
        assertEquals(byItself, phone.task("Pack the bags").let { Triple(it.parentUuid, it.projectUuid, it.assigneeId) })
        assertNull(phone.problem())
    }

    @Test
    fun theFirstUpload_offersSubtasks_onlyToAnAiMultiThatKnowsThem() = runBlocking {
        val trip = add(Task(title = "Plan the trip"))
        val hotel = add(Task(title = "Book the hotel", parentUuid = trip.uuid))
        server.put("project", "p1", "name" to "Theirs")
        server.knows = emptySet()
        phone.sync.sync()
        assertEquals(FirstUpload.Offered(ItemCounts(tasks = 1)), phone.status().firstUpload)
        assertEquals("The subtask isn't left alone in the lists", setOf("Theirs"), phone.listed())

        server.knows = setOf(FakeSyncServer.SUBTASKS, FakeSyncServer.ASSIGNEES)
        phone.sync.sync()
        assertEquals(FirstUpload.Offered(ItemCounts(tasks = 2)), phone.status().firstUpload)
        assertEquals(emptyList<FakeSyncServer.Item>(), server.inUse("task"))

        phone.upload()

        assertEquals(trip.uuid, onAiMulti(hotel)["parentId"])
        assertEquals(FirstUpload.Done(2), phone.status().firstUpload)
    }

    @Test
    fun aSubtaskAddedToATaskFromBeforeConnecting_takesItAlong_andNothingElse() = runBlocking {
        val home = phone.tasks.insertProject(Project(uuid = "", name = "Home", color = null))
        val trip = add(Task(title = "Plan the trip", projectUuid = home.uuid))
        add(Task(title = "From before", parentUuid = trip.uuid))
        listOf("p1", "p2").forEach { server.put("project", it, "name" to it) }
        // Until the first sync is done, what is on the phone is in the lists.
        server.pageSize = 1
        server.whileAnswering = { server.broken["/api/mobile/sync"] = 503 to "<html>No</html>" }
        phone.sync.sync()
        server.whileAnswering = {}
        server.broken.clear()
        val hotel = add(Task(title = "Book the hotel", parentUuid = trip.uuid))

        phone.sync.sync()

        assertEquals(trip.uuid to home.uuid, onAiMulti(hotel).let { it["parentId"] to it["projectId"] })
        assertEquals(setOf("Plan the trip", "Book the hotel"), server.inUse("task").map { it["title"] }.toSet())
        assertEquals(FirstUpload.Offered(ItemCounts(tasks = 1)), phone.status().firstUpload)
    }

    @Test
    fun aSubtaskWhoseTaskWasDeletedBeforeAiMultiHadIt_goesByItself_andStaysATaskOfItsOwn() = runBlocking {
        val home = phone.tasks.insertProject(Project(uuid = "", name = "Home", color = null))
        phone.sync.sync()
        val trip = add(Task(title = "Plan the trip", projectUuid = home.uuid))
        val hotel = add(Task(title = "Book the hotel", parentUuid = trip.uuid))
        phone.tasks.moveToTrash(trip.id)

        phone.sync.sync()

        assertNull(server.item("task", trip.uuid))
        assertEquals(null to home.uuid, onAiMulti(hotel).let { it["parentId"] to it["projectId"] })

        phone.tasks.restore(trip.id)
        server.put("task", hotel.uuid, "title" to "Book the inn", "projectId" to null)
        phone.sync.sync()

        assertEquals(home.uuid, onAiMulti(trip)["projectId"])
        assertEquals(null to null, onAiMulti(hotel).let { it["parentId"] to it["projectId"] })
        assertEquals(null to null, phone.task("Book the inn").let { it.parentUuid to it.projectUuid })
        assertNull(phone.problem())
    }

    @Test
    fun aTaskThatAiMultiRefuses_keepsItsSubtasksHere_untilItGoes() = runBlocking {
        phone.sync.sync()
        server.refusal = { _, fields -> "No parties.".takeIf { "party" in fields["title"].toString() } }
        val party = add(Task(title = "Plan the party"))
        phone.sync.sync()
        val cake = add(Task(title = "Order the cake", parentUuid = party.uuid))

        phone.sync.sync()

        assertNull(server.item("task", cake.uuid))
        assertEquals(listOf(RefusedItem("Plan the party", "No parties.")), phone.status().refused)

        phone.edit(phone.task("Plan the party")) { copy(title = "Plan the meeting") }
        phone.sync.sync()

        assertEquals(party.uuid, onAiMulti(cake)["parentId"])
        assertEquals(emptyList<RefusedItem>(), phone.status().refused)
    }
}

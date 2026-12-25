package com.example.multi.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.multi.Project
import com.example.multi.ProjectMember
import com.example.multi.Task
import com.example.multi.data.attachments.PrivateAttachedFiles
import com.example.multi.testutil.row
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Subtasks, and who a task is assigned to (#855), as [RoomTasksRepository] keeps them. */
@RunWith(RobolectricTestRunner::class)
class RoomSubtasksTest {

    private lateinit var db: EventDatabase
    private lateinit var repository: RoomTasksRepository
    private var clock = 1_000_000L

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomTasksRepository(db, PrivateAttachedFiles(context), ioDispatcher = Dispatchers.Unconfined, now = { clock })
    }

    @After
    fun tearDown() = db.close()

    private suspend fun tasks() = repository.observeTasks().first()
    private suspend fun task(title: String) = tasks().single { it.title == title }
    private suspend fun add(task: Task): Task = checkNotNull(repository.getTask(repository.insert(task)))

    /** A project with these people in it, as sync saves them, by ID and name. */
    private suspend fun shared(name: String, vararg members: Pair<String, String>): Project {
        val project = repository.insertProject(Project(uuid = "", name = name, color = null))
        db.syncDao().saveMembers(members.map { (id, member) -> ProjectMemberEntity(project.uuid, id, member) })
        return project
    }

    @Test
    fun aSubtask_isInItsParentsProject_andStaysThere() = runBlocking {
        val home = shared("Home")
        val work = shared("Work")
        val garden = repository.createLabel("Garden", home.uuid)
        val bug = repository.createLabel("Bug", work.uuid)
        val trip = add(Task(title = "Plan the trip", projectUuid = home.uuid))

        val hotel = add(
            Task(title = "Book the hotel", parentUuid = trip.uuid, projectUuid = work.uuid, labelUuids = setOf(garden.uuid, bug.uuid))
        )

        assertEquals(trip.uuid to home.uuid, hotel.parentUuid to hotel.projectUuid)
        assertEquals(setOf(garden.uuid), hotel.labelUuids)

        repository.update(hotel.copy(title = "Book the hostel", projectUuid = work.uuid, parentUuid = null), from = hotel)

        assertEquals(hotel.copy(title = "Book the hostel"), repository.getTask(hotel.id))
    }

    @Test
    fun aSubtask_cantHaveSubtasks() = runBlocking {
        val trip = add(Task(title = "Plan the trip"))
        val hotel = add(Task(title = "Book the hotel", parentUuid = trip.uuid))

        assertThrows(IllegalStateException::class.java) {
            runBlocking { repository.insert(Task(title = "Compare prices", parentUuid = hotel.uuid)) }
        }

        assertEquals(2, tasks().size)
    }

    @Test
    fun aTaskThatMovesToAnotherProject_takesItsSubtasks_withoutTheirLabelsAndAssignees() = runBlocking {
        val home = shared("Home", "m1" to "Ana")
        val work = shared("Work", "m2" to "Leo")
        val garden = repository.createLabel("Garden", home.uuid)
        val trip = add(Task(title = "Plan the trip", projectUuid = home.uuid, assigneeId = "m1"))
        val part = Task(title = "", parentUuid = trip.uuid, labelUuids = setOf(garden.uuid), assigneeId = "m1")
        val hotel = add(part.copy(title = "Book the hotel"))
        val pack = add(part.copy(title = "Pack"))
        val other = add(Task(title = "Water the plants", projectUuid = home.uuid, assigneeId = "m1"))
        repository.moveToTrash(pack.id)
        clock = 2_000_000L

        repository.update(trip.copy(projectUuid = work.uuid), from = trip)

        val moved = repository.getTask(trip.id)!!
        assertEquals(work.uuid to null, moved.projectUuid to moved.assigneeId)
        assertEquals(
            hotel.copy(projectUuid = work.uuid, labelUuids = emptySet(), assigneeId = null, updatedAt = 2_000_000L),
            repository.getTask(hotel.id),
        )
        assertEquals("So that sync sends it", 2_000_000L, db.row("tasks", hotel.id, "updatedAt")["updatedAt"])
        assertEquals("The one in the trash too", work.uuid, repository.observeTrash().first().single().task.projectUuid)
        assertEquals(other, repository.getTask(other.id))
    }

    @Test
    fun aTask_isOnlyAssignedToSomeoneInItsProject() = runBlocking {
        val home = shared("Home", "m2" to "leo", "m1" to "Ana")
        val work = shared("Work", "m3" to "Mia")
        assertEquals(
            "The people in a project, by name",
            listOf(ProjectMember("m1", "Ana"), ProjectMember("m2", "leo")),
            repository.observeProjects().first().single { it.uuid == home.uuid }.members,
        )

        val sink = add(Task(title = "Fix the sink", projectUuid = home.uuid, assigneeId = "m1"))
        assertEquals("m1", sink.assigneeId)
        assertNull(add(Task(title = "In another project", projectUuid = home.uuid, assigneeId = "m3")).assigneeId)
        assertNull(add(Task(title = "In none", assigneeId = "m1")).assigneeId)

        suspend fun edited(change: Task.() -> Task): Task {
            val task = repository.getTask(sink.id)!!
            repository.update(task.change(), from = task)
            return repository.getTask(sink.id)!!
        }
        assertEquals("m2", edited { copy(assigneeId = "m2") }.assigneeId)
        assertNull(edited { copy(assigneeId = "m3") }.assigneeId)
        assertEquals("m3", edited { copy(projectUuid = work.uuid, assigneeId = "m3") }.assigneeId)
        assertNull("Who is in one project isn't in the other", edited { copy(projectUuid = home.uuid) }.assigneeId)
    }

    @Test
    fun someoneThePhoneHasntHeardOf_staysAssigned_whenTheRestIsEdited() = runBlocking {
        val home = shared("Home", "m1" to "Ana")
        val sink = add(Task(title = "Fix the sink", projectUuid = home.uuid))
        // As sync writes it, before it hears who is new in the project.
        db.taskDao().update(checkNotNull(db.taskDao().getTask(sink.id)).copy(assigneeId = "m9"))
        val opened = repository.getTask(sink.id)!!

        repository.update(opened.copy(title = "Fix the tap"), from = opened)

        assertEquals("Fix the tap" to "m9", repository.getTask(sink.id)!!.let { it.title to it.assigneeId })
    }

    @Test
    fun theSubtasksOfADeletedTask_stayInUse_andAreItsSubtasksOnceItIsBack() = runBlocking {
        val trip = add(Task(title = "Plan the trip"))
        val hotel = add(Task(title = "Book the hotel", parentUuid = trip.uuid))

        repository.moveToTrash(trip.id)
        assertEquals(listOf(hotel), tasks())
        val late = add(Task(title = "Pack", parentUuid = trip.uuid))
        assertEquals("One added while it was being deleted too", trip.uuid, late.parentUuid)

        repository.restore(trip.id)
        assertEquals(setOf(trip, hotel, late), tasks().toSet())

        repository.moveToTrash(trip.id)
        repository.deleteForever(trip.id)
        assertEquals(
            "Nothing else is deleted with it, and they are tasks of their own now",
            setOf(hotel.copy(parentUuid = null), late.copy(parentUuid = null)), tasks().toSet(),
        )
        assertNull("It has no parent to go under", add(Task(title = "Buy tickets", parentUuid = trip.uuid)).parentUuid)
    }

    @Test
    fun aSubtaskDeletedForGood_keepsNeitherItsParentNorItsAssignee() = runBlocking {
        val home = shared("Home", "m1" to "Ana")
        val trip = add(Task(title = "Plan the trip", projectUuid = home.uuid))
        val hotel = add(Task(title = "Book the hotel", parentUuid = trip.uuid, assigneeId = "m1"))
        assertEquals("m1", task("Book the hotel").assigneeId)
        repository.moveToTrash(hotel.id)

        repository.deleteForever(hotel.id)

        assertEquals(
            mapOf("title" to "", "projectUuid" to null, "parentUuid" to null, "assigneeId" to null, "purged" to 1L),
            db.row("tasks", hotel.id, "title", "projectUuid", "parentUuid", "assigneeId", "purged"),
        )
    }
}

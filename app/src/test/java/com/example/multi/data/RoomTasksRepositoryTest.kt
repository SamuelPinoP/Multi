package com.example.multi.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.TaskStatus
import com.example.multi.TrashedTask
import com.example.multi.data.attachments.AttachedFiles
import com.example.multi.data.attachments.PrivateAttachedFiles
import com.example.multi.testutil.UUID_V4
import com.example.multi.testutil.attach
import com.example.multi.testutil.row
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class RoomTasksRepositoryTest {

    private lateinit var db: EventDatabase
    private lateinit var repository: RoomTasksRepository
    private lateinit var attachedFiles: AttachedFiles
    private var clock = 1_000_000L
    private val day = 24L * 60 * 60 * 1000

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        attachedFiles = PrivateAttachedFiles(context)
        repository = RoomTasksRepository(db, attachedFiles, ioDispatcher = Dispatchers.Unconfined, now = { clock })
    }

    @After
    fun tearDown() = db.close()

    private val bills = Task(
        title = "Pay the electricity bill",
        description = "Before the 10th",
        status = TaskStatus.IN_PROGRESS,
        priority = TaskPriority.URGENT,
        dueDate = LocalDate.of(2026, 12, 10),
    )

    /** The task's row as SQLite has it, whether it is in use, in the trash or a tombstone. */
    private fun saved(id: Long) = db.row(
        "tasks", id, "title", "description", "status", "priority", "dueDate", "completedAt", "createdAt",
        "uuid", "updatedAt", "deletedAt", "purged",
    )

    private fun uuidOf(id: Long) = saved(id)["uuid"] as String

    private suspend fun tasks() = repository.observeTasks().first()

    private suspend fun trash() = repository.observeTrash().first()

    @Test
    fun insert_savesEveryField_withAiMultisNamesForStatusAndPriority() = runBlocking {
        val id = repository.insert(bills)

        val task = bills.copy(id = id, createdAt = 1_000_000L, uuid = uuidOf(id), updatedAt = 1_000_000L)
        assertEquals(task, repository.getTask(id))
        assertEquals(listOf(task), tasks())
        val row = saved(id)
        assertEquals(
            mapOf(
                "title" to "Pay the electricity bill", "description" to "Before the 10th", "status" to "IN_PROGRESS",
                "priority" to "URGENT", "dueDate" to "2026-12-10", "completedAt" to null, "createdAt" to 1_000_000L,
                "updatedAt" to 1_000_000L, "deletedAt" to null, "purged" to 0L,
            ),
            row - "uuid",
        )
        assertTrue(row["uuid"].toString(), UUID_V4.matches(row["uuid"] as String))
    }

    @Test
    fun insert_givesEachTaskItsOwnUuid_andTakesNoIdOrTimesFromTheModel() = runBlocking {
        val first = repository.insert(Task(id = 40, title = "One", completedAt = 5, createdAt = 6, updatedAt = 7))
        val second = repository.insert(Task(title = "Two"))

        assertNotEquals(40L, first)
        assertNotEquals(saved(first)["uuid"], saved(second)["uuid"])
        assertEquals(
            mapOf("completedAt" to null, "createdAt" to 1_000_000L, "updatedAt" to 1_000_000L),
            saved(first).filterKeys { it in setOf("completedAt", "createdAt", "updatedAt") },
        )
    }

    @Test
    fun insert_aTaskThatIsAlreadyDone_completesItNow() = runBlocking {
        val id = repository.insert(Task(title = "Done before it was written down", status = TaskStatus.DONE))

        assertEquals(1_000_000L, repository.getTask(id)!!.completedAt)
    }

    @Test
    fun update_savesTheEdits_andKeepsTheUuidAndWhenItWasCreated() = runBlocking {
        val id = repository.insert(bills)
        val uuid = saved(id)["uuid"]
        clock = 2_000_000L

        repository.update(
            Task(
                id = id, title = "Pay the gas bill", description = "", status = TaskStatus.TODO,
                priority = TaskPriority.LOW, dueDate = null, createdAt = 7,
            ),
            from = bills,
        )

        assertEquals(
            Task(
                id = id, title = "Pay the gas bill", priority = TaskPriority.LOW, createdAt = 1_000_000L, uuid = uuidOf(id),
                updatedAt = 2_000_000L,
            ),
            repository.getTask(id),
        )
        assertEquals(uuid, saved(id)["uuid"])
        assertEquals(2_000_000L, saved(id)["updatedAt"])
    }

    @Test
    fun update_keepsWhatSyncSavedMeanwhile_whereThePersonChangedNothing() = runBlocking {
        val id = repository.insert(bills)
        val opened = repository.getTask(id)!!
        clock = 2_000_000L
        // As sync writes it: done on AI Multi, with another title.
        repository.update(opened.copy(title = "From AI Multi", status = TaskStatus.DONE), from = opened)
        clock = 3_000_000L

        repository.update(opened.copy(description = "Edited", priority = TaskPriority.LOW), from = opened)

        val saved = repository.getTask(id)!!
        assertEquals("From AI Multi" to "Edited", saved.title to saved.description)
        assertEquals(TaskStatus.DONE to TaskPriority.LOW, saved.status to saved.priority)
        assertEquals("It was done when AI Multi said so", 2_000_000L, saved.completedAt)
        assertEquals(opened.dueDate, saved.dueDate)
    }

    @Test
    fun setStatus_done_completesTheTaskNow_andKeepsThatTimeWhileItStaysDone() = runBlocking {
        val id = repository.insert(bills)
        clock = 2_000_000L

        repository.setStatus(id, TaskStatus.DONE)

        assertEquals(TaskStatus.DONE to 2_000_000L, repository.getTask(id)!!.let { it.status to it.completedAt })
        assertEquals(2_000_000L, saved(id)["updatedAt"])

        // Done again, or edited while done: it was still completed when it was first done.
        clock = 3_000_000L
        repository.setStatus(id, TaskStatus.DONE)
        repository.update(repository.getTask(id)!!.copy(title = "Paid the electricity bill"), from = bills)

        assertEquals(2_000_000L, repository.getTask(id)!!.completedAt)
        assertEquals(3_000_000L, saved(id)["updatedAt"])
    }

    @Test
    fun reopeningATask_clearsWhenItWasCompleted_whetherFromTheListOrTheEditor() = runBlocking {
        val fromList = repository.insert(Task(title = "Return the library books", status = TaskStatus.DONE))
        val fromEditor = repository.insert(Task(title = "Buy groceries", status = TaskStatus.DONE))
        clock = 2_000_000L

        repository.setStatus(fromList, TaskStatus.TODO)
        repository.getTask(fromEditor)!!.let { repository.update(it.copy(status = TaskStatus.IN_PROGRESS), from = it) }

        assertEquals(TaskStatus.TODO to null, repository.getTask(fromList)!!.let { it.status to it.completedAt })
        assertEquals(TaskStatus.IN_PROGRESS to null, repository.getTask(fromEditor)!!.let { it.status to it.completedAt })
    }

    @Test
    fun update_toDone_completesTheTaskNow() = runBlocking {
        val id = repository.insert(bills)
        clock = 2_000_000L

        repository.update(bills.copy(id = id, status = TaskStatus.DONE), from = bills)

        assertEquals(2_000_000L, repository.getTask(id)!!.completedAt)
    }

    @Test
    fun moveToTrash_marksTheTaskDeleted_soTheListNoLongerShowsIt() = runBlocking {
        val id = repository.insert(bills)
        val kept = repository.insert(Task(title = "Buy groceries"))
        val uuid = saved(id)["uuid"]
        clock = 2_000_000L

        repository.moveToTrash(id)

        assertNull(repository.getTask(id))
        assertEquals(listOf(kept), tasks().map { it.id })
        val row = saved(id)
        assertEquals(
            mapOf("title" to "Pay the electricity bill", "uuid" to uuid, "updatedAt" to 2_000_000L, "deletedAt" to 2_000_000L, "purged" to 0L),
            row.filterKeys { it in setOf("title", "uuid", "updatedAt", "deletedAt", "purged") },
        )
    }

    @Test
    fun aTaskInTheTrash_staysThere_whenItIsEditedOrCompletedOrDeletedAgain() = runBlocking {
        val id = repository.insert(bills)
        clock = 2_000_000L
        repository.moveToTrash(id)
        val inTrash = saved(id)
        clock = 3_000_000L

        // As an editor or a row tap that was still open when the task went to the trash.
        repository.update(bills.copy(id = id, title = "Edited"), from = bills)
        repository.setStatus(id, TaskStatus.DONE)
        repository.moveToTrash(id)

        assertEquals(inTrash, saved(id))
        assertTrue(tasks().isEmpty())
    }

    @Test
    fun restore_bringsTheTaskBackAsItWas_withItsIdAndUuid() = runBlocking {
        val id = repository.insert(bills)
        val uuid = saved(id)["uuid"]
        repository.moveToTrash(id)
        clock = 2_000_000L

        repository.restore(id)

        assertEquals(bills.copy(id = id, createdAt = 1_000_000L, uuid = uuidOf(id), updatedAt = 2_000_000L), repository.getTask(id))
        assertEquals(
            mapOf("uuid" to uuid, "updatedAt" to 2_000_000L, "deletedAt" to null, "purged" to 0L),
            saved(id).filterKeys { it in setOf("uuid", "updatedAt", "deletedAt", "purged") },
        )
    }

    @Test
    fun observeTrash_listsTheDeletedTasksAsTheyWere_theLastOneDeletedFirst() = runBlocking {
        val first = repository.insert(bills)
        val second = repository.insert(Task(title = "Buy groceries"))
        repository.insert(Task(title = "Renew the car insurance"))
        assertTrue(trash().isEmpty())
        clock = 2_000_000L
        repository.moveToTrash(first)
        clock = 3_000_000L
        repository.moveToTrash(second)

        assertEquals(
            listOf(
                TrashedTask(
                    Task(id = second, title = "Buy groceries", createdAt = 1_000_000L, uuid = uuidOf(second), updatedAt = 3_000_000L),
                    deleted = 3_000_000L,
                ),
                TrashedTask(
                    bills.copy(id = first, createdAt = 1_000_000L, uuid = uuidOf(first), updatedAt = 2_000_000L),
                    deleted = 2_000_000L,
                ),
            ),
            trash(),
        )

        repository.restore(second)
        assertEquals(listOf(first), trash().map { it.task.id })
    }

    @Test
    fun deleteForever_leavesATombstoneOfThatTask_andKeepsTheRestOfTheTrash() = runBlocking {
        val id = repository.insert(bills.copy(status = TaskStatus.DONE))
        val other = repository.insert(Task(title = "Buy groceries"))
        val uuid = saved(id)["uuid"]
        clock = 2_000_000L
        repository.moveToTrash(id)
        repository.moveToTrash(other)
        clock = 3_000_000L

        repository.deleteForever(id)

        // Its uuid and when it was deleted stay, so sync can tell AI Multi; nothing else does.
        assertEquals(
            mapOf(
                "title" to "", "description" to "", "status" to "TODO", "priority" to "NONE", "dueDate" to null,
                "completedAt" to null, "createdAt" to 1_000_000L, "uuid" to uuid, "updatedAt" to 3_000_000L,
                "deletedAt" to 2_000_000L, "purged" to 1L,
            ),
            saved(id),
        )
        assertEquals(listOf(other), trash().map { it.task.id })
    }

    @Test
    fun deleteForever_leavesATaskThatIsNotInTheTrashAsItIs() = runBlocking {
        val id = repository.insert(bills)
        val before = saved(id)
        clock = 2_000_000L

        // As when sync took it out of the trash just before the person deleted it.
        repository.deleteForever(id)

        assertEquals(before, saved(id))
        assertEquals(listOf(id), tasks().map { it.id })
    }

    @Test
    fun emptyTrash_deletesForGoodEveryTaskInTheTrash_andNoneInUse() = runBlocking {
        val first = repository.insert(bills)
        val second = repository.insert(Task(title = "Buy groceries"))
        val inUse = repository.insert(Task(title = "Renew the car insurance"))
        repository.moveToTrash(first)
        clock += day
        repository.moveToTrash(second)

        repository.emptyTrash()

        assertTrue(trash().isEmpty())
        listOf(first, second).forEach { assertEquals(mapOf("title" to "", "purged" to 1L), db.row("tasks", it, "title", "purged")) }
        assertEquals(listOf(inUse), tasks().map { it.id })
    }

    @Test
    fun purgeExpiredTrash_deletesForGoodTheTasksInTheTrashForOver30Days_asTombstones() = runBlocking {
        val old = repository.insert(bills.copy(status = TaskStatus.DONE))
        val recent = repository.insert(Task(title = "Buy groceries"))
        val inUse = repository.insert(Task(title = "Renew the car insurance"))
        val uuid = saved(old)["uuid"]
        repository.moveToTrash(old)
        clock += 2 * day
        repository.moveToTrash(recent)
        clock = 1_000_000L + 31 * day

        repository.purgeExpiredTrash()

        // Its uuid and when it was deleted stay, so sync can tell AI Multi; nothing else does.
        assertEquals(
            mapOf(
                "title" to "", "description" to "", "status" to "TODO", "priority" to "NONE", "dueDate" to null,
                "completedAt" to null, "createdAt" to 1_000_000L, "uuid" to uuid, "updatedAt" to clock,
                "deletedAt" to 1_000_000L, "purged" to 1L,
            ),
            saved(old),
        )
        assertEquals(0L, saved(recent)["purged"])
        assertEquals(listOf(recent), trash().map { it.task.id })
        assertEquals(listOf(inUse), tasks().map { it.id })
    }

    @Test
    fun attachedFiles_stayWhileTheTaskCanComeBack_andGoWithItForGood() = runBlocking {
        val id = repository.insert(bills)
        val onlyHere = db.attach(attachedFiles, "task", uuidOf(id))
        val onAiMulti = db.attach(attachedFiles, "task", uuidOf(id), attached = true)
        val other = db.attach(attachedFiles, "task", uuidOf(repository.insert(Task(title = "Buy groceries"))))

        repository.moveToTrash(id)
        assertEquals(setOf(onlyHere, onAiMulti, other), attachedFiles.list())
        repository.deleteForever(id)

        assertEquals("AI Multi says when the one that it has can go", setOf(onAiMulti, other), attachedFiles.list())
        assertEquals(listOf(other), db.attachmentDao().getKnown())
    }

    @Test
    fun attachedFiles_goWithTheTrashOfOver30Days() = runBlocking {
        val id = repository.insert(bills)
        db.attach(attachedFiles, "task", uuidOf(id))
        repository.moveToTrash(id)
        clock += 31 * day

        repository.purgeExpiredTrash()

        assertTrue(attachedFiles.list().isEmpty())
    }

    @Test
    fun aTombstone_neverComesBack() = runBlocking {
        val id = repository.insert(bills)
        repository.moveToTrash(id)
        clock += 31 * day
        repository.purgeExpiredTrash()
        val tombstone = saved(id)
        clock += day

        repository.restore(id)
        repository.update(bills.copy(id = id), from = bills)
        repository.setStatus(id, TaskStatus.DONE)
        repository.purgeExpiredTrash()
        repository.deleteForever(id)
        repository.emptyTrash()

        assertEquals(tombstone, saved(id))
        assertTrue(tasks().isEmpty())
        assertTrue(trash().isEmpty())
    }
}

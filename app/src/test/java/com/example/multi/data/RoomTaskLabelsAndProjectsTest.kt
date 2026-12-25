package com.example.multi.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.multi.LABELS_PER_SCOPE_MAX
import com.example.multi.Label
import com.example.multi.LabelColor
import com.example.multi.Project
import com.example.multi.ProjectStatus
import com.example.multi.Task
import com.example.multi.data.attachments.PrivateAttachedFiles
import com.example.multi.testutil.UUID_V4
import com.example.multi.testutil.row
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The labels and projects that organize tasks, as [RoomTasksRepository] keeps them. */
@RunWith(RobolectricTestRunner::class)
class RoomTaskLabelsAndProjectsTest {

    private lateinit var db: EventDatabase
    private lateinit var repository: RoomTasksRepository
    private var clock = 1_000_000L
    private val day = 24L * 60 * 60 * 1000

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

    private fun idOf(table: String, uuid: String): Long =
        db.query("SELECT id FROM `$table` WHERE uuid = ?", arrayOf(uuid)).use { it.moveToFirst(); it.getLong(0) }

    /** The label's row as SQLite has it, whether it is in use or a tombstone. */
    private fun savedLabel(uuid: String) = db.row(
        "labels", idOf("labels", uuid), "name", "color", "projectUuid", "createdAt", "uuid", "updatedAt", "deletedAt", "purged",
    )

    private fun savedProject(uuid: String) = db.row(
        "projects", idOf("projects", uuid), "name", "description", "color", "status", "priority", "createdAt", "uuid",
        "updatedAt", "deletedAt", "purged",
    )

    private fun savedTask(id: Long) = db.row("tasks", id, "projectUuid", "updatedAt", "purged")

    private fun uuidOf(id: Long) = db.row("tasks", id, "uuid")["uuid"] as String

    private fun labelRows(): List<Pair<String, String>> =
        db.query("SELECT taskUuid, labelUuid FROM task_labels ORDER BY labelUuid", null).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0) to cursor.getString(1)) }
        }

    private suspend fun labels() = repository.observeLabels().first()

    private suspend fun projectNamed(name: String) = repository.insertProject(Project(uuid = "", name = name, color = null))

    @Test
    fun createLabel_savesItInItsScope_withAUuid_andTheFirstPaletteColorThatScopeIsntUsing() = runBlocking {
        val bug = repository.createLabel("Bug", projectUuid = null)
        val home = repository.createLabel("Home", projectUuid = null)
        val work = projectNamed("Work")
        val inWork = repository.createLabel("Bug", projectUuid = work.uuid)

        assertEquals(Label(bug.uuid, "Bug", "#0f9488"), bug)
        assertEquals("#2563eb", home.color)
        // A project's labels pick their colors apart from the personal ones.
        assertEquals(Label(inWork.uuid, "Bug", "#0f9488", work.uuid), inWork)
        assertEquals(
            mapOf(
                "name" to "Bug", "color" to "#0f9488", "projectUuid" to null, "createdAt" to 1_000_000L,
                "updatedAt" to 1_000_000L, "deletedAt" to null, "purged" to 0L,
            ),
            savedLabel(bug.uuid) - "uuid",
        )
        assertTrue(bug.uuid, UUID_V4.matches(bug.uuid))
        assertEquals(listOf(bug, inWork, home), labels())
    }

    @Test
    fun createLabel_cleansTheName_andRejectsAnEmptyOrTooLongOne() = runBlocking {
        assertEquals("Needs review", repository.createLabel("  Needs   review ", projectUuid = null).name)

        for (name in listOf("", "   ", "x".repeat(41))) {
            val error = assertThrows(NameRejectedException::class.java) { runBlocking { repository.createLabel(name, null) } }
            assertEquals("Give the label a name of up to 40 characters.", error.message)
        }
        assertEquals(listOf("Needs review"), labels().map { it.name })
    }

    @Test
    fun labelNames_areUniqueInTheirScope_ignoringCase() = runBlocking {
        val bug = repository.createLabel("Bug", projectUuid = null)
        val home = repository.createLabel("Home", projectUuid = null)
        val work = projectNamed("Work")

        val taken = assertThrows(NameRejectedException::class.java) { runBlocking { repository.createLabel(" bug", null) } }
        assertEquals("“Bug” already exists.", taken.message)
        assertThrows(NameRejectedException::class.java) { runBlocking { repository.renameLabel(home.uuid, "BUG") } }

        // The same name is fine in another scope, and a label can change its own case.
        repository.createLabel("bug", projectUuid = work.uuid)
        repository.renameLabel(bug.uuid, "BUG")

        assertEquals(listOf("BUG", "bug", "Home"), labels().map { it.name })
    }

    @Test
    fun aScope_hasAtMost100Labels() = runBlocking {
        repeat(LABELS_PER_SCOPE_MAX) { repository.createLabel("Label $it", projectUuid = null) }

        val error = assertThrows(NameRejectedException::class.java) { runBlocking { repository.createLabel("One more", null) } }

        assertEquals("There are already 100 labels here. Delete one first.", error.message)
        // Once every color is in use, new labels go round the palette again.
        val colors = labels().associate { it.name to it.color }
        assertEquals(
            (0 until LABELS_PER_SCOPE_MAX).map { LabelColor.entries[it % LabelColor.entries.size].value },
            (0 until LABELS_PER_SCOPE_MAX).map { colors.getValue("Label $it") },
        )
    }

    @Test
    fun renameAndRecolor_changeTheLabel_andWhenItChanged() = runBlocking {
        val label = repository.createLabel("Bug", projectUuid = null)
        clock = 2_000_000L

        repository.renameLabel(label.uuid, "  Defect ")
        clock = 3_000_000L
        repository.recolorLabel(label.uuid, LabelColor.AMBER)

        assertEquals(listOf(label.copy(name = "Defect", color = "#d97706")), labels())
        assertEquals(3_000_000L to 1_000_000L, savedLabel(label.uuid).let { it["updatedAt"] to it["createdAt"] })
    }

    @Test
    fun aTask_getsOnlyTheLabelsInUseInItsScope() = runBlocking {
        val personal = repository.createLabel("Errand", projectUuid = null)
        val work = projectNamed("Work")
        val workLabel = repository.createLabel("Client", projectUuid = work.uuid)
        val both = setOf(personal.uuid, workLabel.uuid, "no-such-label")

        val id = repository.insert(Task(title = "Call the bank", labelUuids = both))
        assertEquals(setOf(personal.uuid), repository.getTask(id)!!.labelUuids)

        // Moved into a project, it takes that project's labels and drops its personal ones, as on AI Multi.
        repository.getTask(id)!!.let { repository.update(it.copy(projectUuid = work.uuid, labelUuids = both), from = it) }
        assertEquals(work.uuid to setOf(workLabel.uuid), repository.getTask(id)!!.let { it.projectUuid to it.labelUuids })
        assertEquals(
            listOf(
                Task(
                    id = id, title = "Call the bank", createdAt = 1_000_000L, projectUuid = work.uuid, labelUuids = setOf(workLabel.uuid),
                    uuid = uuidOf(id), updatedAt = 1_000_000L,
                ),
            ),
            repository.observeTasks().first(),
        )
    }

    @Test
    fun labelsThatSyncAddedMeanwhile_stay_whenThePersonChangesTheOthers() = runBlocking {
        val (bills, errand, urgent) = listOf("Bills", "Errand", "Urgent").map { repository.createLabel(it, projectUuid = null).uuid }
        val id = repository.insert(Task(title = "Call the bank", labelUuids = setOf(bills)))
        val opened = repository.getTask(id)!!
        repository.update(opened.copy(labelUuids = setOf(bills, urgent)), from = opened) // As sync writes it.

        repository.update(opened.copy(labelUuids = setOf(errand)), from = opened)

        assertEquals(setOf(errand, urgent), repository.getTask(id)!!.labelUuids)
    }

    @Test
    fun aTask_carriesAtMost20Labels() = runBlocking {
        val labels = (1..21).map { repository.createLabel("Label $it", projectUuid = null).uuid }

        val id = repository.insert(Task(title = "Overlabeled", labelUuids = labels.toCollection(LinkedHashSet())))

        assertEquals(labels.take(20).toSet(), repository.getTask(id)!!.labelUuids)
    }

    @Test
    fun aTask_isInAtMostOneProject_andOnlyInOneThatIsInUse() = runBlocking {
        val home = projectNamed("Home")
        val work = projectNamed("Work")
        val id = repository.insert(Task(title = "Fix the sink", projectUuid = home.uuid))
        val lost = repository.insert(Task(title = "Nowhere", projectUuid = "no-such-project"))

        repository.getTask(id)!!.let { repository.update(it.copy(projectUuid = work.uuid), from = it) }

        assertEquals(work.uuid, repository.getTask(id)!!.projectUuid)
        assertNull(repository.getTask(lost)!!.projectUuid)
        assertEquals(work.uuid, savedTask(id)["projectUuid"])
    }

    @Test
    fun aTask_keepsItsProjectAndLabels_throughTheTrashAndBack() = runBlocking {
        val work = projectNamed("Work")
        val label = repository.createLabel("Client", projectUuid = work.uuid)
        val task = Task(title = "Send the invoice", projectUuid = work.uuid, labelUuids = setOf(label.uuid))
        val id = repository.insert(task)

        repository.moveToTrash(id)
        repository.restore(id)

        assertEquals(task.copy(id = id, createdAt = 1_000_000L, uuid = uuidOf(id), updatedAt = 1_000_000L), repository.getTask(id))
    }

    @Test
    fun deleteLabel_takesItOffEveryTask_marksThoseTasksChanged_andLeavesATombstone() = runBlocking {
        val bug = repository.createLabel("Bug", projectUuid = null)
        val home = repository.createLabel("Home", projectUuid = null)
        val inUse = repository.insert(Task(title = "Fix the sink", labelUuids = setOf(bug.uuid, home.uuid)))
        val inTrash = repository.insert(Task(title = "Old bug", labelUuids = setOf(bug.uuid)))
        val untouched = repository.insert(Task(title = "Water the plants", labelUuids = setOf(home.uuid)))
        repository.moveToTrash(inTrash)
        clock = 2_000_000L

        repository.deleteLabel(bug.uuid)

        assertEquals(listOf(home), labels())
        assertEquals(setOf(home.uuid), repository.getTask(inUse)!!.labelUuids)
        assertEquals(
            listOf(2_000_000L, 2_000_000L, 1_000_000L),
            listOf(inUse, inTrash, untouched).map { savedTask(it)["updatedAt"] },
        )
        assertTrue(labelRows().none { it.second == bug.uuid })
        // Its uuid and when it was deleted stay, so sync can tell AI Multi; its name doesn't.
        assertEquals(
            mapOf(
                "name" to "", "color" to "#0f9488", "projectUuid" to null, "createdAt" to 1_000_000L, "uuid" to bug.uuid,
                "updatedAt" to 2_000_000L, "deletedAt" to 2_000_000L, "purged" to 1L,
            ),
            savedLabel(bug.uuid),
        )
        repository.restore(inTrash)
        assertEquals(emptySet<String>(), repository.getTask(inTrash)!!.labelUuids)
    }

    @Test
    fun aDeletedLabel_staysDeleted_andItsNameIsFreeAgain() = runBlocking {
        val bug = repository.createLabel("Bug", projectUuid = null)
        repository.deleteLabel(bug.uuid)
        val tombstone = savedLabel(bug.uuid)
        clock = 2_000_000L

        repository.renameLabel(bug.uuid, "Defect")
        repository.recolorLabel(bug.uuid, LabelColor.RED)
        repository.deleteLabel(bug.uuid)
        val again = repository.createLabel("Bug", projectUuid = null)

        assertEquals(tombstone, savedLabel(bug.uuid))
        assertNotEquals(bug.uuid, again.uuid)
        assertEquals(listOf(again), labels())
    }

    @Test
    fun purgeExpiredTrash_takesTheLabelsAndProjectOffTheTasksItDeletesForGood() = runBlocking {
        val work = projectNamed("Work")
        val label = repository.createLabel("Client", projectUuid = work.uuid)
        val old = repository.insert(Task(title = "Old", projectUuid = work.uuid, labelUuids = setOf(label.uuid)))
        val kept = repository.insert(Task(title = "Kept", projectUuid = work.uuid, labelUuids = setOf(label.uuid)))
        val oldUuid = db.row("tasks", old, "uuid")["uuid"]
        repository.moveToTrash(old)
        clock += 31 * day

        repository.purgeExpiredTrash()

        assertEquals(mapOf("projectUuid" to null, "updatedAt" to clock, "purged" to 1L), savedTask(old))
        assertTrue(labelRows().none { it.first == oldUuid })
        assertEquals(setOf(label.uuid), repository.getTask(kept)!!.labelUuids)
    }

    @Test
    fun deletingForever_andEmptyingTheTrash_takeTheLabelsAndProjectOffTheTasksTheyDelete() = runBlocking {
        val work = projectNamed("Work")
        val label = repository.createLabel("Client", projectUuid = work.uuid)
        val (one, two, kept) = listOf("One", "Two", "Kept").map { title ->
            repository.insert(Task(title = title, projectUuid = work.uuid, labelUuids = setOf(label.uuid)))
        }
        val (_, twoUuid, keptUuid) = listOf(one, two, kept).map { db.row("tasks", it, "uuid")["uuid"] }
        repository.moveToTrash(one)
        repository.moveToTrash(two)
        clock = 2_000_000L

        // In the trash, they still have them.
        val trashed = repository.observeTrash().first().map { it.task }
        assertEquals(listOf(work.uuid, work.uuid), trashed.map { it.projectUuid })
        assertEquals(listOf(setOf(label.uuid), setOf(label.uuid)), trashed.map { it.labelUuids })

        repository.deleteForever(kept) // Not in the trash, so it keeps its own.
        repository.deleteForever(one)
        assertEquals(setOf(twoUuid, keptUuid), labelRows().map { it.first }.toSet())
        assertEquals(mapOf("projectUuid" to null, "updatedAt" to 2_000_000L, "purged" to 1L), savedTask(one))

        repository.emptyTrash()
        assertEquals(listOf(keptUuid), labelRows().map { it.first })
        assertEquals(mapOf("projectUuid" to null, "updatedAt" to 2_000_000L, "purged" to 1L), savedTask(two))
        assertEquals(work.uuid, repository.getTask(kept)!!.projectUuid)
    }

    @Test
    fun insertProject_savesItsNameColorAndStatus_withAUuidAndWhenItWasCreated() = runBlocking {
        val project = repository.insertProject(Project(uuid = "ignored", name = "  Home  ", color = "#2563EB"))

        assertEquals(Project(project.uuid, "Home", "#2563eb", updatedAt = 1_000_000L), project)
        assertTrue(project.uuid, UUID_V4.matches(project.uuid))
        assertEquals(
            mapOf(
                "name" to "Home", "description" to "", "color" to "#2563eb", "status" to "ACTIVE", "priority" to "NONE",
                "createdAt" to 1_000_000L, "updatedAt" to 1_000_000L, "deletedAt" to null, "purged" to 0L,
            ),
            savedProject(project.uuid) - "uuid",
        )
        assertEquals(listOf(project), repository.observeProjects().first())
    }

    @Test
    fun updateProject_renamesRecolorsCompletesAndArchives_andKeepsTheRest() = runBlocking {
        val project = projectNamed("Home")
        clock = 2_000_000L

        repository.updateProject(project.copy(name = "House", color = "#7c3aed", status = ProjectStatus.COMPLETED))
        assertEquals(
            listOf(Project(project.uuid, "House", "#7c3aed", ProjectStatus.COMPLETED, updatedAt = 2_000_000L)),
            repository.observeProjects().first(),
        )
        clock = 3_000_000L
        repository.updateProject(project.copy(name = "House", color = "#7c3aed", status = ProjectStatus.ARCHIVED))

        assertEquals(
            mapOf(
                "name" to "House", "description" to "", "color" to "#7c3aed", "status" to "ARCHIVED", "priority" to "NONE",
                "createdAt" to 1_000_000L, "uuid" to project.uuid, "updatedAt" to 3_000_000L, "deletedAt" to null, "purged" to 0L,
            ),
            savedProject(project.uuid),
        )
    }

    @Test
    fun projectNames_cantBeEmptyOrTooLong() = runBlocking {
        val project = projectNamed("Home")

        for (name in listOf(" ", "x".repeat(121))) {
            val created = assertThrows(NameRejectedException::class.java) {
                runBlocking { repository.insertProject(Project(uuid = "", name = name, color = null)) }
            }
            assertEquals("Give the project a name of up to 120 characters.", created.message)
            assertThrows(NameRejectedException::class.java) { runBlocking { repository.updateProject(project.copy(name = name)) } }
        }
        assertEquals(listOf(project), repository.observeProjects().first())
    }
}

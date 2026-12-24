package com.example.multi.data.sync

import com.example.multi.Event
import com.example.multi.LabelColor
import com.example.multi.Note
import com.example.multi.Project
import com.example.multi.ProjectStatus
import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.TaskStatus
import com.example.multi.data.NameRejectedException
import com.example.multi.testutil.FakeSyncServer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random

/**
 * Two phones and AI Multi all change the same things in any order, and sync
 * now and then, sometimes without hearing back. Both phones had something on
 * them before they were connected, and at some point their people let it go up.
 * The tests in [AiMultiSyncTest] and [FirstUploadTest] check the cases someone
 * thought of; this one looks for the others. Each run is a seed, so a failure
 * can be played again.
 */
@RunWith(RobolectricTestRunner::class)
class SyncConvergenceTest {

    @Test
    fun whateverHappens_everyoneEndsUpWithTheSame() {
        for (seed in SEEDS) Story(seed).use { story ->
            runBlocking {
                story.connect(before = story::onPhone)
                repeat(STEPS) { story.anything() }
                story.quiet()
                val onAiMulti = story.aiMulti()
                story.phones.forEachIndexed { i, phone ->
                    assertNull("Seed $seed, phone $i", phone.problem())
                    val onPhone = phone.everything(story.server)
                    val different = (onAiMulti.keys + onPhone.keys).filter { onAiMulti[it] != onPhone[it] }
                    assertEquals("Seed $seed, phone $i", different.associateWith { onAiMulti[it] }, different.associateWith { onPhone[it] })
                }
            }
        }
    }

    @Test
    fun whateverPeopleWriteInTheirNotes_isKeptSomewhere() {
        for (seed in SEEDS) Story(seed).use { story ->
            runBlocking {
                story.connect(before = story::write)
                repeat(STEPS) { story.writeOrSync() }
                story.quiet()
                val texts = story.server.inUse("note").map { it["content"].toString() }
                for (word in story.written) assertTrue("Seed $seed lost $word", texts.any { word in it })
                for (phone in story.phones) assertEquals("Seed $seed", texts.sorted(), phone.notes.getNotes().map { it.content }.sorted())
            }
        }
    }

    /** What happens in one run. */
    private class Story(seed: Int) : AutoCloseable {
        private val random = Random(seed)

        /** Of its own, so that what happened in a run before events had a start time (#769) still does. */
        private val times = Random(seed)
        val server = FakeSyncServer().also {
            it.pageSize = 7
            it.knows += FakeSyncServer.START_TIMES
        }
        private val synced = SyncedPhones(server)
        val phones = listOf(synced.add(), synced.add(clockError = 500_000L))
        private var made = 0

        /** Every word that was added to a note. */
        val written = mutableListOf<String>()

        override fun close() = synced.close()

        private fun word() = "W${++made}."
        private fun name() = "Name ${random.nextInt(6)}"
        private fun day() = LocalDate.of(2027, 1, 1 + random.nextInt(28))
        private fun time() = if (times.nextInt(3) == 0) null else LocalTime.of(times.nextInt(24), 15 * times.nextInt(4))
        private fun <T> List<T>.any(): T? = randomOrNull(random)

        /** Syncs, sometimes without hearing back, and [meanwhile] happens while AI Multi answers. */
        private suspend fun sync(phone: SyncedPhone, meanwhile: suspend () -> Unit) {
            server.losesNextAnswer = random.nextInt(4) == 0
            var happened = random.nextInt(3) > 0
            server.whileAnswering = {
                if (!happened) runBlocking { meanwhile() }
                happened = true
            }
            // The app may have been closed since, so sync knows only what the database kept.
            val sync = phone.newSync()
            if (random.nextInt(UPLOAD_ODDS) == 0) {
                sync.onUpload()
                phone.settle()
            } else if (random.nextBoolean()) {
                // What the person does while the app is open goes out by itself.
                sync.onOpen()
                phone.settle()
                phone.wait(random.nextLong(20_000))
                sync.onLeave()
                phone.settle()
            } else {
                sync.sync()
            }
            server.losesNextAnswer = false
            server.whileAnswering = {}
        }

        /** The first sync. What [before] does to a phone waits for the first upload. */
        suspend fun connect(before: suspend (SyncedPhone) -> Unit) = phones.forEach { phone ->
            repeat(STEPS_BEFORE) {
                synced.later(1_000)
                before(phone)
            }
            phone.sync.sync()
        }

        /** Nobody changes anything any more, everything went up, and everyone hears about everything. */
        suspend fun quiet() {
            phones.forEach { it.upload() }
            repeat(3) { phones.forEach { it.sync.sync() } }
        }

        suspend fun writeOrSync() {
            synced.later(1_000)
            val who = random.nextInt(5)
            if (who < 2) sync(phones[who]) { write(who + 2) } else write(who)
        }

        suspend fun write(phone: SyncedPhone) = write(phones.indexOf(phone) + 2)

        private suspend fun write(who: Int) {
            val word = word().also { written += it }
            if (who == 4) {
                val note = server.inUse("note").any()
                server.put("note", note?.id ?: "n$made", "title" to "Note", "content" to "${note?.get("content") ?: ""} $word".trim())
            } else {
                val notes = phones[who - 2].notes
                val note = notes.getNotes().any()
                if (note == null || random.nextInt(6) == 0) notes.insert(Note(header = "Note", content = word))
                else phones[who - 2].edit(note) { copy(content = "$content $word") }
            }
        }

        suspend fun anything() {
            synced.later(1_000)
            when (random.nextInt(7)) {
                0, 1 -> sync(phones[0]) { onPhone(phones[0]) }
                2, 3 -> sync(phones[1]) { onPhone(phones[1]) }
                4 -> if (random.nextInt(10) == 0) server.forgetOldChanges() else onAiMulti()
                else -> onPhone(phones[random.nextInt(2)])
            }
        }

        private fun onAiMulti() {
            val kind = listOf("project", "label", "task", "note", "event").random(random)
            val item = server.inUse(kind).any()
            val hasTrash = kind in setOf("task", "note", "event")
            when {
                item != null && random.nextInt(5) == 0 -> if (hasTrash && random.nextBoolean()) server.trash(kind, item.id) else server.purge(kind, item.id)
                else -> {
                    val id = if (item == null || random.nextBoolean()) "$kind${++made}" else item.id
                    val projectId = server.inUse("project").any()?.id
                    val labels = server.inUse("label").filter { it["projectId"] == projectId }.map { it.id }
                    when (kind) {
                        "project" -> {
                            server.put(kind, id, "name" to name(), "color" to LabelColor.entries.random(random).value)
                            if (random.nextBoolean()) server.setMembers(id, *people(id))
                        }
                        "label" -> {
                            // Names are unique in a scope on AI Multi, as on the phone.
                            val scope = if (id == item?.id) item["projectId"] else projectId
                            val name = name()
                            if (server.inUse("label").none { it["projectId"] == scope && it["name"] == name }) {
                                server.put(kind, id, "name" to name, "projectId" to scope)
                            }
                        }
                        "task" -> when (random.nextInt(5)) {
                            0 -> server.put(kind, id, "title" to word(), "status" to "DONE", "completedAt" to "2026-12-05T10:00:00.000Z")
                            1 -> server.put(kind, id, "title" to word(), "dueDate" to day().toString(), "status" to "TODO", "completedAt" to null)
                            2 -> server.inUse("task").filter { it["parentId"] == null }.any()?.let { parent ->
                                server.put(kind, "$kind${++made}", "title" to word(), "parentId" to parent.id, "projectId" to parent["projectId"])
                            }
                            3 -> server.inUse("task").any()?.let { task ->
                                val people = server.members(task["projectId"] as String?).map { it.first } + null
                                server.put(kind, task.id, "assigneeId" to people.random(random))
                            }
                            else -> server.moveTask(id, projectId, labels.filter { random.nextBoolean() }.toSet(), "title" to word())
                        }
                        "note" -> server.put(kind, id, "title" to name(), "content" to word())
                        else -> server.put(kind, id, "title" to word(), "date" to day().toString(), "startTime" to time()?.toString())
                    }
                }
            }
        }

        /** Some of the people that the project [id] can have. */
        private fun people(id: String) = (1..3).filter { random.nextBoolean() }.map { "$id-m$it" to "Person $it" }.toTypedArray()

        suspend fun onPhone(phone: SyncedPhone) {
            when (random.nextInt(15)) {
                0 -> phone.notes.insert(Note(header = name(), content = word()))
                1 -> phone.notes.getNotes().any()?.let { phone.edit(it) { copy(content = word()) } }
                2 -> phone.notes.getNotes().any()?.let { if (random.nextBoolean()) phone.notes.moveToTrash(listOf(it)) else phone.notes.delete(it) }
                3 -> phone.notes.observeTrash().first().any()?.let { if (random.nextBoolean()) phone.notes.restore(it) else phone.notes.emptyTrash() }
                4 -> phone.tasks.insertProject(Project(uuid = "", name = name(), color = null))
                5 -> phone.tasks.observeProjects().first().any()?.let { phone.tasks.updateProject(it.copy(name = name(), status = ProjectStatus.entries.random(random))) }
                6 -> orRejected { phone.tasks.createLabel(name(), phone.tasks.observeProjects().first().any()?.uuid) }
                7 -> phone.tasks.observeLabels().first().any()?.let { label ->
                    if (random.nextInt(3) == 0) phone.tasks.deleteLabel(label.uuid) else orRejected { phone.tasks.renameLabel(label.uuid, name()) }
                }
                8 -> phone.tasks.insert(anyTask(phone, Task(title = word())))
                9 -> phone.tasks.observeTasks().first().any()?.let { phone.tasks.update(anyTask(phone, it), from = it) }
                10 -> phone.tasks.observeTasks().first().any()?.let { phone.tasks.moveToTrash(it.id) }
                11 -> phone.tasks.observeTrash().first().any()?.let { (task) ->
                    when (random.nextInt(4)) {
                        0 -> phone.tasks.emptyTrash()
                        1 -> phone.tasks.deleteForever(task.id)
                        else -> phone.tasks.restore(task.id)
                    }
                }
                12 -> phone.tasks.observeTasks().first().filter { it.parentUuid == null }.any()?.let { parent ->
                    phone.tasks.insert(anyTask(phone, Task(title = word(), parentUuid = parent.uuid)))
                }
                13 -> phone.tasks.observeTasks().first().any()?.let { task ->
                    val members = phone.tasks.observeProjects().first().find { it.uuid == task.projectUuid }?.members.orEmpty()
                    phone.edit(task) { copy(assigneeId = (members.map { it.id } + null).random(random)) }
                }
                else -> {
                    val event = phone.events.getEvents().any()
                    when (if (event == null) 0 else random.nextInt(4)) {
                        0 -> phone.events.insert(Event(title = word(), description = "", date = day().toString(), startTime = time()))
                        1 -> phone.events.moveToTrash(event!!)
                        2 -> phone.edit(event!!) { copy(title = word()) }
                        else -> phone.edit(event!!) { copy(date = day().toString(), startTime = time()) }
                    }
                }
            }
        }

        private suspend fun anyTask(phone: SyncedPhone, task: Task): Task {
            if (random.nextBoolean()) return task.copy(title = word(), status = TaskStatus.entries.random(random), priority = TaskPriority.entries.random(random))
            val project = phone.tasks.observeProjects().first().any()?.uuid
            val labels = phone.tasks.observeLabels().first().filter { it.projectUuid == project && random.nextBoolean() }
            return task.copy(projectUuid = project, labelUuids = labels.map { it.uuid }.toSet(), dueDate = day())
        }

        private suspend fun orRejected(block: suspend () -> Unit) = try {
            block()
        } catch (e: NameRejectedException) {
            // The person picks another name.
        }

        /** What AI Multi has in use: each item's fields that the phone shows, by kind and ID. */
        fun aiMulti(): Map<String, Map<String, Any?>> = SyncKind.entries.flatMap { kind ->
            server.inUse(kind.key).map { item -> "${kind.key} ${item.id}" to SHOWN.getValue(kind).associateWith { item[it].orNothing() } }
        }.toMap().toSortedMap()
    }

    private suspend fun SyncedPhone.everything(server: FakeSyncServer): Map<String, Map<String, Any?>> {
        val items = PhoneItems(db, SyncServer.KNOWS.toSet())
        val tasksById = tasks.observeTasks().first().associateBy { it.uuid }
        val uuids = mapOf(
            SyncKind.PROJECT to tasks.observeProjects().first().map { it.uuid },
            SyncKind.LABEL to tasks.observeLabels().first().map { it.uuid },
            SyncKind.TASK to tasks.observeTasks().first().map { uuid("tasks", it.id) },
            SyncKind.NOTE to notes.getNotes().map { uuid("notes", it.id) },
            SyncKind.EVENT to events.getEvents().map { uuid("events", it.id) },
        )
        return uuids.flatMap { (kind, ids) ->
            ids.map { id ->
                var fields = checkNotNull(items.get(kind, id)).fields
                tasksById[id]?.let { task ->
                    // A subtask's project isn't among what syncs, and a parent that AI Multi never had is only known here.
                    fields = fields + (PROJECT_ID to task.projectUuid) +
                        (PARENT_ID to task.parentUuid?.takeIf { server.item("task", it) != null })
                }
                "${kind.key} $id" to SHOWN.getValue(kind).associateWith { fields[it].orNothing() }
            }
        }.toMap().toSortedMap()
    }

    private companion object {
        const val STEPS = 60
        const val STEPS_BEFORE = 15

        /** A person says yes to the first upload in one of this many syncs. */
        const val UPLOAD_ODDS = 10

        /** As many as run in a few seconds. Raise it to look for rarer stories: six of the first 800 still fail (#861). */
        val SEEDS = 1..30

        val SHOWN = SyncKind.entries.associateWith { kind -> (kind.groups.flatten() - setOf(COMPLETED_AT, END_DATE, REPEATS)) }

        fun Any?.orNothing(): Any? = takeUnless { it == "" || it == emptySet<String>() }
    }
}

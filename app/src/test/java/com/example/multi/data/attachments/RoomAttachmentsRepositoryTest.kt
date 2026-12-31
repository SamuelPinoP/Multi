package com.example.multi.data.attachments

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.multi.Note
import com.example.multi.data.EventDatabase
import com.example.multi.data.RoomNotesRepository
import com.example.multi.data.newUuid
import com.example.multi.data.sync.SyncItemEntity
import com.example.multi.testutil.FakeAiMultiFiles
import com.example.multi.testutil.FakeMailbox
import com.example.multi.testutil.FakePickedFiles
import com.example.multi.testutil.attach
import com.example.multi.testutil.record
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch

/** The files on a task or a note as its page shows them (#865), with the real database and storage. */
@RunWith(RobolectricTestRunner::class)
class RoomAttachmentsRepositoryTest {

    @get:Rule
    val temporary = TemporaryFolder()

    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), EventDatabase::class.java).build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val folder by lazy { File(temporary.root, "attachments") }
    private var freeSpace = Long.MAX_VALUE
    private val files by lazy { PrivateAttachedFiles(folder) { freeSpace } }
    private val picked = FakePickedFiles()
    private val aiMulti = FakeAiMultiFiles()

    /** A photo's preview is its first bytes, and one called "broken" can't be shown. */
    private val previews = object : Previews {
        override fun of(file: File, type: String) =
            if (isPhoto(type) && file.readText() != "broken") file.readBytes().take(3).toByteArray() else null
    }
    private val repository by lazy { RoomAttachmentsRepository(db, files, picked, previews, aiMulti, scope) }
    private val withoutAiMulti by lazy { RoomAttachmentsRepository(db, files, picked, previews, sync = null, scope) }

    private val dao = db.attachmentDao()
    private lateinit var note: FilesOf

    @Before
    fun setUp(): Unit = runBlocking {
        note = addNote("Garden")
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
    }

    private val notes by lazy { RoomNotesRepository(db, files) }

    private suspend fun addNote(header: String): FilesOf = checkNotNull(notes.filesOf(notes.insert(Note(header = header, content = "Roses"))))

    private val noteId: Long get() = runBlocking { notes.getNotes().single().id }

    private suspend fun AttachmentsRepository.filesNow(item: FilesOf = note) = observeFilesOn(item).first()

    /** The files on the note once they're [as expected][isAsExpected]. */
    private suspend fun AttachmentsRepository.filesOnce(isAsExpected: (List<Attachment>) -> Boolean) =
        withTimeout(10_000) { observeFilesOn(note).first { isAsExpected(it) } }

    private suspend fun attachFromElsewhere(name: String): String = db.attach(files, note.kind, note.uuid, name, attached = true)

    // Adding files.

    @Test
    fun addedFiles_areOnTheNote_inTheOrderPicked_withWhatThereIsToKnow() = runBlocking {
        val refusals = repository.add(note, listOf(picked.put("roses.jpg"), picked.put("contract.pdf")))

        assertEquals(emptyList<String>(), refusals)
        val (roses, contract) = repository.filesNow()
        assertEquals(listOf("roses.jpg", "image/jpeg", 9L), listOf(roses.name, roses.type, roses.size))
        assertEquals(listOf("contract.pdf", "application/pdf", 12L), listOf(contract.name, contract.type, contract.size))
        assertEquals("roses.jpg", roses.file!!.readText())
        assertEquals("cm9z", roses.preview)
        assertNull(contract.preview)
        assertEquals(FileState.Here(), roses.state)
        assertFalse(roses.isShared)

        val saved = dao.getFilesOf(note.kind, note.uuid)
        assertEquals(listOf(0, 1), saved.map { it.position })
        assertEquals(FakeMailbox.checksum("roses.jpg".toByteArray()), saved.first().checksum)
        assertEquals("image/jpeg", saved.first().previewType)
        assertEquals("AI Multi hears of each at once", listOf("changed", "changed"), aiMulti.asked)
        assertEquals("Only on that note", emptyList<Attachment>(), repository.filesNow(addNote("Shed")))
    }

    @Test
    fun aFile_showsWhileItIsBeingAdded_andNothingAttachesItBefore() = runBlocking {
        db.syncDao().saveItem(SyncItemEntity(note.kind, note.uuid, version = "1"))
        val isReading = CountDownLatch(1)
        val goOn = CountDownLatch(1)
        picked.beforeReading = {
            isReading.countDown()
            goOn.await()
        }
        picked.put("roses.jpg", ByteArray(200_000) { 1 })
        picked.put("tulips.jpg")
        picked.withoutSize += "tulips.jpg"

        val adding = async(Dispatchers.Default) { repository.add(note, listOf("roses.jpg", "tulips.jpg")) }
        isReading.await()

        val shown = repository.filesNow()
        assertEquals(listOf("roses.jpg", "tulips.jpg"), shown.map { it.name })
        assertEquals("How far one is without its size, nobody knows", listOf(FileState.Adding(0f), FileState.Adding(null)), shown.map { it.state })
        assertEquals(emptyList<AttachmentEntity>(), dao.getToAttach())
        goOn.countDown()
        adding.await()

        assertEquals(listOf(FileState.Here(), FileState.Here()), repository.filesNow().map { it.state })
        assertEquals(listOf("roses.jpg", "tulips.jpg"), dao.getToAttach().map { it.name })
    }

    @Test
    fun aFileNeverGoesFromThePage_whileItIsBeingAdded() = runBlocking {
        val seen = mutableListOf<List<Attachment>>()
        val page = launch(Dispatchers.Default) { repository.observeFilesOn(note).toList(seen) }
        repeat(10) { repository.add(note, listOf(picked.put("$it.jpg", ByteArray(100_000) { 1 }))) }
        repository.filesOnce { files -> files.size == 10 && files.all { it.state is FileState.Here } }
        page.cancel()

        val counts = seen.map { it.size }
        assertEquals("None went and came back", counts.sorted(), counts)
    }

    @Test
    fun theAppCanEnd_whileAFileIsBeingAdded() = runBlocking {
        val lost = newUuid()
        dao.add(
            AttachmentEntity(
                uuid = lost, kind = note.kind, itemUuid = note.uuid, position = 0, name = "lost.jpg", type = "image/jpeg", size = 9, checksum = "",
            )
        )
        assertEquals("Nothing of it is here", emptyList<Attachment>(), repository.filesNow())

        repository.add(note, listOf(picked.put("roses.jpg")))
        assertEquals(listOf("roses.jpg"), dao.getFilesOf(note.kind, note.uuid).map { it.name })
    }

    @Test
    fun aFileThatAiMultiDoesntTake_isRefusedBeforeAnythingIsRead_andTheOthersAreAdded() = runBlocking {
        val read = mutableListOf<String>()
        picked.beforeReading = { read += it }
        picked.put("run.exe")
        picked.put("huge.pdf", ByteArray(11 * 1024 * 1024))
        picked.put("roses.jpg")

        val refusals = repository.add(note, listOf("run.exe", "gone.jpg", "huge.pdf", "roses.jpg"))

        assertEquals(3, refusals.size)
        assertTrue(refusals[0], refusals[0].startsWith("“run.exe” can't be attached."))
        assertEquals("A file couldn't be read, so it wasn't attached.", refusals[1])
        assertTrue(refusals[2], refusals[2].endsWith("It can be up to 10 MB."))
        assertEquals(listOf("roses.jpg"), read)
        assertEquals(listOf("roses.jpg"), repository.filesNow().map { it.name })
    }

    @Test
    fun whatOnlyShowsWhileReading_leavesNothingBehind() = runBlocking {
        picked.withoutSize += listOf("huge.pdf", "empty.pdf")
        picked.put("huge.pdf", ByteArray(11 * 1024 * 1024))
        picked.put("empty.pdf", ByteArray(0))
        picked.unreadable += picked.put("gone.pdf")

        val refusals = repository.add(note, listOf("huge.pdf", "empty.pdf", "gone.pdf"))

        assertEquals(
            listOf(
                "“huge.pdf” is too big. It can be up to 10 MB.",
                "“empty.pdf” is empty, so it wasn't attached.",
                "“gone.pdf” couldn't be read, so it wasn't attached.",
            ),
            refusals,
        )
        assertEquals(emptyList<AttachmentEntity>(), dao.getFilesOf(note.kind, note.uuid))
        assertEquals(emptyList<String>(), folder.list()!!.toList())
        assertEquals(emptyList<String>(), aiMulti.asked)
    }

    @Test
    fun aFileThatFails_leavesNothingBehind_andTheOthersAreAdded() = runBlocking {
        var starts = 0
        val storage = object : AttachedFiles by files {
            // Each file starts when it shows, and again when its bytes come.
            override fun start(uuid: String) = if (++starts == 2) throw IOException("The storage is broken") else files.start(uuid)
        }
        val pictures = object : Previews {
            override fun of(file: File, type: String) = if (file.readText() == "c.jpg") error("Not a picture") else null
        }
        val repository = RoomAttachmentsRepository(db, storage, picked, pictures, aiMulti, scope)

        val refusals = repository.add(note, listOf("a.jpg", "b.jpg", "c.jpg", "d.jpg").map { picked.put(it) })

        assertEquals(listOf("“b.jpg” couldn't be read, so it wasn't attached.", "“c.jpg” couldn't be attached. Try again."), refusals)
        assertEquals(listOf("a.jpg" to FileState.Here(), "d.jpg" to FileState.Here()), repository.filesNow().map { it.name to it.state })
        assertEquals(2, dao.getFilesOf(note.kind, note.uuid).size)
        assertEquals(2, folder.list()!!.size)
    }

    @Test
    fun aPhoneThatIsAlmostFull_takesNoMoreFiles() = runBlocking {
        freeSpace = PrivateAttachedFiles.KEPT_FREE + 5
        assertEquals(
            listOf("There's no room for “roses.jpg” on this phone. Free some space, then try again."),
            repository.add(note, listOf(picked.put("roses.jpg"))),
        )
        assertEquals(emptyList<Attachment>(), repository.filesNow())
        assertEquals(emptyList<String>(), folder.list()!!.toList())
    }

    @Test
    fun aNoteTakes20Files_alsoWhenTheyAreAddedAtTheSameTime() = runBlocking {
        attachFromElsewhere("first.jpg")
        val some = (1..15).map { picked.put("a$it.jpg") }
        val others = (1..15).map { picked.put("b$it.jpg") }

        val refusals = listOf(some, others).map { async(Dispatchers.Default) { repository.add(note, it) } }.awaitAll().flatten()

        assertEquals(20, repository.filesNow().size)
        assertEquals(11, refusals.size)
        assertTrue(refusals.all { it.startsWith("There's room for 20 files here, so “") })

        // One that the person deleted makes room at once.
        repository.delete(repository.filesNow().first().uuid)
        assertEquals(emptyList<String>(), repository.add(note, listOf(picked.put("last.jpg"))))
    }

    /** A voice note's sound is one of its files (#907). */
    @Test
    fun aRecording_isOneOfThe20Files() = runBlocking {
        notes.record(files, on = noteId)
        val more = List(20) { picked.put("$it.txt") }

        val refusals = repository.add(note, more)

        assertEquals(listOf(tooMany("19.txt")), refusals)
        assertEquals(20, repository.filesNow().size)
    }

    @Test
    fun aRecording_saysHowFarItsWordsAre() = runBlocking {
        suspend fun news(uuid: String) = checkNotNull(repository.filesNow().single { it.uuid == uuid }.recording).news
        val all = notes.record(files, "Roses need water.", on = noteId, seconds = 24, madeAt = 1_800_000_000_000L)
        assertEquals(Recording(madeAt = 1_800_000_000_000L, seconds = 24, news = null), repository.filesNow().single().recording)

        assertEquals("None were heard", null, news(notes.record(files, on = noteId)))
        assertEquals(WordsNews.NOT_WRITTEN, news(notes.record(files, on = noteId, end = WordsEnd.NOT_ASKED)))
        assertEquals(WordsNews.MISSING, news(notes.record(files, on = noteId, end = WordsEnd.STOPPED)))
        val some = notes.record(files, "Roses", on = noteId, end = WordsEnd.STOPPED)
        assertEquals(WordsNews.SOME_MISSING, news(some))

        // Written later, by this phone.
        assertTrue(notes.writeWords(some, "Roses need sun"))
        assertNull(news(some))
        assertNull(news(all))
    }

    /** The recording shows in the note as soon as it stops, before all of it is in its file and its last words are in. */
    @Test
    fun aRecordingThatJustStopped_isThere_alsoWhenFilesAreAddedMeanwhile() = runBlocking {
        val recording = NewRecording(newUuid(), seconds = 24, madeAt = 1_800_000_000_000L)
        files.start(recording.uuid).writeText("sound")
        notes.addVoiceNote(noteId, "Roses", recording)

        repository.add(note, listOf(picked.put("roses.jpg")))
        files.finish(recording.uuid)

        val sound = repository.filesNow().single { it.recording != null }
        assertEquals("sound", sound.file!!.readText())
        assertEquals(WordsNews.WRITING, sound.recording!!.news)
        notes.finishWords(noteId, recording.uuid, from = "Roses", to = "Roses need water.", WordsEnd.ALL_IN)
        assertNull(repository.filesNow().single { it.recording != null }.recording!!.news)
    }

    @Test
    fun aFileThatIsHereAMomentAfterTheNextOneLooked_stays() = runBlocking {
        var afterLooking = {}
        val storage = object : AttachedFiles by files {
            override fun list(): Set<String> = files.list().also { afterLooking() }
        }
        val repository = RoomAttachmentsRepository(db, storage, picked, previews, aiMulti, scope)
        val goOn = CountDownLatch(1)
        picked.beforeReading = { if (it == "roses.jpg") goOn.await() }
        val adding = async(Dispatchers.Default) { repository.add(note, listOf(picked.put("roses.jpg"))) }
        repository.filesOnce { it.size == 1 }

        afterLooking = {
            goOn.countDown()
            runBlocking { adding.await() }
        }
        assertEquals(emptyList<String>(), repository.add(note, listOf(picked.put("tulips.jpg"))))

        assertEquals(listOf("roses.jpg", "tulips.jpg"), repository.filesNow().map { it.name })
    }

    @Test
    fun aNoteDeletedForGood_whileAFileIsBeingAdded_takesItAlong() = runBlocking {
        picked.beforeReading = { runBlocking { notes.getNotes().forEach { notes.delete(it) } } }

        assertEquals(emptyList<String>(), repository.add(note, listOf(picked.put("roses.jpg"))))

        assertEquals(emptyList<AttachmentEntity>(), dao.getUnattached())
        assertEquals(emptyList<String>(), folder.list()!!.toList())
    }

    // What the page shows of files that are somewhere else.

    @Test
    fun whatIsHappeningToAFile_showsOnIt() = runBlocking {
        val (here, coming, waiting, removed, unknown) = listOf("here", "coming", "waiting", "removed", "unknown")
            .map { attachFromElsewhere("$it.jpg") }
        listOf(coming, waiting, removed, unknown).forEach(files::delete)
        dao.setRemoved(removed)
        suspend fun states() = repository.filesNow().associate { it.uuid to it.state }

        assertEquals(FileState.Missing(null), states()[unknown])
        assertEquals(FileState.Removed, states()[removed])
        aiMulti.status.value = FilesStatus(
            coming = mapOf(coming to 0.4f), going = mapOf(here to 0.6f), missing = mapOf(waiting to MissingReason.Waiting), noRoom = setOf(here),
        )

        assertEquals(FileState.Here(sending = 0.6f, waitsForRoom = true), states()[here])
        assertEquals(FileState.Coming(0.4f), states()[coming])
        assertEquals(FileState.Missing(MissingReason.Waiting), states()[waiting])
        assertTrue(repository.filesNow().all { it.isShared && (it.file != null) == (it.uuid == here) })
    }

    @Test
    fun aFileThatGetsAnotherName_isHereAllTheTime() = runBlocking {
        val before = attachFromElsewhere("roses.jpg")
        dao.attachAgain(note.kind, note.uuid)

        val file = repository.filesNow().single()

        assertFalse(file.uuid == before)
        assertEquals(FileState.Here(), file.state)
        assertEquals("roses.jpg", file.file!!.readText())
        assertFalse(file.isShared)
    }

    @Test
    fun aStorageThatCantBeRead_stillShowsWhichFilesThereAre() = runBlocking {
        val uuid = attachFromElsewhere("roses.jpg")
        folder.deleteRecursively()
        folder.writeText("Not a folder")
        val broken = RoomAttachmentsRepository(db, PrivateAttachedFiles(folder), picked, previews, aiMulti, scope)

        val file = broken.filesNow().single()

        assertEquals(uuid, file.uuid)
        assertEquals(FileState.Unknown, file.state)
    }

    // What the person does with a file.

    @Test
    fun askingForAFile_saysWhyItDoesntCome_orNothingOnceItIsHere() = runBlocking {
        val uuid = attachFromElsewhere("roses.jpg")
        aiMulti.status.value = FilesStatus(coming = mapOf(uuid to null))
        val asking = async(Dispatchers.Default) { repository.get(uuid) }
        aiMulti.status.value = FilesStatus(missing = mapOf(uuid to MissingReason.Gone))
        assertEquals(MissingReason.Gone, withTimeout(10_000) { asking.await() })

        aiMulti.status.value = FilesStatus()
        assertNull(repository.get(uuid))
        assertEquals(listOf("get $uuid", "get $uuid"), aiMulti.asked)
        assertEquals(MissingReason.NotConnected, withoutAiMulti.get(uuid))
    }

    @Test
    fun deletingAFile_takesItOffThePage_andAiMultiHearsOfIt() = runBlocking {
        val uuid = attachFromElsewhere("roses.jpg")

        repository.delete(uuid)

        assertEquals(emptyList<Attachment>(), repository.filesNow())
        assertEquals(listOf(uuid), dao.getToDelete())
        assertEquals(listOf("changed"), aiMulti.asked)
    }

    @Test
    fun withoutAiMulti_filesAreAddedAndDeletedOnThePhone() = runBlocking {
        withoutAiMulti.add(note, listOf(picked.put("roses.jpg")))
        val file = withoutAiMulti.filesNow().single()
        assertEquals(FileState.Here(), file.state)
        assertFalse("It's the last copy", withoutAiMulti.removeFromPhone(file.uuid))
        assertNotNull(dao.getFile(file.uuid))

        withoutAiMulti.delete(file.uuid)

        assertNull(dao.getFile(file.uuid))
        assertEquals(emptyList<String>(), folder.list()!!.toList())
    }

    @Test
    fun removingAFileFromThePhone_isAiMultisToAnswer() = runBlocking {
        val uuid = attachFromElsewhere("roses.jpg")
        assertTrue(repository.removeFromPhone(uuid))
        aiMulti.last = setOf(uuid)
        assertFalse(repository.removeFromPhone(uuid))
        assertEquals(listOf("remove $uuid", "remove $uuid"), aiMulti.asked)
    }

    @Test
    fun aRefusedFile_showsAiMultisWords_untilThePersonTriesAgain() = runBlocking {
        repository.add(note, listOf(picked.put("roses.jpg")))
        val uuid = repository.filesNow().single().uuid
        dao.setProblem(uuid, "There's no room for this file.")
        assertEquals("There's no room for this file.", repository.filesNow().single().problem)
        aiMulti.asked.clear()

        repository.clearProblem(uuid)

        assertNull(repository.filesNow().single().problem)
        assertEquals(listOf("changed"), aiMulti.asked)
    }

    @Test
    fun bytesAreCopiedAsTheyAre() = runBlocking {
        val bytes = ByteArray(300_000) { (it * 31).toByte() }
        repository.add(note, listOf(picked.put("photo.png", bytes)))
        assertArrayEquals(bytes, repository.filesNow().single().file!!.readBytes())
    }
}

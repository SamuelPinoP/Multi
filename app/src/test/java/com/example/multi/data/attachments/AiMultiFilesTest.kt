package com.example.multi.data.attachments

import com.example.multi.Note
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.newUuid
import com.example.multi.data.sync.ATTACHMENTS
import com.example.multi.data.sync.SyncProblem
import com.example.multi.data.sync.SyncedPhone
import com.example.multi.data.sync.SyncedPhones
import com.example.multi.testutil.FakeMailbox
import com.example.multi.testutil.FakeMailbox.Companion.ids
import com.example.multi.testutil.FakePickedFiles
import com.example.multi.testutil.FakeSyncServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.concurrent.CountDownLatch
import kotlin.random.Random

/**
 * The files on tasks and notes (#864) on phones that are connected to AI Multi: they come, they go to other devices, and they
 * are gone when they should be. The requests go over real HTTP to AI Multi's own rules, and the files to a storage beside it.
 */
@RunWith(RobolectricTestRunner::class)
class AiMultiFilesTest {

    private val server = FakeSyncServer().apply { knows = knows + ATTACHMENTS }
    private val mailbox = server.mailbox
    private val storage = server.storage
    private val phones = SyncedPhones(server, withFiles = true)
    private val phone = phones.add()

    private val photo = Random(1).nextBytes(200_000)
    private val id = newUuid()

    @After
    fun tearDown() = phones.close()

    private val SyncedPhone.dao get() = db.attachmentDao()
    private suspend fun SyncedPhone.filesOf(item: String, kind: String = "note") = dao.observeFilesOf(kind, item).first()
    private fun SyncedPhone.has(uuid: String) = uuid in stored()

    /** What each check-in said, by the names of what it can say. */
    private val said: List<JSONObject> get() = mailbox.checkIns.map { it.first }

    /** A note that both sides have, with a photo from the person's computer on it. */
    private fun putNoteWithPhoto(preview: String? = "cGljdHVyZQ==") {
        server.put("note", "n1", "title" to "Garden", "content" to "Roses")
        server.attach("note", "n1", id, "roses.jpg", photo, preview)
    }

    /** The person adds a file on this phone. */
    private suspend fun SyncedPhone.add(item: String, name: String, bytes: ByteArray, kind: String = "note"): String {
        val uuid = newUuid()
        attachedFiles.start(uuid).writeBytes(bytes)
        dao.save(
            listOf(
                AttachmentEntity(
                    uuid = uuid, kind = kind, itemUuid = item, position = 0, name = name, type = "image/jpeg", size = bytes.size.toLong(),
                    checksum = FakeMailbox.checksum(bytes),
                )
            )
        )
        attachedFiles.finish(uuid)
        files.onChanged()
        return uuid
    }

    /** Keeps the file [uuid] on its way until the phone checks in once more, and has it arrive before the phone hears the answer. */
    private fun SyncedPhone.arriveDuringTheNextCheckIn(uuid: String) {
        val goOn = CountDownLatch(1)
        storage.whileMoving = { if (it == uuid) goOn.await() }
        mailbox.beforeTelling = {
            if (files.status.value.run { uuid in coming || uuid in going }) {
                goOn.countDown()
                runBlocking { files.status.first { uuid !in it.coming && uuid !in it.going } }
            }
        }
    }

    // Checking in.

    @Test
    fun theFirstSync_leadsToOneCheckIn_alsoWithoutFiles_andTheNextOnesToNone() = runBlocking {
        phone.syncAll()
        assertEquals(listOf("""{"held":[]}"""), said.map { it.toString() })

        server.put("note", "n1", "title" to "Garden")
        phone.syncAll()
        phone.syncAll()
        assertEquals("Nothing about files", 1, said.size)
        assertTrue(phone.jobs.asked.all { it == null })
    }

    @Test
    fun anAiMultiThatDoesntKnowFilesYet_isAskedNothing_andOnceItDoes_theyAllCome() = runBlocking {
        server.knows = server.knows - ATTACHMENTS
        putNoteWithPhoto()
        phone.syncAll()
        phone.add("n1", "tulips.jpg", photo)
        phone.settle()
        assertTrue(server.requests.none { "attachments" in it.path })
        assertEquals(listOf("tulips.jpg"), phone.filesOf("n1").map { it.name })
        assertFalse(phone.status().files)

        server.knows = server.knows + ATTACHMENTS
        phone.syncAll()
        assertEquals(listOf("roses.jpg", "tulips.jpg"), phone.filesOf("n1").map { it.name })
        assertTrue(phone.has(id))
        assertEquals(2, mailbox.on("note" to "n1").size)
        assertTrue(phone.status().files)
    }

    @Test
    fun aPhotoFromAComputer_isHereOnceTheMessageIsOver_andTheTokenStaysWithAiMulti() = runBlocking {
        server.put("note", "n1", "title" to "Garden", "content" to "Roses")
        phone.syncAll()
        server.attach("note", "n1", id, "roses.jpg", photo, preview = "cGljdHVyZQ==")

        phone.sync.onChanged(phone.now())

        assertArrayEquals(photo, phone.stored().getValue(id))
        val file = phone.filesOf("n1").single()
        assertEquals(listOf("roses.jpg", "image/jpeg", "cGljdHVyZQ=="), listOf(file.name, file.type, file.preview))
        assertEquals(photo.size.toLong(), file.size)
        assertEquals("One to hear of it, and one once it's here", listOf(emptyList(), emptyList(), listOf(id)), said.map { it.ids("held") })
        assertTrue("Every device has it", storage.files.isEmpty())
        assertEquals(1, storage.requests.size)
        assertFalse("authorization" in storage.requests.single().headers)
        assertFalse("cookie" in storage.requests.single().headers)
        assertFalse("It doesn't count toward what fits there", ATTACHMENTS in phone.db.syncDao().getItem("note", "n1")!!.copy!!)
    }

    @Test
    fun manyFiles_shareTheirCheckIns() = runBlocking {
        server.put("task", "t1", "title" to "Garden")
        repeat(20) { server.attach("task", "t1", newUuid(), "$it.jpg", Random(it).nextBytes(1_000 + it)) }
        server.put("note", "n1", "title" to "Garden")
        repeat(5) { server.attach("note", "n1", newUuid(), "$it.jpg", Random(it).nextBytes(5_000)) }

        phone.syncAll()

        assertEquals(listOf(0, 20, 25), said.map { it.ids("held").size })
        assertEquals((0..19).map { "$it.jpg" }, phone.filesOf("t1", kind = "task").map { it.name })
        assertEquals(25, phone.stored().size)
    }

    @Test
    fun whenAiMultiSaysToAskAgain_theAppStartsForIt() = runBlocking {
        mailbox.again = 20
        phone.syncAll()
        assertEquals(20_000L, phone.jobs.waitsFor!!.delayMs, tolerance = 100)

        mailbox.again = null
        phones.later(20_000)
        phone.files.goOn()
        assertEquals(2, said.size)
        assertNull(phone.jobs.waitsFor)
    }

    private fun assertEquals(expected: Long, actual: Long, tolerance: Long) =
        assertTrue("$actual isn't about $expected", actual in expected - tolerance..expected + tolerance)

    @Test
    fun aTokenThatStopsWorking_isRenewed() = runBlocking {
        phone.syncAll()
        server.token = "new token"
        phone.account.nextAccessToken = "new token"

        phone.files.goOn()

        assertEquals(2, said.size)
        assertNull(phone.jobs.waitsFor)
    }

    // Files that don't come at once.

    @Test
    fun aDownloadThatStopsHalfway_startsAgainLater_andLaterEachTime() = runBlocking {
        putNoteWithPhoto()
        for (delay in listOf(30L, 120L, 600L, 3_600L, 3_600L)) {
            storage.cutsNextFile = true
            if (delay == 30L) phone.syncAll() else phone.files.goOn()
            assertTrue("Nothing is left of it", phone.stored().isEmpty())
            assertEquals(MissingReason.Failed, phone.files.status.value.missing[id])
            assertEquals(delay * 1_000, phone.jobs.waitsFor!!.delayMs, tolerance = 100)
        }

        phone.files.goOn()
        assertArrayEquals(photo, phone.stored().getValue(id))
        assertEquals(FilesStatus(), phone.files.status.value)
        assertNull(phone.jobs.waitsFor)

        // The next problem has nothing to do with these.
        server.attach("note", "n1", newUuid(), "tulips.jpg", photo)
        storage.cutsNextFile = true
        phone.syncAll()
        assertEquals(30_000L, phone.jobs.waitsFor!!.delayMs, tolerance = 100)
    }

    @Test
    fun whileFilesAreOnTheirWay_androidStartsTheAppAgainIfItEnds_andTheNextRunGoesOn() = runBlocking {
        putNoteWithPhoto()
        storage.whileMoving = { phone.end() }
        phone.syncAll()
        assertEquals(FilesWait(0), phone.jobs.waitsFor)
        assertFalse(phone.has(id))

        // Android may have ended it without a chance to tidy up.
        phone.attachedFiles.start(id).writeBytes(photo.copyOf(1_000))
        storage.whileMoving = {}
        phone.restart()
        phone.syncAll()

        assertEquals(setOf(id), phone.stored().keys)
        assertArrayEquals(photo, phone.stored().getValue(id))
        assertNull(phone.jobs.waitsFor)
    }

    /** The photo on the note comes while AI Multi answers the check-in for another file, which so still says to get the photo. */
    private suspend fun comeDuringACheckIn() {
        val other = newUuid()
        server.attach("note", "n1", other, "old.jpg", photo)
        mailbox.files.getValue(other).isWaiting = false
        storage.files.remove(other)
        phone.arriveDuringTheNextCheckIn(id)
        phone.sync.sync()
        phone.files.status.first { id in it.coming }

        phone.files.get(other)
        phone.settle()
    }

    @Test
    fun aFileThatComes_whileAiMultiStillSaysToGetIt_isHere_andNothingIsLeftToTry() = runBlocking {
        putNoteWithPhoto()
        comeDuringACheckIn()
        assertTrue(phone.has(id))
        assertEquals("It came once", 1, storage.requests.size)
        assertEquals(listOf(emptyList(), emptyList(), listOf(id)), said.map { it.ids("held") })
        assertNull(phone.jobs.waitsFor)
    }

    @Test
    fun aFileThatComesDamaged_whileAiMultiStillSaysToGetIt_isAnotherDevicesToSend() = runBlocking {
        putNoteWithPhoto()
        storage.files[id] = Random(2).nextBytes(photo.size)
        comeDuringACheckIn()
        assertEquals("It came once", 1, storage.requests.size)
        assertEquals(listOf(emptyList(), emptyList(), listOf(id)), said.map { it.ids("damaged") })
        assertEquals(MissingReason.Waiting, phone.files.status.value.missing[id])
        assertNull(phone.jobs.waitsFor)
    }

    @Test
    fun aFileThatIsntTheOneThatWasAttached_isSentAgain_butNotForever() = runBlocking {
        putNoteWithPhoto()
        val broken = Random(2).nextBytes(photo.size)
        storage.files[id] = broken
        phone.syncAll()
        assertTrue(phone.stored().isEmpty())
        assertEquals(listOf(emptyList(), listOf(id)), said.map { it.ids("damaged") })
        assertEquals("AI Multi asks another device", MissingReason.Waiting, phone.files.status.value.missing[id])

        mailbox.bring(id, broken.copyOf(1_000))
        phone.syncAll()
        assertEquals(2, storage.requests.size)
        mailbox.bring(id, photo)
        phone.syncAll()
        assertEquals("Twice is enough", 2, storage.requests.size)
        assertEquals(MissingReason.Failed, phone.files.status.value.missing[id])

        phone.files.get(id)
        phone.settle()
        assertArrayEquals(photo, phone.stored().getValue(id))
    }

    @Test
    fun aFileThatIsntInTheCloudAnyMore_isAskedForAgain() = runBlocking {
        putNoteWithPhoto()
        storage.files.clear()
        phone.syncAll()
        assertEquals(listOf(id), said.last().ids("damaged"))
        assertTrue(mailbox.files.getValue(id).isAsked)

        mailbox.bring(id, photo)
        phone.syncAll()
        assertTrue(phone.has(id))
    }

    @Test
    fun aVideo_waitsForWifi_unlessThePersonOpensIt() = runBlocking {
        val videos = List(2) { newUuid() }
        server.put("note", "n1", "title" to "Garden")
        videos.forEach { server.attach("note", "n1", it, "bees.mp4", photo) }
        server.attach("note", "n1", id, "roses.jpg", photo)

        phone.syncAll()
        assertEquals(setOf(id), phone.stored().keys)
        assertEquals(videos.associateWith { MissingReason.OnWifi }, phone.files.status.value.missing)
        assertEquals(FilesWait(0, onWifi = true), phone.jobs.waitsFor)

        phone.files.get(videos[0])
        phone.settle()
        assertEquals(setOf(id, videos[0]), phone.stored().keys)
        assertEquals(FilesWait(0, onWifi = true), phone.jobs.waitsFor)

        phone.files.goOn()
        assertEquals("It turned out to have a limit after all", FilesWait(3_600_000, onWifi = true), phone.jobs.waitsFor)

        phone.isOnWifi = true
        phone.files.goOn()
        assertEquals(videos.toSet() + id, phone.stored().keys)
        assertNull(phone.jobs.waitsFor)
    }

    @Test
    fun aVideoThatWaits_comesWithTheNextSyncOnWifi_thoughNothingChanged() = runBlocking {
        server.put("note", "n1", "title" to "Garden")
        server.attach("note", "n1", id, "bees.mp4", photo)
        phone.syncAll()
        phone.syncAll()
        assertFalse(phone.has(id))
        assertEquals(1, said.size)

        phone.isOnWifi = true
        phone.restart()
        phone.syncAll()
        assertTrue(phone.has(id))
    }

    @Test
    fun aPhoneThatIsAlmostFull_stopsDownloading_andGoesOnOnceThereIsRoom() = runBlocking {
        val small = newUuid()
        putNoteWithPhoto()
        server.attach("note", "n1", small, "bud.jpg", photo.copyOf(1_000))
        phone.freeSpace = PrivateAttachedFiles.KEPT_FREE + 1_000

        phone.syncAll()
        assertEquals("What fits still comes", setOf(small), phone.stored().keys)
        assertTrue(phone.files.isPhoneFull.first())
        assertEquals(MissingReason.PhoneFull, phone.files.status.value.missing[id])
        assertNull("Only the person can make room", phone.jobs.waitsFor)

        val before = said.size
        phone.syncAll()
        assertEquals("AI Multi can't make room either", before, said.size)

        phone.freeSpace = Long.MAX_VALUE
        phone.syncAll()
        assertTrue(phone.has(id))
        assertFalse(phone.files.isPhoneFull.first())
    }

    @Test
    fun whenThePersonAsks_theFileComes_orTheyHearWhyNot() = runBlocking {
        putNoteWithPhoto()
        val gone = newUuid()
        server.attach("note", "n1", gone, "old.jpg", photo)
        // Neither waits in the cloud any more, and only the first is still on the computer.
        for (file in listOf(id, gone)) {
            mailbox.files.getValue(file).isWaiting = false
            storage.files.remove(file)
        }
        mailbox.files.getValue(gone).holders.clear()
        phone.syncAll()
        assertTrue("Nobody asked", phone.files.status.value.missing.isEmpty())

        phone.files.get(id)
        phone.files.get(gone)
        assertEquals("At once", setOf(id, gone), phone.files.status.value.coming.keys)
        phone.settle()
        assertEquals(mapOf(id to MissingReason.Waiting, gone to MissingReason.Gone), phone.files.status.value.missing)
        assertTrue(phone.files.status.value.coming.isEmpty())

        mailbox.bring(id, photo)
        phone.syncAll()
        assertTrue(phone.has(id))
        assertEquals("It isn't wanted any more", listOf(false, false), phone.filesOf("n1").map { it.wanted })

        server.isReachable = false
        phone.files.get(gone)
        phone.settle()
        assertEquals(MissingReason.Failed, phone.files.status.value.missing[gone])
    }

    // Files that other devices need.

    @Test
    fun aPhotoPickedOnAPage_isOnThePageOfTheOtherPhone() = runBlocking {
        val other = phones.add()
        server.put("note", "n1", "title" to "Garden")
        phone.syncAll()
        other.syncAll()
        val picked = FakePickedFiles()
        val previews = object : Previews {
            override fun of(file: File, type: String) = "picture".toByteArray()
        }
        val scope = CoroutineScope(SupervisorJob())
        val note = FilesOf.note("n1")
        fun page(of: SyncedPhone) = RoomAttachmentsRepository(of.db, of.attachedFiles, picked, previews, of.files, scope)

        assertEquals(emptyList<String>(), page(phone).add(note, listOf(picked.put("roses.jpg", photo))))
        phone.settle()
        other.syncAll()

        val mine = page(phone).observeFilesOn(note).first().single()
        val theirs = page(other).observeFilesOn(note).first().single()
        assertEquals(mine.uuid, theirs.uuid)
        assertEquals(listOf("roses.jpg", "image/jpeg", photo.size.toLong()), listOf(theirs.name, theirs.type, theirs.size))
        assertEquals("cGljdHVyZQ==", theirs.preview)
        assertTrue(theirs.isShared && mine.isShared)
        assertArrayEquals(photo, theirs.file!!.readBytes())
    }

    @Test
    fun aFileAddedHere_goesWithItsNewNote_andToTheOtherDevices() = runBlocking {
        phone.syncAll()
        val note = phone.uuid("notes", phone.notes.insert(Note(header = "Garden", content = "Roses")))
        val file = phone.add(note, "roses.jpg", photo)
        phone.settle()
        assertTrue("AI Multi doesn't have the note yet", mailbox.files.isEmpty())

        phone.syncAll()

        assertArrayEquals(photo, storage.files.getValue(file))
        val upload = storage.requests.single()
        assertEquals("PUT", upload.method)
        assertEquals("application/octet-stream", upload.headers["content-type"])
        assertFalse("authorization" in upload.headers)
        assertEquals("As soon as it's there", listOf(file), said.last().ids("sent"))
        assertEquals("note" to note, mailbox.files.getValue(file).item)
        assertTrue(phone.filesOf(note).single().attached)

        mailbox.catchUp()
        phone.syncAll()
        assertEquals(listOf(file), phone.filesOf(note).map { it.uuid })
        assertEquals(1, storage.requests.size)
        assertTrue(phone.has(file))
    }

    @Test
    fun aFileAddedOffline_goesOutOnceThereIsAConnection_alsoWhileTheAppIsClosed() = runBlocking {
        server.put("task", "t1", "title" to "Garden")
        phone.syncAll()
        server.isReachable = false
        val file = phone.add("t1", "roses.jpg", photo, kind = "task")
        phone.settle()
        assertEquals(30_000L, phone.jobs.waitsFor!!.delayMs, tolerance = 100)
        assertFalse(phone.jobs.waitsFor!!.onWifi)

        server.isReachable = true
        phone.restart()
        phone.files.goOn()
        assertArrayEquals(photo, storage.files.getValue(file))
        assertNull(phone.jobs.waitsFor)
    }

    @Test
    fun aFileThatIsTappedAsItComes_isHere_andNothingWaitsForIt() = runBlocking {
        putNoteWithPhoto()
        phone.syncAll()

        phone.files.get(id)
        phone.settle()

        assertEquals("Removed from the phone later, it would be on its way forever", FilesStatus(), phone.files.status.value)
        assertTrue(phone.has(id))
    }

    @Test
    fun aFileThatHasGoneOut_whileAiMultiStillAsksForIt_goesOnce_andNothingIsLeftToTry() = runBlocking {
        server.put("note", "n1", "title" to "Garden")
        phone.syncAll()
        server.isReachable = false
        val file = phone.add("n1", "roses.jpg", photo)
        phone.settle()
        server.isReachable = true

        phone.arriveDuringTheNextCheckIn(file)
        phone.files.goOn()

        assertArrayEquals(photo, storage.files.getValue(file))
        assertEquals("It went once", 1, storage.requests.size)
        assertEquals(listOf(emptyList(), emptyList(), listOf(file)), said.map { it.ids("sent") })
        assertNull(phone.jobs.waitsFor)
    }

    @Test
    fun aFileThatWasAttachedWithoutAnAnswer_isThereOnce_andStillGoesOut() = runBlocking {
        server.put("note", "n1", "title" to "Garden")
        phone.syncAll()
        server.losesNextAnswer = true
        val file = phone.add("n1", "roses.jpg", photo)
        phone.settle()
        assertEquals(setOf(file), mailbox.files.keys)
        assertFalse(phone.filesOf("n1").single().attached)

        phone.syncAll()

        assertEquals(listOf(file to true), phone.filesOf("n1").map { it.uuid to it.attached })
        assertEquals(setOf(file), mailbox.files.keys)
        assertArrayEquals(photo, storage.files.getValue(file))
    }

    @Test
    fun aFileThatAnotherDeviceNeeds_isSentWhenAiMultiAsks() = runBlocking {
        putNoteWithPhoto()
        phone.syncAll()
        assertTrue(storage.files.isEmpty())

        val tablet = phones.add()
        tablet.syncAll()
        assertFalse(tablet.has(id))

        phone.sync.onChanged(phone.now())
        assertEquals(listOf(id), said.last().ids("sent"))
        tablet.sync.onChanged(tablet.now())
        assertArrayEquals(photo, tablet.stored().getValue(id))
        assertTrue(storage.files.isEmpty())
    }

    @Test
    fun aFileThatIsntAsItWasAttached_isntSent_andComesFromAnotherDevice() = runBlocking {
        putNoteWithPhoto()
        phone.syncAll()
        phone.attachedFiles.file(id).writeBytes(photo.copyOf(10))
        mailbox.files.getValue(id).isAsked = true

        phone.files.goOn()

        assertTrue("Only the download", storage.requests.none { it.method == "PUT" })
        assertFalse(phone.has(id))
        assertFalse(id in said.last().ids("held"))
    }

    @Test
    fun withoutRoomInTheCloud_theFileStaysHere_andTheAppAsksAgain() = runBlocking {
        server.put("note", "n1", "title" to "Garden")
        phone.syncAll()
        mailbox.hasRoom = { false }
        val file = phone.add("n1", "roses.jpg", photo)
        phone.settle()
        assertEquals(setOf(file), phone.files.status.value.noRoom)
        assertEquals(300_000L, phone.jobs.waitsFor!!.delayMs, tolerance = 100)

        mailbox.hasRoom = { true }
        phone.files.goOn()
        assertArrayEquals(photo, storage.files.getValue(file))
        assertTrue(phone.files.status.value.noRoom.isEmpty())
    }

    @Test
    fun whatAiMultiRefuses_staysHere_withTheReason_andIsntSentAgainByItself() = runBlocking {
        server.put("note", "n1", "title" to "Garden")
        phone.syncAll()
        mailbox.refusal = { "“$it” is 12 MB. It can be up to 10 MB." }
        val file = phone.add("n1", "roses.jpg", photo)
        phone.settle()
        assertEquals("“roses.jpg” is 12 MB. It can be up to 10 MB.", phone.filesOf("n1").single().problem)
        val asked = server.requestsTo("/api/mobile/attachments").size
        phone.syncAll()
        assertEquals(asked, server.requestsTo("/api/mobile/attachments").size)
        assertTrue(phone.has(file))

        mailbox.refusal = { null }
        phone.dao.setProblem(file, null)
        phone.files.onChanged()
        phone.settle()
        assertTrue(phone.filesOf("n1").single().attached)
        assertNull(phone.filesOf("n1").single().problem)
    }

    @Test
    fun aConnectionThatMayOnlyLook_getsFiles_andAttachesNone() = runBlocking {
        putNoteWithPhoto()
        phone.account.status.value = AccountStatus.Connected(canWrite = false)
        phone.syncAll()
        phone.add("n1", "tulips.jpg", photo)
        phone.dao.setDeleted(id)
        phone.syncAll()

        assertTrue(phone.has(id))
        assertEquals(setOf(id), mailbox.files.keys)
        assertEquals(listOf("tulips.jpg"), phone.filesOf("n1").map { it.name })
    }

    // Files that go.

    @Test
    fun aFileDeletedOnAiMulti_isGoneAfterTheNextSync() = runBlocking {
        putNoteWithPhoto()
        phone.syncAll()
        server.deleteFile(id)

        phone.syncAll()

        assertTrue(phone.filesOf("n1").isEmpty())
        assertTrue(phone.stored().isEmpty())
    }

    @Test
    fun aFileThatGoesWhileThePhoneChecksIn_isGoneAfterTheNextSyncToo() = runBlocking {
        putNoteWithPhoto()
        phone.syncAll()
        mailbox.again = 20
        server.deleteFile(id)
        phone.files.goOn()
        assertTrue("No sync has said why", phone.has(id))

        phone.syncAll()
        assertTrue(phone.stored().isEmpty())
    }

    @Test
    fun theFilesOfAProjectThePersonLeft_areGone_andSoIsWhatIsLeftOfTheTask() = runBlocking {
        server.put("project", "p1", "name" to "Garden")
        server.put("task", "t1", "title" to "Water", "projectId" to "p1")
        server.attach("task", "t1", id, "roses.jpg", photo)
        phone.syncAll()
        assertTrue(phone.has(id))

        server.hide("task", "t1")
        server.hide("project", "p1")
        phone.syncAll()

        assertTrue(phone.filesOf("t1", kind = "task").isEmpty())
        assertTrue(phone.stored().isEmpty())
        assertEquals(listOf("Water"), phone.tasks.observeTrash().first().map { it.task.title })
    }

    @Test
    fun aNoteDeletedForGood_thatChangedHere_goesBackWithItsFiles() = runBlocking {
        putNoteWithPhoto()
        val video = newUuid()
        server.attach("note", "n1", video, "bees.mp4", photo)
        phone.syncAll()
        phone.edit(phone.note("Garden")) { copy(content = "Roses and tulips") }
        server.purge("note", "n1")

        phone.syncAll()

        assertEquals("Roses and tulips", server.item("note", "n1")!!["content"])
        val back = mailbox.on("note" to "n1").single()
        assertNotEquals("As a new one", id, back.id)
        assertEquals("roses.jpg", back.name)
        assertArrayEquals(photo, storage.files.getValue(back.id))
        assertEquals("The video never was here", listOf(back.id), phone.filesOf("n1").map { it.uuid })
        assertEquals("cGljdHVyZQ==", back.preview)
        assertEquals(setOf(back.id), phone.stored().keys)
    }

    @Test
    fun aNoteDeletedForGood_keepsItsFilesInThePhonesTrash_whileItCanComeBack() = runBlocking {
        putNoteWithPhoto()
        phone.syncAll()
        server.purge("note", "n1")
        phone.syncAll()
        assertTrue(phone.notes.getNotes().isEmpty())
        val file = phone.stored().keys.single()

        phone.notes.restore(phone.notes.observeTrash().first().single())
        phone.syncAll()
        assertEquals(listOf(file), mailbox.on("note" to "n1").map { it.id })
        assertArrayEquals(photo, storage.files.getValue(file))

        server.purge("note", "n1")
        phone.syncAll()
        assertEquals(1, phone.stored().size)
        phone.notes.emptyTrash()
        assertTrue("Now it can't", phone.stored().isEmpty())
        assertTrue(phone.dao.getKnown().isEmpty())
    }

    @Test
    fun aNoteDeletedForGoodHere_keepsItsFiles_untilAiMultiSaysTheyCanGo() = runBlocking {
        putNoteWithPhoto()
        phone.syncAll()
        phone.notes.moveToTrash(listOf(phone.note("Garden")))
        phone.notes.emptyTrash()
        phone.syncAll()
        assertTrue("It's in AI Multi's trash, and may come back", phone.has(id))
        assertTrue(phone.dao.getKnown().isEmpty())

        server.restore("note", "n1")
        phone.syncAll()
        assertEquals(listOf(id), phone.filesOf("n1").map { it.uuid })
        assertEquals("It never left", 1, storage.requests.size)

        server.purge("note", "n1")
        phone.syncAll()
        phone.notes.emptyTrash()
        phone.syncAll()
        assertTrue(phone.stored().isEmpty())
    }

    @Test
    fun aFileDeletedHere_goesForEveryone_onceAiMultiHears() = runBlocking {
        putNoteWithPhoto()
        phone.syncAll()
        server.isReachable = false
        phone.dao.setDeleted(id)
        phone.files.onChanged()
        phone.settle()
        assertTrue("Nothing shows it", phone.filesOf("n1").isEmpty())
        assertTrue(phone.has(id))

        server.isReachable = true
        phone.syncAll()
        assertTrue(mailbox.files.isEmpty())
        assertTrue(phone.stored().isEmpty())
        assertTrue(phone.dao.getFilesOf("note", "n1").isEmpty())
    }

    @Test
    fun aFileDeletedWhileSignedOut_isOffThePhoneAtOnce_andForEveryoneOnceItIsConnected() = runBlocking {
        putNoteWithPhoto()
        phone.syncAll()
        phone.account.status.value = AccountStatus.SignedOut
        phone.sync.onSignOut()
        phone.settle()

        phone.dao.setDeleted(id)
        phone.files.onChanged()
        phone.settle()
        assertTrue(phone.stored().isEmpty())
        assertEquals("AI Multi can't hear of it yet", setOf(id), mailbox.files.keys)

        phone.account.status.value = AccountStatus.Connected(canWrite = true)
        phone.syncAll()
        assertTrue(mailbox.files.isEmpty())
        assertTrue(phone.dao.getFilesOf("note", "n1").isEmpty())
    }

    @Test
    fun aFileDeletedHere_thatAiMultiHasInItsTrash_comesBackWithItsNote() = runBlocking {
        putNoteWithPhoto()
        phone.syncAll()
        server.trash("note", "n1")
        phone.dao.setDeleted(id)
        phone.files.onChanged()
        phone.settle()
        assertTrue(phone.dao.getFilesOf("note", "n1").isEmpty())

        server.restore("note", "n1")
        phone.syncAll()
        assertEquals(listOf(id), phone.filesOf("n1").map { it.uuid })
        assertTrue(phone.has(id))
    }

    @Test
    fun aFileDeletedBeforeAiMultiHadIt_isJustGone() = runBlocking {
        phone.syncAll()
        val note = phone.uuid("notes", phone.notes.insert(Note(header = "", content = "")))
        val file = phone.add(note, "roses.jpg", photo)
        phone.dao.setDeleted(file)
        phone.files.onChanged()
        phone.settle()

        assertTrue(phone.stored().isEmpty())
        assertTrue(phone.dao.getUnattached().isEmpty())
        assertTrue(mailbox.files.isEmpty())
    }

    @Test
    fun aFileRemovedFromThisPhone_staysAway_untilThePersonWantsIt_andTheLastOneStays() = runBlocking {
        putNoteWithPhoto()
        phone.syncAll()
        assertTrue(phone.files.removeFromPhone(id))
        assertTrue(phone.stored().isEmpty())
        assertTrue(phone.filesOf("n1").single().removed)

        phone.files.goOn()
        assertTrue(phone.stored().isEmpty())

        phone.files.get(id)
        phone.settle()
        mailbox.bring(id, photo)
        phone.syncAll()
        assertTrue(phone.has(id))
        assertFalse(phone.filesOf("n1").single().removed)

        mailbox.files.getValue(id).holders -= FakeMailbox.WEB
        assertFalse(phone.files.removeFromPhone(id))
        assertTrue(phone.has(id))
        assertFalse(phone.filesOf("n1").single().removed)

        val new = phone.add("n9", "tulips.jpg", photo)
        assertFalse("AI Multi doesn't have that note", phone.files.removeFromPhone(new))

        server.isReachable = false
        try {
            phone.files.removeFromPhone(id)
            fail("AI Multi couldn't say")
        } catch (e: FilesException) {
            assertEquals(SyncProblem.Unreachable, e.problem)
        }
        assertTrue(phone.has(id))
    }

    // The connection.

    @Test
    fun whenAiMultiEndsTheSignIn_theFilesStay_andConnectingAgainSaysWhichAreHere() = runBlocking {
        putNoteWithPhoto()
        phone.syncAll()
        phone.endSignIn()
        assertTrue(phone.has(id))
        assertEquals(1, phone.filesOf("n1").size)

        // Nobody says any more when the files of a deleted note can go.
        phone.notes.moveToTrash(listOf(phone.note("Garden")))
        phone.syncAll()
        assertTrue(phone.has(id))
        phone.notes.emptyTrash()
        phone.syncAll()
        assertTrue(phone.stored().isEmpty())

        val before = said.size
        phone.account.status.value = AccountStatus.Connected(canWrite = true)
        phone.syncAll()
        assertTrue(said.size > before)
    }

    @Test
    fun anotherAccount_getsNoFilesOfTheFirst_whichHasThemOnceItIsBack() = runBlocking {
        putNoteWithPhoto()
        phone.syncAll()
        server.signInAs("person-2")
        phone.syncAll()
        phone.upload()
        assertTrue(mailbox.files.isEmpty())
        assertEquals("They stay on the phone, with their note", setOf(id), phone.stored().keys)
        assertEquals(emptyList<String>(), phone.files.attachedOnlyHere())

        server.signInAs("person-1")
        phone.syncAll()
        assertEquals(listOf(id), phone.filesOf("n1").map { it.uuid })
        assertEquals(setOf(id), phone.stored().keys)
        assertEquals("Not twice", setOf(id), mailbox.files.keys)
    }

    @Test
    fun whatIsLeftOut_keepsItsFiles_whichGoAlongOnceItIsAdded() = runBlocking {
        server.put("project", "p1", "name" to "Theirs")
        val note = phone.notes.insert(Note(header = "Garden", content = ""))
        val uuid = phone.uuid("notes", note)
        phone.add(uuid, "tulips.jpg", photo)
        phone.syncAll()
        phone.leaveOut()
        phone.syncAll()
        assertTrue(mailbox.files.isEmpty())
        assertEquals(1, phone.stored().size)
        assertTrue("Nobody expects it on another device", phone.dao.getUnattachedInAccount().isEmpty())

        phone.upload()
        phone.syncAll()
        assertEquals(listOf("tulips.jpg"), mailbox.files.values.map { it.name })
    }

    @Test
    fun whatIsLeftOut_takesItsFilesAlong_whenItIsDeleted() = runBlocking {
        server.put("project", "p1", "name" to "Theirs")
        val note = phone.notes.insert(Note(header = "Garden", content = ""))
        val uuid = phone.uuid("notes", note)
        phone.add(uuid, "tulips.jpg", photo)
        phone.syncAll()
        phone.leaveOut()

        phone.apartWork.delete(listOf(uuid))
        assertTrue(phone.stored().isEmpty())
        assertTrue(phone.filesOf(uuid).isEmpty())
    }

    @Test
    fun aiMultiSays_whichFilesNoOtherDeviceHas() = runBlocking {
        phone.syncAll()
        val asked = server.requests.size
        assertEquals(emptyList<String>(), phone.files.attachedOnlyHere())
        assertEquals("Not for a phone without files", asked, server.requests.size)

        putNoteWithPhoto()
        phone.syncAll()
        assertEquals(emptyList<String>(), phone.files.attachedOnlyHere())

        mailbox.files.getValue(id).holders -= FakeMailbox.WEB
        phone.add("n9", "tulips.jpg", photo)
        phone.settle()
        assertEquals(listOf("roses.jpg"), phone.files.attachedOnlyHere())
        assertEquals("The phone knows that itself", listOf("tulips.jpg"), phone.dao.getUnattachedInAccount().map { it.name })

        server.isReachable = false
        assertNull("Nobody can say", phone.files.attachedOnlyHere())
    }

    // What the sync brings.

    @Test
    fun aPreviewThatAiMultiLeavesOut_staysAsItWas() = runBlocking {
        putNoteWithPhoto(preview = "cGljdHVyZQ==")
        phone.syncAll()
        server.sendsPreviews = false
        server.attach("note", "n1", newUuid(), "tulips.jpg", photo, preview = "dHVsaXBz")
        phone.syncAll()

        assertEquals(listOf("cGljdHVyZQ==", null), phone.filesOf("n1").map { it.preview })
        assertEquals(listOf("image/jpeg", "image/jpeg"), phone.filesOf("n1").map { it.previewType })
    }

    @Test
    fun aNoteThatIsTooLongToSync_hasItsFilesAnyway() = runBlocking {
        putNoteWithPhoto()
        phone.syncAll()
        server.put("note", "n1", "content" to "x".repeat(1_000_001))
        server.attach("note", "n1", newUuid(), "tulips.jpg", photo)

        phone.syncAll()

        assertEquals("Roses", phone.note("Garden").content)
        assertEquals(listOf("roses.jpg", "tulips.jpg"), phone.filesOf("n1").map { it.name })
        assertEquals(2, phone.stored().size)
    }

    @Test
    fun anEditOfANoteThatGotAFile_isMergedWithIt() = runBlocking {
        server.put("note", "n1", "title" to "Garden", "content" to "Roses")
        phone.syncAll()
        phone.edit(phone.note("Garden")) { copy(content = "Roses and tulips") }
        server.attach("note", "n1", id, "roses.jpg", photo)

        phone.syncAll()

        assertEquals("Roses and tulips", server.item("note", "n1")!!["content"])
        assertEquals(listOf(id), phone.filesOf("n1").map { it.uuid })
        assertEquals("Nothing was lost, so there's no copy", 1, phone.notes.getNotes().size)
    }

    @Test
    fun aFileAddedDuringASync_isAttachedOnce() = runBlocking {
        server.put("note", "n1", "title" to "Garden")
        phone.syncAll()
        server.put("note", "n1", "content" to "Roses")
        var file = ""
        server.whileAnswering = {
            server.whileAnswering = {}
            runBlocking { file = phone.add("n1", "roses.jpg", photo) }
        }

        phone.syncAll()

        assertEquals(listOf(file to true), phone.filesOf("n1").map { it.uuid to it.attached })
        assertEquals(setOf(file), mailbox.files.keys)
        phone.syncAll()
        assertEquals(listOf(file), phone.filesOf("n1").map { it.uuid })
    }

    @Test
    fun askingTwice_isAnsweredTwice() = runBlocking {
        putNoteWithPhoto()
        phone.syncAll()
        assertEquals(listOf(true, true, true), List(3) { async { phone.files.removeFromPhone(id) } }.awaitAll())
        phone.settle()
        assertTrue(phone.stored().isEmpty())
    }
}

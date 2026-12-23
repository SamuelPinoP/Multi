package com.example.multi.data.chats

import com.example.multi.data.account.AccountStatus
import com.example.multi.data.attachments.Attachment
import com.example.multi.data.attachments.FileState
import com.example.multi.data.attachments.MissingReason
import com.example.multi.data.attachments.PrivateAttachedFiles
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch

/** Photos, videos and files in the project chats (#859), with a cloud of their own. */
internal class RoomProjectChatsFilesTest : ProjectChatsTestBase() {

    private val storage get() = server.storage

    private suspend fun ProjectChats.box(projectId: String = SITE) = observeBoxFiles(projectId).first()

    /** Puts files with these names in the box. */
    private suspend fun ProjectChats.pick(vararg names: String, projectId: String = SITE) =
        assertEquals(emptyList<String>(), addFiles(projectId, names.map { picked.put(it) }))

    /** The files of the last message, as its bubble shows them. */
    private suspend fun ProjectChats.files(): List<Attachment> {
        val states = within { observeFiles().first { it.here != null } }
        return messages().last().files.map(states::of)
    }

    private val Attachment.bytes: String? get() = file?.readText()

    /** Every file that the phone keeps for the chats. */
    private fun onDisk() = listOf(unsent, copies).flatMap { folder -> folder.walk().filter { it.isFile } }.map { it.readText() }.sorted()

    /**
     * Waits until the app has deleted every file of the chats, and these [folders] with them. It says that no file is here while
     * it still deletes the folders, and [onDisk] fails when one of them goes just as it looks.
     */
    private suspend fun ProjectChats.waitUntilDeleted(vararg folders: File) = within {
        observeFiles().first { it.here?.isEmpty() == true }
        while (folders.any { it.exists() }) delay(5)
    }

    // Sending

    @Test
    fun aMessageWithFiles_showsThemAtOnce_andBringsThemToAiMulti() = test { chats ->
        website()
        chats.open()
        chats.pick("roses.jpg", "Rent contract.pdf")
        assertEquals(listOf("roses.jpg", "Rent contract.pdf"), chats.box().map { it.name })

        chats.send(SITE, "Have a look")
        assertEquals("They go with the message", emptyList<Attachment>(), chats.box())
        assertEquals(listOf("roses.jpg", "Rent contract.pdf"), chats.files().map { it.bytes })
        chats.waitForState(MessageState.SENT, "Have a look")

        val message = server.chats.getValue(SITE).messages.single()
        assertEquals(listOf("roses.jpg", "Rent contract.pdf"), message.files.map { it.name })
        assertEquals(listOf("roses.jpg", "Rent contract.pdf"), message.files.map { storage.files.getValue(it.id).decodeToString() })
        assertEquals("Under the IDs that AI Multi gave them", message.files.map { it.id }, chats.messages().single().files.map { it.id })
        assertEquals(listOf("roses.jpg", "Rent contract.pdf"), chats.files().map { it.bytes })
        assertEquals("What the phone sent, it has", 0, server.filesGot)
        assertTrue("The token stays with AI Multi", storage.requests.none { "authorization" in it.headers })
        assertEquals(listOf("GET /site?read=1", "POST /site/uploads", "POST /site/messages"), server.asked)
    }

    @Test
    fun aMessage_canBeOnlyFiles() = test { chats ->
        website()
        chats.refreshChats()
        chats.pick("roses.jpg")

        chats.send(SITE, "  ")
        chats.waitForState(MessageState.SENT, "")
        chats.send(SITE, "  ")

        assertEquals(1, server.sent.size)
        assertEquals("" to 1, chats.chat()?.last?.run { text to files })
    }

    @Test
    fun aMessageWithFilesWrittenOffline_waits_andGoesOnce() = test { chats ->
        website()
        chats.open()
        chats.pick("roses.jpg")
        var again = chats
        offline {
            chats.send(SITE, "Have a look")
            chats.waitForState(MessageState.WAITING, "Have a look")
            again = restarted()
            assertEquals("Also once the app was closed", listOf("roses.jpg"), again.files().map { it.bytes })
        }

        assertTrue(within { again.sendWaiting() })

        assertEquals(listOf("roses.jpg"), server.chats.getValue(SITE).messages.single().files.map { it.name })
        assertEquals(listOf("roses.jpg"), server.filesSent)
        assertEquals(listOf("roses.jpg"), again.files().map { it.bytes })
    }

    /** The connection can go between two files, and a big one takes its time. */
    @Test
    fun aFileThatIsThere_doesntGoASecondTime() = test { chats ->
        website()
        chats.open()
        chats.pick("roses.jpg", "garden.mp4")
        storage.whileMoving = { storage.isReachable = false }

        chats.send(SITE, "Have a look")
        chats.waitForState(MessageState.WAITING, "Have a look")
        assertEquals(emptyList<Any>(), server.chats.getValue(SITE).messages)
        storage.whileMoving = {}
        storage.isReachable = true
        assertTrue(chats.sendWaiting())

        assertEquals(listOf("roses.jpg", "garden.mp4"), server.filesSent)
        assertEquals(listOf("roses.jpg", "garden.mp4"), server.chats.getValue(SITE).messages.single().files.map { it.name })
    }

    /** AI Multi keeps a file without a message for an hour. */
    @Test
    fun filesThatAiMultiHasLost_goAgainByThemselves() = test { chats ->
        website()
        chats.open()
        chats.pick("roses.jpg", "garden.mp4")
        var isLost = false
        server.beforeBody = { path ->
            if (path.endsWith("/messages") && !isLost) {
                isLost = true
                storage.files.clear()
            }
        }

        chats.send(SITE, "Have a look")
        chats.waitForState(MessageState.SENT, "Have a look")

        assertEquals(listOf("roses.jpg", "garden.mp4", "roses.jpg", "garden.mp4"), server.filesSent)
        assertEquals("With the same ID", 1, server.sent.map { it.getString("id") }.distinct().size)
        assertEquals(listOf("roses.jpg", "garden.mp4"), chats.files().map { it.bytes })
    }

    /** A link only works for some minutes, which a big file can take. */
    @Test
    fun afterABigFile_theOtherOnesGetNewPlaces() = test { chats ->
        website()
        chats.open()
        chats.pick("garden.mp4", "roses.jpg")
        storage.whileMoving = {
            storage.whileMoving = {}
            server.now += 10 * 60_000
        }

        chats.send(SITE, "Have a look")
        chats.waitForState(MessageState.SENT, "Have a look")

        assertEquals(listOf("garden.mp4", "roses.jpg"), server.filesSent)
        assertEquals(2, server.asked.count { it == "POST /site/uploads" })
    }

    @Test
    fun aMessageTakenBackWhileItsFileGoes_stopsIt() = test { chats ->
        website()
        chats.open()
        picked.put("garden.mp4", ByteArray(20_000_000))
        assertEquals(emptyList<String>(), chats.addFiles(SITE, listOf("garden.mp4")))
        val hold = CountDownLatch(1)
        storage.beforeBody = { hold.await() }

        chats.send(SITE, "Oops")
        within { chats.observeFiles().first { it.going.isNotEmpty() } }
        chats.delete(chats.messages().single().id)
        hold.countDown()
        // It stops at its next part, which nothing else waits for: the message is gone already.
        within { chats.observeFiles().first { it.going.isEmpty() } }
        assertTrue(chats.sendWaiting())

        assertEquals("Not all of it came", emptyMap<String, ByteArray>(), storage.files.toMap())
        assertEquals(emptyList<Any>(), server.sent)
        assertEquals(emptyList<String>(), chats.texts())
        assertEquals(emptyMap<String, File>(), chats.observeFiles().first().here)
    }

    @Test
    fun aMessageEditedWhileItsFileGoes_goesOnce_withTheNewText() = test { chats ->
        website()
        chats.open()
        chats.pick("roses.jpg")
        val hold = CountDownLatch(1)
        storage.beforeBody = { hold.await() }

        chats.send(SITE, "Have a lok")
        within { chats.observeFiles().first { it.going.isNotEmpty() } }
        chats.edit(chats.messages().single().id, "Have a look")
        hold.countDown()
        chats.waitForState(MessageState.SENT, "Have a look")

        assertEquals(listOf("Have a look"), server.sent.map { it.getString("text") })
        assertEquals(listOf("roses.jpg"), server.filesSent)
        assertEquals(listOf("roses.jpg"), chats.files().map { it.bytes })
    }

    /** AI Multi may have a message whose answer was lost, and its files with it. */
    @Test
    fun aMessageThatMayBeThere_isReplacedThere_withItsFiles() = test { chats ->
        website()
        chats.open()
        chats.pick("roses.jpg")
        server.beforeBody = { if (it.endsWith("/messages")) server.losesNextAnswer = true }

        chats.send(SITE, "Have a lok")
        chats.waitForState(MessageState.WAITING, "Have a lok")
        server.beforeBody = {}
        assertEquals(listOf("Have a lok"), server.texts(SITE))
        chats.edit(chats.messages().single().id, "Have a look")
        chats.waitForState(MessageState.SENT, "Have a look")

        val message = server.chats.getValue(SITE).shown.single()
        assertEquals("Have a look" to listOf("roses.jpg"), message.text to message.files.map { it.name })
        assertEquals(listOf("roses.jpg"), chats.files().map { it.bytes })
        assertEquals(0, server.filesGot)
    }

    /** What AI Multi refuses about a message may be its text. Its files are there by then, and one of them may be big. */
    @Test
    fun aRefusedMessage_goesAgain_withTheFilesThatAreThere() = test { chats ->
        website()
        chats.open()
        chats.pick("garden.mp4")
        server.refuses = { 400 to "Messages can be up to 5,000 characters." }
        chats.send(SITE, "Too long")
        chats.waitForState(MessageState.REFUSED, "Too long")
        server.refuses = { null }

        chats.edit(chats.messages().single().id, "Short")
        chats.waitForState(MessageState.SENT, "Short")

        assertEquals(listOf("garden.mp4"), server.filesSent)
        assertEquals(listOf("garden.mp4"), chats.files().map { it.bytes })
    }

    @Test
    fun aMessageWhoseFileIsGone_saysSo() = test { chats ->
        website()
        chats.open()
        offline {
            chats.pick("roses.jpg")
            chats.send(SITE, "Have a look")
            chats.waitForState(MessageState.WAITING, "Have a look")
        }
        unsent.deleteRecursively()

        assertTrue("There's nothing to wait for", chats.sendWaiting())

        val message = chats.messages().single()
        assertEquals(MessageState.REFUSED, message.state)
        assertEquals("“roses.jpg” isn’t on this phone any more, so this message can’t go.", message.problem)
    }

    @Test
    fun aBigFileInOneChat_doesntHoldAnother() = test { chats ->
        website()
        server.add("trip", "Trip")
        chats.refreshChats()
        chats.pick("garden.mp4")
        val hold = CountDownLatch(1)
        storage.beforeBody = { hold.await() }

        chats.send(SITE, "Have a look")
        within { chats.observeFiles().first { it.going.isNotEmpty() } }
        chats.send("trip", "Elsewhere")
        within { chats.observeMessages("trip").first { it.singleOrNull()?.state == MessageState.SENT } }
        assertEquals(emptyList<String>(), server.texts(SITE))

        hold.countDown()
        chats.waitForState(MessageState.SENT, "Have a look")
    }

    // The box

    @Test
    fun theFilesInTheBox_stay_whenTheAppCloses() = test { chats ->
        website()
        server.add("trip", "Trip")
        chats.refreshChats()
        chats.pick("roses.jpg", "Rent contract.pdf")
        chats.pick("lake.jpg", projectId = "trip")

        val again = restarted()
        val (photo, contract) = again.box()
        assertEquals(listOf("roses.jpg", "Rent contract.pdf"), listOf(photo.bytes, contract.bytes))
        again.removeFile(SITE, photo.uuid)

        assertEquals(listOf("Rent contract.pdf"), again.box().map { it.name })
        assertEquals(listOf("Rent contract.pdf"), restarted().box().map { it.name })
        assertEquals(listOf("Rent contract.pdf", "lake.jpg"), onDisk())
    }

    @Test
    fun aFileThatCantGo_isRefusedAtOnce_withTheReason() = test { chats ->
        website()
        chats.refreshChats()
        picked.put("scan.pdf", ByteArray(12 * 1024 * 1024))
        picked.put("unknown size.pdf", ByteArray(12 * 1024 * 1024))
        picked.withoutSize += "unknown size.pdf"
        picked.put("empty.txt", ByteArray(0))
        picked.unreadable += picked.put("gone.jpg")

        suspend fun refusal(name: String) = chats.addFiles(SITE, listOf(name)).single()
        assertEquals("“scan.pdf” is 12.0 MB. It can be up to 10 MB.", refusal("scan.pdf"))
        assertEquals("“unknown size.pdf” is too big. It can be up to 10 MB.", refusal("unknown size.pdf"))
        assertEquals("“empty.txt” is empty, so it wasn't attached.", refusal("empty.txt"))
        assertEquals("“gone.jpg” couldn't be read, so it wasn't attached.", refusal("gone.jpg"))
        assertEquals("A file couldn't be read, so it wasn't attached.", refusal("never.jpg"))
        assertEquals(
            "“setup.exe” can't be attached. Photos, videos, PDFs, Office files, text and ZIP files can.",
            refusal(picked.put("setup.exe")),
        )
        freeSpace = PrivateAttachedFiles.KEPT_FREE
        assertEquals(
            "There's no room for “roses.jpg” on this phone. Free some space, then try again.",
            refusal(picked.put("roses.jpg")),
        )

        assertEquals(emptyList<Attachment>(), chats.box())
        assertEquals(emptyList<String>(), onDisk())
        assertEquals(emptyMap<String, Any>(), drafts.drafts)
    }

    @Test
    fun aMessageTakesFiveFiles() = test { chats ->
        website()
        chats.refreshChats()
        chats.pick("1.jpg", "2.jpg", "3.jpg")

        val refusals = chats.addFiles(SITE, listOf("4.jpg", "5.jpg", "6.jpg", "7.jpg").map { picked.put(it) })

        assertEquals(listOf("Please attach 5 files or fewer per message."), refusals)
        assertEquals((1..5).map { "$it.jpg" }, chats.box().map { it.name })
    }

    @Test
    fun aFileTakenOutBeforeItsHere_doesntCome() = test { chats ->
        website()
        chats.refreshChats()
        picked.beforeReading = { name ->
            // While the first one comes, the person takes both out.
            if (name == "roses.jpg") runBlocking { chats.box().forEach { chats.removeFile(SITE, it.uuid) } }
        }
        chats.pick("roses.jpg", "garden.mp4")

        assertEquals(emptyList<Attachment>(), chats.box())
        assertEquals(emptyList<String>(), onDisk())
    }

    @Test
    fun aFileInTheBox_showsHowFarItIs() = test { chats ->
        website()
        chats.refreshChats()
        val hold = CountDownLatch(1)
        picked.beforeReading = { hold.await() }
        val adding = launch { chats.pick("roses.jpg") }

        within { chats.observeBoxFiles(SITE).first { files -> files.singleOrNull()?.state is FileState.Adding } }
        chats.send(SITE, "Meanwhile")
        hold.countDown()
        adding.join()

        assertEquals("It stays for the next message", FileState.Here(), chats.box().single().state)
        chats.waitForState(MessageState.SENT, "Meanwhile")
        assertEquals(emptyList<ChatFile>(), chats.messages().single().files)
    }

    // Opening

    @Test
    fun aFile_comesOnce_andOpensAgainWithoutAConnection() = test { chats ->
        website()
        server.post(SITE, "Ana Ruiz", "Have a look", files = listOf("roses.jpg", "Rent contract.pdf"))
        chats.open()
        val (photo, contract) = chats.messages().single().files
        assertEquals("It's asked for as it's needed", 0, server.filesGot)
        assertEquals(FileState.Missing(null), chats.files().first().state)

        assertTrue(chats.getFile(SITE, photo))

        assertEquals(listOf("roses.jpg", null), chats.files().map { it.bytes })
        assertTrue(chats.getFile(SITE, photo))
        assertEquals(1, server.filesGot)
        assertTrue("The token stays with AI Multi", storage.requests.none { "authorization" in it.headers })
        offline {
            val again = restarted()
            assertTrue(again.getFile(SITE, photo))
            assertFalse(again.getFile(SITE, contract))
            assertEquals(listOf(FileState.Here(), FileState.Missing(MissingReason.Failed)), again.files().map { it.state })
        }
        assertEquals(1, server.filesGot)
    }

    /** Opening a chat that is full of photos asks AI Multi one thing about them. */
    @Test
    fun thePhotosOnTheScreen_askForTheirLinksTogether() = test { chats ->
        website()
        repeat(4) { message -> server.post(SITE, "Ana Ruiz", "", files = List(3) { "$message-$it.jpg" }) }
        chats.open()
        val before = server.asked.size
        val photos = chats.messages().flatMap { it.files }

        val came = within { photos.map { async { chats.getFile(SITE, it) } }.awaitAll() }

        assertEquals(List(12) { true }, came)
        val asked = server.asked.drop(before)
        assertEquals(photos.map { it.id }.toSet(), asked.single().substringAfter("ids=").split("%2C", ",").toSet())
        assertEquals(12, server.filesGot)
        assertEquals(photos.map { it.name }.sorted(), onDisk())
    }

    @Test
    fun aFileThatDoesntCome_saysWhy_andComesOnTheNextTap() = test { chats ->
        website()
        server.post(SITE, "Ana Ruiz", "", files = listOf("garden.mp4"))
        chats.open()
        val video = chats.messages().single().files.single()

        storage.cutsNextFile = true
        assertFalse(chats.getFile(SITE, video))
        assertEquals(FileState.Missing(MissingReason.Failed), chats.files().single().state)
        assertEquals("Nothing is left of the half that came", emptyList<String>(), onDisk())
        freeSpace = PrivateAttachedFiles.KEPT_FREE
        assertFalse(chats.getFile(SITE, video))
        assertEquals(FileState.Missing(MissingReason.PhoneFull), chats.files().single().state)

        freeSpace = Long.MAX_VALUE
        assertTrue(chats.getFile(SITE, video))
        assertEquals("garden.mp4", chats.files().single().bytes)
    }

    @Test
    fun aFileThatAiMultiDoesntHave_saysSo() = test { chats ->
        website()
        val message = server.post(SITE, "Ana Ruiz", "", files = listOf("garden.mp4"))
        chats.open()
        storage.files.remove(message.files.single().id)

        assertFalse(chats.getFile(SITE, chats.messages().single().files.single()))

        val file = chats.files().single()
        assertEquals(FileState.Missing(MissingReason.Gone), file.state)
        assertEquals("AI Multi doesn’t have this file any more", file.problem)
    }

    // Deleting

    @Test
    fun aDeletedMessage_takesItsFilesWithIt() = test { chats ->
        website()
        val theirs = server.post(SITE, "Ana Ruiz", "Theirs", files = listOf("theirs.jpg"))
        chats.open()
        chats.pick("mine.jpg")
        chats.send(SITE, "Mine")
        chats.waitForState(MessageState.SENT, "Mine")
        assertTrue(chats.getFile(SITE, chats.messages().first().files.single()))
        assertEquals(listOf("mine.jpg", "theirs.jpg"), onDisk())

        chats.delete(chats.messages().last().id)
        assertEquals(listOf("theirs.jpg"), onDisk())
        server.delete(theirs)
        chats.open()

        assertEquals(emptyList<String>(), onDisk())
    }

    @Test
    fun aMessageDeletedBeforeItGoes_takesItsFilesWithIt() = test { chats ->
        website()
        chats.open()
        offline {
            chats.pick("mine.jpg")
            chats.send(SITE, "Mine")
            chats.waitForState(MessageState.WAITING, "Mine")
            chats.delete(chats.messages().single().id)
        }
        assertEquals(emptyList<String>(), onDisk())
        assertTrue(chats.sendWaiting())
        assertEquals(emptyList<Any>(), server.sent)
    }

    @Test
    fun leavingAProject_deletesItsFiles_andOnlyThose() = test { chats ->
        website()
        server.add("trip", "Trip")
        server.post(SITE, "Ana Ruiz", "", files = listOf("roses.jpg"))
        chats.open()
        assertTrue(chats.getFile(SITE, chats.messages().single().files.single()))
        chats.pick("mine.jpg")
        chats.pick("lake.jpg", projectId = "trip")
        assertEquals(listOf("lake.jpg", "mine.jpg", "roses.jpg"), onDisk())
        server.chats.remove(SITE)

        chats.refreshChats()

        assertEquals(listOf("lake.jpg"), onDisk())
        assertEquals(emptyList<Attachment>(), chats.box())
        assertEquals(setOf(chatFilesDraftBox("trip")), drafts.drafts.keys)
    }

    /** Sync takes a project away with its chat, without a word to the chats. */
    @Test
    fun aProjectThatSyncDeletes_takesItsFilesWithIt() = test { chats ->
        website()
        chats.refreshChats()
        chats.pick("mine.jpg")
        // The app only notices that a chat is gone if it has seen it before.
        letTheAppKnow()

        database.chatDao().remove(SITE)

        chats.waitUntilDeleted(File(unsent, SITE))
        assertEquals(emptyList<String>(), onDisk())
        assertEquals(emptyMap<String, Any>(), drafts.drafts)
    }

    @Test
    fun signingOut_deletesEveryFile() = test { chats ->
        website()
        server.post(SITE, "Ana Ruiz", "", files = listOf("roses.jpg"))
        chats.open()
        assertTrue(chats.getFile(SITE, chats.messages().single().files.single()))
        chats.pick("mine.jpg")
        offline {
            chats.send(SITE, "Not sent yet")
            chats.waitForState(MessageState.WAITING, "Not sent yet")
        }
        chats.pick("next.jpg")
        assertNotNull(drafts.drafts[chatFilesDraftBox(SITE)])

        account.status.value = AccountStatus.SignedOut
        chats.waitUntilDeleted(unsent, copies)

        assertEquals(emptyList<String>(), onDisk())
        assertEquals(emptyList<Attachment>(), chats.box())
        assertNull(drafts.drafts[chatFilesDraftBox(SITE)])
    }

    /** The app can end at a moment when a file is in no box and no message, and a chat can go while the app is closed. */
    @Test
    fun whatNobodyNeedsAnyMore_isDeletedWhenTheAppStarts() = test { chats ->
        website()
        chats.refreshChats()
        chats.pick("mine.jpg")
        fun keep(path: String, at: Long) = File(unsent, path).apply {
            parentFile?.mkdirs()
            writeText(path)
            setLastModified(at)
        }
        keep("$SITE/old.jpg", server.now - 2 * 60 * 60_000)
        keep("$SITE/new.jpg", server.now)
        keep("gone/other.jpg", server.now)

        val again = restarted()
        account.status.value = account.saved
        within { again.observeFiles().first { it.here?.size == 2 } }

        assertEquals(listOf("mine.jpg", "$SITE/new.jpg"), onDisk())
    }
}

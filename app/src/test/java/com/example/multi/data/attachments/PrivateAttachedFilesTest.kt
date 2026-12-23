package com.example.multi.data.attachments

import com.example.multi.data.newUuid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** Where attached files are on the phone (#864): one counts as here only when all of it is. */
class PrivateAttachedFilesTest {

    @get:Rule
    val temporary = TemporaryFolder()

    private val folder by lazy { File(temporary.root, "attachments") }
    private var freeSpace = Long.MAX_VALUE
    private val files by lazy { PrivateAttachedFiles(folder) { freeSpace } }
    private val id = newUuid()

    @Test
    fun aFile_isHereOnceItIsFinished() {
        assertNull("Nobody has looked yet", files.here.value)
        files.start(id).writeText("Roses")
        assertTrue(files.isStarted(id))
        assertEquals(emptySet<String>(), files.list())

        files.finish(id)

        assertFalse(files.isStarted(id))
        assertEquals(setOf(id), files.here.value)
        assertEquals("Roses", files.file(id).readText())
        files.cancel(id) // Nothing is left to cancel.
        assertEquals(setOf(id), files.list())
    }

    @Test
    fun whatStopsHalfway_leavesNothing() {
        files.start(id).writeText("Ro")
        files.cancel(id)
        assertFalse(files.isStarted(id))
        assertThrows(IOException::class.java) { files.finish(id) }

        // The app ended meanwhile.
        files.start(id).writeText("Ro")
        val nextRun = PrivateAttachedFiles(folder) { freeSpace }
        assertEquals(emptySet<String>(), nextRun.list())
        assertFalse(nextRun.isStarted(id))
        assertEquals(emptyList<String>(), folder.list()!!.toList())
    }

    @Test
    fun startingAgain_startsFromNothing() {
        files.start(id).writeText("Roses and tulips")
        files.start(id).appendText("Roses")
        files.finish(id)
        assertEquals("Roses", files.file(id).readText())
    }

    @Test
    fun aFile_canGetAnotherName_onceOrTwice() {
        files.start(id).writeText("Roses")
        files.finish(id)
        val new = newUuid()

        files.rename(from = id, to = new)
        files.rename(from = id, to = new) // As when the app ended before it could note that.

        assertEquals(setOf(new), files.list())
        assertEquals("Roses", files.file(new).readText())
    }

    @Test
    fun deleting_takesWhatIsHere_andTheNextRunSeesTheSame() {
        val other = newUuid()
        for (file in listOf(id, other)) {
            files.start(file).writeText("Roses")
            files.finish(file)
        }

        files.delete(id)
        files.delete(id)

        assertEquals(setOf(other), files.here.value)
        assertEquals(setOf(other), PrivateAttachedFiles(folder) { freeSpace }.list())
    }

    @Test
    fun onlyAnIdNamesAFile() {
        for (name in listOf("../databases/event_database", "", "photo.jpg", id.uppercase(), "$id.part")) {
            assertThrows(name, IllegalArgumentException::class.java) { files.file(name) }
            assertThrows(name, IllegalArgumentException::class.java) { files.start(name) }
        }
        folder.mkdirs()
        File(folder, "photo.jpg").writeText("Not the app's")
        assertEquals(emptySet<String>(), files.list())
    }

    @Test
    fun aStorageThatCantBeRead_isNotAnEmptyOne() {
        folder.writeText("Not a folder")
        assertThrows(IOException::class.java) { files.list() }
        assertNull(files.here.value)
    }

    @Test
    fun aFileFits_whenThePhoneKeepsEnoughForEverythingElse() {
        freeSpace = PrivateAttachedFiles.KEPT_FREE + 100
        assertTrue(files.hasRoomFor(100))
        assertFalse(files.hasRoomFor(101))
    }

    @Test
    fun aChecksum_isTheSha256InHex() {
        val file = File(temporary.root, "abc").apply { writeText("abc") }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", file.checksum())
    }
}

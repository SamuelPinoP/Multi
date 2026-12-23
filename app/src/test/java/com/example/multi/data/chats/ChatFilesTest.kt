package com.example.multi.data.chats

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

/** Where the phone keeps the files of the chats (#859). */
internal class ChatFilesTest {

    @get:Rule
    val folder = TemporaryFolder()

    private var now = 1_800_000_000_000L
    private val unsent by lazy { File(folder.root, "unsent") }
    private val copies by lazy { File(folder.root, "copies") }

    private fun newFiles(maxCopies: Long = 100) = ChatFiles(unsent, copies, maxCopies, freeSpace = { Long.MAX_VALUE }, now = { now })

    private fun file(id: String, name: String = "$id.jpg", size: Int = 40) = ChatFile(id, name, "image/jpeg", size.toLong())

    /** Brings a file with as many bytes as it says. A second passes with each. */
    private fun ChatFiles.bring(file: ChatFile, projectId: String = "site", isUnsent: Boolean = false) {
        now += 1_000
        bring(projectId, file, isUnsent) { it.writeBytes(ByteArray(file.size.toInt())) }
    }

    /** The phone keeps up to 200 MB, here 100 bytes. */
    @Test
    fun pastTheLimit_theFilesThatWerentOpenedForLongestGo() {
        val files = newFiles()
        files.bring(file("mine"), isUnsent = true)
        files.bring(file("a"))
        files.bring(file("b"))
        now += 1_000
        files.touch("a")

        files.bring(file("c"), projectId = "trip")

        assertEquals("The person's own aren't copies, and don't count", setOf("mine", "a", "c"), files.list().keys)
        assertEquals("Also when the app starts again", setOf("mine", "a", "c"), newFiles().list().keys)
    }

    @Test
    fun aFileThatIsBiggerThanTheLimit_stays_untilTheNextOne() {
        val files = newFiles()
        files.bring(file("a"))
        files.bring(file("video", "garden.mp4", size = 300))
        assertEquals(setOf("video"), files.list().keys)

        files.bring(file("b"))

        assertEquals(setOf("b"), files.list().keys)
    }

    @Test
    fun aSentFile_isTheCopyOfTheOneOnAiMulti() {
        val files = newFiles()
        val sent = file("mine", "Rent contract.PDF")
        files.bring(sent, isUnsent = true)

        files.move("site", sent, sent.copy(id = "theirs"))

        assertEquals("The message on the screen has either ID", files.find("mine"), files.find("theirs"))
        assertEquals("Other apps know it by its extension", File(copies, "site/theirs.pdf"), files.find("theirs"))
        assertEquals(setOf("theirs"), newFiles().list().keys)
        files.delete(listOf("theirs"))
        assertNull(files.find("mine"))
    }

    @Test
    fun halfAFile_isNone() {
        val files = newFiles()
        assertThrows(IOException::class.java) {
            files.bring("site", file("a"), isUnsent = false) {
                it.writeBytes(ByteArray(3))
                throw IOException("The connection is gone")
            }
        }
        assertEquals(emptySet<String>(), files.list().keys)
        assertEquals(emptyList<File>(), copies.walk().filter { it.isFile }.toList())

        // The app ends in the middle of one.
        File(copies, "site/b.jpg.part").writeText("Half")
        assertEquals(emptySet<String>(), newFiles().list().keys)
        assertFalse(File(copies, "site/b.jpg.part").exists())
    }

    @Test
    fun aFileDeletedOnItsWay_doesntCome() {
        val files = newFiles()
        for (delete in listOf<() -> Unit>({ files.delete(listOf("a")) }, { files.forget("site") }, { files.clear() })) {
            assertThrows(IOException::class.java) {
                files.bring("site", file("a"), isUnsent = true) {
                    it.writeText("All of it")
                    delete()
                }
            }
            assertNull(files.find("a"))
            assertEquals(emptyList<File>(), unsent.walk().filter { it.isFile }.toList())
        }
    }

    /** Android may empty the app's cache at any time. */
    @Test
    fun aFileThatAndroidTookAway_isntHere() {
        val files = newFiles()
        files.bring(file("a"))
        copies.deleteRecursively()

        assertNull(files.find("a"))
        assertEquals(emptyMap<String, File>(), files.here.value)
        files.bring(file("a"))
        assertTrue(files.find("a")!!.isFile)
    }

    /** AI Multi's IDs name the files here, so nothing else may. */
    @Test
    fun anIdThatIsAPath_isRefused() {
        val files = newFiles()
        for ((project, id) in listOf("site" to "../../a", ".." to "a", "site" to "", "site/x" to "a")) {
            assertThrows(IOException::class.java) { files.bring(file(id), projectId = project) }
        }
        files.bring(file("a", name = "photo.../jpg"))
        assertEquals(File(copies, "site/a"), files.find("a"))
    }
}

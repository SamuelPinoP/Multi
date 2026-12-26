package com.example.multi.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Where recordings are kept: a file of their own each, in the app's audio folder and nowhere else. */
class PrivateAudioFilesTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val directory: File get() = File(folder.root, "audio")
    private val files by lazy { PrivateAudioFiles(directory) }

    @Test
    fun create_makesANewEmptyM4aFile_inTheAudioFolder() {
        val first = files.create()
        val second = files.create()

        assertNotEquals(first, second)
        for (name in listOf(first, second)) {
            assertTrue(name, name.endsWith(".m4a"))
            assertTrue(PrivateAudioFiles.isRecordingName(name))
            assertEquals(File(directory, name), files.file(name))
            assertTrue(files.exists(name))
            assertEquals(0L, files.file(name).length())
        }
    }

    @Test
    fun delete_removesTheFile_andDoesNothingOnceItIsGone() {
        val name = files.create()

        files.delete(name)
        files.delete(name)

        assertFalse(files.exists(name))
        assertFalse(File(directory, name).exists())
    }

    @Test
    fun list_namesTheRecordings_andNothingElseInTheFolder() {
        assertEquals(emptyList<String>(), files.list())
        val first = files.create()
        val second = files.create()
        File(directory, "notes.txt").writeText("Not a recording")

        assertEquals(setOf(first, second), files.list().toSet())
        assertEquals(2, files.list().size)
    }

    @Test
    fun aNameThatIsntARecording_neverReachesAFile() {
        val outside = folder.newFile("events.db")
        val names = listOf("../events.db", "events.db", "audio/../../events.db", "", "/data/x.m4a")

        for (name in names) {
            assertFalse(name, files.exists(name))
            files.delete(name)
            assertThrows(name, IllegalArgumentException::class.java) { files.file(name) }
        }
        assertTrue(outside.exists())
    }

    /** The list asks each time it changes (#905). */
    @Test
    fun aRecordingsLength_isReadOnce_andGoesWithIt() {
        val asked = mutableListOf<String>()
        val files = PrivateAudioFiles(directory) { file ->
            asked += file.name
            36_000L.takeIf { file.length() > 0 }
        }
        val whole = files.create().also { files.file(it).writeText("sound") }
        val broken = files.create()
        val gone = files.create().also(files::delete)

        files.readLengths(listOf(whole, broken, gone, "../notes.db"))
        files.readLengths(listOf(whole))

        assertEquals(mapOf(whole to 36_000L), files.lengths.value)
        assertEquals(listOf(whole, broken), asked)

        files.delete(whole)

        assertEquals(emptyMap<String, Long>(), files.lengths.value)
    }
}

package com.example.multi.data.attachments

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** Which files AI Multi takes on a task or a note, and what the app says about the others (#865). */
class FileRulesTest {

    private val mb = 1024 * 1024L

    @Test
    fun theNameSaysWhatAFileIs() {
        assertEquals("image/jpeg", fileType("roses.jpg"))
        assertEquals("image/jpeg", fileType("ROSES.JPEG"))
        assertEquals("video/quicktime", fileType("garden.party.MOV"))
        assertEquals("application/pdf", fileType("contract.pdf"))
        for (name in listOf("run.exe", "notes", ".pdf", "contract.pdf.", "")) {
            assertEquals(name, "application/octet-stream", fileType(name))
        }
        assertEquals("JPG image", fileLabel("roses.jpeg"))
        assertEquals("Word document", fileLabel("Letter.docx"))
        assertEquals("File", fileLabel("run.exe"))
        assertTrue(isPhoto(fileType("roses.webp")))
        assertTrue(isVideo(fileType("garden.webm")))
        assertFalse(isPhoto(fileType("contract.pdf")) || isVideo(fileType("contract.pdf")))
    }

    @Test
    fun aFileThatAiMultiTakes_isNotRefused() {
        assertNull(refusalOf("roses.jpg", 10 * mb))
        assertNull(refusalOf("garden.mp4", 100 * mb))
        assertNull(refusalOf("contract.pdf", 1))
        assertNull("Nobody knows how big it is yet", refusalOf("contract.pdf", null))
    }

    @Test
    fun anyOtherFile_isRefusedWithTheReason() {
        assertEquals("“run.exe” can't be attached. Photos, videos, PDFs, Office files, text and ZIP files can.", refusalOf("run.exe", 1))
        assertEquals("“notes” can't be attached. Photos, videos, PDFs, Office files, text and ZIP files can.", refusalOf("notes", null))
        assertEquals(
            "“IMG_1.HEIC” is a HEIC photo, which can't be attached. JPG, PNG, GIF and WEBP ones can.",
            refusalOf("IMG_1.HEIC", 1),
        )
        assertEquals("“roses.jpg” is empty, so it wasn't attached.", refusalOf("roses.jpg", 0))
        assertEquals("“roses.jpg” is too big. It can be up to 10 MB.", tooBig("roses.jpg"))
        assertEquals("There's room for 20 files here, so “roses.jpg” wasn't attached.", tooMany("roses.jpg"))
    }

    @Test
    fun aFileThatIsTooBig_isRefusedWithHowBigItIs() {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.US)
        try {
            assertEquals("“roses.jpg” is 12.0 MB. It can be up to 10 MB.", refusalOf("roses.jpg", 12 * mb))
            assertEquals("“garden.mp4” is 150.0 MB. It can be up to 100 MB.", refusalOf("garden.mp4", 150 * mb))
        } finally {
            Locale.setDefault(before)
        }
        assertEquals(10 * mb, maxFileSize("contract.pdf"))
        assertEquals(100 * mb, maxFileSize("garden.mov"))
    }

    @Test
    fun aName_isKeptWithoutFoldersOrHiddenCharacters() {
        assertEquals("roses.jpg", cleanFileName("DCIM/Camera/roses.jpg"))
        assertEquals("roses.jpg", cleanFileName("C:\\Photos\\roses.jpg"))
        assertEquals("roses.jpg", cleanFileName(" ro\u0000ses\n.jpg "))
        assertEquals("The end of a name can't be turned round", "holidaygpj.exe", cleanFileName("holiday\u202egpj.exe"))
        assertEquals("attachment", cleanFileName(""))
        assertEquals("attachment", cleanFileName("Photos/"))
    }

    @Test
    fun aNameThatSaysNothing_getsTheTypesExtension() {
        assertEquals("scan.pdf", cleanFileName("scan", "application/pdf"))
        assertEquals("1000001.jpg", cleanFileName("1000001", "image/jpeg"))
        assertEquals("attachment.mp4", cleanFileName("", "video/mp4"))
        assertEquals("The name's own says enough", "roses.jpeg", cleanFileName("roses.jpeg", "image/png"))
        assertEquals("AI Multi doesn't take these", "scan", cleanFileName("scan", "application/x-secret"))
        assertEquals("scan.v2.pdf", cleanFileName("scan.v2", "application/pdf"))
    }

    @Test
    fun aLongName_isCutBeforeItsExtension() {
        val name = cleanFileName("a".repeat(300) + ".docx")
        assertEquals(180, name.length)
        assertTrue(name.endsWith("a.docx"))
        assertEquals(180, cleanFileName("b".repeat(300)).length)
        assertEquals(180, cleanFileName("c." + "d".repeat(300)).length)
    }

    @Test
    fun aSize_isSaidAsAPersonReadsIt() {
        val sizes = mapOf(512L to "512 B", 1536L to "1.5 KB", 640_000L to "625.0 KB", 5 * mb / 2 to "2.5 MB", 3 * 1024 * mb to "3.0 GB")
        for ((size, said) in sizes) assertEquals(said, formatFileSize(size, Locale.US))
        assertEquals("2,5 MB", formatFileSize(5 * mb / 2, Locale.GERMANY))
    }
}

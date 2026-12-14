package com.example.multi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Every picture in the app is what its ending says. A release build stops at a JPEG named .png, but a debug build takes
 * it as it is, and CI only makes debug builds (#810).
 */
class PictureFormatTest {

    private val res: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { File(it, "app/src/main/res") }
        .firstOrNull { it.isDirectory }
        ?: error("app/src/main/res not found above ${File("").absolutePath}")

    @Test
    fun everyPictureIsWhatItsEndingSays() {
        val pictures = res.walk().filter { it.extension.lowercase() in FORMATS }.toList()
        assertTrue("No pictures in $res", pictures.isNotEmpty())

        val misnamed = pictures
            .filter { formatOf(it) != FORMATS[it.extension.lowercase()] }
            .map { "${it.relativeTo(res).invariantSeparatorsPath} is ${formatOf(it)}" }
        assertEquals("Pictures with the wrong ending", emptyList<String>(), misnamed)
    }

    /** What the file really is: each format starts with bytes of its own. */
    private fun formatOf(picture: File): String {
        val start = picture.inputStream().use { stream -> ByteArray(12).also { stream.read(it) } }
            .toString(Charsets.ISO_8859_1)
        return when {
            start.startsWith("\u0089PNG\r\n\u001A\n") -> "PNG"
            start.startsWith("\u00FF\u00D8\u00FF") -> "JPEG"
            start.startsWith("RIFF") && start.endsWith("WEBP") -> "WebP"
            else -> "something else"
        }
    }

    private companion object {
        val FORMATS = mapOf("png" to "PNG", "jpg" to "JPEG", "jpeg" to "JPEG", "webp" to "WebP")
    }
}

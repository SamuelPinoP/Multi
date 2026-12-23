package com.example.multi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Every picture in the app's sources is what its ending says: in the resources of every source set, and the Play
 * Store's icon. A release build stops at a JPEG named .png, but a debug build takes it as it is, and CI only makes debug
 * builds (#810). Since the app's icon became a drawing (#844), the Play Store's icon may be the only picture.
 */
class PictureFormatTest {

    private val src: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { File(it, "app/src") }
        .firstOrNull { File(it, "main/res").isDirectory }
        ?: error("app/src/main/res not found above ${File("").absolutePath}")

    @Test
    fun everyPictureIsWhatItsEndingSays() {
        val pictures = src.walk().filter { it.extension.lowercase() in FORMATS }.toList()
        assertTrue("No pictures in $src", pictures.isNotEmpty())

        val misnamed = pictures
            .filter { formatOf(it) != FORMATS[it.extension.lowercase()] }
            .map { "${it.relativeTo(src).invariantSeparatorsPath} is ${formatOf(it)}" }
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

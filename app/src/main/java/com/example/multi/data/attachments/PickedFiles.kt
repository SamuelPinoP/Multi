package com.example.multi.data.attachments

import android.content.Context
import android.provider.OpenableColumns
import androidx.core.net.toUri
import java.io.IOException
import java.io.InputStream

/**
 * A file that the person picked, in another app or in the phone's own folders.
 *
 * @property name what it's called, as AI Multi would keep it: see [cleanFileName].
 * @property size its bytes, or null when the app that it's in doesn't say.
 */
data class PickedFile(val uri: String, val name: String, val size: Long?)

/** Reads the files that the person picks with Android's own pickers (#865), which let the app read just those. */
interface PickedFiles {

    /** @throws IOException when the file can't be read. */
    fun look(uri: String): PickedFile

    /** @throws IOException when the file can't be read. */
    fun open(uri: String): InputStream
}

/** [PickedFiles] with Android's content providers. */
class ContentPickedFiles(private val context: Context) : PickedFiles {

    private val resolver get() = context.contentResolver

    override fun look(uri: String): PickedFile = reading {
        val source = uri.toUri()
        var name: String? = null
        var size: Long? = null
        resolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { row ->
            if (row.moveToFirst()) {
                name = row.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let(row::getString)
                // Some say 0 for a size that they don't know. An empty file shows when it's read.
                size = row.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !row.isNull(it) }?.let(row::getLong)?.takeIf { it > 0 }
            }
        }
        PickedFile(uri, cleanFileName(name ?: source.lastPathSegment.orEmpty(), resolver.getType(source)), size)
    }

    override fun open(uri: String): InputStream = reading {
        resolver.openInputStream(uri.toUri()) ?: throw IOException("The app that has the file is gone")
    }

    /** What goes wrong in the other app comes here as any exception, such as when it doesn't let this one read the file any more. */
    private fun <T> reading(read: () -> T): T = try {
        read()
    } catch (e: RuntimeException) {
        throw IOException("Can't read the picked file", e)
    }
}

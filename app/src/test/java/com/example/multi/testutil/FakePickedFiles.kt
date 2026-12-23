package com.example.multi.testutil

import com.example.multi.data.attachments.PickedFile
import com.example.multi.data.attachments.PickedFiles
import java.io.IOException
import java.io.InputStream

/** Files that the person can pick in a test, without another app: each is known by its name, which is its URI too. */
class FakePickedFiles : PickedFiles {

    private val files = mutableMapOf<String, ByteArray>()

    /** The files that other apps don't say the size of. */
    val withoutSize = mutableSetOf<String>()

    /** The files that can't be opened any more once they've been picked. */
    val unreadable = mutableSetOf<String>()

    /** Runs before the bytes of a file are read, with its name. */
    var beforeReading: (String) -> Unit = {}

    /** There's a file called [name] to pick. Returns its URI. */
    fun put(name: String, bytes: ByteArray = name.toByteArray()): String {
        files[name] = bytes
        return name
    }

    override fun look(uri: String): PickedFile {
        val bytes = files[uri] ?: throw IOException("There's no $uri")
        return PickedFile(uri, name = uri, size = bytes.size.toLong().takeIf { uri !in withoutSize })
    }

    override fun open(uri: String): InputStream {
        beforeReading(uri)
        if (uri in unreadable) throw IOException("$uri is gone")
        return files.getValue(uri).inputStream()
    }
}

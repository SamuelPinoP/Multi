package com.example.multi.data

import android.content.Context
import java.io.File

/**
 * Where audio notes keep their recordings (#737): `.m4a` files in the app's
 * private storage, which other apps can't read. A note keeps only its
 * recording's name, never a path, so it finds the file again after the app's
 * data moves to a new phone.
 *
 * The file is made when recording starts, kept while its note is in use or in
 * the trash, and deleted when the note is deleted for good (see
 * [RoomNotesRepository]).
 */
interface AudioFiles {

    /** Makes a new, empty file to record into, and returns its name. */
    fun create(): String

    /** The file named [name], to record into or to play. */
    fun file(name: String): File

    /** Whether the recording [name] is on this phone. */
    fun exists(name: String): Boolean

    /** Deletes the recording [name]. Nothing happens when it's gone already. */
    fun delete(name: String)

    /** The names of every recording on this phone. */
    fun list(): List<String>
}

/** [AudioFiles] in [directory], which is `files/audio/` in the app's private storage. */
class PrivateAudioFiles(private val directory: File) : AudioFiles {

    constructor(context: Context) : this(File(context.filesDir, DIRECTORY))

    override fun create(): String {
        directory.mkdirs()
        val name = "${newUuid()}$EXTENSION"
        check(File(directory, name).createNewFile()) { "Couldn't make a file for the recording" }
        return name
    }

    override fun file(name: String): File {
        require(isRecordingName(name)) { "Not a recording: $name" }
        return File(directory, name)
    }

    override fun exists(name: String): Boolean = isRecordingName(name) && File(directory, name).isFile

    override fun delete(name: String) {
        if (isRecordingName(name)) File(directory, name).delete()
    }

    override fun list(): List<String> = directory.list().orEmpty().filter(::isRecordingName)

    companion object {
        /** The folder in the app's files, which `backup_rules.xml` and `data_extraction_rules.xml` name too. */
        const val DIRECTORY = "audio"

        const val EXTENSION = ".m4a"

        /** A name [create] gives: a uuid and the extension, so a name can never reach outside [directory]. */
        private val NAME = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.m4a")

        fun isRecordingName(name: String): Boolean = NAME.matches(name)
    }
}

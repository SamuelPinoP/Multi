package com.example.multi.data

import android.content.Context
import android.media.MediaMetadataRetriever
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

/**
 * Where voice notes keep their recordings (#737): `.m4a` files in the app's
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

    /** How long recordings are, in milliseconds, by name: those that [readLengths] has read so far (#905). */
    val lengths: StateFlow<Map<String, Long>>

    /** Reads how long each of [names] is into [lengths], once each. One that's gone, or isn't sound, has no length. */
    fun readLengths(names: Collection<String>)
}

/**
 * [AudioFiles] in [directory], which is `files/audio/` in the app's private storage.
 *
 * @param readLength how long the recording in a file is, in milliseconds, or null when it can't be read.
 */
class PrivateAudioFiles(
    private val directory: File,
    private val readLength: (File) -> Long? = ::recordingLength,
) : AudioFiles {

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
        if (!isRecordingName(name)) return
        File(directory, name).delete()
        _lengths.update { it - name }
    }

    override fun list(): List<String> = directory.list().orEmpty().filter(::isRecordingName)

    private val _lengths = MutableStateFlow(emptyMap<String, Long>())
    override val lengths: StateFlow<Map<String, Long>> = _lengths.asStateFlow()

    override fun readLengths(names: Collection<String>) {
        val read = names.filter { it !in _lengths.value && exists(it) }
            .mapNotNull { name -> readLength(file(name))?.let { name to it } }
        if (read.isNotEmpty()) _lengths.update { it + read }
    }

    companion object {
        /** The folder in the app's files, which `backup_rules.xml` and `data_extraction_rules.xml` name too. */
        const val DIRECTORY = "audio"

        const val EXTENSION = ".m4a"

        /** A name [create] gives: a uuid and the extension, so a name can never reach outside [directory]. */
        private val NAME = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.m4a")

        fun isRecordingName(name: String): Boolean = NAME.matches(name)
    }
}

/** How long the recording in [file] is, in milliseconds, as Android reads it, or null when it isn't sound. */
private fun recordingLength(file: File): Long? {
    val reader = MediaMetadataRetriever()
    return try {
        reader.setDataSource(file.path)
        reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
    } catch (_: RuntimeException) {
        null
    } finally {
        reader.release()
    }
}

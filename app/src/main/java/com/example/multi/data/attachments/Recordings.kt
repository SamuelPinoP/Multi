package com.example.multi.data.attachments

import android.media.MediaMetadataRetriever
import java.io.File

/*
 * The recordings of voice notes (#907). A recording is one of its note's files:
 * it travels, waits, is deleted and comes back as the others do. What makes it
 * a recording is how long it is, and what became of its words, which are in the
 * note's own text.
 *
 * The rules of their numbers and their names are AI Multi's own (its
 * `src/lib/voice-notes/core.ts`), so that a note is the same wherever it's
 * opened. The note itself isn't asked which recordings it has had: their
 * numbers are in the names of their files and in the lines over their words.
 */

/**
 * What became of a recording's words. AI Multi's own names, in its order: it only goes on in this order, so a device that
 * says it late undoes nothing.
 */
enum class RecordingWords {
    /** They aren't written yet. */
    PENDING,

    /** All of it was listened to, and there were none. */
    NONE_HEARD,

    /** They're in the note's text. */
    WRITTEN,
    ;

    companion object {
        /** What AI Multi says, or null for something that this app doesn't know. */
        fun of(name: String?): RecordingWords? = entries.find { it.name == name }
    }
}

/** What only this phone knows of a recording's words. */
enum class WordsHere {
    /** This phone made the recording, and couldn't write its words. */
    MISSING,

    /** The same, but for the first of them, which are in the note's text. */
    SOME_MISSING,

    /** What became of them, which AI Multi hasn't heard yet. */
    UNSAID,
}

/** What there is to say about the words of a recording, under its player. */
enum class WordsNews {
    /** They're being written. */
    WRITING,

    /** They aren't written. */
    NOT_WRITTEN,

    /** This phone made the recording, and couldn't write them. */
    MISSING,

    /** This phone made the recording, and couldn't write all of them. */
    SOME_MISSING,
}

/**
 * What makes a file on a note a recording.
 *
 * @property madeAt when it was started, in UTC epoch milliseconds.
 * @property seconds how long it is.
 * @property news what there is to say about its words, or null when they're in the note's text or there are none.
 */
data class Recording(val madeAt: Long, val seconds: Long, val news: WordsNews? = null)

/**
 * A recording that has just been made, which is among the [AttachedFiles] as [uuid].
 *
 * @property madeAt when it was started, in UTC epoch milliseconds.
 */
data class NewRecording(val uuid: String, val seconds: Long, val madeAt: Long)

/** How it ended with the words of a recording on the phone that made it. */
enum class WordsEnd {
    /** All of it was listened to. */
    ALL_IN,

    /** They stopped before the end, or never started. */
    STOPPED,

    /** The person wanted only the sound. */
    NOT_ASKED,
}

/** What a note is called that has a recording and neither a title nor a text: AI Multi keeps no note without either. */
internal const val VOICE_NOTE = "Voice note"

/** What this phone's recordings are: AAC in an MP4 file. */
internal const val RECORDING_EXTENSION = ".m4a"
internal const val RECORDING_TYPE = "audio/mp4"

/** What sound is in a recording's file, by its extension, as AI Multi says it. */
private val SOUND_TYPES = mapOf("webm" to "audio/webm", "ogg" to "audio/ogg", "m4a" to RECORDING_TYPE, "mp4" to RECORDING_TYPE)

/** The number in a recording's file [name]: 2 for "Recording 2.webm", and 0 for one without. */
private fun numberIn(name: String): Int = Regex("^Recording (\\d{1,3})\\b").find(name)?.groupValues?.get(1)?.toInt() ?: 0

/**
 * The numbers of a note's recordings, by the [names] of their files, in the order they were made. When one is deleted, the
 * others keep theirs.
 */
internal fun recordingNumbers(names: List<String>): List<Int> {
    var last = 0
    return names.map { name -> maxOf(last + 1, numberIn(name)).also { last = it } }
}

/** The number of a new recording on a note with the recordings called [names] and this [text]: no other one has or had it. */
internal fun nextRecordingNumber(names: List<String>, text: String): Int {
    val named = Regex("^Recording (\\d{1,3}), ", RegexOption.MULTILINE).findAll(text).map { it.groupValues[1].toInt() }
    return maxOf(0, recordingNumbers(names).maxOrNull() ?: 0, named.maxOrNull() ?: 0) + 1
}

/** What the file of a note's recording [number] is called. The number is what the other devices go by. */
internal fun recordingFileName(number: Int, extension: String = RECORDING_EXTENSION): String =
    (if (number > 1) "Recording $number" else VOICE_NOTE) + extension

/** The line over the words of a note's recording [number], from the second one on. [time] is when it was made, as in "3:15 PM". */
internal fun recordingHeading(number: Int, time: String): String? = if (number > 1) "Recording $number, $time" else null

/** The type of a recording's file by its [name], which on AI Multi can also be one that a browser made. */
internal fun soundType(name: String): String = SOUND_TYPES[name.substringAfterLast('.').lowercase()] ?: RECORDING_TYPE

/** How long the recording in [file] is, in milliseconds, as Android reads it, or null when it isn't sound. */
internal fun recordingLength(file: File): Long? {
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

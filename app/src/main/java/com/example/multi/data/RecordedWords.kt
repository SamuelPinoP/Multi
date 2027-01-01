package com.example.multi.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/** How far this phone is with the words of a recording that the person asked it to write (#907). */
enum class WordsWriting {
    WRITING,

    /** All of it was listened to, and there were none. */
    NONE_HEARD,

    /** They couldn't be written. The person can ask again. */
    FAILED,
}

/** Listens to a recording that is on the phone already (#907), as opposed to [AudioRecorder], which makes one. */
interface RecordingListener {

    /** Whether this phone can: Android 13 and later, with a speech recognizer. */
    fun isAvailable(): Boolean

    /**
     * What is said in the [recording], or an empty text when nothing is. It can take as long as the recording is.
     *
     * @throws ListeningException when not all of it could be listened to.
     */
    suspend fun listenTo(recording: File): String
}

/** A recording that couldn't be listened to, or not to its end. */
class ListeningException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Writes the words of recordings that have none (#907), such as one made in a
 * phone's browser, when the person asks for it: [listener] listens to the
 * sound, and they go at the end of the note's text, all at once.
 *
 * Another device may write them in the meantime. So the phone [checks][check]
 * with AI Multi before it saves them, and [notes] keeps only the first ones.
 *
 * It lives as long as the app rather than a screen: it goes on when the note
 * closes. Only the phone's memory knows that it's writing, so when the app ends
 * the recording is as it was before.
 *
 * @param check gets what changed on AI Multi, as far as that can be reached.
 * @param onWritten says that there is something for AI Multi.
 */
class RecordedWords(
    private val listener: RecordingListener,
    private val notes: NotesRepository,
    private val scope: CoroutineScope,
    private val check: suspend () -> Unit = {},
    private val onWritten: () -> Unit = {},
) {
    /** Whether this phone can write them at all. */
    val canWrite: Boolean by lazy { listener.isAvailable() }

    private val _progress = MutableStateFlow(emptyMap<String, WordsWriting>())

    /** How far it is with the recordings that it was asked about since the app started, by their uuids. */
    val progress: StateFlow<Map<String, WordsWriting>> = _progress.asStateFlow()

    /** A phone has one speech recognizer, so one recording waits for the other. */
    private val turns = Mutex()

    /** Writes the words of the [recording], which is in [file]. Nothing happens while it's doing that already. */
    fun write(recording: String, file: File) {
        if (_progress.value[recording] == WordsWriting.WRITING) return
        _progress.update { it + (recording to WordsWriting.WRITING) }
        scope.launch {
            val outcome = try {
                turns.withLock { listen(recording, file) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                WordsWriting.FAILED
            }
            _progress.update { if (outcome == null) it - recording else it + (recording to outcome) }
        }
    }

    /** @return what there is to say about it, or null when the words are in the note. */
    private suspend fun listen(recording: String, file: File): WordsWriting? {
        val words = listener.listenTo(file)
        check()
        // When another device was first, what it heard is in the note, and there's nothing left to say.
        if (!notes.writeWords(recording, words)) return null
        onWritten()
        return if (words.isBlank()) WordsWriting.NONE_HEARD else null
    }
}

package com.example.multi.data

import android.os.SystemClock
import com.example.multi.Note
import com.example.multi.util.capitalizeSentences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How an audio note is made (#737). */
enum class RecordingMode {
    /** The recording is kept, and what is said becomes its text: Android 13 and later. */
    AUDIO_AND_TEXT,

    /** The recording is kept, with no text: on older phones, or with no speech recognizer. */
    AUDIO,

    /** What is said becomes the note's text, and no recording is kept: on older phones, when chosen. */
    TEXT,
}

/** Where the audio note being made is. */
sealed interface AudioNoteState {

    /** Nothing is recording. */
    data object Idle : AudioNoteState

    /**
     * Recording in [mode]: since [startedAt], on the recorder's clock, once
     * the microphone is on, with the [transcript] so far. [wordsStopped] says
     * why the words stopped while the recording goes on.
     */
    data class Recording(
        val mode: RecordingMode,
        val startedAt: Long? = null,
        val transcript: String = "",
        val wordsStopped: SpeechError? = null,
    ) : AudioNoteState

    /** Stopped after [duration] milliseconds: the file is being finished, the last words come in, and the note is saved. */
    data class Saving(val mode: RecordingMode, val duration: Long, val transcript: String) : AudioNoteState

    /** The audio note is saved as [note]. */
    data class Saved(val note: Note) : AudioNoteState

    /**
     * Nothing was saved: the recording failed because of [problem], or, with
     * only text, listening did because of [speechError]. Neither means the
     * note couldn't be written.
     */
    data class Failed(val problem: RecordingProblem? = null, val speechError: SpeechError? = null) : AudioNoteState
}

/** Keeps the app in the foreground while a note records, so recording goes on with the screen off (#737). */
fun interface RecordingForeground {
    /** Called when recording starts, while Multi is on screen. The service leaves once nothing records. */
    fun start()
}

/**
 * Makes audio notes (#737), one at a time: records into a new file from
 * [files] with [recorder], or in [RecordingMode.TEXT] only listens with
 * [speech], then saves the note, with its recording and the transcript as its
 * text, through [notes].
 *
 * It lives as long as the app rather than a screen, so the recording goes on
 * when the screen turns off or Multi goes to the background, kept alive by
 * [foreground]'s service; the recording page and the notification both show
 * and stop the same recording.
 *
 * A recording that is discarded, or fails, leaves no file and no note.
 */
class AudioNoteRecorder(
    private val recorder: AudioRecorder,
    private val speech: SpeechToText,
    private val files: AudioFiles,
    private val notes: NotesRepository,
    private val foreground: RecordingForeground,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val now: () -> Long = System::currentTimeMillis,
) {

    private val _state = MutableStateFlow<AudioNoteState>(AudioNoteState.Idle)
    val state: StateFlow<AudioNoteState> = _state.asStateFlow()

    /** Whether a note records or saves now. */
    val isMakingNote: Boolean get() = _state.value.let { it is AudioNoteState.Recording || it is AudioNoteState.Saving }

    /**
     * The ways this phone can make an audio note: both at once from Android
     * 13, or the recording or the text on older phones; none without a
     * microphone.
     */
    val modes: List<RecordingMode> by lazy {
        when {
            !recorder.isAvailable() -> emptyList()
            recorder.transcribesWhileRecording() -> listOf(RecordingMode.AUDIO_AND_TEXT)
            speech.isAvailable() -> listOf(RecordingMode.AUDIO, RecordingMode.TEXT)
            else -> listOf(RecordingMode.AUDIO)
        }
    }

    private var job: Job? = null
    private var stopRequested = false
    private var leftovers: Job? = null

    /** Starts a new note in [mode]. Nothing happens while another one records or saves. */
    fun start(mode: RecordingMode) {
        if (isMakingNote) return
        stopRequested = false
        _state.value = AudioNoteState.Recording(mode)
        foreground.start()
        val cleaning = leftovers
        job = scope.launch {
            // A new recording's file mustn't look like a leftover.
            cleaning?.join()
            if (mode == RecordingMode.TEXT) listenForText() else record(mode)
        }
    }

    /**
     * Deletes the recordings no note keeps: what a recording that the app's
     * end interrupted left, which can't be played. Done once, while nothing
     * records; a recording that starts meanwhile waits for it.
     */
    fun deleteLeftovers() {
        if (leftovers != null || _state.value !is AudioNoteState.Idle) return
        leftovers = scope.launch {
            try {
                withContext(ioDispatcher) {
                    val kept = notes.recordings().toSet()
                    files.list().filterNot { it in kept }.forEach(files::delete)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // They're only taking space: the next time the app starts tries again.
            }
        }
    }

    /** Stops recording and saves the note, with the last words once they're in. */
    fun stop() {
        val recording = _state.value as? AudioNoteState.Recording ?: return
        stopRequested = true
        _state.value = AudioNoteState.Saving(recording.mode, elapsed(recording), recording.transcript)
        if (recording.mode == RecordingMode.TEXT) speech.stop() else recorder.stop()
    }

    /** Stops recording and throws it away: no note, and no file. */
    fun discard() {
        if (_state.value !is AudioNoteState.Recording) return
        job?.cancel()
        job = null
        _state.value = AudioNoteState.Idle
    }

    /** The screen showed the saved note or the problem: nothing is going on any more. */
    fun acknowledge() {
        val current = _state.value
        if (current is AudioNoteState.Saved || current is AudioNoteState.Failed) _state.value = AudioNoteState.Idle
    }

    /** How long the note has recorded, in milliseconds: 0 until the microphone is on. */
    fun elapsedMillis(): Long = when (val current = _state.value) {
        is AudioNoteState.Recording -> elapsed(current)
        is AudioNoteState.Saving -> current.duration
        else -> 0L
    }

    private fun elapsed(recording: AudioNoteState.Recording): Long =
        recording.startedAt?.let { (clock() - it).coerceAtLeast(0L) } ?: 0L

    private suspend fun record(mode: RecordingMode) {
        val name = try {
            withContext(ioDispatcher) { files.create() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.value = AudioNoteState.Failed(problem = RecordingProblem.FILE)
            return
        }
        try {
            recorder.record(files.file(name), transcribe = mode == RecordingMode.AUDIO_AND_TEXT).collect { event ->
                when (event) {
                    RecordingEvent.Started -> started()
                    is RecordingEvent.Words -> showWords(event.transcript)
                    is RecordingEvent.WordsStopped -> _state.update {
                        (it as? AudioNoteState.Recording)?.copy(wordsStopped = event.error) ?: it
                    }
                }
            }
            save(transcript(), audioFile = name)
        } catch (e: CancellationException) {
            // Discarded: the recording goes.
            withContext(NonCancellable + ioDispatcher) { files.delete(name) }
            throw e
        } catch (e: Exception) {
            withContext(NonCancellable + ioDispatcher) { files.delete(name) }
            _state.value = AudioNoteState.Failed(problem = (e as? RecordingException)?.problem)
        }
    }

    /**
     * Listens again each time the recognizer stops at a pause, until [stop],
     * and saves what was said as a note without a recording.
     */
    private suspend fun listenForText() {
        var said = ""
        var problem: SpeechError? = null
        while (!stopRequested && problem == null) {
            var ended = false
            speech.listen()
                .catch { emit(SpeechEvent.Failed(SpeechError.OTHER)) }
                .collect { event ->
                    when (event) {
                        SpeechEvent.Ready -> started()
                        is SpeechEvent.Level -> Unit
                        is SpeechEvent.Partial -> showWords(join(said, event.words))
                        is SpeechEvent.Final -> {
                            said = join(said, event.text)
                            showWords(said)
                            ended = true
                        }
                        is SpeechEvent.Failed -> {
                            if (event.error != SpeechError.NOTHING_HEARD) problem = event.error
                            ended = true
                        }
                    }
                }
            // A recognizer that went away without ending can't be asked again.
            if (!ended && problem == null) problem = SpeechError.OTHER
        }
        try {
            when {
                said.isNotBlank() -> save(said, audioFile = null)
                else -> _state.value = AudioNoteState.Failed(speechError = problem ?: SpeechError.NOTHING_HEARD)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.value = AudioNoteState.Failed()
        }
    }

    private fun started() = _state.update { current ->
        if (current is AudioNoteState.Recording && current.startedAt == null) current.copy(startedAt = clock()) else current
    }

    private fun showWords(transcript: String) = _state.update { current ->
        when (current) {
            is AudioNoteState.Recording -> current.copy(transcript = transcript)
            is AudioNoteState.Saving -> current.copy(transcript = transcript)
            else -> current
        }
    }

    private fun transcript(): String = when (val current = _state.value) {
        is AudioNoteState.Recording -> current.transcript
        is AudioNoteState.Saving -> current.transcript
        else -> ""
    }

    private suspend fun save(transcript: String, audioFile: String?) {
        val time = now()
        val note = Note(
            header = "",
            content = transcript.trim().capitalizeSentences(),
            created = time,
            lastOpened = time,
            audioFile = audioFile,
        )
        val id = notes.insert(note)
        _state.value = AudioNoteState.Saved(note.copy(id = id))
    }

    private companion object {
        fun join(said: String, words: String): String = listOf(said, words.trim()).filter { it.isNotBlank() }.joinToString(" ")
    }
}

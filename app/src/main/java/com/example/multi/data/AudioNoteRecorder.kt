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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How a voice note is made (#737). */
enum class RecordingMode {
    /** The recording is kept, and what is said becomes its text: Android 13 and later. */
    AUDIO_AND_TEXT,

    /** The recording is kept, with no text: on older phones, or with no speech recognizer. */
    AUDIO,

    /** What is said becomes the note's text, and no recording is kept: on older phones, when chosen. */
    TEXT,
}

/** Why a voice note isn't recording now (#905). */
enum class RecordingPause {
    /** The person paused it, and says when it goes on. */
    PERSON,

    /** A call or another app has the microphone. The recording goes on by itself once it's back. */
    MICROPHONE_TAKEN,
}

/** Where the voice note being made is. */
sealed interface AudioNoteState {

    /** Nothing is recording. */
    data object Idle : AudioNoteState

    /** A voice note records, or is paused. */
    data class Recording(
        val mode: RecordingMode,
        /** The note that gets the recording, or null when it becomes a note of its own (#905). */
        val noteId: Long? = null,
        /** What was said to the AI bar before the recording, which its words go on from (#905). */
        val before: String = "",
        /** How much was recorded until [runningSince], in milliseconds. */
        val recorded: Long = 0L,
        /** Since when it records, on the recorder's clock: null until the microphone is on, and while it's [pause]d. */
        val runningSince: Long? = null,
        val pause: RecordingPause? = null,
        /** What was said while it recorded. */
        val said: String = "",
        /** The words after [said] that can still change while they're being recognized. */
        val changing: String = "",
        /** Why the words stopped, while the recording goes on. */
        val wordsStopped: SpeechError? = null,
    ) : AudioNoteState {
        /** All the words so far, those from before the recording first. */
        val transcript: String get() = joinWords(joinWords(before, said), changing)
    }

    /** Stopped after [duration] milliseconds: the file is being finished, or, with only text, the last words come in. */
    data class Saving(val mode: RecordingMode, val duration: Long, val transcript: String) : AudioNoteState

    /** The voice note is saved in [note], its sound first: its last words can still be coming (#905). */
    data class Saved(val note: Note) : AudioNoteState

    /**
     * Nothing was saved: the recording failed because of [problem], or, with
     * only text, listening did because of [speechError]. Neither means the
     * note couldn't be written.
     */
    data class Failed(val problem: RecordingProblem? = null, val speechError: SpeechError? = null) : AudioNoteState
}

/** How far the words of a recording are (#905). */
enum class RecordingWords {
    /** They're in its note's text, or were never asked for. */
    WRITTEN,

    /** The recording ended, and the last ones are still coming in. */
    WRITING,

    /** They couldn't be written, or not all of them. */
    MISSING,
}

/** Keeps the app in the foreground while a note records, so recording goes on with the screen off (#737). */
fun interface RecordingForeground {
    /** Called when recording starts, while Multi is on screen. The service leaves once nothing records. */
    fun start()
}

/**
 * Makes voice notes (#737), one at a time: records into a new file from
 * [files] with [recorder], or in [RecordingMode.TEXT] only listens with
 * [speech], then saves the note through [notes], with its recording and what
 * was said as its text. The recording can also go to a note there is already.
 *
 * The sound is saved first (#905): as soon as the file is finished, the note
 * is there with the words so far. The last ones, which can take a few seconds,
 * then join it, and [wordsOf] tells when they're in, or that they couldn't be
 * written, which [preferences] remember.
 *
 * It lives as long as the app rather than a screen, so the recording goes on
 * when the screen turns off or Multi goes to the background, kept alive by
 * [foreground]'s service; the recording page and the notification both show
 * and stop the same recording.
 *
 * A recording that is discarded, or fails before there's any sound, leaves no
 * file and no note.
 */
class AudioNoteRecorder(
    private val recorder: AudioRecorder,
    private val speech: SpeechToText,
    private val files: AudioFiles,
    private val notes: NotesRepository,
    private val preferences: AudioNotePreferences,
    private val foreground: RecordingForeground,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val now: () -> Long = System::currentTimeMillis,
) {

    private val _state = MutableStateFlow<AudioNoteState>(AudioNoteState.Idle)
    val state: StateFlow<AudioNoteState> = _state.asStateFlow()

    private val _level = MutableStateFlow(0f)

    /** How loud the person speaks now, from 0 in silence to 1 (#905). 0 while nothing records. */
    val level: StateFlow<Float> = _level.asStateFlow()

    private val _writing = MutableStateFlow(emptySet<String>())

    /** The recordings, by name, whose last words are coming in (#905). */
    val writing: StateFlow<Set<String>> = _writing.asStateFlow()

    private val withoutWords by lazy { MutableStateFlow(preferences.withoutWords) }

    /** Whether a note records or saves now. */
    val isMakingNote: Boolean get() = _state.value.let { it is AudioNoteState.Recording || it is AudioNoteState.Saving }

    /**
     * The ways this phone can make a voice note: both at once from Android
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

    /**
     * Starts a new voice note in [mode]. Nothing happens while another one records or saves.
     *
     * @param before what was said just before, to the AI bar: the note's words start with it (#905).
     * @param noteId the note that the recording goes to, or null for a note of its own.
     */
    fun start(mode: RecordingMode, before: String = "", noteId: Long? = null) {
        if (isMakingNote) return
        stopRequested = false
        val start = AudioNoteState.Recording(mode, noteId = noteId, before = before.trim())
        _state.value = start
        foreground.start()
        val cleaning = leftovers
        job = scope.launch {
            // A new recording's file mustn't look like a leftover.
            cleaning?.join()
            if (mode == RecordingMode.TEXT) listenForText(start) else record(start)
        }
    }

    /**
     * What a "Voice note" button does before it opens the recording page (#905): starts a voice note on a phone
     * with one way to make it. With two, the page asks which one first, and nothing records until then.
     */
    fun startAtOnce(before: String = "", noteId: Long? = null) {
        // A note that was saved, or failed, while no page showed it is old news by now.
        acknowledge()
        modes.singleOrNull()?.let { start(it, before, noteId) }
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
                    val known = preferences.withoutWords
                    if (!kept.containsAll(known)) preferences.withoutWords = known intersect kept
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // They're only taking space: the next time the app starts tries again.
            }
        }
    }

    /** Turns the microphone off until [resume] (#905). */
    fun pause() {
        val recording = _state.value as? AudioNoteState.Recording ?: return
        if (recording.pause == RecordingPause.PERSON) return
        _state.value = recording.paused(RecordingPause.PERSON)
        if (recording.mode == RecordingMode.TEXT) speech.stop() else recorder.pause()
    }

    /** Goes on after [pause]. */
    fun resume() {
        val recording = _state.value as? AudioNoteState.Recording ?: return
        if (recording.pause != RecordingPause.PERSON) return
        if (recording.mode == RecordingMode.TEXT) {
            // Listens again, which says when the microphone is on.
            _state.value = recording.copy(pause = null)
        } else {
            _state.value = recording.copy(pause = null, runningSince = clock())
            recorder.resume()
        }
    }

    /** Stops recording and saves the note. Its last words join it once they're in. */
    fun stop() {
        val recording = _state.value as? AudioNoteState.Recording ?: return
        stopRequested = true
        _state.value = AudioNoteState.Saving(recording.mode, elapsed(recording), recording.transcript)
        _level.value = 0f
        if (recording.mode == RecordingMode.TEXT) speech.stop() else recorder.stop()
    }

    /** Stops recording and throws it away: no note, and no file. */
    fun discard() {
        if (_state.value !is AudioNoteState.Recording) return
        job?.cancel()
        job = null
        _level.value = 0f
        _state.value = AudioNoteState.Idle
    }

    /** The screen showed the saved note or the problem: nothing is going on any more. */
    fun acknowledge() {
        val current = _state.value
        if (current is AudioNoteState.Saved || current is AudioNoteState.Failed) _state.value = AudioNoteState.Idle
    }

    /** How long the note has recorded, in milliseconds, without its pauses: 0 until the microphone is on. */
    fun elapsedMillis(): Long = when (val current = _state.value) {
        is AudioNoteState.Recording -> elapsed(current)
        is AudioNoteState.Saving -> current.duration
        else -> 0L
    }

    /** How far the words of the recording [audioFile] are (#905). */
    fun wordsOf(audioFile: String): Flow<RecordingWords> = combine(_writing, withoutWords) { writing, without ->
        when (audioFile) {
            in writing -> RecordingWords.WRITING
            in without -> RecordingWords.MISSING
            else -> RecordingWords.WRITTEN
        }
    }.distinctUntilChanged()

    private fun elapsed(recording: AudioNoteState.Recording): Long =
        recording.recorded + (recording.runningSince?.let { (clock() - it).coerceAtLeast(0L) } ?: 0L)

    private fun AudioNoteState.Recording.paused(pause: RecordingPause): AudioNoteState.Recording {
        _level.value = 0f
        return copy(pause = pause, recorded = elapsed(this), runningSince = null)
    }

    private suspend fun record(start: AudioNoteState.Recording) {
        val name = try {
            withContext(ioDispatcher) { files.create() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.value = AudioNoteState.Failed(problem = RecordingProblem.FILE)
            return
        }
        // Once the sound is safe: its note, and the words it was saved with.
        var note: Note? = null
        var saved = ""
        var words = start.before
        var wordsStopped = false
        try {
            recorder.record(files.file(name), transcribe = start.mode == RecordingMode.AUDIO_AND_TEXT).collect { event ->
                when (event) {
                    RecordingEvent.Started -> microphoneOn()
                    is RecordingEvent.Level -> if (note == null) showLevel(event.level)
                    is RecordingEvent.Words -> {
                        words = joinWords(start.before, joinWords(event.said, event.changing))
                        if (note == null) showWords(start, event.said, event.changing)
                    }
                    is RecordingEvent.WordsStopped -> {
                        wordsStopped = true
                        if (note == null) updateRecording { it.copy(wordsStopped = event.error) }
                    }
                    is RecordingEvent.MicrophoneTaken -> microphoneTaken(event.taken)
                    is RecordingEvent.Finished -> {
                        // The microphone can also stop by itself. From here on it can't be discarded.
                        (_state.value as? AudioNoteState.Recording)?.let {
                            _state.value = AudioNoteState.Saving(it.mode, event.duration, it.transcript)
                            _level.value = 0f
                        }
                        saved = asText(words)
                        val writing = start.mode == RecordingMode.AUDIO_AND_TEXT && !wordsStopped
                        // Until the last ones are in, in case the app ends first; and when this phone can't write them.
                        if (start.mode == RecordingMode.AUDIO_AND_TEXT || modes.size == 1) setWithoutWords(name, true)
                        if (writing) _writing.update { it + name }
                        note = save(saved, name, start.noteId).also { _state.value = AudioNoteState.Saved(it) }
                    }
                }
            }
            val kept = checkNotNull(note) { "The recording ended without its file" }
            if (start.mode == RecordingMode.AUDIO_AND_TEXT) {
                notes.finishWords(kept.id, from = saved, to = asText(words))
                if (!wordsStopped) setWithoutWords(name, false)
            }
        } catch (e: CancellationException) {
            // Discarded: the recording goes. One that a note has stays, whatever was cancelled.
            if (note == null) withContext(NonCancellable + ioDispatcher) { files.delete(name) }
            throw e
        } catch (e: Exception) {
            // With the sound safe, only its last words are missing.
            if (note == null) {
                withContext(NonCancellable + ioDispatcher) { files.delete(name) }
                _state.value = AudioNoteState.Failed(problem = (e as? RecordingException)?.problem)
            }
        } finally {
            _writing.update { it - name }
        }
    }

    /**
     * Listens again each time the recognizer stops at a pause, until [stop],
     * and saves what was said as a note without a recording.
     */
    private suspend fun listenForText(start: AudioNoteState.Recording) {
        var said = ""
        var problem: SpeechError? = null
        while (!stopRequested && problem == null) {
            state.first { (it as? AudioNoteState.Recording)?.pause == null }
            if (stopRequested) break
            var ended = false
            speech.listen()
                .catch { emit(SpeechEvent.Failed(SpeechError.OTHER)) }
                .collect { event ->
                    when (event) {
                        SpeechEvent.Ready -> {
                            microphoneOn()
                            // Paused just as it started to listen.
                            if ((_state.value as? AudioNoteState.Recording)?.pause != null) speech.stop()
                        }
                        is SpeechEvent.Level -> showLevel(event.level)
                        is SpeechEvent.Partial -> showWords(start, said, event.words)
                        is SpeechEvent.Final -> {
                            said = joinWords(said, event.text)
                            showWords(start, said, "")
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
        val words = asText(joinWords(start.before, said))
        try {
            _state.value = when {
                words.isNotEmpty() -> AudioNoteState.Saved(save(words, audioFile = null, start.noteId))
                else -> AudioNoteState.Failed(speechError = problem ?: SpeechError.NOTHING_HEARD)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.value = AudioNoteState.Failed()
        }
    }

    private inline fun updateRecording(change: (AudioNoteState.Recording) -> AudioNoteState.Recording) =
        _state.update { current -> if (current is AudioNoteState.Recording) change(current) else current }

    private fun microphoneOn() = updateRecording {
        if (it.runningSince == null && it.pause == null) it.copy(runningSince = clock()) else it
    }

    /** The person's own pause stays. */
    private fun microphoneTaken(taken: Boolean) = updateRecording {
        when {
            taken && it.pause == null -> it.paused(RecordingPause.MICROPHONE_TAKEN)
            !taken && it.pause == RecordingPause.MICROPHONE_TAKEN -> it.copy(pause = null, runningSince = clock())
            else -> it
        }
    }

    private fun showLevel(level: Float) {
        if ((_state.value as? AudioNoteState.Recording)?.runningSince != null) _level.value = level
    }

    private fun showWords(start: AudioNoteState.Recording, said: String, changing: String) = _state.update { current ->
        when (current) {
            is AudioNoteState.Recording -> current.copy(said = said, changing = changing)
            is AudioNoteState.Saving -> current.copy(transcript = start.copy(said = said, changing = changing).transcript)
            else -> current
        }
    }

    private fun setWithoutWords(name: String, without: Boolean) {
        val names = withoutWords.value.let { if (without) it + name else it - name }
        withoutWords.value = names
        preferences.withoutWords = names
    }

    /** Saves [text] and the recording [audioFile] in the note [noteId], or, when that can't have it, in a new one. */
    private suspend fun save(text: String, audioFile: String?, noteId: Long?): Note {
        noteId?.let { notes.addVoiceNote(it, text, audioFile) }?.let { return it }
        val time = now()
        val note = Note(header = "", content = text, created = time, lastOpened = time, audioFile = audioFile)
        return note.copy(id = notes.insert(note))
    }

    private companion object {
        /** [words] as a note's text. */
        fun asText(words: String): String = words.trim().capitalizeSentences()
    }
}

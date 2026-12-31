package com.example.multi.data

import android.os.SystemClock
import com.example.multi.Note
import com.example.multi.data.attachments.AttachedFiles
import com.example.multi.data.attachments.NewRecording
import com.example.multi.data.attachments.WordsEnd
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

/** Keeps the app in the foreground while a note records, so recording goes on with the screen off (#737). */
fun interface RecordingForeground {
    /** Called when recording starts, while Multi is on screen. The service leaves once nothing records. */
    fun start()
}

/**
 * Makes voice notes (#737), one at a time: records into a new file from
 * [files] with [recorder], or in [RecordingMode.TEXT] only listens with
 * [speech], then saves the note through [notes], with its recording, which is
 * one of its files (#907), and what was said as its text. The recording can
 * also go to a note there is already.
 *
 * The sound is saved first (#905): as soon as the file is finished, the note
 * is there with the words so far. The last ones, which can take a few seconds,
 * then join it. Until then the recording stays on the phone, and [onFinished]
 * says that it can go to the person's other devices.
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
    private val files: AttachedFiles,
    private val notes: NotesRepository,
    private val preferences: AudioNotePreferences,
    private val foreground: RecordingForeground,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val now: () -> Long = System::currentTimeMillis,
    private val onFinished: () -> Unit = {},
) {

    private val _state = MutableStateFlow<AudioNoteState>(AudioNoteState.Idle)
    val state: StateFlow<AudioNoteState> = _state.asStateFlow()

    private val _level = MutableStateFlow(0f)

    /** How loud the person speaks now, from 0 in silence to 1 (#905). 0 while nothing records. */
    val level: StateFlow<Float> = _level.asStateFlow()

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

    private val _writing = MutableStateFlow(emptySet<String>())

    /** The recordings whose last words are coming in (#905), which needs the app a moment longer. */
    val writing: StateFlow<Set<String>> = _writing.asStateFlow()

    private var job: Job? = null
    private var stopRequested = false
    private var tidying: Job? = null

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
        val tidying = tidying
        job = scope.launch {
            // A new recording mustn't look like one that the last run of the app left.
            tidying?.join()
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
     * Finishes the recordings that the last run of the app left unfinished
     * ([NotesRepository.finishRecordings]). Done once, while nothing records; a
     * recording that starts meanwhile waits for it. What was recorded of one
     * that the app's end interrupted can't be played, and is gone already
     * ([AttachedFiles]).
     */
    fun finishLeftovers() {
        if (tidying != null || _state.value !is AudioNoteState.Idle) return
        tidying = scope.launch {
            try {
                val isNews = withContext(ioDispatcher) {
                    val withoutWords = preferences.withoutWords
                    notes.finishRecordings(withoutWords, writesWords = recorder.transcribesWhileRecording()).also {
                        if (withoutWords.isNotEmpty()) preferences.withoutWords = emptySet()
                    }
                }
                if (isNews) onFinished()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // They play anyway, and the next time the app starts tries again.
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

    private fun elapsed(recording: AudioNoteState.Recording): Long =
        recording.recorded + (recording.runningSince?.let { (clock() - it).coerceAtLeast(0L) } ?: 0L)

    private fun AudioNoteState.Recording.paused(pause: RecordingPause): AudioNoteState.Recording {
        _level.value = 0f
        return copy(pause = pause, recorded = elapsed(this), runningSince = null)
    }

    private suspend fun record(start: AudioNoteState.Recording) {
        val uuid = newUuid()
        val file = try {
            withContext(ioDispatcher) { files.start(uuid) }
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
        var madeAt = now()
        val end = try {
            recorder.record(file, transcribe = start.mode == RecordingMode.AUDIO_AND_TEXT).collect { event ->
                when (event) {
                    RecordingEvent.Started -> {
                        madeAt = now()
                        microphoneOn()
                    }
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
                        _writing.update { it + uuid }
                        // The note first: a file that no note has can be deleted.
                        val kept = notes.addVoiceNote(start.noteId, saved, NewRecording(uuid, event.duration / 1_000, madeAt))
                        note = kept
                        withContext(ioDispatcher) { files.finish(uuid) }
                        _state.value = AudioNoteState.Saved(kept)
                    }
                }
            }
            checkNotNull(note) { "The recording ended without its file" }
            when {
                start.mode != RecordingMode.AUDIO_AND_TEXT -> WordsEnd.NOT_ASKED
                wordsStopped -> WordsEnd.STOPPED
                else -> WordsEnd.ALL_IN
            }
        } catch (e: Exception) {
            val kept = note
            if (kept == null) {
                // Discarded, or there's nothing to keep: the recording goes.
                _writing.update { it - uuid }
                withContext(NonCancellable + ioDispatcher) { files.cancel(uuid) }
                if (e is CancellationException) throw e
                _state.value = AudioNoteState.Failed(problem = (e as? RecordingException)?.problem)
                return
            }
            // The note is there, with the sound, whatever failed or was cancelled. Only the last words are missing.
            if (_state.value is AudioNoteState.Saving) _state.value = AudioNoteState.Saved(kept)
            WordsEnd.STOPPED
        }
        note?.let { kept -> withContext(NonCancellable) { finishWords(kept, uuid, saved, asText(words), end) } }
        _writing.update { it - uuid }
    }

    /** No more words come of the recording [uuid]. If that can't be saved now, such as on a full phone, the next start of the app does it. */
    private suspend fun finishWords(note: Note, uuid: String, from: String, to: String, end: WordsEnd) {
        try {
            notes.finishWords(note.id, uuid, from, to, end)
            onFinished()
        } catch (e: Exception) {
            // It plays anyway, and says that its words are being written until then.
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
                words.isNotEmpty() -> AudioNoteState.Saved(notes.addVoiceNote(start.noteId, words))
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

    private companion object {
        /** [words] as a note's text. */
        fun asText(words: String): String = words.trim().capitalizeSentences()
    }
}

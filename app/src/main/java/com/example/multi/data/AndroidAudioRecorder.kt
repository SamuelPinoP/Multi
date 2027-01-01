package com.example.multi.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Recordings are 16 kHz mono: what speech recognizers take, and plenty for a voice. */
internal const val SAMPLE_RATE = 16_000

/** AAC at 32 kbit/s: about 14 MB an hour. */
private const val BIT_RATE = 32_000

/** How much audio is read from the microphone at a time: 64 ms. */
private const val FRAME_BYTES = 2_048

/** Bytes of audio in a second. */
private const val BYTES_PER_SECOND = SAMPLE_RATE * 2

/**
 * [AudioRecorder] on Android's microphone: [AudioRecord] reads it, and
 * [AacFileEncoder] writes it as AAC in an `.m4a` file. From Android 13, when
 * asked to transcribe, the same audio also goes to Android's speech recognizer
 * ([PipedTranscriber]), which reads Multi's audio instead of opening the
 * microphone itself, so one recording gives both the file and the text.
 *
 * While the person pauses it, the microphone is off. While a call or another
 * app has the microphone, the silence that Android gives instead is left out,
 * and the recording goes on by itself afterward (#905).
 */
class AndroidAudioRecorder(
    private val context: Context,
    private val language: () -> Locale = Locale::getDefault,
) : AudioRecorder {

    /** What the recording in progress should do. */
    private enum class Wish { RECORD, PAUSE, STOP }

    /** Set by [pause], [resume] and [stop] for the recording in progress. */
    @Volatile
    private var wish: MutableStateFlow<Wish>? = null

    override fun isAvailable(): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)

    override fun transcribesWhileRecording(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && availableRecognizers(context).isNotEmpty()

    override fun record(file: File, transcribe: Boolean): Flow<RecordingEvent> = channelFlow {
        val wish = MutableStateFlow(Wish.RECORD)
        this@AndroidAudioRecorder.wish = wish
        val transcriber: Transcriber? =
            if (transcribe && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && transcribesWhileRecording()) {
                PipedTranscriber(
                    context = context,
                    language = language(),
                    onWords = { said, changing -> trySend(RecordingEvent.Words(said, changing)) },
                    onStopped = { trySend(RecordingEvent.WordsStopped(it)) },
                )
            } else {
                null
            }
        try {
            withContext(Dispatchers.IO) { capture(file, wish, transcriber) { trySend(it) } }
            if (transcriber != null) send(RecordingEvent.Words(transcriber.finish()))
        } finally {
            // Recognizers work only on the main thread, and must go even when recording was cancelled.
            if (transcriber != null) withContext(NonCancellable + Dispatchers.Main) { transcriber.release() }
        }
    }.buffer(Channel.UNLIMITED) // The sound level comes often: no other event may be lost to it.

    override fun pause() {
        wish?.compareAndSet(Wish.RECORD, Wish.PAUSE)
    }

    override fun resume() {
        wish?.compareAndSet(Wish.PAUSE, Wish.RECORD)
    }

    override fun stop() {
        wish?.value = Wish.STOP
    }

    /**
     * Records into [file] until the person's [wish] is to stop: reads the
     * microphone, encodes what it hears, and hands it to the [transcriber].
     * [report] gets [RecordingEvent.Finished] once the file is safe. Blocks, so
     * it runs on an IO thread; cancelling stops it within a frame.
     *
     * A microphone or a file that fails partway ends the recording there: what
     * was recorded until then is kept (#905).
     */
    @SuppressLint("MissingPermission") // The recording page asks for the microphone before anything records.
    private suspend fun capture(
        file: File,
        wish: StateFlow<Wish>,
        transcriber: Transcriber?,
        report: (RecordingEvent) -> Unit,
    ) {
        val minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minimum <= 0) throw RecordingException(RecordingProblem.MICROPHONE)
        val microphone = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minimum, FRAME_BYTES) * 4,
            )
        } catch (e: Exception) {
            throw RecordingException(RecordingProblem.MICROPHONE, e)
        }
        try {
            if (microphone.state != AudioRecord.STATE_INITIALIZED) throw RecordingException(RecordingProblem.MICROPHONE)
            SilenceWatch(microphone).use { silence ->
                val recorded = AacFileEncoder(file).use { encoder ->
                    try {
                        listen(microphone, encoder, wish, transcriber, silence, report)
                    } catch (e: RecordingException) {
                        if (encoder.duration == 0L) throw e
                    }
                    encoder.finish()
                    encoder.duration
                }
                // Before the microphone goes, which can take a moment: the sound is saved first.
                report(RecordingEvent.Finished(recorded))
            }
        } finally {
            microphone.release()
        }
    }

    /** Hands what the [microphone] hears to the [encoder] and the [transcriber], until the person's [wish] is to stop. */
    private suspend fun listen(
        microphone: AudioRecord,
        encoder: AacFileEncoder,
        wish: StateFlow<Wish>,
        transcriber: Transcriber?,
        silence: SilenceWatch,
        report: (RecordingEvent) -> Unit,
    ) {
        microphone.turnOn()
        report(RecordingEvent.Started)
        transcriber?.start()
        val frame = ByteArray(FRAME_BYTES)
        var taken = false
        while (true) {
            currentCoroutineContext().ensureActive()
            when (wish.value) {
                Wish.STOP -> return
                Wish.PAUSE -> {
                    microphone.stop()
                    transcriber?.pause()
                    if (wish.first { it != Wish.PAUSE } == Wish.STOP) return
                    // If another app still has it, it's told again.
                    taken = false
                    microphone.turnOn()
                    transcriber?.resume()
                }
                Wish.RECORD -> {
                    val read = microphone.read(frame, 0, frame.size)
                    if (read < 0) throw RecordingException(RecordingProblem.MICROPHONE)
                    // An app that is just letting the microphone go can still have it as a recording starts.
                    val takenNow = silence.silenced && encoder.duration >= STARTING_MS
                    if (takenNow != taken) {
                        taken = takenNow
                        if (taken) transcriber?.pause() else transcriber?.resume()
                        report(RecordingEvent.MicrophoneTaken(taken))
                    }
                    if (read == 0 || taken) continue
                    encoder.write(frame, read)
                    transcriber?.write(frame, read)
                    report(RecordingEvent.Level(soundLevel(frame, read)))
                }
            }
        }
    }

    private fun AudioRecord.turnOn() {
        try {
            startRecording()
        } catch (e: IllegalStateException) {
            throw RecordingException(RecordingProblem.MICROPHONE, e)
        }
        if (recordingState != AudioRecord.RECORDSTATE_RECORDING) throw RecordingException(RecordingProblem.MICROPHONE)
    }

    private companion object {
        /** How long a recording that starts keeps silence too, before it takes it for another app's doing. */
        const val STARTING_MS = 1_000L
    }
}

/**
 * Whether Android gives Multi silence instead of what the [microphone] hears,
 * as it does while a call or another app has it: from Android 10, which lets
 * two apps record at once (#905).
 */
private class SilenceWatch(private val microphone: AudioRecord) : Closeable {

    @Volatile
    var silenced = false
        private set

    private val callback: AudioManager.AudioRecordingCallback? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            object : AudioManager.AudioRecordingCallback() {
                override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
                    silenced = configs.any { it.isClientSilenced }
                }
            }.also { microphone.registerAudioRecordingCallback({ it.run() }, it) }
        } else {
            null
        }

    override fun close() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && callback != null) {
            microphone.unregisterAudioRecordingCallback(callback)
        }
    }
}

/**
 * Encodes 16-bit mono PCM at [SAMPLE_RATE] into AAC in an `.m4a` [file], with
 * Android's own encoder and muxer. One thread uses it. Its errors are
 * [RecordingException]s; closing it without [finish] leaves an unfinished
 * file, for the caller to delete.
 */
internal class AacFileEncoder(file: File) : Closeable {

    private val muxer: MediaMuxer = wrap { MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4) }
    private val codec: MediaCodec
    private val info = MediaCodec.BufferInfo()
    private var track = -1
    private var muxing = false
    private var finished = false

    /** PCM samples encoded so far, which time each buffer. */
    private var samples = 0L

    /** AAC frames written to the file. */
    private var frames = 0

    /** How much sound it was given so far, in milliseconds. */
    val duration: Long get() = samples * 1_000L / SAMPLE_RATE

    init {
        codec = try {
            wrap { MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC) }.also { encoder ->
                val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 1).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, FRAME_BYTES * 4)
                }
                try {
                    wrap {
                        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                        encoder.start()
                    }
                } catch (e: RecordingException) {
                    encoder.release()
                    throw e
                }
            }
        } catch (e: RecordingException) {
            muxer.release()
            throw e
        }
    }

    /** Encodes the first [length] bytes of [pcm]. */
    fun write(pcm: ByteArray, length: Int) = wrap {
        var offset = 0
        while (offset < length) {
            val index = codec.dequeueInputBuffer(TIMEOUT_US)
            if (index < 0) {
                drain(untilEnd = false)
                continue
            }
            val input = checkNotNull(codec.getInputBuffer(index))
            input.clear()
            val size = minOf(length - offset, input.remaining())
            input.put(pcm, offset, size)
            codec.queueInputBuffer(index, 0, size, timeUs(), 0)
            samples += size / 2
            offset += size
        }
        drain(untilEnd = false)
    }

    /** Ends the audio and finishes the file, which fails with [RecordingProblem.TOO_SHORT] when it has no sound yet. */
    fun finish() {
        wrap {
            while (true) {
                val index = codec.dequeueInputBuffer(TIMEOUT_US)
                if (index >= 0) {
                    codec.queueInputBuffer(index, 0, 0, timeUs(), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    break
                }
                drain(untilEnd = false)
            }
            drain(untilEnd = true)
        }
        if (!muxing || frames == 0) throw RecordingException(RecordingProblem.TOO_SHORT)
        wrap { muxer.stop() }
        finished = true
    }

    override fun close() {
        runCatching { codec.stop() }
        codec.release()
        // A muxer started but not stopped stops on release, which fails when it has nothing yet.
        runCatching { muxer.release() }
    }

    private fun timeUs(): Long = samples * 1_000_000L / SAMPLE_RATE

    /** Writes what the encoder has ready to the file; [untilEnd], waits for the end of the audio. */
    private fun drain(untilEnd: Boolean) {
        val deadline = SystemClock.elapsedRealtime() + END_TIMEOUT_MS
        while (true) {
            val index = codec.dequeueOutputBuffer(info, if (untilEnd) TIMEOUT_US else 0)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER ->
                    if (!untilEnd || SystemClock.elapsedRealtime() > deadline) return
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    check(!muxing) { "The encoder's format changed twice" }
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    muxing = true
                }
                index >= 0 -> {
                    val output = codec.getOutputBuffer(index)
                    val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (output != null && info.size > 0 && !config && muxing) {
                        output.position(info.offset)
                        output.limit(info.offset + info.size)
                        muxer.writeSampleData(track, output, info)
                        frames++
                    }
                    codec.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    private companion object {
        const val TIMEOUT_US = 10_000L
        const val END_TIMEOUT_MS = 2_000L

        /** Runs [block], turning what Android's encoder or muxer throw into [RecordingProblem.FILE]. */
        inline fun <T> wrap(block: () -> T): T = try {
            block()
        } catch (e: RecordingException) {
            throw e
        } catch (e: IOException) {
            throw RecordingException(RecordingProblem.FILE, e)
        } catch (e: IllegalStateException) {
            throw RecordingException(RecordingProblem.FILE, e)
        } catch (e: IllegalArgumentException) {
            throw RecordingException(RecordingProblem.FILE, e)
        }
    }
}

/**
 * [RecordingListener] on Android's speech recognizer, from Android 13. It
 * hears the file as it hears a recording that's being made: through
 * [PipedTranscriber], with everything that this does for recognizers that end
 * early or go quiet.
 */
class AndroidRecordingListener(
    private val context: Context,
    private val language: () -> Locale = Locale::getDefault,
) : RecordingListener {

    override fun isAvailable(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && availableRecognizers(context).isNotEmpty()

    override suspend fun listenTo(recording: File): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !isAvailable()) throw ListeningException("No speech recognizer")
        var problem: SpeechError? = null
        val transcriber = PipedTranscriber(
            context = context,
            language = language(),
            onWords = { _, _ -> },
            onStopped = { problem = it },
            finishTimeout = LAST_WORDS_MS,
        )
        try {
            transcriber.start()
            withContext(Dispatchers.IO) {
                try {
                    readSound(recording) { sound ->
                        if (!transcriber.writeFromFile(sound)) throw ListeningException("The words stopped: $problem")
                    }
                } catch (e: IOException) {
                    throw ListeningException("The sound can't be read", e)
                }
            }
            val words = transcriber.finish()
            problem?.let { throw ListeningException("The words stopped: $it") }
            return words
        } finally {
            withContext(NonCancellable + Dispatchers.Main) { transcriber.release() }
        }
    }

    private companion object {
        /** How long the last words may take once the recognizer has all of the sound. One that goes quiet ends sooner. */
        const val LAST_WORDS_MS = 60_000L
    }
}

/** Turns a recording's audio into text while it records. */
internal interface Transcriber {
    /** Starts listening, once the microphone is on. */
    fun start()

    /** Hands it the first [length] bytes of [pcm], the next piece of the recording. From the recording's thread. */
    fun write(pcm: ByteArray, length: Int)

    /** The recording pauses: what was said until now is still recognized. From the recording's thread. */
    fun pause()

    /** The recording goes on after [pause]. From the recording's thread. */
    fun resume()

    /** The recording ended: waits a few seconds at most for the last words, and returns the transcript. */
    suspend fun finish(): String

    /** Stops listening and lets the recognizers go. On the main thread. */
    fun release()
}

/**
 * [Transcriber] on Android's speech recognizer, from Android 13: it reads the
 * recording through a pipe ([RecognizerIntent.EXTRA_AUDIO_SOURCE]) in one
 * segmented session, which reports what is said in segments until the audio
 * ends, however long the person pauses.
 *
 * It tries the recognizers [availableRecognizers] lists in turn, on the device
 * first, and moves to the next one when one can't serve before any words were
 * heard, as speech to text does (#736). The next one then gets the audio from
 * the start, which is kept until the first words. A recognizer that ends its
 * session early, as one without segmented sessions does at a pause, listens
 * again, and so does one that goes quiet without ending it, as Google's
 * online recognizer does after a pause: its session is cancelled, and it
 * listens again once it reports that session's end, so the report isn't
 * taken for the new session's. One that is still busy, as with the last words
 * of the recording before this one, is asked again. Any other problem stops
 * the words, while the recording goes on.
 *
 * While the recording is paused it doesn't listen (#905): the audio's end ends
 * the session, and another one starts once the recording goes on. What was
 * said while no session listened is kept for the next one.
 *
 * Its recognizer work runs on the main thread, as [SpeechRecognizer] needs,
 * and only [write] comes from the recording's thread.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class PipedTranscriber(
    private val context: Context,
    private val language: Locale,
    private val onWords: (said: String, changing: String) -> Unit,
    private val onStopped: (SpeechError) -> Unit,
    private val finishTimeout: Long = FINISH_TIMEOUT_MS,
    private val newPipe: () -> AudioPipe = ::ThreadedAudioPipe,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) : Transcriber {

    private val main = Handler(Looper.getMainLooper())
    private val kinds = availableRecognizers(context)

    // Shared with the recording's thread, under lock.
    private val lock = Any()
    private var pipe: AudioPipe? = null

    /** Whether [pipe] still takes audio. */
    private var open = false

    /** The audio from the start, until the first words: for the next recognizer, if this one can't serve. */
    private val replay = KeptAudio(MAX_KEPT_BYTES)

    /** What was said while no session listened, for the next one. */
    private val missed = KeptAudio(MAX_KEPT_BYTES)

    /** When a file's next piece can go to the recognizer. Only for [writeFromFile]. */
    private var nextTurnAt = clock()

    // On the main thread only.
    private var kind = 0
    private var recognizer: SpeechRecognizer? = null
    private val tried = mutableListOf<SpeechRecognizer>()
    private val segments = mutableListOf<String>()
    private var partial = ""
    private var heardWords = false
    private var heardThisSession = false
    private var sessionStartedAt = 0L
    private var quickEmptySessions = 0
    private var busySessions = 0
    private var audioEnded = false
    private var paused = false

    /** Whether the session that listens now was ended by a pause, which says nothing about its recognizer. */
    private var cutShort = false

    /** The session that waits for the recording to go on. */
    private var waiting: (() -> Unit)? = null
    private var done = false
    private val finished = CompletableDeferred<Unit>()

    /** Whether a session is listening, and when its recognizer last reported anything. */
    private var inSession = false
    private var lastReportAt = 0L

    /** Ends a session whose recognizer has gone quiet, so it listens again. */
    private val watchdog = object : Runnable {
        override fun run() {
            if (!inSession) return
            if (clock() - lastReportAt < QUIET_SESSION_MS) {
                main.postDelayed(this, WATCH_MS)
                return
            }
            recognizer?.cancel()
            keep(partial)
            sessionEnded(error = null, cancelled = true)
        }
    }

    /** Whether a cancelled session's recognizer may still report its end, which [listenAgain] waits for. */
    private var cancelling = false

    /** Listens again after a cancelled session. */
    private val listenAgain = Runnable {
        cancelling = false
        listen(fresh = false)
    }

    /** Asks a recognizer that was busy again. */
    private val askAgain = Runnable { listen(fresh = !heardWords) }

    /** What was said. */
    private val said: String get() = segments.joinToString(" ")

    override fun start() {
        main.post { if (kinds.isEmpty()) stopWords(SpeechError.OTHER) else listen(fresh = true) }
    }

    override fun write(pcm: ByteArray, length: Int) {
        val chunk = pcm.copyOf(length)
        synchronized(lock) {
            replay.add(chunk)
            if (open) pipe?.offer(chunk) else missed.add(chunk)
        }
    }

    /**
     * Hands it all of [pcm], the next piece of a file (#907), once it's its turn. A file is read far faster than anyone
     * speaks, and recognizers leave out what they can't listen to in time, without a word about it. So they get it no more
     * than [FILE_SPEED] times as fast as it was said, and only while one listens. From one coroutine.
     *
     * @return false when the words have stopped, so nothing of it would be heard.
     */
    suspend fun writeFromFile(pcm: ByteArray): Boolean {
        delay(nextTurnAt - clock())
        while (synchronized(lock) { !open || (pipe?.queuedBytes ?: 0) > AHEAD_BYTES }) {
            if (finished.isCompleted) return false
            delay(TURN_MS)
        }
        // A delay ends a little late each time, which the next one makes up for.
        nextTurnAt = maxOf(nextTurnAt, clock() - TURN_MS) + pcm.size * 1_000L / (BYTES_PER_SECOND * FILE_SPEED)
        write(pcm, pcm.size)
        return true
    }

    override fun pause() {
        main.post {
            paused = true
            cutShort = true
        }
        endAudio()
    }

    override fun resume() {
        main.post {
            paused = false
            listenIfWaiting()
        }
    }

    override suspend fun finish(): String {
        withContext(Dispatchers.Main) {
            audioEnded = true
            paused = false
            // A session that listens now ends with its audio. One that is still to come hears what the others missed.
            endAudio()
            listenIfWaiting()
        }
        val ended = withTimeoutOrNull(finishTimeout) { finished.await() } != null
        return withContext(Dispatchers.Main) {
            // The last words never came.
            if (!ended && (partial.isNotBlank() || !heardWords)) stopWords(SpeechError.OTHER)
            joinWords(said, partial)
        }
    }

    override fun release() {
        end()
        synchronized(lock) {
            pipe?.close()
            pipe = null
        }
        // Destroyed only now: destroying one while the next connects to the same service can disconnect it too.
        tried.forEach { it.destroy() }
        tried.clear()
        recognizer = null
    }

    /** The session gets no more audio. It still says what it heard. */
    private fun endAudio() = synchronized(lock) {
        if (open) pipe?.end()
        open = false
    }

    private fun listenIfWaiting() {
        val next = waiting ?: return
        waiting = null
        next()
    }

    /** Starts a session: with a new recognizer when [fresh], else again with the one that just ended. */
    private fun listen(fresh: Boolean) {
        if (done) return
        if (paused) {
            waiting = { listen(fresh) }
            return
        }
        if (audioEnded && synchronized(lock) { keptFor(fresh).isEmpty }) {
            // Nothing is left to hear. A recognizer that never heard the recording has no words of it.
            if (fresh && !heardWords) stopWords(SpeechError.OTHER) else end()
            return
        }
        val audio = newPipe()
        synchronized(lock) {
            pipe = audio
            open = true
            keptFor(fresh).forEach(audio::offer)
            missed.clear()
        }
        // The recording ended meanwhile: this session is for what the others missed.
        if (audioEnded) endAudio()
        val listening = recognizer?.takeUnless { fresh } ?: createRecognizer(context, kinds[kind]).also { created ->
            tried += created
            recognizer = created
            created.setRecognitionListener(listenerFor(created))
        }
        sessionStartedAt = clock()
        lastReportAt = sessionStartedAt
        inSession = true
        cutShort = false
        main.removeCallbacks(watchdog)
        main.postDelayed(watchdog, WATCH_MS)
        heardThisSession = false
        listening.startListening(intentFor(kinds[kind], audio.readSide))
    }

    /** The audio for the next session: a [fresh] recognizer gets it from the start, until the first words. Under [lock]. */
    private fun keptFor(fresh: Boolean): KeptAudio = if (fresh && replay.isWhole) replay else missed

    private fun intentFor(kind: Recognizer, audio: ParcelFileDescriptor) =
        recognizerIntent(context, kind, language).apply {
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, audio)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, SAMPLE_RATE)
            // Words come in segments until the audio ends, however long the person pauses.
            putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
        }

    private fun listenerFor(owner: SpeechRecognizer) = object : RecognitionListener {
        /**
         * Whether this recognizer is the one listening, in a session that
         * hasn't ended: an earlier one may still report, and so may one
         * after its session ended, such as an error after the results.
         */
        private val current: Boolean get() = recognizer === owner && inSession

        /** Whether a session's end is [current]. The end of a cancelled one means listening again can start. */
        private fun ending(): Boolean {
            if (recognizer === owner && cancelling) {
                main.removeCallbacks(listenAgain)
                main.post(listenAgain)
            }
            return current
        }

        /** Whether this recognizer is the one listening; if so, it's still there. */
        private fun reporting(): Boolean = current.also { if (it) lastReportAt = clock() }

        override fun onPartialResults(partialResults: Bundle?) {
            val words = partialResults.firstResult()
            if (!reporting() || words.isEmpty()) return
            heard()
            partial = words
            onWords(said, partial)
        }

        override fun onSegmentResults(segmentResults: Bundle) {
            if (reporting()) keep(segmentResults.firstResult())
        }

        override fun onResults(results: Bundle?) {
            if (!ending()) return
            keep(results.firstResult())
            sessionEnded(error = null)
        }

        override fun onEndOfSegmentedSession() {
            if (!ending()) return
            keep(partial)
            sessionEnded(error = null)
        }

        override fun onError(error: Int) {
            if (ending()) sessionEnded(error)
        }

        // Any report, even the sound level, shows the recognizer is still there.
        override fun onReadyForSpeech(params: Bundle?) { reporting() }
        override fun onBeginningOfSpeech() { reporting() }
        override fun onRmsChanged(rmsdB: Float) { reporting() }
        override fun onBufferReceived(buffer: ByteArray?) { reporting() }
        override fun onEndOfSpeech() { reporting() }
        override fun onEvent(eventType: Int, params: Bundle?) { reporting() }
    }

    /** Keeps [words] as said, in place of the words being recognized. */
    private fun keep(words: String) {
        partial = ""
        if (words.isNotEmpty()) {
            heard()
            segments += words
        }
        onWords(said, partial)
    }

    private fun heard() {
        heardThisSession = true
        busySessions = 0
        if (heardWords) return
        heardWords = true
        // Words were heard, so no other recognizer will need the audio from the start.
        synchronized(lock) { replay.drop() }
    }

    /**
     * A session ended, with [error] or none, or was [cancelled]: listen again,
     * try the next recognizer, or stop.
     */
    private fun sessionEnded(error: Int?, cancelled: Boolean = false) {
        inSession = false
        main.removeCallbacks(watchdog)
        // A pause can leave a session with next to no audio, which some recognizers call an error.
        val nothingSaid = error == null || error in NOTHING_SAID || cutShort && error !in CANT_SERVE
        val quick = !cutShort && !heardThisSession && clock() - sessionStartedAt < QUICK_SESSION_MS
        val busy = error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY && busySessions < MAX_BUSY_SESSIONS
        quickEmptySessions = if (quick && !busy) quickEmptySessions + 1 else 0
        val nothingMissed = synchronized(lock) {
            pipe?.close()
            pipe = null
            open = false
            // A recognizer that listened to its audio can serve: no other one will need the audio from the start.
            if (nothingSaid && !quick && !cutShort && !busy) replay.drop()
            missed.isEmpty
        }
        // Before any words, a recognizer that can't serve, or that ends at once again and again, passes to the next.
        val refused = !heardWords &&
            (error != null && error in CANT_SERVE || nothingSaid && quickEmptySessions >= MAX_QUICK_EMPTY_SESSIONS)
        when {
            busy -> {
                busySessions++
                main.postDelayed(askAgain, BUSY_WAIT_MS)
            }
            refused && kind + 1 < kinds.size -> {
                kind++
                quickEmptySessions = 0
                main.post { listen(fresh = true) }
            }
            // The recording ended too. With every word kept, an error at the very end took none.
            audioEnded && nothingMissed && (nothingSaid || heardWords && partial.isBlank()) -> end()
            nothingSaid -> when {
                // A recognizer that won't take the audio ends at once, again and again: stop asking it.
                quickEmptySessions >= MAX_QUICK_EMPTY_SESSIONS -> stopWords(SpeechError.OTHER)
                cancelled -> {
                    cancelling = true
                    main.postDelayed(listenAgain, CANCEL_WAIT_MS)
                }
                else -> main.post { listen(fresh = false) }
            }
            else -> stopWords(speechError(error))
        }
    }

    private fun stopWords(error: SpeechError) {
        if (done) return
        end()
        onStopped(error)
    }

    private fun end() {
        done = true
        inSession = false
        cancelling = false
        waiting = null
        main.removeCallbacks(watchdog)
        main.removeCallbacks(listenAgain)
        main.removeCallbacks(askAgain)
        synchronized(lock) {
            replay.drop()
            missed.drop()
        }
        finished.complete(Unit)
    }

    private companion object {
        /** The most audio that is kept for a recognizer: 30 seconds. */
        const val MAX_KEPT_BYTES = 30 * BYTES_PER_SECOND

        /** How long the last words may take once the recording ends. */
        const val FINISH_TIMEOUT_MS = 5_000L

        /** How many times as fast as it was said a file goes to the recognizer, which has to keep up on a slow phone too. */
        const val FILE_SPEED = 2

        /** How much sound of a file may wait for the recognizer: a quarter of a second. */
        const val AHEAD_BYTES = BYTES_PER_SECOND / 4

        /** How often to look whether it can have more. */
        const val TURN_MS = 20L

        /** A session that ends this soon without words didn't take the audio. */
        const val QUICK_SESSION_MS = 1_500L

        const val MAX_QUICK_EMPTY_SESSIONS = 3

        /** How long a recognizer may say nothing at all before its session is ended. */
        const val QUIET_SESSION_MS = 5_000L

        /** How long to wait for a recognizer that is busy, and how often. */
        const val BUSY_WAIT_MS = 1_000L
        const val MAX_BUSY_SESSIONS = 10

        /** How often a session is checked for that. */
        const val WATCH_MS = 1_000L

        /** How long a cancelled session's recognizer may take to report its end. */
        const val CANCEL_WAIT_MS = 1_000L

        /** The errors that mean the person said nothing, so listening goes on. */
        val NOTHING_SAID = setOf(SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
    }
}

/** Audio kept for a recognizer, [most] bytes of it at most: with more, the start would be missing. */
private class KeptAudio(private val most: Int) {
    private val chunks = ArrayDeque<ByteArray>()
    private var bytes = 0

    /** Whether it has all that was added to it. */
    var isWhole = true
        private set

    val isEmpty: Boolean get() = chunks.isEmpty()

    fun add(chunk: ByteArray) {
        if (!isWhole) return
        if (bytes + chunk.size > most) {
            drop()
        } else {
            chunks.addLast(chunk)
            bytes += chunk.size
        }
    }

    fun forEach(hand: (ByteArray) -> Unit) = chunks.forEach(hand)

    fun clear() {
        chunks.clear()
        bytes = 0
    }

    /** Lets all of it go, and takes no more. */
    fun drop() {
        clear()
        isWhole = false
    }
}

/** Carries a recording's audio to a recognizer, which reads its [readSide]. */
internal interface AudioPipe {
    /** The end the recognizer reads. */
    val readSide: ParcelFileDescriptor

    /** How much of what was offered still waits for the recognizer to take it. */
    val queuedBytes: Int

    /** Queues [chunk] for the recognizer. */
    fun offer(chunk: ByteArray)

    /** No more audio: the recognizer reads what is queued, then the end. */
    fun end()

    /** Ends at once, dropping what is queued, and lets go of the read side, which the recognizer has its own of. */
    fun close()
}

/**
 * An [AudioPipe] that its own thread writes, so the recording never waits for
 * the recognizer. Audio is dropped for the recognizer, never for the file,
 * when it falls more than [maxQueuedBytes] behind.
 */
internal class ThreadedAudioPipe(private val maxQueuedBytes: Int = MAX_QUEUED_BYTES) : AudioPipe {

    private val ends: Array<ParcelFileDescriptor> = ParcelFileDescriptor.createPipe()

    override val readSide: ParcelFileDescriptor get() = ends[0]

    override val queuedBytes: Int get() = queued.get()

    private val queue = LinkedBlockingQueue<ByteArray>()
    private val queued = AtomicInteger()
    private val ended = AtomicBoolean()

    init {
        thread(name = "Multi audio pipe", isDaemon = true) {
            ParcelFileDescriptor.AutoCloseOutputStream(ends[1]).use { out ->
                try {
                    while (true) {
                        val chunk = queue.take()
                        if (chunk === END) break
                        queued.addAndGet(-chunk.size)
                        out.write(chunk)
                    }
                } catch (_: IOException) {
                    // The recognizer stopped reading.
                } catch (_: InterruptedException) {
                    // Nothing more to write.
                }
            }
        }
    }

    override fun offer(chunk: ByteArray) {
        if (ended.get()) return
        if (queued.addAndGet(chunk.size) > maxQueuedBytes) {
            queued.addAndGet(-chunk.size)
            return
        }
        queue.offer(chunk)
    }

    override fun end() {
        if (ended.compareAndSet(false, true)) queue.offer(END)
    }

    override fun close() {
        ended.set(true)
        queue.clear()
        queue.offer(END)
        runCatching { readSide.close() }
    }

    private companion object {
        /** Ten seconds of audio. */
        const val MAX_QUEUED_BYTES = 10 * BYTES_PER_SECOND

        /** Marks the end of the audio in the queue. */
        val END = ByteArray(0)
    }
}

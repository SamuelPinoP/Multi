package com.example.multi.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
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
 */
class AndroidAudioRecorder(
    private val context: Context,
    private val language: () -> Locale = Locale::getDefault,
) : AudioRecorder {

    /** Set by [stop] for the recording in progress. */
    @Volatile
    private var stopping: AtomicBoolean? = null

    override fun isAvailable(): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)

    override fun transcribesWhileRecording(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && availableRecognizers(context).isNotEmpty()

    override fun record(file: File, transcribe: Boolean): Flow<RecordingEvent> = channelFlow {
        val stop = AtomicBoolean(false)
        stopping = stop
        val transcriber: Transcriber? =
            if (transcribe && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && transcribesWhileRecording()) {
                PipedTranscriber(
                    context = context,
                    language = language(),
                    onWords = { trySend(RecordingEvent.Words(it)) },
                    onStopped = { trySend(RecordingEvent.WordsStopped(it)) },
                )
            } else {
                null
            }
        try {
            withContext(Dispatchers.IO) {
                capture(file, stop, transcriber) { trySend(RecordingEvent.Started) }
            }
            if (transcriber != null) send(RecordingEvent.Words(transcriber.finish()))
        } finally {
            // Recognizers work only on the main thread, and must go even when recording was cancelled.
            if (transcriber != null) withContext(NonCancellable + Dispatchers.Main) { transcriber.release() }
            if (stopping === stop) stopping = null
        }
    }

    override fun stop() {
        stopping?.set(true)
    }

    /**
     * Records into [file] until [stop] is set: reads the microphone, encodes
     * what it hears, and hands it to the [transcriber]. Blocks, so it runs on
     * an IO thread; cancelling stops it within a frame.
     */
    @SuppressLint("MissingPermission") // The recording page asks for the microphone before anything records.
    private suspend fun capture(file: File, stop: AtomicBoolean, transcriber: Transcriber?, started: () -> Unit) {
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
            AacFileEncoder(file).use { encoder ->
                try {
                    microphone.startRecording()
                } catch (e: IllegalStateException) {
                    throw RecordingException(RecordingProblem.MICROPHONE, e)
                }
                if (microphone.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    throw RecordingException(RecordingProblem.MICROPHONE)
                }
                started()
                transcriber?.start()
                val frame = ByteArray(FRAME_BYTES)
                while (!stop.get()) {
                    currentCoroutineContext().ensureActive()
                    val read = microphone.read(frame, 0, frame.size)
                    if (read < 0) throw RecordingException(RecordingProblem.MICROPHONE)
                    if (read == 0) continue
                    encoder.write(frame, read)
                    transcriber?.write(frame, read)
                }
                microphone.stop()
                encoder.finish()
            }
        } finally {
            microphone.release()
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

/** Turns a recording's audio into text while it records. */
internal interface Transcriber {
    /** Starts listening, once the microphone is on. */
    fun start()

    /** Hands it the first [length] bytes of [pcm], the next piece of the recording. From the recording's thread. */
    fun write(pcm: ByteArray, length: Int)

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
 * taken for the new session's. Any other problem stops the words, while the
 * recording goes on.
 *
 * Its recognizer work runs on the main thread, as [SpeechRecognizer] needs,
 * and only [write] comes from the recording's thread.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class PipedTranscriber(
    private val context: Context,
    private val language: Locale,
    private val onWords: (String) -> Unit,
    private val onStopped: (SpeechError) -> Unit,
    private val newPipe: () -> AudioPipe = ::ThreadedAudioPipe,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) : Transcriber {

    private val main = Handler(Looper.getMainLooper())
    private val kinds = availableRecognizers(context)

    // Shared with the recording's thread, under lock.
    private val lock = Any()
    private var pipe: AudioPipe? = null
    private var replay: ArrayDeque<ByteArray>? = ArrayDeque()
    private var replayBytes = 0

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
    private var audioEnded = false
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

    /** Whether a cancelled session's recognizer may still report its end, which [resume] waits for. */
    private var cancelling = false

    /** Listens again after a cancelled session. */
    private val resume = Runnable {
        cancelling = false
        listen(fresh = false)
    }

    /** What was said, then the words still being recognized. */
    private val transcript: String get() = (segments + partial).filter { it.isNotBlank() }.joinToString(" ")

    override fun start() {
        main.post { if (kinds.isEmpty()) stopWords(SpeechError.OTHER) else listen(fresh = true) }
    }

    override fun write(pcm: ByteArray, length: Int) {
        val chunk = pcm.copyOf(length)
        synchronized(lock) {
            replay?.let { kept ->
                if (replayBytes + chunk.size > MAX_REPLAY_BYTES) {
                    replay = null
                } else {
                    kept.addLast(chunk)
                    replayBytes += chunk.size
                }
            }
            pipe?.offer(chunk)
        }
    }

    override suspend fun finish(): String {
        withContext(Dispatchers.Main) {
            audioEnded = true
            // With a session listening, the end of its audio ends it; otherwise there's nothing to wait for.
            synchronized(lock) { pipe }?.end() ?: end()
        }
        withTimeoutOrNull(FINISH_TIMEOUT_MS) { finished.await() }
        return withContext(Dispatchers.Main) { transcript }
    }

    override fun release() {
        end()
        synchronized(lock) {
            pipe?.close()
            pipe = null
            replay = null
        }
        // Destroyed only now: destroying one while the next connects to the same service can disconnect it too.
        tried.forEach { it.destroy() }
        tried.clear()
        recognizer = null
    }

    /** Starts a session: with a new recognizer when [fresh], else again with the one that just ended. */
    private fun listen(fresh: Boolean) {
        if (audioEnded || done) {
            end()
            return
        }
        val audio = newPipe()
        synchronized(lock) {
            pipe = audio
            // What a new recognizer missed: the audio from the start, until the first words.
            if (fresh) replay?.forEach(audio::offer)
        }
        val listening = recognizer?.takeUnless { fresh } ?: createRecognizer(context, kinds[kind]).also { created ->
            tried += created
            recognizer = created
            created.setRecognitionListener(listenerFor(created))
        }
        sessionStartedAt = clock()
        lastReportAt = sessionStartedAt
        inSession = true
        main.removeCallbacks(watchdog)
        main.postDelayed(watchdog, WATCH_MS)
        heardThisSession = false
        listening.startListening(intentFor(kinds[kind], audio.readSide))
    }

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
                main.removeCallbacks(resume)
                main.post(resume)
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
            onWords(transcript)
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
        onWords(transcript)
    }

    private fun heard() {
        heardThisSession = true
        if (heardWords) return
        heardWords = true
        // Words were heard, so no other recognizer will need the audio from the start.
        synchronized(lock) {
            replay = null
            replayBytes = 0
        }
    }

    /**
     * A session ended, with [error] or none, or was [cancelled]: listen again,
     * try the next recognizer, or stop.
     */
    private fun sessionEnded(error: Int?, cancelled: Boolean = false) {
        inSession = false
        main.removeCallbacks(watchdog)
        val nothingSaid = error == null || error in NOTHING_SAID
        val quick = !heardThisSession && clock() - sessionStartedAt < QUICK_SESSION_MS
        quickEmptySessions = if (quick) quickEmptySessions + 1 else 0
        synchronized(lock) {
            pipe?.close()
            pipe = null
            // A recognizer that listened to its audio can serve: no other one will need the audio from the start.
            if (nothingSaid && !quick) {
                replay = null
                replayBytes = 0
            }
        }
        // Before any words, a recognizer that can't serve, or that ends at once again and again, passes to the next.
        val refused = !heardWords &&
            (error != null && error in CANT_SERVE || nothingSaid && quickEmptySessions >= MAX_QUICK_EMPTY_SESSIONS)
        when {
            audioEnded -> end()
            refused && kind + 1 < kinds.size -> {
                kind++
                quickEmptySessions = 0
                main.post { listen(fresh = true) }
            }
            nothingSaid -> when {
                // A recognizer that won't take the audio ends at once, again and again: stop asking it.
                quickEmptySessions >= MAX_QUICK_EMPTY_SESSIONS -> stopWords(SpeechError.OTHER)
                cancelled -> {
                    cancelling = true
                    main.postDelayed(resume, CANCEL_WAIT_MS)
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
        main.removeCallbacks(watchdog)
        main.removeCallbacks(resume)
        finished.complete(Unit)
    }

    private companion object {
        /** The audio kept for the next recognizer until the first words: 30 seconds. */
        const val MAX_REPLAY_BYTES = 30 * BYTES_PER_SECOND

        /** How long the last words may take once the recording ends. */
        const val FINISH_TIMEOUT_MS = 5_000L

        /** A session that ends this soon without words didn't take the audio. */
        const val QUICK_SESSION_MS = 1_500L

        const val MAX_QUICK_EMPTY_SESSIONS = 3

        /** How long a recognizer may say nothing at all before its session is ended. */
        const val QUIET_SESSION_MS = 5_000L

        /** How often a session is checked for that. */
        const val WATCH_MS = 1_000L

        /** How long a cancelled session's recognizer may take to report its end. */
        const val CANCEL_WAIT_MS = 1_000L

        /** The errors that mean the person said nothing, so listening goes on. */
        val NOTHING_SAID = setOf(SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
    }
}

/** Carries a recording's audio to a recognizer, which reads its [readSide]. */
internal interface AudioPipe {
    /** The end the recognizer reads. */
    val readSide: ParcelFileDescriptor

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

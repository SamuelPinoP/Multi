package com.example.multi.data

import android.content.ComponentName
import android.content.Context
import android.content.IntentFilter
import android.media.AudioFormat
import android.os.Bundle
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSpeechRecognizer
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.time.Duration
import java.util.Locale

/**
 * The words of a recording, made while it records (#737): which recognizer
 * listens to the pipe, how segments make the transcript, the next recognizer
 * getting the audio from the start, listening again after a session ends,
 * and the last words once the recording stops.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class PipedTranscriberTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val pipes = mutableListOf<FakePipe>()
    private val words = mutableListOf<String>()

    /** Of [words], those that no longer change. */
    private val settled = mutableListOf<String>()
    private val stopped = mutableListOf<SpeechError>()
    private var now = 0L
    private var clock = { now }
    private var transcriber: PipedTranscriber? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        ShadowSpeechRecognizer.reset()
    }

    @After
    fun tearDown() {
        transcriber?.release()
        Dispatchers.resetMain()
    }

    /** Installs a regular recognizer, as Speech Services by Google is on most phones. */
    private fun installRecognizer() {
        val service = ComponentName("com.example.recognizer", "com.example.recognizer.RecognizerService")
        shadowOf(context.packageManager).apply {
            addServiceIfNotPresent(service)
            addIntentFilterForService(service, IntentFilter(RecognitionService.SERVICE_INTERFACE))
        }
    }

    private fun onDeviceRecognizer(available: Boolean) = ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(available)

    /** The microphone is on: the transcriber starts listening. */
    private fun start(): PipedTranscriber = PipedTranscriber(
        context = context,
        language = Locale.forLanguageTag("es-MX"),
        onWords = { said, changing ->
            words += joinWords(said, changing)
            settled += said
        },
        onStopped = { stopped += it },
        newPipe = { FakePipe(folder.newFile()).also { pipes += it } },
        clock = { clock() },
    ).also {
        transcriber = it
        it.start()
        idle()
    }

    /** Runs what Android posted to the main thread, such as the recognizer taking its listener. */
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** Lets [millis] go by with no report from the recognizer, a second at a time. */
    private fun quiet(millis: Long) {
        repeat((millis / 1_000).toInt()) {
            now += 1_000
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        }
    }

    private val recognizer: SpeechRecognizer get() = ShadowSpeechRecognizer.getLatestSpeechRecognizer()
    private val SpeechRecognizer.shadow: ShadowSpeechRecognizer get() = Shadow.extract(this)
    /** Robolectric has no trigger for segments, and keeps the listener in its recognizer's private state. */
    private val SpeechRecognizer.listener: RecognitionListener
        get() = ReflectionHelpers.getField(ReflectionHelpers.getField<Any>(shadow, "state"), "recognitionListener")
    private val SpeechRecognizer.onDevice: Boolean get() = ReflectionHelpers.getField(this, "mOnDevice")
    private val SpeechRecognizer.audioSource: ParcelFileDescriptor?
        get() = shadow.lastRecognizerIntent.getParcelableExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, ParcelFileDescriptor::class.java)

    private fun results(text: String) = Bundle().apply {
        putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text))
    }

    @Test
    fun listensOnTheDeviceFirst_toTheRecordingThroughAPipe() {
        installRecognizer()
        onDeviceRecognizer(true)

        val transcriber = start()

        assertTrue(recognizer.onDevice)
        val intent = recognizer.shadow.lastRecognizerIntent
        assertSame(pipes.single().readSide, recognizer.audioSource)
        assertEquals(1, intent.getIntExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 0))
        assertEquals(AudioFormat.ENCODING_PCM_16BIT, intent.getIntExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, 0))
        assertEquals(16_000, intent.getIntExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 0))
        assertEquals(RecognizerIntent.EXTRA_AUDIO_SOURCE, intent.getStringExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION))
        assertEquals("es-MX", intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE))

        transcriber.write(byteArrayOf(1, 2, 3, 4), 2)

        assertArrayEquals(byteArrayOf(1, 2), pipes.single().audio())
    }

    @Test
    fun theWords_comeInSegments_followedByTheOnesStillBeingRecognized() {
        installRecognizer()
        onDeviceRecognizer(false)
        start()

        recognizer.shadow.triggerOnPartialResults(results("compra"))
        recognizer.listener.onSegmentResults(results("Compra leche."))
        recognizer.shadow.triggerOnPartialResults(results(""))
        recognizer.shadow.triggerOnPartialResults(results("y"))
        recognizer.listener.onSegmentResults(results("Y huevos."))

        assertEquals(listOf("compra", "Compra leche.", "Compra leche. y", "Compra leche. Y huevos."), words)
        assertEquals(listOf("", "Compra leche.", "Compra leche.", "Compra leche. Y huevos."), settled)
        assertTrue(stopped.isEmpty())
    }

    @Test
    fun aRecognizerThatCantServe_handsTheAudioFromTheStart_toTheNextOne() {
        installRecognizer()
        onDeviceRecognizer(true)
        val transcriber = start()
        val onDevice = recognizer
        transcriber.write(byteArrayOf(1, 2), 2)

        onDevice.shadow.triggerOnError(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)
        idle()

        val offline = recognizer
        assertNotSame(onDevice, offline)
        assertFalse(offline.onDevice)
        assertTrue(pipes[0].closed)
        assertSame(pipes[1].readSide, offline.audioSource)
        assertArrayEquals(byteArrayOf(1, 2), pipes[1].audio())

        transcriber.write(byteArrayOf(3), 1)
        assertArrayEquals(byteArrayOf(1, 2, 3), pipes[1].audio())

        // The one that couldn't serve is no longer heard.
        onDevice.shadow.triggerOnPartialResults(results("tarde"))
        assertTrue(words.isEmpty())
        assertTrue(stopped.isEmpty())
    }

    @Test
    fun afterTheFirstWords_aProblemStopsTheWords_withoutAnotherRecognizer() {
        installRecognizer()
        onDeviceRecognizer(true)
        val transcriber = start()
        val onDevice = recognizer
        onDevice.shadow.triggerOnPartialResults(results("compra"))

        onDevice.shadow.triggerOnError(SpeechRecognizer.ERROR_NETWORK)
        idle()

        assertSame(onDevice, recognizer)
        assertEquals(listOf(SpeechError.NO_CONNECTION), stopped)
        assertEquals(1, pipes.size)

        // The recording goes on, without words.
        transcriber.write(byteArrayOf(1), 1)
        assertTrue(pipes.single().closed)
    }

    @Test
    fun aSessionThatEnds_listensAgainWithTheSameRecognizer_andKeepsTheWords() {
        installRecognizer()
        onDeviceRecognizer(false)
        start()
        val first = recognizer
        now = 4_000L

        first.shadow.triggerOnResults(results("Compra leche."))
        idle()

        assertSame(first, recognizer)
        assertEquals(2, pipes.size)
        assertTrue(pipes[0].closed)
        assertSame(pipes[1].readSide, first.audioSource)

        first.shadow.triggerOnError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
        idle()
        assertEquals(3, pipes.size)

        first.shadow.triggerOnPartialResults(results("y huevos"))
        assertEquals("Compra leche. y huevos", words.last())
        assertTrue(stopped.isEmpty())
    }

    @Test
    fun aSessionThatEndsBeforeTheFirstWords_listensAgainToJustWhatFollows() {
        installRecognizer()
        onDeviceRecognizer(false)
        val transcriber = start()
        val offline = recognizer
        transcriber.write(byteArrayOf(1, 2), 2)
        now = 4_000L

        offline.listener.onEndOfSegmentedSession()
        idle()
        transcriber.write(byteArrayOf(3), 1)

        assertSame(offline, recognizer)
        assertArrayEquals(byteArrayOf(3), pipes[1].audio())

        // It heard the start, so the next recognizer doesn't need it.
        offline.shadow.triggerOnError(SpeechRecognizer.ERROR_NETWORK)
        idle()
        transcriber.write(byteArrayOf(4), 1)

        assertNotSame(offline, recognizer)
        assertArrayEquals(byteArrayOf(4), pipes[2].audio())
        assertTrue(stopped.isEmpty())
    }

    @Test
    fun aRecognizerThatGoesQuiet_listensAgain_andKeepsTheWords() {
        installRecognizer()
        onDeviceRecognizer(false)
        start()
        val first = recognizer
        first.shadow.triggerOnPartialResults(results("Compra leche"))

        // While it reports anything, even the sound level, it's listening.
        quiet(4_000)
        first.listener.onRmsChanged(2f)
        quiet(4_000)
        assertEquals(1, pipes.size)

        // Then it says nothing at all, as Google's online recognizer can after a pause.
        quiet(1_000)
        assertEquals(1, pipes.size)
        assertTrue(pipes[0].closed)

        // Once the cancelled session reports its end, which isn't taken for the next one's, it listens again.
        first.listener.onError(SpeechRecognizer.ERROR_CLIENT)
        idle()

        assertSame(first, recognizer)
        assertEquals(2, pipes.size)
        assertSame(pipes[1].readSide, first.audioSource)
        first.shadow.triggerOnPartialResults(results("y huevos"))
        assertEquals("Compra leche y huevos", words.last())
        assertTrue(stopped.isEmpty())
    }

    @Test
    fun aRecognizerThatGoesQuiet_andSaysNothingOnceCancelled_listensAgainASecondLater() {
        installRecognizer()
        onDeviceRecognizer(false)
        start()

        quiet(5_000)
        assertEquals(1, pipes.size)

        quiet(1_000)

        assertEquals(2, pipes.size)
        assertTrue(stopped.isEmpty())
    }

    @Test
    fun aSessionEndsOnce_whateverItsRecognizerReportsAfterward() {
        installRecognizer()
        onDeviceRecognizer(false)
        start()
        val first = recognizer
        now = 4_000L

        first.listener.onResults(results("Compra leche."))
        first.listener.onError(SpeechRecognizer.ERROR_CLIENT)
        first.listener.onEndOfSegmentedSession()
        idle()

        assertEquals(2, pipes.size)
        assertEquals("Compra leche.", words.last())
        assertTrue(stopped.isEmpty())
    }

    @Test
    fun aRecognizerThatEndsAtOnce_againAndAgain_handsTheAudioToTheNext_andTheLastStopsTheWords() {
        installRecognizer()
        onDeviceRecognizer(false)
        val transcriber = start()
        val offline = recognizer
        transcriber.write(byteArrayOf(1, 2), 2)

        repeat(3) {
            recognizer.listener.onEndOfSegmentedSession()
            idle()
        }

        assertNotSame(offline, recognizer)
        assertEquals(4, pipes.size)
        assertArrayEquals(byteArrayOf(1, 2), pipes[3].audio())
        assertTrue(stopped.isEmpty())

        repeat(3) {
            recognizer.listener.onEndOfSegmentedSession()
            idle()
        }

        assertEquals(listOf(SpeechError.OTHER), stopped)
        assertEquals(6, pipes.size)
    }

    @Test
    fun withNoRecognizer_theWordsStopAtOnce() {
        onDeviceRecognizer(false)

        start()

        assertEquals(listOf(SpeechError.OTHER), stopped)
        assertTrue(pipes.isEmpty())
    }

    @Test
    fun finish_endsTheAudio_andReturnsTheWords_onceTheLastAreIn() = runTest {
        installRecognizer()
        onDeviceRecognizer(false)
        val transcriber = start()
        recognizer.listener.onSegmentResults(results("Compra leche."))

        val transcript = async { transcriber.finish() }
        runCurrent()

        assertTrue(pipes.single().ended)
        assertFalse(transcript.isCompleted)

        recognizer.listener.onSegmentResults(results("Y huevos."))
        recognizer.listener.onEndOfSegmentedSession()
        idle()

        assertEquals("Compra leche. Y huevos.", transcript.await())
        assertEquals(1, pipes.size)
    }

    @Test
    fun finish_waitsFiveSecondsAtMost_forTheLastWords() = runTest {
        installRecognizer()
        onDeviceRecognizer(false)
        val transcriber = start()
        recognizer.shadow.triggerOnPartialResults(results("compra"))

        val transcript = async { transcriber.finish() }
        advanceTimeBy(4_999)
        assertFalse(transcript.isCompleted)

        assertEquals("compra", transcript.await())
    }

    @Test
    fun finish_withWordsThatNeverCame_saysSo() = runTest {
        installRecognizer()
        onDeviceRecognizer(false)
        val transcriber = start()
        recognizer.listener.onSegmentResults(results("Compra leche."))
        recognizer.shadow.triggerOnPartialResults(results("y"))

        assertEquals("Compra leche. y", transcriber.finish())

        assertEquals(listOf(SpeechError.OTHER), stopped)
    }

    @Test
    fun finish_withEveryWordIn_saysNothingIsMissing_whateverTheRecognizerReportsLast() = runTest {
        installRecognizer()
        onDeviceRecognizer(false)
        val transcriber = start()
        recognizer.listener.onSegmentResults(results("Compra leche."))

        val transcript = async { transcriber.finish() }
        runCurrent()
        recognizer.shadow.triggerOnError(SpeechRecognizer.ERROR_CLIENT)
        idle()

        assertEquals("Compra leche.", transcript.await())
        assertTrue(stopped.isEmpty())
    }

    @Test
    fun aRecordingThatEndsBeforeARecognizerRefuses_isHeardByTheNextOne() = runTest {
        installRecognizer()
        onDeviceRecognizer(true)
        val transcriber = start()
        val onDevice = recognizer
        transcriber.write(byteArrayOf(1, 2), 2)
        val transcript = async { transcriber.finish() }
        runCurrent()

        onDevice.shadow.triggerOnError(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)
        idle()

        assertNotSame(onDevice, recognizer)
        assertArrayEquals(byteArrayOf(1, 2), pipes[1].audio())
        assertTrue(pipes[1].ended)
        recognizer.shadow.triggerOnResults(results("Compra leche."))
        idle()
        assertEquals("Compra leche.", transcript.await())
        assertTrue(stopped.isEmpty())
    }

    // Pausing (#905): nobody listens while the recording is paused, and no word is lost when it goes on.

    @Test
    fun aPause_endsTheAudio_andTheNextSessionStartsOnceTheRecordingGoesOn() {
        installRecognizer()
        onDeviceRecognizer(false)
        val transcriber = start()
        transcriber.write(byteArrayOf(1), 1)

        transcriber.pause()
        idle()
        assertTrue(pipes.single().ended)
        recognizer.listener.onSegmentResults(results("Compra leche."))
        recognizer.listener.onEndOfSegmentedSession()
        quiet(60_000)
        assertEquals(1, pipes.size)

        transcriber.resume()
        idle()
        transcriber.write(byteArrayOf(2), 1)

        assertEquals(2, pipes.size)
        assertArrayEquals(byteArrayOf(2), pipes[1].audio())
        recognizer.shadow.triggerOnPartialResults(results("y huevos"))
        assertEquals("Compra leche. y huevos", words.last())
        assertTrue(stopped.isEmpty())
    }

    @Test
    fun whatIsSaidRightAfterAPause_waitsForTheRecognizer_andIsHeard() {
        installRecognizer()
        onDeviceRecognizer(false)
        val transcriber = start()
        transcriber.write(byteArrayOf(1), 1)
        transcriber.pause()
        transcriber.resume()
        idle()

        // It's still at the words from before the pause.
        transcriber.write(byteArrayOf(2), 1)
        transcriber.write(byteArrayOf(3), 1)
        assertEquals(1, pipes.size)
        assertArrayEquals(byteArrayOf(1), pipes[0].audio())
        recognizer.shadow.triggerOnResults(results("Compra leche."))
        idle()

        assertArrayEquals(byteArrayOf(2, 3), pipes[1].audio())
    }

    @Test
    fun whatIsSaidRightAfterAPause_isHeard_evenWhenTheRecordingEndsBeforeTheRecognizerIsReady() = runTest {
        installRecognizer()
        onDeviceRecognizer(false)
        val transcriber = start()
        transcriber.write(byteArrayOf(1), 1)
        transcriber.pause()
        transcriber.resume()
        idle()
        transcriber.write(byteArrayOf(2), 1)

        val transcript = async { transcriber.finish() }
        runCurrent()
        recognizer.shadow.triggerOnResults(results("Compra leche."))
        idle()
        assertFalse(transcript.isCompleted)
        assertArrayEquals(byteArrayOf(2), pipes[1].audio())
        assertTrue(pipes[1].ended)
        recognizer.shadow.triggerOnResults(results("Y huevos."))
        idle()

        assertEquals("Compra leche. Y huevos.", transcript.await())
        assertTrue(stopped.isEmpty())
    }

    @Test
    fun aPauseRightAfterTheStart_countsAgainstNoRecognizer() {
        installRecognizer()
        onDeviceRecognizer(false)
        val transcriber = start()
        val offline = recognizer

        repeat(4) {
            transcriber.pause()
            idle()
            // With next to no audio, some recognizers report an error.
            recognizer.listener.onError(SpeechRecognizer.ERROR_AUDIO)
            transcriber.resume()
            idle()
        }

        assertSame(offline, recognizer)
        assertEquals(5, pipes.size)
        assertTrue(stopped.isEmpty())
    }

    @Test
    fun aRecordingThatEndsWhilePaused_hasItsWordsAtOnce() = runTest {
        installRecognizer()
        onDeviceRecognizer(false)
        val transcriber = start()
        transcriber.pause()
        idle()
        recognizer.shadow.triggerOnResults(results("Compra leche."))
        idle()

        val transcript = async { transcriber.finish() }
        runCurrent()

        assertTrue(transcript.isCompleted)
        assertEquals("Compra leche.", transcript.await())
        assertEquals(1, pipes.size)
    }

    @Test
    fun aRecognizerThatIsStillBusy_isAskedAgain_withTheAudioFromTheStart() {
        installRecognizer()
        onDeviceRecognizer(false)
        val transcriber = start()
        transcriber.write(byteArrayOf(1), 1)

        recognizer.shadow.triggerOnError(SpeechRecognizer.ERROR_RECOGNIZER_BUSY)
        transcriber.write(byteArrayOf(2), 1)
        idle()
        assertEquals(1, pipes.size)
        quiet(1_000)

        assertEquals(2, pipes.size)
        assertArrayEquals(byteArrayOf(1, 2), pipes[1].audio())
        assertTrue(stopped.isEmpty())

        repeat(10) {
            recognizer.shadow.triggerOnError(SpeechRecognizer.ERROR_RECOGNIZER_BUSY)
            quiet(1_000)
        }
        assertEquals(listOf(SpeechError.BUSY), stopped)
    }

    /** Recognizers leave words out of a sound that comes much faster than anyone speaks, and say nothing about it (#907). */
    @Test
    fun aFile_goesToTheRecognizer_noMoreThanTwiceAsFastAsItWasSaid() = runTest {
        installRecognizer()
        onDeviceRecognizer(false)
        clock = { testScheduler.currentTime }
        val transcriber = start()
        val halfASecond = ByteArray(SAMPLE_RATE)

        val times = List(4) {
            assertTrue(transcriber.writeFromFile(halfASecond))
            testScheduler.currentTime
        }

        assertEquals(listOf(0L, 250L, 500L, 750L), times)
        assertEquals(4 * SAMPLE_RATE, pipes.single().audio().size)

        // Time that was lost isn't made up for all at once.
        advanceTimeBy(10_000)
        val late = List(2) {
            transcriber.writeFromFile(halfASecond)
            testScheduler.currentTime - 10_750
        }
        assertEquals(0L, late[0])
        assertTrue("$late", late[1] in 200..250)
    }

    @Test
    fun aFile_waitsForARecognizerThatListens_andThatTakesWhatItGets() = runTest {
        installRecognizer()
        onDeviceRecognizer(false)
        clock = { testScheduler.currentTime }
        val transcriber = start()
        recognizer.shadow.triggerOnResults(results("Compra leche.")) // The next session is still to come.

        val written = async { transcriber.writeFromFile(byteArrayOf(1, 2)) }
        advanceTimeBy(3_000)
        assertFalse(written.isCompleted)

        idle()
        assertTrue(written.await())
        assertEquals(listOf(emptyList<Byte>(), listOf<Byte>(1, 2)), pipes.map { it.audio().toList() })

        pipes.last().queuedBytes = 100_000
        val next = async { transcriber.writeFromFile(byteArrayOf(3, 4)) }
        advanceTimeBy(3_000)
        assertFalse(next.isCompleted)
        pipes.last().queuedBytes = 0
        assertTrue(next.await())
    }

    @Test
    fun aFile_goesNoFurther_onceTheWordsHaveStopped() = runTest {
        installRecognizer()
        onDeviceRecognizer(false)
        clock = { testScheduler.currentTime }
        val transcriber = start()
        assertTrue(transcriber.writeFromFile(byteArrayOf(1, 2)))

        recognizer.shadow.triggerOnError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)

        assertFalse(transcriber.writeFromFile(byteArrayOf(3, 4)))
        assertEquals(listOf(SpeechError.NO_PERMISSION), stopped)
    }

    @Test
    fun release_letsEveryRecognizerAndThePipeGo() {
        installRecognizer()
        onDeviceRecognizer(true)
        val transcriber = start()
        val onDevice = recognizer
        onDevice.shadow.triggerOnError(SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED)
        idle()
        val offline = recognizer

        transcriber.release()

        assertTrue(onDevice.shadow.isDestroyed)
        assertTrue(offline.shadow.isDestroyed)
        assertTrue(pipes.last().closed)
    }

    /** A pipe that keeps what it was given. */
    private class FakePipe(file: File) : AudioPipe {
        override val readSide: ParcelFileDescriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        private val chunks = mutableListOf<ByteArray>()
        var ended = false
            private set
        var closed = false
            private set

        /** How much of the sound the recognizer hasn't taken yet. */
        @Volatile
        override var queuedBytes = 0

        fun audio(): ByteArray = chunks.fold(ByteArray(0)) { all, chunk -> all + chunk }

        override fun offer(chunk: ByteArray) {
            if (!ended && !closed) chunks += chunk
        }

        override fun end() {
            ended = true
        }

        override fun close() {
            closed = true
            runCatching { readSide.close() }
        }
    }
}

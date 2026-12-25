package com.example.multi.data

import android.content.ComponentName
import android.content.Context
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Looper
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSpeechRecognizer
import org.robolectric.util.ReflectionHelpers
import java.util.Locale

/**
 * Speech to text on Android's recognizer: which recognizer listens, in which
 * language, what it reports, and when the next one is tried.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class AndroidSpeechToTextTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var scope: CoroutineScope
    private val speech = AndroidSpeechToText(context) { Locale.forLanguageTag("es-MX") }

    /** What the last [listen] reported. */
    private val events = mutableListOf<SpeechEvent>()
    private lateinit var listening: Job

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        scope = CoroutineScope(UnconfinedTestDispatcher())
        ShadowSpeechRecognizer.reset()
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_MICROPHONE, true)
    }

    @After
    fun tearDown() {
        scope.cancel()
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

    private fun listen() {
        events.clear()
        listening = scope.launch { speech.listen().collect { events += it } }
        idle()
    }

    /** Runs what Android posted to the main thread, such as the recognizer taking its listener. */
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private val recognizer: SpeechRecognizer get() = ShadowSpeechRecognizer.getLatestSpeechRecognizer()
    private val SpeechRecognizer.shadow: ShadowSpeechRecognizer get() = Shadow.extract(this)
    private val SpeechRecognizer.onDevice: Boolean get() = ReflectionHelpers.getField(this, "mOnDevice")
    private val SpeechRecognizer.prefersOffline: Boolean
        get() = shadow.lastRecognizerIntent.getBooleanExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)

    private fun words(text: String) = Bundle().apply {
        putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text))
    }

    /** The recognizer listening now fails with [error], and Android runs what follows. */
    private fun fail(error: Int): SpeechRecognizer {
        val failed = recognizer
        failed.shadow.triggerOnError(error)
        idle()
        return failed
    }

    @Test
    fun isAvailable_withAMicrophoneAndARecognizer() {
        onDeviceRecognizer(false)
        assertFalse(speech.isAvailable())

        installRecognizer()
        assertTrue(speech.isAvailable())

        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_MICROPHONE, false)
        assertFalse(speech.isAvailable())
    }

    @Test
    fun isAvailable_withOnlyTheOnDeviceRecognizer() {
        onDeviceRecognizer(true)

        assertTrue(speech.isAvailable())
    }

    @Test
    fun listensOnTheDeviceFirst_inThePhonesLanguage() {
        installRecognizer()
        onDeviceRecognizer(true)

        listen()

        assertTrue(recognizer.onDevice)
        val intent = recognizer.shadow.lastRecognizerIntent
        assertEquals(RecognizerIntent.LANGUAGE_MODEL_FREE_FORM, intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL))
        assertEquals("es-MX", intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE))
        assertTrue(intent.getBooleanExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false))
        assertEquals(1, intent.getIntExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 0))
        assertTrue(intent.getBooleanExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false))
        assertEquals(RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY, intent.getStringExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING))
    }

    @Test
    fun reportsTheMicrophoneOn_theWordsSoFar_andWhatWasSaid_thenStops() {
        installRecognizer()
        listen()
        val listener = recognizer

        listener.shadow.triggerOnReadyForSpeech(Bundle())
        listener.shadow.triggerOnPartialResults(words("compra"))
        listener.shadow.triggerOnPartialResults(words(""))
        listener.shadow.triggerOnPartialResults(words("compra leche"))
        listener.shadow.triggerOnResults(words(" Compra leche. "))
        idle()

        assertEquals(
            listOf(SpeechEvent.Ready, SpeechEvent.Partial("compra"), SpeechEvent.Partial("compra leche"), SpeechEvent.Final("Compra leche.")),
            events,
        )
        assertTrue(listening.isCompleted)
        assertTrue(listener.shadow.isDestroyed)
    }

    @Test
    fun reportsHowLoudThePersonSpeaks_from0To1() {
        installRecognizer()
        listen()

        // In dB, as recognizers say it: a silent room, speech, a loud voice, and more than there is.
        listOf(-2f, 4f, 10f, 40f, -160f).forEach { recognizer.shadow.triggerOnRmsChanged(it) }
        idle()

        assertEquals(listOf(0f, 0.5f, 1f, 1f, 0f).map { SpeechEvent.Level(it) }, events)
    }

    @Test
    fun manySounds_neverCostAWord() {
        installRecognizer()
        val isFree = CompletableDeferred<Unit>()
        listening = scope.launch {
            speech.listen().collect {
                isFree.await() // Whoever listens can be busy for a while.
                events += it
            }
        }
        idle()

        repeat(500) { recognizer.shadow.triggerOnRmsChanged(4f) }
        recognizer.shadow.triggerOnResults(words("Compra leche"))
        idle()
        isFree.complete(Unit)
        idle()

        assertEquals(SpeechEvent.Final("Compra leche"), events.last())
        assertTrue(listening.isCompleted)
    }

    @Test
    fun withoutAnOnDeviceRecognizer_theRegularOneListensOffline() {
        installRecognizer()
        onDeviceRecognizer(false)

        listen()

        assertFalse(recognizer.onDevice)
        assertTrue(recognizer.prefersOffline)
    }

    @Test
    fun aRecognizerThatCantTakeTheLanguage_passesToTheRegularOneOffline_thenOnline() {
        installRecognizer()
        onDeviceRecognizer(true)
        listen()

        val onDevice = fail(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)

        val offline = recognizer
        assertNotSame(onDevice, offline)
        assertFalse(offline.onDevice)
        assertTrue(offline.prefersOffline)

        fail(SpeechRecognizer.ERROR_NETWORK)

        val online = recognizer
        assertNotSame(offline, online)
        assertFalse(online.onDevice)
        assertFalse(online.prefersOffline)

        online.shadow.triggerOnResults(words("Compra leche"))
        idle()

        assertEquals(listOf(SpeechEvent.Final("Compra leche")), events)
        assertTrue(listening.isCompleted)
    }

    @Test
    fun aRecognizerThatCouldntServe_staysUntilListeningEnds() {
        // Destroying it while the next one connects to the same recognition
        // service can disconnect the next one too: seen with Google's
        // recognizer on Android 16, where going online then always failed.
        installRecognizer()
        onDeviceRecognizer(false)
        listen()

        val offline = fail(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)
        val online = recognizer

        assertFalse(offline.shadow.isDestroyed)

        online.shadow.triggerOnResults(words("Compra leche"))
        idle()

        assertTrue(offline.shadow.isDestroyed)
        assertTrue(online.shadow.isDestroyed)
    }

    @Test
    fun whenNoRecognizerCanServe_theLastOnesErrorEndsListening() {
        installRecognizer()
        onDeviceRecognizer(false)
        listen()

        fail(SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED)
        val online = fail(SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED)

        assertSame(online, recognizer)
        assertEquals(listOf(SpeechEvent.Failed(SpeechError.LANGUAGE)), events)
        assertTrue(listening.isCompleted)
    }

    @Test
    fun nothingSaid_endsListening_withoutTryingAnotherRecognizer() {
        installRecognizer()
        listen()

        val first = fail(SpeechRecognizer.ERROR_SPEECH_TIMEOUT)

        assertSame(first, recognizer)
        assertEquals(listOf(SpeechEvent.Failed(SpeechError.NOTHING_HEARD)), events)
        assertTrue(listening.isCompleted)
    }

    @Test
    fun anErrorAfterWords_endsListening_withoutTryingAnotherRecognizer() {
        installRecognizer()
        listen()
        recognizer.shadow.triggerOnPartialResults(words("compra"))

        val first = fail(SpeechRecognizer.ERROR_SERVER)

        assertSame(first, recognizer)
        assertEquals(listOf(SpeechEvent.Partial("compra"), SpeechEvent.Failed(SpeechError.OTHER)), events)
    }

    @Test
    fun anErrorAfterStop_endsListening_withoutTryingAnotherRecognizer() {
        installRecognizer()
        listen()
        recognizer.shadow.triggerOnReadyForSpeech(Bundle())

        speech.stop()
        idle()
        val first = fail(SpeechRecognizer.ERROR_CLIENT)

        assertSame(first, recognizer)
        assertEquals(listOf(SpeechEvent.Ready, SpeechEvent.Failed(SpeechError.OTHER)), events)
    }

    @Test
    fun cancellingListening_destroysTheRecognizer() {
        installRecognizer()
        listen()
        val listener = recognizer

        listening.cancel()
        idle()

        assertTrue(listener.shadow.isDestroyed)
    }

    @Test
    fun withNoRecognizerAtAll_listeningFailsAtOnce() {
        onDeviceRecognizer(false)

        listen()

        assertEquals(listOf(SpeechEvent.Failed(SpeechError.OTHER)), events)
        assertTrue(listening.isCompleted)
    }

    @Test
    fun androidsErrors_becomeWhatThePersonIsTold() {
        assertEquals(SpeechError.NOTHING_HEARD, speechError(SpeechRecognizer.ERROR_NO_MATCH))
        assertEquals(SpeechError.NOTHING_HEARD, speechError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT))
        assertEquals(SpeechError.NO_PERMISSION, speechError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS))
        assertEquals(SpeechError.NO_CONNECTION, speechError(SpeechRecognizer.ERROR_NETWORK))
        assertEquals(SpeechError.NO_CONNECTION, speechError(SpeechRecognizer.ERROR_NETWORK_TIMEOUT))
        assertEquals(SpeechError.BUSY, speechError(SpeechRecognizer.ERROR_RECOGNIZER_BUSY))
        assertEquals(SpeechError.BUSY, speechError(SpeechRecognizer.ERROR_TOO_MANY_REQUESTS))
        assertEquals(SpeechError.LANGUAGE, speechError(SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED))
        assertEquals(SpeechError.LANGUAGE, speechError(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE))
        assertEquals(SpeechError.MICROPHONE, speechError(SpeechRecognizer.ERROR_AUDIO))
        assertEquals(SpeechError.OTHER, speechError(SpeechRecognizer.ERROR_CLIENT))
        assertEquals(SpeechError.OTHER, speechError(SpeechRecognizer.ERROR_SERVER))
    }
}

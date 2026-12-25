package com.example.multi.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import java.util.Locale

/** What a speech recognizer reports while it listens. */
sealed interface SpeechEvent {
    /** The microphone is on: the person can speak. */
    data object Ready : SpeechEvent

    /** How loud the person speaks now, from 0 in silence to 1. Many of these come each second. */
    data class Level(val level: Float) : SpeechEvent

    /** The words recognized so far. */
    data class Partial(val words: String) : SpeechEvent

    /** What was said, once the person paused or listening was stopped. Blank when nothing was understood. */
    data class Final(val text: String) : SpeechEvent

    /** Listening ended without text. */
    data class Failed(val error: SpeechError) : SpeechEvent
}

/** Why listening ended without text. */
enum class SpeechError {
    /** Nothing was said, or nothing the recognizer understood. */
    NOTHING_HEARD,

    /** Multi isn't allowed to use the microphone. */
    NO_PERMISSION,

    /** The recognizer needed a connection and had none. */
    NO_CONNECTION,

    /** Another app is using the recognizer. */
    BUSY,

    /** No recognizer on the phone takes the phone's language. */
    LANGUAGE,

    /** The microphone couldn't record. */
    MICROPHONE,

    /** Anything else. */
    OTHER,
}

/**
 * Turns speech into text with the speech recognition Android already has: no
 * library, no server of Multi's and no key.
 */
interface SpeechToText {

    /**
     * Whether the phone can turn speech into text: it has a microphone and a
     * recognizer. Without them the microphone button is hidden.
     */
    fun isAvailable(): Boolean

    /**
     * Listens once, until the person pauses or [stop] is called. The flow
     * emits [SpeechEvent.Ready] once the microphone is on, then the words
     * recognized so far and how loud they are said, and ends with
     * [SpeechEvent.Final] or [SpeechEvent.Failed]. Cancelling its collection
     * turns the microphone off and drops what was heard.
     */
    fun listen(): Flow<SpeechEvent>

    /** Stops listening: what was heard so far comes as the flow's [SpeechEvent.Final]. */
    fun stop()
}

/**
 * [SpeechToText] on Android's [SpeechRecognizer], in the phone's [language].
 *
 * Each time it listens, it tries these recognizers in turn:
 * 1. The on-device recognizer, from Android 12, when the phone has one: the
 *    audio never leaves the phone.
 * 2. The phone's regular recognizer, asked to work offline.
 * 3. The regular recognizer allowed to go online, which may send the audio to
 *    Google to turn it into text, as the reason for the microphone says.
 *
 * It moves to the next one only when a recognizer can't serve before it heard
 * any words: it lacks the language, the connection or its service. The person
 * saying nothing, an error after words were heard, and an error after [stop]
 * end listening there.
 */
class AndroidSpeechToText(
    private val context: Context,
    private val language: () -> Locale = Locale::getDefault,
) : SpeechToText {

    /** The listening that [stop] stops. */
    private var session: Session? = null

    private class Session {
        /** The recognizer listening now. */
        var recognizer: SpeechRecognizer? = null

        /**
         * Every recognizer tried, destroyed only when listening ends: destroying
         * one that couldn't serve while the next connects to the same
         * recognition service can disconnect the next one too.
         */
        val tried = mutableListOf<SpeechRecognizer>()

        /** Set by [stop]: what was heard is final, and no other recognizer starts. */
        var stopped = false
    }

    override fun isAvailable(): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE) &&
            availableRecognizers(context).isNotEmpty()

    override fun listen(): Flow<SpeechEvent> = callbackFlow {
        val recognizers = availableRecognizers(context)
        val listening = Session()
        session = listening

        fun start(index: Int) {
            val kind = recognizers[index]
            val recognizer = createRecognizer(context, kind)
            listening.recognizer = recognizer
            listening.tried += recognizer
            var heardWords = false
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    trySend(SpeechEvent.Ready)
                }

                override fun onRmsChanged(rmsdB: Float) {
                    trySend(SpeechEvent.Level(soundLevel(rmsdB)))
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val words = partialResults.firstResult()
                    if (words.isNotEmpty()) {
                        heardWords = true
                        trySend(SpeechEvent.Partial(words))
                    }
                }

                override fun onResults(results: Bundle?) {
                    trySend(SpeechEvent.Final(results.firstResult()))
                    close()
                }

                override fun onError(error: Int) {
                    if (!heardWords && !listening.stopped && error in CANT_SERVE && index + 1 < recognizers.size) {
                        start(index + 1)
                    } else {
                        trySend(SpeechEvent.Failed(speechError(error)))
                        close()
                    }
                }

                override fun onBeginningOfSpeech() = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            recognizer.startListening(recognizerIntent(context, kind, language()))
        }

        if (recognizers.isEmpty()) {
            trySend(SpeechEvent.Failed(SpeechError.OTHER))
            close()
        } else {
            start(0)
        }
        awaitClose {
            // Destroying a recognizer also stops it listening.
            listening.tried.forEach { it.destroy() }
            if (session === listening) session = null
        }
    }
        .buffer(Channel.UNLIMITED) // However many sounds wait for a busy collector, the words after them still fit.
        .flowOn(Dispatchers.Main.immediate) // SpeechRecognizer works only on the main thread.

    override fun stop() {
        session?.let {
            it.stopped = true
            it.recognizer?.stopListening()
        }
    }

}

/** The recognizers that turn speech into text, tried in this order (#736, #737). */
internal enum class Recognizer {
    /** The on-device recognizer, from Android 12: the audio never leaves the phone. */
    ON_DEVICE,

    /** The phone's regular recognizer, asked to work offline. */
    OFFLINE,

    /** The regular recognizer allowed to go online, which may send the audio to Google. */
    ONLINE,
}

/** The recognizers this phone has, in the order they are tried. */
internal fun availableRecognizers(context: Context): List<Recognizer> = buildList {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
        add(Recognizer.ON_DEVICE)
    }
    if (SpeechRecognizer.isRecognitionAvailable(context)) {
        add(Recognizer.OFFLINE)
        add(Recognizer.ONLINE)
    }
}

/** A new recognizer of this [kind]. Only on the main thread. */
internal fun createRecognizer(context: Context, kind: Recognizer): SpeechRecognizer =
    if (kind == Recognizer.ON_DEVICE && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
    } else {
        SpeechRecognizer.createSpeechRecognizer(context)
    }

/** What a recognizer of this [kind] is asked to do: free speech in [language], with the words so far. */
internal fun recognizerIntent(context: Context, kind: Recognizer, language: Locale) =
    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.toLanguageTag())
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, kind != Recognizer.ONLINE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Punctuation and capitals, where the recognizer can add them.
            putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY)
        }
    }

/** The best guess in a recognizer's results, or "" when there is none. */
internal fun Bundle?.firstResult(): String =
    this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()

/** How loud a recognizer hears the person, from 0 to 1. It says it in dB: about -2 in a silent room, and 10 for a loud voice. */
internal fun soundLevel(rmsdB: Float): Float = ((rmsdB - SILENCE_DB) / (LOUD_DB - SILENCE_DB)).coerceIn(0f, 1f)

private const val SILENCE_DB = -2f
private const val LOUD_DB = 10f

/**
 * The errors that mean a recognizer can't serve, so the next one is tried:
 * the language, the connection or the service. Android before 12 never
 * reports the newer ones.
 */
@SuppressLint("InlinedApi")
internal val CANT_SERVE = setOf(
    SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
    SpeechRecognizer.ERROR_NETWORK,
    SpeechRecognizer.ERROR_SERVER,
    SpeechRecognizer.ERROR_CLIENT,
    SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
)

/** What a [SpeechRecognizer] error code means for the person. */
@SuppressLint("InlinedApi")
internal fun speechError(code: Int): SpeechError = when (code) {
    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> SpeechError.NOTHING_HEARD
    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> SpeechError.NO_PERMISSION
    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> SpeechError.NO_CONNECTION
    SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> SpeechError.BUSY
    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> SpeechError.LANGUAGE
    SpeechRecognizer.ERROR_AUDIO -> SpeechError.MICROPHONE
    else -> SpeechError.OTHER
}

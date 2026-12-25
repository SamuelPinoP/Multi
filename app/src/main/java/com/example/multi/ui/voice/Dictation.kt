package com.example.multi.ui.voice

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.example.multi.data.SpeechError
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/** What the microphone button and the listening panel show. */
sealed interface DictationState {
    /** Not listening. */
    data object Idle : DictationState

    /**
     * Listening: [ready] once the microphone is on, with the [words] recognized
     * so far. The first [settled] characters of them are sure; the rest may still change.
     */
    data class Listening(val words: String = "", val ready: Boolean = false, val settled: Int = 0) : DictationState

    /** What was said, for the editor to put in at the cursor. */
    data class Result(val text: String) : DictationState

    /** Listening ended without text: what to tell the person. */
    data class Error(val message: String) : DictationState
}

/**
 * Speech to text for an editor: [DictationViewModel] in the app, so editors
 * and their tests can do without a ViewModel.
 */
interface Dictation {
    val state: StateFlow<DictationState>

    /** The microphone button: starts listening, or stops and keeps what was heard. */
    fun toggle()

    /** The editor put [DictationState.Result]'s text in. */
    fun consumeResult()

    /** [DictationState.Error]'s message was shown long enough. */
    fun dismissError()

    /** Stops listening and drops what was heard, as when the editor closes. */
    fun cancel()
}

/** What to tell the person when listening ended with [error]. */
fun dictationMessage(error: SpeechError): String = when (error) {
    SpeechError.NOTHING_HEARD -> "Didn't catch that. Tap the microphone and try again."
    SpeechError.NO_PERMISSION -> "AI Multi can't use the microphone. Allow it in Settings."
    SpeechError.NO_CONNECTION -> "Speech to text needs a connection on this phone. Try again online."
    SpeechError.BUSY -> "Another app is using speech to text. Try again in a moment."
    SpeechError.LANGUAGE -> "Speech to text isn't available in your phone's language."
    SpeechError.MICROPHONE -> "The microphone didn't work. Try again."
    SpeechError.OTHER -> "Speech to text stopped. Try again."
}

/** Text with dictated words put in, and where the cursor goes: right after them. */
data class Dictated(val text: String, val cursor: Int)

/**
 * [text] with [spoken] put in at the cursor, in place of the text selected
 * from [start] to [end]. A space keeps the words apart from the text on either
 * side, and the first letter is a capital where a sentence starts. Nothing
 * changes when [spoken] is blank.
 */
fun dictate(text: String, start: Int, end: Int, spoken: String, locale: Locale = Locale.getDefault()): Dictated {
    val from = minOf(start, end).coerceIn(0, text.length)
    val to = maxOf(start, end).coerceIn(from, text.length)
    val words = spoken.trim()
    if (words.isEmpty()) return Dictated(text, to)

    val before = text.substring(0, from)
    val after = text.substring(to)
    val lead = if (before.isNotEmpty() && !before.last().isWhitespace()) " " else ""
    val sentenceStart = before.trimEnd(' ', '\t').let { it.isEmpty() || it.last() in SENTENCE_ENDS }
    val inserted = if (sentenceStart) words.replaceFirstChar { it.titlecase(locale) } else words
    val trail = if (after.isNotEmpty() && !after.first().isWhitespace() && after.first() !in CLOSING_MARKS) " " else ""
    return Dictated(before + lead + inserted + trail + after, before.length + lead.length + inserted.length)
}

/** [dictate] for a text field: [spoken] goes in at its cursor, and the cursor follows it. */
fun TextFieldValue.withDictation(spoken: String): TextFieldValue {
    val dictated = dictate(text, selection.start, selection.end, spoken)
    return TextFieldValue(dictated.text, TextRange(dictated.cursor))
}

/**
 * How many characters of [words] the recognizer is sure of: the whole words at
 * the start that it had already [before]. It still changes the latest ones.
 */
fun settled(before: String, words: String): Int {
    val same = words.commonPrefixWith(before).length
    return if (same == words.length || words[same].isWhitespace()) same else words.lastIndexOf(' ', same) + 1
}

/** [words] that may still change, as they show while the person speaks: "…" comes in place of the period some recognizers put after each guess (#905). */
fun stillChanging(words: String): String = words.trimEnd('.', '…') + "…"

/**
 * The end of [words], so the listening panel shows the latest ones: at most
 * [max] characters, from the start of a word, after "…".
 */
fun latestWords(words: String, max: Int = 120): String {
    if (words.length <= max) return words
    val tail = words.takeLast(max)
    val fromWord = tail.indexOf(' ').let { if (it in 0 until tail.lastIndex) tail.substring(it + 1) else tail }
    return "…$fromWord"
}

/** What a tap on the microphone button does while it isn't listening. */
enum class MicrophoneStep {
    /** The microphone is allowed: listen. */
    LISTEN,

    /** Say why Multi wants the microphone, then let Android ask. */
    REASON,

    /** Android won't ask again: say how to allow the microphone in Settings. */
    SETTINGS,
}

/**
 * What a tap does: listen when the microphone is [granted]; otherwise say why
 * and ask, unless Multi [asked] before and Android no longer [canAsk]s, as
 * after "Don't allow" twice, when only Settings can allow it.
 */
fun microphoneStep(granted: Boolean, canAsk: Boolean, asked: Boolean): MicrophoneStep = when {
    granted -> MicrophoneStep.LISTEN
    asked && !canAsk -> MicrophoneStep.SETTINGS
    else -> MicrophoneStep.REASON
}

/**
 * What follows Android's answer: listen once the microphone is [granted]. When
 * it's denied and Android no longer [canAsk]s, say how to allow it in
 * Settings; otherwise nothing, and the next tap says why again.
 */
fun microphoneAnswerStep(granted: Boolean, canAsk: Boolean): MicrophoneStep? = when {
    granted -> MicrophoneStep.LISTEN
    !canAsk -> MicrophoneStep.SETTINGS
    else -> null
}

/** Where a sentence ends, so the next words start with a capital. */
private const val SENTENCE_ENDS = ".!?\n"

/** What follows words without a space. */
private const val CLOSING_MARKS = ".,;:!?)]}…"

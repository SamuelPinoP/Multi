package com.example.multi.data

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Reads the sound in the [recording], whatever device made it: this app's AAC, or a browser's Opus. [take] gets it piece by
 * piece, as speech recognizers take it: 16-bit mono PCM at [SAMPLE_RATE]. Blocks between the pieces, so it runs on an IO thread.
 *
 * @throws IOException when it isn't sound that this phone can read.
 */
internal suspend fun readSound(recording: File, take: suspend (ByteArray) -> Unit) {
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(recording.path)
        val track = (0 until extractor.trackCount).find { extractor.getTrackFormat(it).isSound() } ?: throw IOException("There's no sound in it")
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        val codec = MediaCodec.createDecoderByType(checkNotNull(format.getString(MediaFormat.KEY_MIME)))
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            codec.decode(extractor, take)
        } finally {
            codec.release()
        }
    } catch (e: IllegalStateException) {
        // Android's decoders say that they can't go on with this one and with the next.
        throw IOException(e)
    } catch (e: IllegalArgumentException) {
        throw IOException(e)
    } finally {
        extractor.release()
    }
}

private fun MediaFormat.isSound() = getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true

/** Has this decoder decode all that the [extractor] reads. */
private suspend fun MediaCodec.decode(extractor: MediaExtractor, take: suspend (ByteArray) -> Unit) {
    val info = MediaCodec.BufferInfo()
    var sound: SpeechSound? = null
    var isRead = false
    var lastPieceAt = SystemClock.elapsedRealtime()
    while (true) {
        currentCoroutineContext().ensureActive()
        if (!isRead) isRead = feedFrom(extractor)
        val index = dequeueOutputBuffer(info, WAIT_US)
        if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) sound = null
        if (index < 0) {
            if (SystemClock.elapsedRealtime() - lastPieceAt > STUCK_MS) throw IOException("Nothing comes out of the decoder")
            continue
        }
        val converter = sound ?: speechSound(outputFormat).also { sound = it }
        val output = checkNotNull(getOutputBuffer(index))
        output.position(info.offset)
        output.limit(info.offset + info.size)
        val piece = converter.convert(output)
        releaseOutputBuffer(index, false)
        if (piece.isNotEmpty()) take(piece)
        // Whoever takes it can take their time.
        lastPieceAt = SystemClock.elapsedRealtime()
        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
    }
}

/** Gives this decoder the next piece of the file, if it has room for it. @return whether that was the end. */
private fun MediaCodec.feedFrom(extractor: MediaExtractor): Boolean {
    val index = dequeueInputBuffer(WAIT_US)
    if (index < 0) return false
    val size = extractor.readSampleData(checkNotNull(getInputBuffer(index)), 0)
    if (size < 0) {
        queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        return true
    }
    queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
    extractor.advance()
    return false
}

private fun speechSound(format: MediaFormat): SpeechSound {
    val encoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) format.getInteger(MediaFormat.KEY_PCM_ENCODING) else null
    return SpeechSound(
        rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE),
        channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT),
        isFloat = encoding == AudioFormat.ENCODING_PCM_FLOAT,
    )
}

/** How long to wait for a decoder to have something ready, or room for more, before the other one has its turn. */
private const val WAIT_US = 10_000L

/** A decoder from which nothing comes for this long has no more to give. */
private const val STUCK_MS = 10_000L

/**
 * Makes PCM of [rate] samples a second in some [channels], 16-bit or [float][isFloat], into what speech recognizers take:
 * 16-bit mono at [SAMPLE_RATE]. Each sample is the mean of what it stands for, so nothing above the new rate's reach comes
 * back as noise. A piece goes on where the one before it ended.
 */
internal class SpeechSound(rate: Int, private val channels: Int, private val isFloat: Boolean = false) {

    /** How many samples of the old sound go into one of the new. */
    private val step = rate.toDouble() / SAMPLE_RATE

    /** The new sample that isn't whole yet: what's in it so far, and how much of the old sound that was. */
    private var sum = 0.0
    private var filled = 0.0

    fun convert(sound: ByteBuffer): ByteArray {
        sound.order(ByteOrder.nativeOrder())
        val converted = ByteArrayOutputStream()
        val frame = channels * if (isFloat) Float.SIZE_BYTES else Short.SIZE_BYTES
        while (sound.remaining() >= frame) {
            var sample = 0.0
            repeat(channels) { sample += if (isFloat) sound.float.toDouble() * Short.MAX_VALUE else sound.short.toDouble() }
            add(sample / channels, converted)
        }
        return converted.toByteArray()
    }

    private fun add(sample: Double, to: ByteArrayOutputStream) {
        var left = 1.0
        while (left > ROUNDING) {
            val part = minOf(left, step - filled)
            sum += sample * part
            filled += part
            left -= part
            if (step - filled > ROUNDING) continue
            val value = Math.round(sum / filled).coerceIn(Short.MIN_VALUE.toLong(), Short.MAX_VALUE.toLong()).toInt()
            to.write(value)
            to.write(value shr 8)
            sum = 0.0
            filled = 0.0
        }
    }

    private companion object {
        /** Less than this is what's left of adding up fractions. */
        const val ROUNDING = 1e-6
    }
}

package com.example.multi.data

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.multi.BuildConfig
import com.example.multi.InsteadOfThePc
import com.example.multi.data.attachments.AttachmentServer
import com.example.multi.data.attachments.RecordingWords
import com.example.multi.testutil.FakeMailbox
import com.example.multi.testutil.FakeSyncServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.ProxySelector
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/**
 * What Android itself does for the recordings of voice notes (#907): its decoders read the ones that this app and the
 * browsers make, for the phone to write their words, and its connections ask AI Multi to change what it says of them.
 */
@RunWith(AndroidJUnit4::class)
class RecordingsOnAndroidTest {

    private val folder = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "recordings-on-android")
    private val proxies = ProxySelector.getDefault()

    @Before
    fun setUp() {
        folder.deleteRecursively()
        folder.mkdirs()
    }

    @After
    fun tearDown() {
        ProxySelector.setDefault(proxies)
        folder.deleteRecursively()
    }

    /** A tone of 440 Hz that is [seconds] long, in 16-bit samples, [rate] of them a second. */
    private fun tone(rate: Int, seconds: Int): ByteArray {
        val buffer = ByteBuffer.allocate(rate * seconds * 2).order(ByteOrder.LITTLE_ENDIAN)
        repeat(rate * seconds) { buffer.putShort((sin(2 * PI * 440 * it / rate) * 12_000).toInt().toShort()) }
        return buffer.array()
    }

    /** What the speech recognizer would get of the [recording]. */
    private fun read(recording: File): ShortArray = runBlocking {
        val sound = ByteArrayOutputStream()
        readSound(recording) { sound.write(it) }
        ByteBuffer.wrap(sound.toByteArray()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().let { samples -> ShortArray(samples.remaining()) { samples.get() } }
    }

    /** Checks that [samples], 16,000 a second, are the tone, about [seconds] long. */
    private fun assertTone(samples: ShortArray, seconds: Int) {
        assertEquals("How long it is", seconds.toDouble(), samples.size / 16_000.0, 0.15)
        val middle = samples.drop(16_000).take(16_000)
        val waves = middle.zipWithNext().count { (one, next) -> one < 0 && next >= 0 }
        assertEquals("How high it is", 440.0, waves.toDouble(), 5.0)
        assertTrue("How loud it is", middle.max() in 9_000..15_000)
    }

    @Test
    fun aRecordingOfThisApp_isReadAsItWasHeard() {
        val recording = File(folder, "Voice note.m4a")
        AacFileEncoder(recording).use { encoder ->
            tone(SAMPLE_RATE, seconds = 3).let { encoder.write(it, it.size) }
            encoder.finish()
        }
        assertTone(read(recording), seconds = 3)
    }

    /** Chrome, Edge and Firefox record Opus in WebM, 48,000 samples a second. */
    @Test
    fun aRecordingOfABrowser_isReadAsItWasHeard() {
        val recording = File(folder, "Voice note.webm")
        encodeOpus(tone(48_000, seconds = 3), recording)
        assertTone(read(recording), seconds = 3)
    }

    @Test
    fun aFileThatIsntSound_saysSo() {
        val file = File(folder, "Voice note.webm").apply { writeText("It isn't sound") }
        assertThrows(IOException::class.java) { read(file) }
    }

    private fun encodeOpus(pcm: ByteArray, to: File) {
        val muxer = MediaMuxer(to.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM)
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
        codec.configure(
            MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, 48_000, 1).apply { setInteger(MediaFormat.KEY_BIT_RATE, 32_000) },
            null, null, MediaCodec.CONFIGURE_FLAG_ENCODE,
        )
        codec.start()
        val info = MediaCodec.BufferInfo()
        var track = -1
        var given = 0
        var isOver = false
        while (!isOver) {
            val input = if (given <= pcm.size) codec.dequeueInputBuffer(WAIT_US) else -1
            if (input >= 0) {
                val buffer = checkNotNull(codec.getInputBuffer(input))
                val size = minOf(buffer.remaining(), pcm.size - given)
                buffer.put(pcm, given, size)
                codec.queueInputBuffer(input, 0, size, given * 1_000_000L / 96_000, if (size == 0) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                given += if (size == 0) 1 else size
            }
            val output = codec.dequeueOutputBuffer(info, WAIT_US)
            if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                track = muxer.addTrack(codec.outputFormat)
                muxer.start()
            }
            if (output < 0) continue
            val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
            if (info.size > 0 && !isConfig) muxer.writeSampleData(track, checkNotNull(codec.getOutputBuffer(output)), info)
            isOver = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
            codec.releaseOutputBuffer(output, false)
        }
        codec.release()
        muxer.stop()
        muxer.release()
    }

    /** Java's own connections don't, so the unit tests can't show it. */
    @Test
    fun androidsConnections_takeThePatch_thatSaysWhatBecameOfTheWords() {
        FakeSyncServer().use { server ->
            server.knows = server.knows + setOf(FakeSyncServer.ATTACHMENTS, FakeSyncServer.RECORDINGS)
            ProxySelector.setDefault(InsteadOfThePc(server))
            val recording = newUuid()
            server.put("note", "n1", "title" to "Voice note")
            server.record("n1", recording, "Voice note.webm", ByteArray(9), FakeMailbox.Recording(24, "2026-12-28T15:15:00.000Z"))

            runBlocking { AttachmentServer(BuildConfig.AI_MULTI_URL).sayWords(server.token, recording, RecordingWords.WRITTEN) }

            val request = server.requests.single()
            assertEquals("PATCH", request.method)
            assertTrue("x-http-method-override" !in request.headers)
            assertEquals("WRITTEN", server.mailbox.files.getValue(recording).recording!!.words)
        }
    }

    private companion object {
        const val WAIT_US = 10_000L
    }
}

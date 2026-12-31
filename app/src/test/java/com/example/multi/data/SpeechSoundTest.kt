package com.example.multi.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** What a recording's sound becomes for a speech recognizer (#907): one channel of 16-bit samples, 16,000 a second. */
class SpeechSoundTest {

    private fun sound(vararg samples: Int): ByteBuffer = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.nativeOrder())
        .also { buffer -> samples.forEach { buffer.putShort(it.toShort()) } }.apply { flip() }

    private fun sound(vararg samples: Float): ByteBuffer = ByteBuffer.allocate(samples.size * 4).order(ByteOrder.nativeOrder())
        .also { buffer -> samples.forEach(buffer::putFloat) }.apply { flip() }

    private fun ByteArray.samples(): List<Int> =
        ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().let { shorts -> List(shorts.remaining()) { shorts.get().toInt() } }

    /** A tone of 440 Hz that is a second long. */
    private fun tone(rate: Int) = IntArray(rate) { (sin(2 * PI * 440 * it / rate) * 10_000).toInt() }

    @Test
    fun soundThatIsRightAlready_staysAsItIs() {
        assertEquals(listOf(5, -9, 32_767, -32_768), SpeechSound(16_000, channels = 1).convert(sound(5, -9, 32_767, -32_768)).samples())
    }

    @Test
    fun moreSamplesOrChannels_becomeTheMeanOfThem_andFewerStandForMoreThanOne() {
        assertEquals("A browser's 48,000 a second", listOf(6, -6), SpeechSound(48_000, channels = 1).convert(sound(3, 6, 9, -3, -6, -9)).samples())
        assertEquals(listOf(15, -6), SpeechSound(16_000, channels = 2).convert(sound(10, 20, -4, -8)).samples())
        assertEquals(listOf(5, 5, 9, 9), SpeechSound(8_000, channels = 1).convert(sound(5, 9)).samples())
    }

    @Test
    fun decimalSamples_becomeWholeOnes_andTooLoudOnesAsLoudAsCanBe() {
        val converted = SpeechSound(16_000, channels = 1, isFloat = true).convert(sound(0f, 0.5f, -0.5f, 2f, -2f)).samples()
        assertEquals(listOf(0, 16_384, -16_383, 32_767, -32_768), converted)
    }

    /** The phone's own recordings have 44,100 samples a second, or 48,000, which don't all come out even. */
    @Test
    fun aSecond_staysASecond_andATone_theSameTone() {
        val expected = tone(16_000)
        for (rate in listOf(11_025, 22_050, 44_100, 48_000)) {
            val converted = SpeechSound(rate, channels = 1).convert(sound(*tone(rate))).samples()
            assertTrue("$rate gives ${converted.size}", converted.size in 15_999..16_001)
            val furthest = converted.zip(expected.toList()).maxOf { (one, other) -> abs(one - other) }
            assertTrue("$rate is $furthest off", furthest < 1_600)
        }
    }

    @Test
    fun aPiece_goesOnWhereTheOneBeforeItEnded() {
        val all = tone(44_100)
        val atOnce = SpeechSound(44_100, channels = 1).convert(sound(*all))
        val inPieces = SpeechSound(44_100, channels = 1).run {
            all.toList().chunked(1_023).map { convert(sound(*it.toIntArray())) }.reduce(ByteArray::plus)
        }
        assertArrayEquals(atOnce, inPieces)
    }
}

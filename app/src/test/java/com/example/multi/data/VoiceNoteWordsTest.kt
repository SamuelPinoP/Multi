package com.example.multi.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** Where a voice note's words go in its note's text, and how loud a voice is (#905). */
class VoiceNoteWordsTest {

    @Test
    fun words_goAtTheEnd_asAParagraphOfTheirOwn() {
        assertEquals("Ask Leo", "".withParagraph("Ask Leo"))
        assertEquals("Ask Leo", " \n".withParagraph("Ask Leo"))
        assertEquals("Pack.\n\nAsk Leo", "Pack.\n".withParagraph("Ask Leo"))
        assertEquals("Pack.\n", "Pack.\n".withParagraph(" "))
    }

    @Test
    fun theLastWords_takeThePlaceOfTheOnesSavedFirst() {
        assertEquals("Ask Leo about it", "Ask Leo".withLastWords("Ask Leo", "Ask Leo about it"))
        assertEquals("Pack.\n\nAsk Leah.", "Pack.\n\nAsk Leo".withLastWords("Ask Leo", "Ask Leah."))
        assertEquals("The last ones, not what the person wrote", "Ask Leo.\n\nAsk Leo about it", "Ask Leo.\n\nAsk Leo".withLastWords("Ask Leo", "Ask Leo about it"))
        assertEquals("Pack.\n\nAsk Leo", "Pack.".withLastWords("", "Ask Leo"))
        assertEquals("Ask Leo", "".withLastWords("", "Ask Leo"))
    }

    @Test
    fun theLastWords_leaveWhatThePersonChangedMeanwhile() {
        assertEquals("Ask Leah\n\nabout it", "Ask Leah".withLastWords("Ask Leo", "Ask Leo about it"))
        assertEquals("Ask Leah\n\nAsk Theo.", "Ask Leah".withLastWords("Ask Leo", "Ask Theo."))
        for (same in listOf("Ask Leo", " ")) assertEquals("Ask Leah", "Ask Leah".withLastWords("Ask Leo", same))
    }

    /** A tone as loud as [amplitude], of a phone's 16-bit samples. */
    private fun tone(amplitude: Double, samples: Int = 1_024) = ByteArray(samples * 2).also { pcm ->
        for (i in 0 until samples) {
            val value = (sin(2 * PI * 440 * i / 16_000) * amplitude).toInt()
            pcm[2 * i] = value.toByte()
            pcm[2 * i + 1] = (value shr 8).toByte()
        }
    }

    @Test
    fun theLevel_goesFromSilenceToALoudVoice() {
        assertEquals(0f, soundLevel(ByteArray(2_048), 2_048))
        assertEquals(0f, soundLevel(ByteArray(0), 0))
        val levels = listOf(60.0, 300.0, 1_500.0, 6_000.0, 30_000.0).map { soundLevel(tone(it), 2_048) }
        assertEquals("$levels", levels.sorted(), levels)
        assertTrue("$levels", levels.first() < 0.05f && levels[2] in 0.4f..0.7f && levels.last() == 1f)
    }

    @Test
    fun theLevel_isThatOfTheBytesRead() {
        val pcm = tone(6_000.0) + ByteArray(2_048)
        assertEquals(soundLevel(tone(6_000.0), 2_048), soundLevel(pcm, 2_048))
    }

    @Test
    fun words_areJoinedByOneSpace() {
        assertEquals("a b", joinWords(" a ", " b "))
        assertEquals("a", joinWords("a", " "))
        assertEquals("", joinWords("", ""))
    }
}

package com.example.multi.data

import com.example.multi.Note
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

    @Test
    fun fromTheSecondRecordingOn_theWordsHaveItsNameOverThem() {
        val second = "Recording 2, 3:15 PM"
        assertEquals("My list\n\n$second\nWe take the train.", "My list".withParagraph("We take the train.", second))
        assertEquals("$second\nWe take the train.", "".withParagraph("We take the train.", second))
        assertEquals("Without words it stays as it is", "My list ", "My list ".withParagraph("", second))
        assertEquals("There were none yet", "My list\n\n$second\nWe take the train.", "My list".withLastWords("", "We take the train.", second))
        assertEquals(
            "The ones that were there have it already",
            "My list\n\n$second\nWe take the train.", "My list\n\n$second\nWe take".withLastWords("We take", "We take the train.", second),
        )
    }

    /** The words of a recording come in, from this phone or another device, while the person has the note open (#907). */
    @Test
    fun wordsThatComeInWhileThePersonWrites_goAfterWhatTheyWrote() {
        /** The note's text once the person's, which was [opened], is saved over the one that [came], and the text that's lost. */
        fun saved(typed: String, opened: String, came: String) =
            Note(content = typed).rebased(from = Note(content = opened), onto = Note(content = came)).run { note.content to lostText }

        assertEquals("Pack the bags.\n\nAsk Leo." to null, saved("Pack the bags.", opened = "Pack.", came = "Pack.\n\nAsk Leo."))
        assertEquals(
            "Pack.\nCall Ana\n\nRecording 2, 3:15 PM\nAsk Leo." to null,
            saved("Pack.\nCall Ana", opened = "Pack.\n", came = "Pack.\n\nRecording 2, 3:15 PM\nAsk Leo."),
        )
        assertEquals("The first ones of an empty note", "Call Ana\n\nAsk Leo." to null, saved("Call Ana", opened = "", came = "Ask Leo."))
        // Anything else that changed is a text of its own, which the person gets as a copy.
        assertEquals("Pack the bags." to "Pack it.\n\nAsk Leo.", saved("Pack the bags.", opened = "Pack.", came = "Pack it.\n\nAsk Leo."))
        assertEquals("Pack the bags." to "Pack. Ask Leo.", saved("Pack the bags.", opened = "Pack.", came = "Pack. Ask Leo."))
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

package com.example.multi.ui.voice

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** Where spoken words go in the text, what the panel shows of them, and how the microphone is asked for. */
class DictationTest {

    private fun dictate(text: String, cursor: Int, spoken: String) = dictate(text, cursor, cursor, spoken, Locale.US)

    @Test
    fun anEmptyField_getsTheWords_withACapital() {
        assertEquals(Dictated("Buy milk", 8), dictate("", 0, "buy milk"))
    }

    @Test
    fun wordsAfterAWord_getASpaceBefore() {
        assertEquals(Dictated("Buy milk", 8), dictate("Buy", 3, "milk"))
        assertEquals(Dictated("Buy milk", 8), dictate("Buy ", 4, "milk"))
    }

    @Test
    fun wordsBetweenWords_keepThemApart_andTheCursorFollowsTheWords() {
        assertEquals(Dictated("Buy milk and bread", 12), dictate("Buy bread", 3, "milk and"))
        assertEquals(Dictated("Buy bread", 3), dictate("bread", 0, "buy"))
    }

    @Test
    fun wordsBeforePunctuation_getNoSpaceAfter() {
        assertEquals(Dictated("I need milk and bread.", 21), dictate("I need milk.", 11, "and bread"))
    }

    @Test
    fun wordsReplaceTheSelectedText_whicheverWayItWasSelected() {
        assertEquals(Dictated("Buy milk today", 8), dictate("Buy bread today", 4, 9, "milk", Locale.US))
        assertEquals(Dictated("Buy milk today", 8), dictate("Buy bread today", 9, 4, "milk", Locale.US))
    }

    @Test
    fun aNewSentence_startsWithACapital() {
        assertEquals(Dictated("Done. Call mom", 14), dictate("Done.", 5, "call mom"))
        assertEquals(Dictated("Done\nCall mom", 13), dictate("Done\n", 5, "call mom"))
        assertEquals(Dictated("Really? Yes", 11), dictate("Really? ", 8, "yes"))
    }

    @Test
    fun midSentence_theWordsKeepTheRecognizersCase() {
        assertEquals(Dictated("buy milk", 8), dictate("buy", 3, "milk"))
        assertEquals(Dictated("Ask Lisa", 8), dictate("Ask", 3, "Lisa"))
    }

    @Test
    fun theWordsAreTrimmed_andBlankWordsChangeNothing() {
        assertEquals(Dictated("Buy milk", 8), dictate("Buy", 3, "  milk \n"))
        assertEquals(Dictated("Buy", 1), dictate("Buy", 1, "   "))
    }

    @Test
    fun aCursorPastTheEnd_putsTheWordsAtTheEnd() {
        assertEquals(Dictated("Buy milk", 8), dictate("Buy", 99, "milk"))
    }

    @Test
    fun aTextField_getsTheWordsAtItsCursor_whichFollowsThem() {
        val field = TextFieldValue("Call before noon", TextRange(4))

        assertEquals(TextFieldValue("Call the bank before noon", TextRange(13)), field.withDictation("the bank"))
    }

    /** Android's own recognizer ends each guess with a period, and "the river.…" looked like a mistake. */
    @Test
    fun wordsThatMayStillChange_endInThreeDots_notFour() {
        assertEquals("near the…", stillChanging("near the"))
        assertEquals("near the river…", stillChanging("near the river."))
        assertEquals("near the river?…", stillChanging("near the river?"))
    }

    @Test
    fun settledWords_areTheWholeOnesThatCameTwice() {
        assertEquals("Nothing came before", 0, settled("", "what's"))
        assertEquals("what's".length, settled("what's", "what's on"))
        assertEquals("The last word grew", "what's on my ".length, settled("what's on my cal", "what's on my calendar this"))
        assertEquals("A word changed", "what's ".length, settled("what's on my", "what's in my"))
        assertEquals("The first one did", 0, settled("watts on", "what's on"))
        assertEquals("All of it came again", "what's on".length, settled("what's on", "what's on"))
    }

    @Test
    fun thePanel_showsShortWordsWhole_andTheLatestOfLongOnes() {
        assertEquals("buy milk", latestWords("buy milk"))

        val long = (1..60).joinToString(" ") { "word$it" }
        val shown = latestWords(long, max = 40)

        assertTrue(shown, shown.startsWith("…word"))
        assertTrue(shown, shown.endsWith("word60"))
        assertTrue(shown, shown.length <= 41)
        assertTrue(shown, long.endsWith(shown.removePrefix("…")))
    }

    @Test
    fun aTap_listensOnceTheMicrophoneIsAllowed() {
        assertEquals(MicrophoneStep.LISTEN, microphoneStep(granted = true, canAsk = false, asked = false))
        assertEquals(MicrophoneStep.LISTEN, microphoneStep(granted = true, canAsk = false, asked = true))
    }

    @Test
    fun aTap_saysWhyBeforeAndroidAsks_theFirstTimeAndAfterANo() {
        assertEquals(MicrophoneStep.REASON, microphoneStep(granted = false, canAsk = false, asked = false))
        assertEquals(MicrophoneStep.REASON, microphoneStep(granted = false, canAsk = true, asked = true))
    }

    @Test
    fun aTap_pointsToSettings_onceAndroidWontAsk() {
        assertEquals(MicrophoneStep.SETTINGS, microphoneStep(granted = false, canAsk = false, asked = true))
    }

    @Test
    fun androidsAnswer_listensOnYes_andPointsToSettingsOnlyWhenItWontAskAgain() {
        assertEquals(MicrophoneStep.LISTEN, microphoneAnswerStep(granted = true, canAsk = false))
        assertNull(microphoneAnswerStep(granted = false, canAsk = true))
        assertEquals(MicrophoneStep.SETTINGS, microphoneAnswerStep(granted = false, canAsk = false))
    }
}

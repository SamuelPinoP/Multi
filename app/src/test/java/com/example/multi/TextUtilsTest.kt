package com.example.multi

import com.example.multi.util.capitalizeSentences
import org.junit.Assert.assertEquals
import org.junit.Test

class TextUtilsTest {

    private fun assertStays(text: String) = assertEquals(text, text.capitalizeSentences())

    @Test
    fun capitalizesFirstLetter() {
        assertEquals("Hello world", "hello world".capitalizeSentences())
    }

    @Test
    fun capitalizesAfterSentenceEndingPunctuation() {
        assertEquals(
            "One thing. Two things! Three things? Four.",
            "one thing. two things! three things? four.".capitalizeSentences(),
        )
    }

    @Test
    fun capitalizesAfterNewline() {
        assertEquals("First line\nSecond line", "first line\nsecond line".capitalizeSentences())
    }

    @Test
    fun aSentenceThatStartsWithANumber_keepsItsSmallLetters() {
        for (text in listOf("3 apples. NASA rocks.", "5 km run", "1st place", "½ cup of flour", "$5 for bread\n10:30 dentist")) assertStays(text)
        assertEquals("A list's numbers have a space after them", "1. Milk\n2. Eggs", "1. milk\n2. eggs".capitalizeSentences())
    }

    /** What the app made of the first three before #1004: "https://docs.Python.Org/3/library/os.Path.Html", "3.5 Km" and "notes.Txt". */
    @Test
    fun aDotWithoutASpaceAfterIt_endsNoSentence() {
        assertEquals(
            "See https://docs.python.org/3/library/os.path.html",
            "see https://docs.python.org/3/library/os.path.html".capitalizeSentences(),
        )
        assertEquals("It's 3.5 km", "it's 3.5 km".capitalizeSentences())
        assertEquals("The file is called notes.txt", "the file is called notes.txt".capitalizeSentences())
        assertEquals("Open https://example.com/a!b?c=d;e. Then call", "open https://example.com/a!b?c=d;e. then call".capitalizeSentences())
    }

    @Test
    fun aLinkAnEmailAddressOrAFileName_staysAsItIs_whereASentenceStarts() {
        for (address in listOf("https://docs.python.org/3", "multi://open/notes", "www.example.com", "example.com/a", "ana@example.com", "notes.txt")) {
            assertStays(address)
            assertStays("($address) is it")
            assertEquals("Look:\n$address. Is it?\nYes! $address", "look:\n$address. is it?\nyes! $address".capitalizeSentences())
        }
        assertEquals("These aren't any", "E.g. P.s. Etc. Ana's", "e.g. p.s. etc. ana's".capitalizeSentences())
    }

    /** The ones that AI Multi tests its own rule with, for what is said to a voice note on the web: `asText` in `voice-notes/core.test.ts`. */
    @Test
    fun theWebsExamples_comeOutTheSame() {
        assertEquals("We take the train. Then lunch! Where? Ask ana", "we take the train. then lunch! where? ask ana".capitalizeSentences())
        assertEquals(
            "¿Dónde está la casa? \"Élégant\" said ana",
            "¿dónde está la casa? \"élégant\" said ana".capitalizeSentences(),
        )
        assertEquals("It's 3.5 km to example.com; Really", "it's 3.5 km to example.com; really".capitalizeSentences())
        assertEquals("First line\nSecond line", "first line\nsecond line".capitalizeSentences())
    }

    @Test
    fun emptyStringStaysEmpty() {
        assertEquals("", "".capitalizeSentences())
    }
}

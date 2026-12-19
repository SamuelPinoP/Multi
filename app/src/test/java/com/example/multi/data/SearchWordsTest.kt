package com.example.multi.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading the words typed in Search (#765), and finding them in a text. What the database finds is in [RoomSearchTest]. */
class SearchWordsTest {

    private fun words(typed: String) = SearchWords.of(typed).words

    @Test
    fun theWords_areWhatIsBetweenSpaces() {
        assertEquals(listOf("pay", "the", "bill"), words("  pay the\n\tbill "))
        // A no-break space and a wide one, as pasted text can have.
        assertEquals(listOf("pay", "the", "bill"), words("pay\u00A0the\u3000bill"))
        assertEquals(listOf("dentist,", "9:30"), words("dentist, 9:30"))
    }

    @Test
    fun aWordTypedTwice_isLookedForOnce() {
        assertEquals(listOf("Pay", "bill"), words("Pay bill pay BILL"))
    }

    @Test
    fun onlySpaces_areNoWords() {
        assertTrue(SearchWords.of("").isEmpty)
        assertTrue(SearchWords.of(" \n ").isEmpty)
        assertFalse(SearchWords.of(" a ").isEmpty)
    }

    @Test
    fun everyWord_hasToBeInOneOfTheTexts_whateverItsCase() {
        val found = SearchWords.of("BILL electric")

        assertTrue(found.areIn("Pay the electricity bill"))
        assertTrue(found.areIn("The bill", "For the Electric company"))
        assertFalse(found.areIn("The bill", "For the gas company"))
        assertFalse(found.areIn(null, "The bill"))
        assertTrue(SearchWords.of("ÉCOLE").areIn("L'école est finie"))
    }

    @Test
    fun thePlacesOfTheWords_areAllFound() {
        assertEquals(listOf(0..3, 10..13, 5..8), SearchWords.of("milk eggs").placesIn("Milk eggs milk"))
        assertEquals(emptyList<IntRange>(), SearchWords.of("bread").placesIn("Milk eggs milk"))
        assertEquals("Two words can share letters", listOf(0..3, 0..2), SearchWords.of("milk mil").placesIn("Milk"))
    }
}

package com.example.multi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** AI Multi's rules for label and project names and colors, as Multi keeps them. */
class LabelsAndProjectsTest {

    @Test
    fun cleanLabelName_trimsAndCollapsesSpaces_andTakesUpTo40Characters() {
        assertEquals("Home office", cleanLabelName("  Home 	  office "))
        assertNull(cleanLabelName("   "))
        assertEquals("x".repeat(LABEL_NAME_MAX), cleanLabelName("x".repeat(LABEL_NAME_MAX)))
        assertNull(cleanLabelName("x".repeat(LABEL_NAME_MAX + 1)))
    }

    @Test
    fun labelNameKey_makesNamesThatDifferOnlyInCaseOrSpacesTheSame() {
        assertEquals(labelNameKey("Home office"), labelNameKey(" HOME   office "))
        assertNotEquals(labelNameKey("Home"), labelNameKey("Homes"))
    }

    @Test
    fun labelColor_of_findsThePaletteColor_ignoringCase() {
        assertEquals(LabelColor.TEAL, LabelColor.of("#0F9488"))
        assertNull(LabelColor.of("#123456"))
        assertNull(LabelColor.of(null))
    }

    @Test
    fun labelColor_next_takesTheFirstColorNotInUse_thenGoesRoundThePaletteAgain() {
        val all = LabelColor.entries.map { it.value }

        assertEquals(LabelColor.TEAL, LabelColor.next(emptyList()))
        assertEquals(LabelColor.VIOLET, LabelColor.next(listOf("#0F9488", null, "#2563eb")))
        assertEquals(LabelColor.TEAL, LabelColor.next(all))
        assertEquals(LabelColor.BLUE, LabelColor.next(all + LabelColor.TEAL.value))
    }

    @Test
    fun cleanProjectName_trims_andTakesUpTo120Characters() {
        assertEquals("Trip to Lisbon", cleanProjectName("  Trip to Lisbon "))
        assertNull(cleanProjectName(" "))
        assertEquals("x".repeat(PROJECT_NAME_MAX), cleanProjectName("x".repeat(PROJECT_NAME_MAX)))
        assertNull(cleanProjectName("x".repeat(PROJECT_NAME_MAX + 1)))
    }
}

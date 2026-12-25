package com.example.multi.ui.components

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A person's picture is the same as on the web (#895): what's expected here is what AI Multi's own code gives. */
class AccountPictureTest {

    @Test
    fun theInitial_isTheWebs() {
        mapOf(
            "Ana Ruiz" to "A",
            "maya" to "M",
            "@ana_t" to "A",
            "ana@example.com" to "A",
            "élodie" to "É",
            "ßeta" to "S",
            "42nd Street" to "4",
            "½ pint" to "½",
            "李小龙" to "李",
            "🦊" to "🦊",
            "🦊 Fox" to "F",
            "👩‍💻" to "👩",
            "- -" to "-",
            "ǆ" to "Ǆ",
        ).forEach { (name, initial) -> assertEquals(name, initial, initialOf(name)) }
        assertNull(initialOf(" "))
    }

    @Test
    fun theColor_isTheWebs_forTheSameAccount() {
        mapOf(
            "cmf3k2x9d0000l504h2b7q1ze" to 0xFF1D4ED8,
            "cm8zt4qk10001jr09v5w6y3hp" to 0xFF6D28D9,
            "clx0a1b2c0003mn08d4e5f6g7" to 0xFFBE185D,
            "7f9c24e8-3b12-4d5a-9e61-0c8d2b7a4f13" to 0xFF0A6F68,
            "ana" to 0xFF1D4ED8,
            "a" to 0xFF9C5300,
        ).forEach { (id, color) -> assertEquals(id, Color(color), pictureColor(id)) }
        assertEquals("Not known yet", Color(0xFF475569), pictureColor(null))
    }
}

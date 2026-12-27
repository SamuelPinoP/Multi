package com.example.multi.ui.components

import androidx.compose.ui.graphics.Color
import com.example.multi.LabelColor
import org.junit.Assert.assertEquals
import org.junit.Test

/** A project's color in the menu (#901): the one that it has on the web. */
class ProjectColorTest {

    @Test
    fun aProjectsOwnColor_isShownAsItIs() {
        LabelColor.entries.forEach { assertEquals(it.name, Color(0xFF000000 or it.value.drop(1).toLong(16)), projectColor("site", it.value)) }
        assertEquals("One the palette doesn't have", Color(0xFF123ABC), projectColor("site", "#123abc"))
    }

    /** The IDs and their colors come from AI Multi's own `projectColor`. */
    @Test
    fun aProjectWithoutAColor_hasTheOneThatTheWebGivesItsId() {
        val (teal, amber, red, slate) = listOf(0xFF0F9488, 0xFFD97706, 0xFFE11D48, 0xFF64748B).map(::Color)
        mapOf(
            "a" to amber,
            "site" to slate,
            "trip" to amber,
            "cm4x8q2zk0001abcd" to slate,
            "3f2b8c1e-7a55-4d0e-9c1b-2f6f0f9d8a11" to teal,
            "project-2" to red,
        ).forEach { (id, color) ->
            assertEquals(id, color, projectColor(id, null))
            assertEquals("$id with something that is no color", color, projectColor(id, "teal"))
        }
    }
}

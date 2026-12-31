package com.example.multi.ui.account

import com.example.multi.data.sync.LostWork
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the phone says before it logs out with work that AI Multi doesn't have (#909). */
class LogOutWordsTest {

    private val always = "Logging out takes your AI Multi work off this phone. It comes back when you log in again, " +
        "but what is only here is lost for good."

    @Test
    fun theTitle_countsWhatIsntOnAiMulti() {
        assertEquals("3 changes aren't on AI Multi yet", LostWork(changes = 3, reminders = 2).title())
        assertEquals("1 change isn't on AI Multi yet", LostWork(changes = 1).title())
        assertEquals("Some of your work is only on this phone", LostWork(reminders = 1).title())
    }

    @Test
    fun theText_namesWhatNeverGoesThere_andTheFilesThatNoOtherDeviceHas() {
        assertEquals(always, LostWork(changes = 3).explanation())
        assertEquals("$always\n\nOnly this phone has 1 reminder.", LostWork(reminders = 1).explanation())
        assertEquals(
            "$always\n\nOnly this phone has 3 reminders, “Voice note.m4a” and “plan.pdf”.",
            LostWork(changes = 1, reminders = 3, files = listOf("Voice note.m4a", "plan.pdf")).explanation(),
        )
        assertEquals(
            "$always\n\nOnly this phone has “a.jpg”, “b.pdf”, “c.zip” and 1 more file.",
            LostWork(files = listOf("a.jpg", "b.pdf", "c.zip", "d.png")).explanation(),
        )
        assertEquals(
            "$always\n\nOnly this phone has “a.jpg”.\n\nAI Multi can't say now whether another device has “b.pdf”, “c.zip”, “d.png” and 2 more files.",
            LostWork(files = listOf("a.jpg"), unsureFiles = listOf("b.pdf", "c.zip", "d.png", "e.txt", "f.txt")).explanation(),
        )
    }
}

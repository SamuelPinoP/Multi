package com.example.multi.ui.aibar

import com.example.multi.TaskPriority
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.tasks.TaskDraft
import com.example.multi.ui.voice.EventPrefill
import com.example.multi.ui.voice.VoiceTarget
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalTime

/** The editor that the AI bar's Edit opens (#759), filled in as for a spoken request. Robolectric, for the screens' routes. */
@RunWith(RobolectricTestRunner::class)
class AiBarEditorTest {

    @Test
    fun edit_opensItsEditor_filledIn() {
        val friday = LocalDate.of(2026, 12, 11)
        assertEquals(
            Screen.Tasks(newTask = TaskDraft(title = "Pay the rent", description = "To Ana", priority = TaskPriority.HIGH, dueDate = friday, dateNote = "Check")),
            AiBarItem(VoiceTarget.TASK, "Pay the rent", "To Ana", friday, null, TaskPriority.HIGH, "Check").editor(),
        )
        assertEquals(
            Screen.Calendar(newEvent = EventPrefill("Dentist", "Check-up", friday, LocalTime.of(17, 0), "Check", LocalTime.of(17, 0))),
            AiBarItem(VoiceTarget.EVENT, "Dentist", "Check-up", friday, LocalTime.of(17, 0), dateNote = "Check").editor(),
        )
        assertEquals(Screen.NewNote("Groceries", "Milk"), AiBarItem(VoiceTarget.NOTE, "Groceries", "Milk").editor())
    }
}

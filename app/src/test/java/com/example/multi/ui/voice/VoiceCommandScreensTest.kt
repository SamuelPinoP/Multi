package com.example.multi.ui.voice

import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.tasks.TaskDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalTime

/** Which editor a spoken request opens, and what it starts with there. */
@RunWith(RobolectricTestRunner::class)
class VoiceCommandScreensTest {

    private val saturday = LocalDate.of(2026, 12, 12)

    @Test
    fun anEvent_opensTheEventSheet_whichStartsAndRemindsAtTheTimeSaid() {
        val command = VoiceCommand(VoiceTarget.EVENT, "Camping trip", "Bring the tent", saturday, LocalTime.of(17, 30), "Check the date.")

        assertEquals(
            Screen.Calendar(
                newEvent = EventPrefill(
                    title = "Camping trip", description = "Bring the tent", date = saturday, reminder = LocalTime.of(17, 30),
                    dateNote = "Check the date.", startTime = LocalTime.of(17, 30),
                ),
            ),
            command.screen(),
        )
    }

    @Test
    fun anEventWithoutADayOrTime_opensTheSheetWithNeither() {
        assertEquals(Screen.Calendar(newEvent = EventPrefill("Dentist")), VoiceCommand(VoiceTarget.EVENT, "Dentist").screen())
    }

    @Test
    fun aTask_opensTheNewTaskSheet_withItsTitleAndDueDate() {
        val command = VoiceCommand(VoiceTarget.TASK, "Call the bank", date = saturday, dateNote = "Check the date.")

        assertEquals(
            Screen.Tasks(newTask = TaskDraft(title = "Call the bank", dueDate = saturday, dateNote = "Check the date.")),
            command.screen(),
        )
    }

    @Test
    fun aNote_opensANewNote_withItsHeaderAndText() {
        assertEquals(
            Screen.NewNote("Groceries", "Milk and bread"),
            VoiceCommand(VoiceTarget.NOTE, "Groceries", "Milk and bread").screen(),
        )
    }

    @Test
    fun aSentenceThatDoesNotSayWhatToMake_opensNothing() {
        assertNull(VoiceCommand(null, "What's the weather like").screen())
    }
}

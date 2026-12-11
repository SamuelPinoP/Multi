package com.example.multi.ui.voice

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.multi.EXTRA_AUTO_CREATE_EVENT
import com.example.multi.EXTRA_NOTE_CONTENT
import com.example.multi.EXTRA_NOTE_HEADER
import com.example.multi.EventsActivity
import com.example.multi.NoteEditorActivity
import com.example.multi.TasksActivity
import com.example.multi.ui.tasks.TaskDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalTime

/** Which editor a spoken request opens, and what it starts with there. */
@RunWith(RobolectricTestRunner::class)
class VoiceCommandIntentsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val saturday = LocalDate.of(2026, 12, 12)

    @Test
    fun anEvent_opensTheNewEventForm_withItsTitleDateAndTimeAsTheReminder() {
        val command = VoiceCommand(VoiceTarget.EVENT, "Camping trip", "Bring the tent", saturday, LocalTime.of(17, 30), "Check the date.")

        val intent = voiceCommandIntent(context, command)!!

        assertEquals(EventsActivity::class.java.name, intent.component?.className)
        assertTrue(intent.getBooleanExtra(EXTRA_AUTO_CREATE_EVENT, false))
        assertEquals(
            EventPrefill("Camping trip", "Bring the tent", saturday, LocalTime.of(17, 30), "Check the date."),
            intent.voiceEventPrefill(),
        )
    }

    @Test
    fun anEventWithoutADayOrTime_opensTheFormWithNeither() {
        val intent = voiceCommandIntent(context, VoiceCommand(VoiceTarget.EVENT, "Dentist"))!!

        assertEquals(EventPrefill("Dentist"), intent.voiceEventPrefill())
    }

    @Test
    fun aTask_opensTheNewTaskSheet_withItsTitleAndDueDate() {
        val command = VoiceCommand(VoiceTarget.TASK, "Call the bank", date = saturday, dateNote = "Check the date.")

        val intent = voiceCommandIntent(context, command)!!

        assertEquals(TasksActivity::class.java.name, intent.component?.className)
        assertEquals(TaskDraft(title = "Call the bank", dueDate = saturday, dateNote = "Check the date."), intent.voiceTaskDraft())
    }

    @Test
    fun aNote_opensANewNote_withItsHeaderAndText() {
        val intent = voiceCommandIntent(context, VoiceCommand(VoiceTarget.NOTE, "Groceries", "Milk and bread"))!!

        assertEquals(NoteEditorActivity::class.java.name, intent.component?.className)
        assertEquals("Groceries", intent.getStringExtra(EXTRA_NOTE_HEADER))
        assertEquals("Milk and bread", intent.getStringExtra(EXTRA_NOTE_CONTENT))
    }

    @Test
    fun aSentenceThatDoesNotSayWhatToMake_opensNothing() {
        assertNull(voiceCommandIntent(context, VoiceCommand(null, "What's the weather like")))
    }

    @Test
    fun onceOpened_theRequestIsTakenOut_soItDoesNotOpenAgain() {
        val intent = voiceCommandIntent(context, VoiceCommand(VoiceTarget.TASK, "Call the bank"))!!

        intent.removeVoiceExtras()

        assertNull(intent.voiceTaskDraft())
        assertNull(intent.voiceEventPrefill())
    }
}

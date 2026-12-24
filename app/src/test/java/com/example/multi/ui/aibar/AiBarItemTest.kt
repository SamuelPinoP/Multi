package com.example.multi.ui.aibar

import com.example.multi.TaskPriority
import com.example.multi.ui.voice.EnglishVoiceWords
import com.example.multi.ui.voice.SpanishVoiceWords
import com.example.multi.ui.voice.VoiceTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/** What Send makes of the AI bar's text (#759), what it keeps on the phone, and what it saves. */
class AiBarItemTest {

    private val today = LocalDate.of(2026, 12, 8) // A Tuesday.

    private fun sent(text: String) = AiBarItem.of(text, today, EnglishVoiceWords)

    @Test
    fun aSentenceThatDoesNotSayWhatToMake_isATask_withTheTextAsItsTitle() {
        assertEquals(AiBarItem(VoiceTarget.TASK, "Buy flowers for Lisa's birthday"), sent("buy flowers for Lisa's birthday"))
    }

    @Test
    fun aTask_takesTheDaySaid() {
        assertEquals(AiBarItem(VoiceTarget.TASK, "Pay the rent", date = today.plusDays(1)), sent("pay the rent tomorrow"))
    }

    @Test
    fun anEvent_takesItsDayAndTime() {
        assertEquals(
            AiBarItem(VoiceTarget.EVENT, "Dentist", date = LocalDate.of(2026, 12, 12), time = LocalTime.of(17, 0)),
            sent("Schedule dentist on December 12 at 5 pm"),
        )
    }

    @Test
    fun aNote_keepsWhatWasWrittenAsItsText() {
        assertEquals(
            AiBarItem(VoiceTarget.NOTE, "", "The wifi password is on the router"),
            sent("Create a note saying the wifi password is on the router"),
        )
    }

    @Test
    fun aDayThatIsAGuess_saysWhatToCheck() {
        val item = sent("call Ana on Friday the 12th")

        assertEquals(LocalDate.of(2026, 12, 12), item.date)
        assertEquals("You said Friday, but December 12 is a Saturday. Check the date.", item.dateNote)
    }

    @Test
    fun aSpanishPhone_understandsSpanish() {
        val item = AiBarItem.of("Crea un evento el sábado 12, viaje de campamento", today, SpanishVoiceWords)

        assertEquals(VoiceTarget.EVENT, item.target)
        assertEquals(LocalDate.of(2026, 12, 12), item.date)
    }

    @Test
    fun everyField_isKeptAndReadBackAsItWas() {
        val items = listOf(
            AiBarItem(
                VoiceTarget.TASK, "Pay the rent", "To Ana", LocalDate.of(2026, 12, 12), null, TaskPriority.HIGH,
                "You said Friday, but December 12 is a Saturday. Check the date.",
            ),
            AiBarItem(VoiceTarget.EVENT, "Dentist", "Check-up", LocalDate.of(2026, 12, 12), LocalTime.of(17, 30)),
            AiBarItem(VoiceTarget.NOTE, "Groceries", "Milk, eggs and bread"),
            AiBarItem(VoiceTarget.TASK, "Call Ana"),
        )

        items.forEach { assertEquals(it, AiBarItem.of(it.fields())) }
    }

    @Test
    fun whatCannotBeRead_isNoItem() {
        assertNull(AiBarItem.of(emptyMap()))
        assertNull(AiBarItem.of(mapOf("kind" to "POEM", "title" to "Roses")))
    }

    @Test
    fun aFieldThatCannotBeRead_isLeftEmpty() {
        val item = AiBarItem.of(mapOf("kind" to "EVENT", "title" to "Dentist", "date" to "the 12th", "time" to "noon", "priority" to "MOST"))

        assertEquals(AiBarItem(VoiceTarget.EVENT, "Dentist"), item)
    }

    @Test
    fun aTaskOrAnEvent_needsATitle_andANote_someText() {
        assertTrue(AiBarItem(VoiceTarget.TASK, "Call Ana").canSave)
        assertFalse(AiBarItem(VoiceTarget.TASK, " ", date = today).canSave)
        assertFalse(AiBarItem(VoiceTarget.EVENT, "").canSave)
        assertTrue(AiBarItem(VoiceTarget.NOTE, "", "The wifi password").canSave)
        assertFalse(AiBarItem(VoiceTarget.NOTE, "", " ").canSave)
    }

    @Test
    fun whatIsSaved_isWhatTheCardShows() {
        val friday = LocalDate.of(2026, 12, 11)

        val task = AiBarItem(VoiceTarget.TASK, " Pay the rent ", "To Ana", friday, null, TaskPriority.HIGH).task()
        assertEquals(listOf("Pay the rent", "To Ana", friday, TaskPriority.HIGH), listOf(task.title, task.description, task.dueDate, task.priority))

        val event = AiBarItem(VoiceTarget.EVENT, "Dentist", "Check-up", friday, LocalTime.of(17, 30)).event()
        assertEquals(listOf("Dentist", "Check-up", "2026-12-11", 17, 30), listOf(event.title, event.description, event.date, event.notificationHour, event.notificationMinute))
        assertTrue(event.notificationEnabled)
        assertEquals(LocalTime.of(17, 30), event.startTime)
        val allDay = AiBarItem(VoiceTarget.EVENT, "Dentist").event()
        assertEquals(false to null, allDay.notificationEnabled to allDay.startTime)

        val note = AiBarItem(VoiceTarget.NOTE, "Groceries", "Milk").note()
        assertEquals("Groceries" to "Milk", note.header to note.content)
    }
}

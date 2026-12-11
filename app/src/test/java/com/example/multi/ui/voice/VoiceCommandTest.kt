package com.example.multi.ui.voice

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.time.LocalDate
import java.time.LocalTime

/**
 * What [parseVoiceCommand] makes of spoken sentences, on a fixed day:
 * Tuesday, December 8, 2026, so Saturday is the 12th.
 */
@RunWith(Parameterized::class)
class VoiceCommandTest(
    private val said: String,
    private val asTarget: VoiceTarget?,
    private val expected: Expected,
) {

    /** What a sentence should give; [ambiguous] when the editor must say the date is a guess. */
    data class Expected(
        val target: VoiceTarget?,
        val title: String,
        val description: String = "",
        val date: LocalDate? = null,
        val time: LocalTime? = null,
        val ambiguous: Boolean = false,
    )

    @Test
    fun understandsTheSentence() {
        val command = parseVoiceCommand(said, TODAY, asTarget)
        val actual = Expected(
            command.target, command.title, command.description, command.date, command.time, command.dateNote != null,
        )
        assertEquals(said, expected, actual)
    }

    companion object {
        private val TODAY: LocalDate = LocalDate.of(2026, 12, 8)
        private val EVENT = VoiceTarget.EVENT
        private val TASK = VoiceTarget.TASK
        private val NOTE = VoiceTarget.NOTE

        private fun day(month: Int, day: Int, year: Int = 2026) = LocalDate.of(year, month, day)
        private fun at(hour: Int, minute: Int = 0) = LocalTime.of(hour, minute)

        private fun case(said: String, expected: Expected, asTarget: VoiceTarget? = null) = arrayOf(said, asTarget, expected)

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Array<Any?>> = listOf(
            // What to create, and a date said in many ways.
            case("Create an event on Saturday the 12th, camping trip", Expected(EVENT, "Camping trip", date = day(12, 12))),
            case("create an event on Saturday camping", Expected(EVENT, "Camping", date = day(12, 12))),
            case("Add a task to call the bank tomorrow", Expected(TASK, "Call the bank", date = day(12, 9))),
            case("New task buy milk today", Expected(TASK, "Buy milk", date = day(12, 8))),
            case("hey multi add a to-do water the plants on Sunday", Expected(TASK, "Water the plants", date = day(12, 13))),
            case("create a task finish the report by Friday", Expected(TASK, "Finish the report", date = day(12, 11))),
            case("create an event yoga on Monday", Expected(EVENT, "Yoga", date = day(12, 14))),
            case("create an event standup this Tuesday at 9 am", Expected(EVENT, "Standup", date = day(12, 8), time = at(9))),
            case("create an event trip next Tuesday", Expected(EVENT, "Trip", date = day(12, 15))),
            case("create an event bake sale the day after tomorrow", Expected(EVENT, "Bake sale", date = day(12, 10))),
            case("create an event lunch at noon on the 15th", Expected(EVENT, "Lunch", date = day(12, 15), time = at(12))),
            case("add an event party on the 12th of January", Expected(EVENT, "Party", date = day(1, 12, 2027))),
            case("create an event review on December 1", Expected(EVENT, "Review", date = day(12, 1, 2027))),
            case("Create an event December 12th 2027 wedding", Expected(EVENT, "Wedding", date = day(12, 12, 2027))),
            case("create an event dinner with Ana on 12/24 at 7:30", Expected(EVENT, "Dinner with Ana", date = day(12, 24), time = at(19, 30))),
            case("create a task called pay rent due on the 1st", Expected(TASK, "Pay rent", date = day(1, 1, 2027))),
            // Times.
            case("Schedule dentist on December 12 at 5 pm", Expected(EVENT, "Dentist", date = day(12, 12), time = at(17))),
            case("create an event team meeting tomorrow at 17:30", Expected(EVENT, "Team meeting", date = day(12, 9), time = at(17, 30))),
            case("create an event yoga on Thursday at 8", Expected(EVENT, "Yoga", date = day(12, 10), time = at(8))),
            case("create an event movie tonight at 8", Expected(EVENT, "Movie", date = day(12, 8), time = at(20))),
            case("create an event at 5 dentist", Expected(EVENT, "Dentist", time = at(17))),
            case("put dentist on my calendar Friday at 3", Expected(EVENT, "Dentist", date = day(12, 11), time = at(15))),
            case(
                "please create a new event called book club on Wed at 6:30 p.m. with description bring the novel",
                Expected(EVENT, "Book club", "Bring the novel", day(12, 9), at(18, 30)),
            ),
            // A task keeps the day alone, as on AI Multi.
            case("Draft slides fri 3pm", Expected(TASK, "Draft slides", date = day(12, 11)), asTarget = TASK),
            case("add buy milk to my tasks", Expected(TASK, "Buy milk")),
            // Notes keep what was said as their text.
            case("Create a note saying the wifi password is on the router", Expected(NOTE, "", "The wifi password is on the router")),
            case("take a note groceries saying milk eggs and bread", Expected(NOTE, "Groceries", "Milk eggs and bread")),
            case("create a note about the trip tomorrow", Expected(NOTE, "", "The trip tomorrow")),
            // A weekday that doesn't match the day of the month: the day of the month wins, and the editor says so.
            case("create an event on Friday the 12th camping trip", Expected(EVENT, "Camping trip", date = day(12, 12), ambiguous = true)),
            case("create an event concert on Friday December 12", Expected(EVENT, "Concert", date = day(12, 12), ambiguous = true)),
            case("create an event Saturday the 31st", Expected(EVENT, "", date = day(12, 31), ambiguous = true)),
            // Words that look like dates or times but aren't stay in the title.
            case("Rent a car for 3 days", Expected(TASK, "Rent a car for 3 days"), asTarget = TASK),
            case("create a task review the second draft", Expected(TASK, "Review the second draft")),
            case("create an event meeting with the March team", Expected(EVENT, "Meeting with the March team")),
            case("create an event party on February 30", Expected(EVENT, "Party on February 30")),
            case("create an event call at 25:00", Expected(EVENT, "Call at 25:00")),
            // Sentences it can't tell what to make of.
            case("I have a dentist appointment tomorrow", Expected(null, "I have a dentist appointment tomorrow")),
            case("what's the weather like", Expected(null, "What's the weather like")),
            case("", Expected(null, "")),
            // Once the person picks what to make, the same sentence is understood as that.
            case("dentist tomorrow at 5", Expected(EVENT, "Dentist", date = day(12, 9), time = at(17)), asTarget = EVENT),
        )
    }
}

/** The words the editor shows when the date it chose is a guess. */
class VoiceCommandDateNoteTest {

    @Test
    fun aWeekdayThatDoesNotMatch_saysWhichDayWasChosen() {
        val command = parseVoiceCommand("create an event on Friday the 12th camping trip", LocalDate.of(2026, 12, 8))

        assertEquals("You said Friday, but December 12 is a Saturday. Check the date.", command.dateNote)
    }

    @Test
    fun aDateThatMatches_hasNoNote() {
        val command = parseVoiceCommand("create an event on Saturday the 12th camping trip", LocalDate.of(2026, 12, 8))

        assertEquals(null, command.dateNote)
    }
}

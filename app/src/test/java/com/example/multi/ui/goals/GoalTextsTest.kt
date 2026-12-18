package com.example.multi.ui.goals

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

/** The words of Weekly Goals and Past weeks (#763), on screen and for TalkBack. Today is Monday, December 7, 2026. */
class GoalTextsTest {

    private val sunday = LocalDate.of(2026, 12, 6)
    private val today = LocalDate.of(2026, 12, 7)

    private fun dates(start: LocalDate, today: LocalDate = this.today) =
        weekDates(start, start.plusDays(6), today, Locale.US)

    @Test
    fun aWeek_saysItsMonthOnce_unlessItsInTwo() {
        assertEquals("Dec 6 – 12", dates(sunday))
        assertEquals("Nov 29 – Dec 5", dates(sunday.minusWeeks(1)))
    }

    @Test
    fun aWeekOfAnotherYear_saysWhichYear() {
        assertEquals("Dec 7 – 13, 2025", dates(LocalDate.of(2025, 12, 7)))
        // In two years, the one that isn't today's.
        assertEquals("Dec 28, 2025 – Jan 3", dates(LocalDate.of(2025, 12, 28)))
        assertEquals("Dec 27 – Jan 2, 2027", dates(LocalDate.of(2026, 12, 27)))
    }

    @Test
    fun thePagesLine_saysTheWeek_andHowMuchOfItIsLeft() {
        fun summary(today: LocalDate, daysRemaining: Int) = weekSummary(today, daysRemaining, Locale.US)
        assertEquals("Dec 6 – 12 · 6 days left", summary(sunday, 6))
        assertEquals("Dec 6 – 12 · 5 days left", summary(today, 5))
        assertEquals("Dec 6 – 12 · 1 day left", summary(sunday.plusDays(5), 1))
        assertEquals("Dec 6 – 12 · last day", summary(sunday.plusDays(6), 0))
    }

    @Test
    fun aDay_saysWhetherItsDone_andIfItsToday() {
        fun description(day: LocalDate, state: Char) = dayDescription(day, state, today, Locale.US)
        assertEquals("Sunday, done", description(sunday, 'C'))
        assertEquals("Sunday, missed", description(sunday, 'M'))
        assertEquals("Monday, today, not done yet", description(today, '-'))
        assertEquals("Monday, today, done", description(today, 'C'))
        assertEquals("Tuesday, to come", description(today.plusDays(1), '-'))
        // New goals start with dots, and a new week with dashes. Both are days nobody marked.
        assertEquals("Sunday, not marked", description(sunday, '-'))
        assertEquals("Sunday, not marked", description(sunday, '.'))
    }

    @Test
    fun theDaysDone_sayHowManyAreOverTheTarget() {
        assertEquals("0 of 3 days done", daysDoneDescription(0, 3))
        assertEquals("3 of 3 days done", daysDoneDescription(3, 3))
        assertEquals("5 of 3 days done, 2 over the target", daysDoneDescription(5, 3))
    }

    @Test
    fun howOften_readsAsPeopleSayIt() {
        assertEquals(
            listOf("Once a week", "Twice a week", "3 times a week", "4 times a week", "5 times a week", "6 times a week", "Every day"),
            GoalForm.FREQUENCIES.map(::frequencyText),
        )
    }
}

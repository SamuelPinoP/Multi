package com.example.multi.ui.home

import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.TaskStatus
import com.example.multi.ui.tasks.TaskStat
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

/**
 * The rules of Home's Focus list and numbers (#903). The examples are those of
 * AI Multi's own tests, `home-summary.test.ts`, so both apps answer the same.
 */
class HomeSummaryTest {

    /** Tuesday, October 20, 2026, as in AI Multi's tests. */
    private val today = LocalDate.of(2026, 10, 20)

    private fun day(offset: Long): LocalDate = today.plusDays(offset)

    /** [date] at [hour]:[minute] in UTC, as a task's times are kept. */
    private fun at(date: LocalDate, hour: Int, minute: Int = 0) = date.atTime(hour, minute).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun task(
        title: String,
        due: LocalDate?,
        priority: TaskPriority = TaskPriority.NONE,
        madeAt: Long = at(day(-10), 9),
        doneAt: Long? = null,
    ) = Task(
        title = title, dueDate = due, priority = priority, createdAt = madeAt, completedAt = doneAt,
        status = if (doneAt == null) TaskStatus.TODO else TaskStatus.DONE,
    )

    @Test
    fun focusTasks_areOverdue_dueToday_later_andWithNoDate_eachByDateAndThenPriority() {
        val tasks = listOf(
            task("none", due = null, TaskPriority.HIGH),
            task("later", due = day(3), TaskPriority.HIGH),
            task("today-low", due = day(0), TaskPriority.LOW),
            task("today-high", due = day(0), TaskPriority.HIGH),
            task("late", due = day(-2), TaskPriority.LOW),
            task("today-urgent", due = day(0), TaskPriority.URGENT),
            task("today-none", due = day(0), TaskPriority.NONE),
        )

        assertEquals(
            "Six at most",
            listOf("late", "today-urgent", "today-high", "today-low", "today-none", "later"),
            focusTasks(tasks).map { it.title },
        )
        assertEquals(
            listOf("today-urgent", "today-high", "today-low", "today-none", "later", "none"),
            focusTasks(tasks.filter { it.title != "late" }).map { it.title },
        )
    }

    /** AI Multi reads the newest tasks first, and its order keeps that between two that are as pressing. */
    @Test
    fun focusTasks_asPressingAsEachOther_showTheNewestFirst() {
        val tasks = listOf(
            task("old", due = day(1), madeAt = at(day(-9), 8)),
            task("new", due = day(1), madeAt = at(day(-1), 8)),
            task("undated-old", due = null, madeAt = at(day(-9), 8)),
            task("undated-new", due = null, madeAt = at(day(-1), 8)),
        )

        assertEquals(listOf("new", "old", "undated-new", "undated-old"), focusTasks(tasks).map { it.title })
    }

    @Test
    fun focusTasks_leaveOutTheDoneOnes() {
        val open = task("open", due = null).copy(status = TaskStatus.IN_PROGRESS)

        assertEquals(listOf(open), focusTasks(listOf(task("done", due = day(-1), doneAt = at(day(0), 8)), open)))
        assertEquals(emptyList<Task>(), focusTasks(listOf(task("done", due = day(0), doneAt = at(day(0), 8)))))
    }

    @Test
    fun dailyCounts_areThoseOfTheLastSevenDays_oldestFirst() {
        assertEquals(listOf(1, 0, 0, 0, 1, 0, 2), dailyCounts(listOf(day(0), day(0), day(-6), day(-7), day(1), day(-2)), today))
        assertEquals(List(7) { 0 }, dailyCounts(emptyList(), today))
    }

    @Test
    fun overdueCounts_followWhenATaskWasMade_dueAndDone() {
        val tasks = listOf(
            task("due 5 days ago, still open", due = day(-5)),
            task("due 3 days ago, done yesterday morning", due = day(-3), doneAt = at(day(-1), 9)),
            task("made today with a date that is past", due = day(-2), madeAt = at(day(0), 9)),
        )

        assertEquals(listOf(0, 0, 1, 1, 2, 1, 2), overdueCounts(tasks, today, ZoneOffset.UTC))
    }

    @Test
    fun overdueCounts_leaveOutTheTasksThatWereNeverLate_andTheOnesDoneNobodyKnowsWhen() {
        val tasks = listOf(
            task("no date", due = null),
            task("due today", due = day(0)),
            task("due later", due = day(4)),
            task("done on its day", due = day(-2), doneAt = at(day(-2), 22)),
            task("done long ago", due = day(-40), doneAt = at(day(-30), 9)),
            task("done, but not when", due = day(-3)).copy(status = TaskStatus.DONE),
        )

        assertEquals(List(7) { 0 }, overdueCounts(tasks, today, ZoneOffset.UTC))
    }

    @Test
    fun overdueCounts_followThePhonesTimeZone() {
        // Checked off at two in the morning in UTC, which in New York is still the evening before.
        val early = task("done early", due = day(-3), doneAt = at(day(-1), 2))

        assertEquals(listOf(0, 0, 0, 0, 1, 0, 0), overdueCounts(listOf(early), today, ZoneOffset.UTC))
        assertEquals(List(7) { 0 }, overdueCounts(listOf(early), today, ZoneId.of("America/New_York")))
    }

    @Test
    fun barHeights_areNextToTheBusiestDay_andAQuietWeekStaysFlat() {
        assertEquals(listOf(0f, 0.5f, 1f), barHeights(listOf(0, 2, 4)))
        assertEquals(listOf(0f, 0f, 0f), barHeights(listOf(0, 0, 0)))
        assertEquals(emptyList<Float>(), barHeights(emptyList()))
        assertEquals("In whole percents", listOf(0.33f, 0.67f, 1f), barHeights(listOf(1, 2, 3)))
    }

    @Test
    fun lastDayNames_endWithToday() {
        assertEquals(listOf("Wed", "Thu", "Fri", "Sat", "Sun", "Mon", "Today"), lastDayNames(today, Locale.US))
        // Across the end of a month: Sunday, November 1.
        assertEquals(listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Today"), lastDayNames(LocalDate.of(2026, 11, 1), Locale.US))
    }

    @Test
    fun statDescription_saysTheNumber_andWhatItsBarsShow_inAiMultisWords() {
        val byDay = listOf(0, 1, 0, 0, 2, 0, 3)
        val days = "Wed 0, Thu 1, Fri 0, Sat 0, Sun 2, Mon 0, Today 3"

        assertEquals("Due today: 3. Tasks due on each of the last 7 days: $days", statDescription(TaskStat.DUE_TODAY, 3, byDay, today, Locale.US))
        assertEquals(
            "Overdue: 3. Overdue tasks at the end of each of the last 7 days: $days",
            statDescription(TaskStat.OVERDUE, 3, byDay, today, Locale.US),
        )
        assertEquals(
            "Done this week: 6. Tasks completed on each of the last 7 days: $days",
            statDescription(TaskStat.DONE_THIS_WEEK, 6, byDay, today, Locale.US),
        )
    }
}

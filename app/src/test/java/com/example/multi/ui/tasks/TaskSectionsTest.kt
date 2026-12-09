package com.example.multi.ui.tasks

import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

class TaskSectionsTest {

    /** Monday, December 7, 2026, as in DESIGN.md's screens. */
    private val today = LocalDate.of(2026, 12, 7)

    private fun task(
        id: Long,
        due: LocalDate? = null,
        priority: TaskPriority = TaskPriority.NONE,
        status: TaskStatus = TaskStatus.TODO,
        createdAt: Long = id,
        completedAt: Long? = null,
    ) = Task(
        id = id, title = "Task $id", status = status, priority = priority, dueDate = due,
        createdAt = createdAt, completedAt = completedAt,
    )

    private fun List<TaskSection>.ids() = map { section -> section.kind to section.tasks.map { it.id } }

    @Test
    fun taskSections_groupsTheOpenTasksByWhenTheyAreDue_thenTheDoneOnes() {
        val tasks = listOf(
            task(1, due = today.plusDays(4)),
            task(2, status = TaskStatus.DONE, due = today.minusDays(3), completedAt = 50),
            task(3, due = today),
            task(4),
            task(5, due = today.minusDays(1), status = TaskStatus.IN_PROGRESS),
        )

        assertEquals(
            listOf(
                TaskSectionKind.OVERDUE to listOf(5L),
                TaskSectionKind.TODAY to listOf(3L),
                TaskSectionKind.UPCOMING to listOf(1L),
                TaskSectionKind.NO_DATE to listOf(4L),
                TaskSectionKind.DONE to listOf(2L),
            ),
            taskSections(tasks, today).ids(),
        )
    }

    @Test
    fun taskSections_leavesOutEmptyGroups() {
        assertEquals(emptyList<TaskSection>(), taskSections(emptyList(), today))
        assertEquals(
            listOf(TaskSectionKind.UPCOMING to listOf(1L)),
            taskSections(listOf(task(1, due = today.plusDays(30))), today).ids(),
        )
    }

    @Test
    fun taskSections_putsTheMostPressingFirst_byDueDateThenPriorityThenAge() {
        val tasks = listOf(
            task(1, due = today.plusDays(2), priority = TaskPriority.URGENT),
            task(2, due = today.plusDays(1), priority = TaskPriority.LOW),
            task(3, due = today.plusDays(1), priority = TaskPriority.NONE),
            task(4, due = today.plusDays(1), priority = TaskPriority.HIGH, createdAt = 20),
            task(5, due = today.plusDays(1), priority = TaskPriority.HIGH, createdAt = 10),
            task(6, due = today.plusDays(1), priority = TaskPriority.URGENT),
            task(7, due = today.plusDays(1), priority = TaskPriority.MEDIUM),
            task(8, priority = TaskPriority.LOW),
            task(9, priority = TaskPriority.URGENT),
        )

        assertEquals(
            listOf(
                TaskSectionKind.UPCOMING to listOf(6L, 5L, 4L, 7L, 2L, 3L, 1L),
                TaskSectionKind.NO_DATE to listOf(9L, 8L),
            ),
            taskSections(tasks, today).ids(),
        )
    }

    @Test
    fun taskSections_listsTheDoneTasks_mostRecentlyDoneFirst() {
        val tasks = listOf(
            task(1, status = TaskStatus.DONE, completedAt = 100),
            task(2, status = TaskStatus.DONE, completedAt = 300),
            task(3, status = TaskStatus.DONE, completedAt = 200),
        )

        assertEquals(listOf(TaskSectionKind.DONE to listOf(2L, 3L, 1L)), taskSections(tasks, today).ids())
    }

    @Test
    fun filteredBy_showsEveryGroup_theOpenOnes_orTheDoneOnes() {
        val sections = taskSections(
            listOf(task(1, due = today), task(2), task(3, status = TaskStatus.DONE, completedAt = 1)),
            today,
        )

        assertEquals(sections, sections.filteredBy(TaskFilter.ALL))
        assertEquals(
            listOf(TaskSectionKind.TODAY, TaskSectionKind.NO_DATE),
            sections.filteredBy(TaskFilter.ACTIVE).map { it.kind },
        )
        assertEquals(listOf(TaskSectionKind.DONE), sections.filteredBy(TaskFilter.DONE).map { it.kind })
    }

    @Test
    fun dueLabel_saysHowLateOrHowSoon_andItsMeaning() {
        fun label(days: Long) = dueLabel(today.plusDays(days), today, Locale.US)

        assertEquals(DueLabel("3 days late", DueTone.OVERDUE), label(-3))
        assertEquals(DueLabel("Yesterday", DueTone.OVERDUE), label(-1))
        assertEquals(DueLabel("Today", DueTone.TODAY), label(0))
        assertEquals(DueLabel("Tomorrow", DueTone.SOON), label(1))
        assertEquals(DueLabel("Fri, Dec 11", DueTone.SOON), label(4))
        assertEquals(DueLabel("Sun, Dec 13", DueTone.SOON), label(6))
        assertEquals(DueLabel("Mon, Dec 14", DueTone.LATER), label(7))
        assertEquals(DueLabel("Sat, Dec 19", DueTone.LATER), label(12))
    }

    @Test
    fun dueLabel_andChipLabel_giveTheYear_whenItIsNotThisYears() {
        assertEquals(
            DueLabel("Fri, Jan 8, 2027", DueTone.LATER),
            dueLabel(LocalDate.of(2027, 1, 8), today, Locale.US),
        )
        assertEquals("Sat, Jan 2, 2027", dueChipLabel(LocalDate.of(2027, 1, 2), today, Locale.US))
        assertEquals(
            "Task 1, due Saturday, January 2, 2027, no priority, to do",
            taskDescription(task(1, due = LocalDate.of(2027, 1, 2)), today, Locale.US),
        )
    }

    @Test
    fun dueChipLabel_namesTheNearDays() {
        assertEquals("Yesterday", dueChipLabel(today.minusDays(1), today, Locale.US))
        assertEquals("Today", dueChipLabel(today, today, Locale.US))
        assertEquals("Tomorrow", dueChipLabel(today.plusDays(1), today, Locale.US))
        assertEquals("Thu, Dec 10", dueChipLabel(today.plusDays(3), today, Locale.US))
        assertEquals("Mon, Nov 30", dueChipLabel(today.minusDays(7), today, Locale.US))
    }

    @Test
    fun rowDueLabel_saysHowLateAnOpenTaskIs_butOnlyTheDayForADoneOne() {
        val late = task(1, due = today.minusDays(2))

        assertEquals(DueLabel("2 days late", DueTone.OVERDUE), rowDueLabel(late, today, Locale.US))
        assertEquals(
            DueLabel("Sat, Dec 5", DueTone.LATER),
            rowDueLabel(late.copy(status = TaskStatus.DONE), today, Locale.US),
        )
        assertEquals(
            DueLabel("Today", DueTone.LATER),
            rowDueLabel(task(2, due = today, status = TaskStatus.DONE), today, Locale.US),
        )
        assertEquals(null, rowDueLabel(task(3), today, Locale.US))
    }

    @Test
    fun taskDescription_readsTheTitleDueDatePriorityAndStatus() {
        fun describe(task: Task) = taskDescription(task.copy(title = "Pay the bill"), today, Locale.US)

        assertEquals(
            "Pay the bill, overdue, due yesterday, high priority, to do",
            describe(task(1, due = today.minusDays(1), priority = TaskPriority.HIGH)),
        )
        assertEquals(
            "Pay the bill, overdue, due 3 days ago, urgent priority, in progress",
            describe(task(1, due = today.minusDays(3), priority = TaskPriority.URGENT, status = TaskStatus.IN_PROGRESS)),
        )
        assertEquals("Pay the bill, due today, no priority, to do", describe(task(1, due = today)))
        assertEquals(
            "Pay the bill, due tomorrow, medium priority, to do",
            describe(task(1, due = today.plusDays(1), priority = TaskPriority.MEDIUM)),
        )
        assertEquals(
            "Pay the bill, due Friday, December 11, low priority, to do",
            describe(task(1, due = today.plusDays(4), priority = TaskPriority.LOW)),
        )
        assertEquals("Pay the bill, no due date, no priority, to do", describe(task(1)))
        // A done task is no longer late.
        assertEquals(
            "Pay the bill, due yesterday, no priority, done",
            describe(task(1, due = today.minusDays(1), status = TaskStatus.DONE)),
        )
    }
}

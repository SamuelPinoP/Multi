package com.example.multi.ui.tasks

import com.example.multi.Label
import com.example.multi.LabelColor
import com.example.multi.Project
import com.example.multi.ProjectMember
import com.example.multi.ProjectStatus
import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset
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

    /** [date] at [hour]:[minute] in UTC, as a task's completion time. */
    private fun at(date: LocalDate, hour: Int, minute: Int = 0) = date.atTime(hour, minute).toInstant(ZoneOffset.UTC).toEpochMilli()

    @Test
    fun taskStat_countsTheOpenTasksDueToday_theOverdueOnes_andThoseDoneThisWeek() {
        val sunday = today.minusDays(1)
        val tasks = listOf(
            task(1, due = today),
            task(2, due = today, status = TaskStatus.IN_PROGRESS),
            task(3, due = today, status = TaskStatus.DONE, completedAt = at(today, 9)),
            task(4, due = today.minusDays(1)),
            task(5, due = today.minusYears(1), priority = TaskPriority.URGENT),
            task(6, due = today.plusDays(1)),
            task(7),
            // Weekly Goals' week, which Home counts too, starts on Sunday.
            task(8, status = TaskStatus.DONE, completedAt = at(sunday, 0)),
            task(9, status = TaskStatus.DONE, completedAt = at(sunday.minusDays(1), 23, 59)),
            task(10, status = TaskStatus.DONE, due = today.minusDays(2), completedAt = null),
        )

        fun counted(stat: TaskStat) = tasks.filter { stat.counts(it, today, ZoneOffset.UTC) }.map { it.id }

        assertEquals(listOf(1L, 2L), counted(TaskStat.DUE_TODAY))
        assertEquals(listOf(4L, 5L), counted(TaskStat.OVERDUE))
        assertEquals(listOf(3L, 8L), counted(TaskStat.DONE_THIS_WEEK))
    }

    @Test
    fun taskStat_doneThisWeek_runsFromSundayToSaturday_inThePhonesTimeZone() {
        val saturdayNight = task(1, status = TaskStatus.DONE, completedAt = at(today.minusDays(2), 23, 30))
        val sundayMorning = task(2, status = TaskStatus.DONE, completedAt = at(today.minusDays(1), 8))
        val saturday = today.plusDays(5)

        // 23:30 on Saturday in UTC is already Sunday an hour east of it.
        assertFalse(TaskStat.DONE_THIS_WEEK.counts(saturdayNight, today, ZoneOffset.UTC))
        assertTrue(TaskStat.DONE_THIS_WEEK.counts(saturdayNight, today, ZoneOffset.ofHours(1)))
        // Until Saturday the week is the same; the Sunday after, a new one starts.
        assertTrue(TaskStat.DONE_THIS_WEEK.counts(sundayMorning, saturday, ZoneOffset.UTC))
        assertFalse(TaskStat.DONE_THIS_WEEK.counts(sundayMorning, saturday.plusDays(1), ZoneOffset.UTC))
    }

    @Test
    fun statSections_listTheTasksANumberCounts_inTheListsOrder() {
        val tasks = listOf(
            task(1, due = today.minusDays(1)),
            task(2, due = today.minusDays(3)),
            task(3, due = today.minusDays(1), priority = TaskPriority.URGENT),
            task(4, due = today),
            task(5, status = TaskStatus.DONE, due = today.minusDays(2), completedAt = at(today, 8)),
            task(6, status = TaskStatus.DONE, completedAt = at(today, 10)),
        )

        assertEquals(
            listOf(TaskSectionKind.OVERDUE to listOf(2L, 3L, 1L)),
            statSections(tasks, today, ZoneOffset.UTC, TaskStat.OVERDUE).ids(),
        )
        assertEquals(listOf(TaskSectionKind.TODAY to listOf(4L)), statSections(tasks, today, ZoneOffset.UTC, TaskStat.DUE_TODAY).ids())
        assertEquals(
            listOf(TaskSectionKind.DONE to listOf(6L, 5L)),
            statSections(tasks, today, ZoneOffset.UTC, TaskStat.DONE_THIS_WEEK).ids(),
        )
        assertEquals(emptyList<TaskSection>(), statSections(listOf(task(7)), today, ZoneOffset.UTC, TaskStat.OVERDUE))
    }

    @Test
    fun taskStat_namesWhatItCounts_asHomeAndItsListSayIt() {
        assertEquals(listOf("Due today", "Overdue", "Done this week"), TaskStat.entries.map { it.title })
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

    private val home = Project("home", "Home", LabelColor.BLUE.value)
    private val trip = Project("trip", "Trip", LabelColor.AMBER.value, ProjectStatus.ARCHIVED)
    private val bills = Label("bills", "Bills", LabelColor.RED.value)
    private val tools = Label("tools", "Tools", LabelColor.SLATE.value, projectUuid = "home")
    private val bags = Label("bags", "Bags", LabelColor.TEAL.value, projectUuid = "trip")

    @Test
    fun taskListFilter_showsTheTasksInAnyChosenProject_withAnyChosenLabel() {
        val inHome = task(1).copy(projectUuid = "home", labelUuids = setOf("tools"))
        val personal = task(2).copy(labelUuids = setOf("bills"))
        val bare = task(3)
        fun shown(filter: TaskListFilter) = listOf(inHome, personal, bare).filter(filter::matches).map { it.id }

        assertEquals(listOf(1L, 2L, 3L), shown(TaskListFilter()))
        assertEquals(listOf(1L), shown(TaskListFilter(projects = setOf("home"))))
        assertEquals("null stands for No project", listOf(2L, 3L), shown(TaskListFilter(projects = setOf(null))))
        assertEquals(listOf(1L, 2L), shown(TaskListFilter(labels = setOf("tools", "bills"))))
        assertEquals(listOf(2L), shown(TaskListFilter(projects = setOf(null), labels = setOf("tools", "bills"))))
        assertFalse(TaskListFilter().isActive)
        assertTrue(TaskListFilter(projects = setOf(null)).isActive)
        assertTrue(TaskListFilter(labels = setOf("bills")).isActive)
    }

    @Test
    fun taskListFilter_keepOnly_dropsTheProjectsAndLabelsThatAreGone_butNotNoProject() {
        val filter = TaskListFilter(projects = setOf("home", "gone", null), labels = setOf("bills", "old"))

        assertEquals(
            TaskListFilter(projects = setOf("home", null), labels = setOf("bills")),
            filter.keepOnly(projectUuids = setOf("home"), labelUuids = setOf("bills", "tools")),
        )
    }

    @Test
    fun filterTexts_sayWhatTheFiltersShow() {
        val byUuid = mapOf("home" to home)

        assertEquals("Project", projectFilterText(emptySet(), byUuid))
        assertEquals("Home", projectFilterText(setOf("home"), byUuid))
        assertEquals("No project", projectFilterText(setOf(null), byUuid))
        assertEquals("Projects: 2", projectFilterText(setOf("home", null), byUuid))
        assertEquals("Labels", labelFilterText(emptySet()))
        assertEquals("Labels: 2", labelFilterText(setOf("bills", "tools")))
    }

    @Test
    fun labelGroups_putThePersonalLabelsFirst_thenEachProjectsInTheProjectsOrder() {
        assertEquals(
            listOf(LabelGroup("Personal", listOf(bills)), LabelGroup("Home", listOf(tools)), LabelGroup("Trip", listOf(bags))),
            labelGroups(listOf(bags, bills, tools), listOf(home, trip)),
        )
        assertEquals(listOf(LabelGroup("Home", listOf(tools))), labelGroups(listOf(tools), listOf(home, trip)))
    }

    @Test
    fun byStatus_listsTheActiveProjects_thenTheCompleted_thenTheArchived() {
        val alpha = Project("alpha", "Alpha", null)
        val done = Project("done", "Done", null, ProjectStatus.COMPLETED)

        assertEquals(listOf(alpha, home, done, trip), listOf(trip, alpha, done, home).byStatus())
    }

    @Test
    fun taskDescription_endsWithTheProjectAndTheLabels() {
        val tap = task(1).copy(title = "Fix the tap")

        assertEquals(
            "Fix the tap, no due date, no priority, to do, in Home, label Tools",
            taskDescription(tap, today, Locale.US, project = "Home", labels = listOf("Tools")),
        )
        assertEquals(
            "Fix the tap, no due date, no priority, to do, labels Bills, Tools and Urgent",
            taskDescription(tap, today, Locale.US, labels = listOf("Bills", "Tools", "Urgent")),
        )
    }

    // Subtasks and assignees (#855).

    private fun subtask(id: Long, parent: Long, status: TaskStatus = TaskStatus.TODO, createdAt: Long = id) =
        task(id, status = status, createdAt = createdAt).copy(uuid = "t$id", parentUuid = "t$parent")

    @Test
    fun aSubtaskShowsInsideItsTask_andByItselfWhenThatOneDoesNotShow() {
        val trip = task(1).copy(uuid = "t1")
        val tasks = listOf(trip, subtask(2, parent = 1), subtask(3, parent = 9), task(4).copy(uuid = "t4"))

        assertEquals(listOf(1L, 3L, 4L), tasks.withoutShownSubtasks().map { it.id })
        assertEquals(listOf(2L), listOf(tasks[1]).withoutShownSubtasks().map { it.id })
    }

    @Test
    fun taskFamily_findsATasksSubtasksInTheOrderTheyWereAdded_itsTask_andWhoDoesIt() {
        val trip = task(1).copy(uuid = "t1", assigneeId = "m1")
        val pack = subtask(2, parent = 1, createdAt = 30)
        val hotel = subtask(3, parent = 1, TaskStatus.DONE, createdAt = 20).copy(assigneeId = "m9")
        val home = Project("home", "Home", null, members = listOf(ProjectMember("m1", "Ana")))
        val family = TaskFamily(listOf(trip, pack, hotel, subtask(4, parent = 9)), listOf(home))

        assertEquals(listOf(hotel, pack), family.subtasksOf("t1"))
        assertEquals(SubtaskProgress(done = 1, total = 2), family.progressOf(trip))
        assertNull(family.progressOf(pack))
        assertEquals(trip, family.parentOf(pack))
        assertNull("It was deleted", family.parentOf(subtask(4, parent = 9)))
        assertNull(family.parentOf(trip))
        assertEquals("Ana", family.assigneeOf(trip))
        assertNull("The phone hasn't heard who that is", family.assigneeOf(hotel))
    }

    @Test
    fun taskDescription_saysWhatItsPartOf_howManySubtasksAreDone_andWhoDoesIt() {
        val hotel = task(1).copy(title = "Book the hotel")

        assertEquals(
            "Book the hotel, subtask of Plan the trip, no due date, no priority, to do, in Summer, assigned to Ana, label Travel",
            taskDescription(hotel, today, Locale.US, project = "Summer", labels = listOf("Travel"), parent = "Plan the trip", assignee = "Ana"),
        )
        assertEquals(
            "Book the hotel, no due date, no priority, to do, 2 of 5 subtasks done",
            taskDescription(hotel, today, Locale.US, progress = SubtaskProgress(2, 5)),
        )
        assertEquals(
            "Book the hotel, no due date, no priority, to do, 0 of 1 subtask done",
            taskDescription(hotel, today, Locale.US, progress = SubtaskProgress(0, 1)),
        )
    }

    @Test
    fun spokenList_joinsTheLastWithAnd() {
        assertNull(spokenList(emptyList()))
        assertEquals("Bills", spokenList(listOf("Bills")))
        assertEquals("Bills and Tools", spokenList(listOf("Bills", "Tools")))
        assertEquals("Bills, Tools and Urgent", spokenList(listOf("Bills", "Tools", "Urgent")))
    }
}

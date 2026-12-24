package com.example.multi.ui.tasks

import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** What a task sheet's box keeps of it, and the sheet it makes of that again. */
class TaskSheetTest {

    private val monday = LocalDate.of(2026, 12, 7)
    private val rent = Task(
        id = 7, title = "Pay the rent", description = "To Ana", status = TaskStatus.IN_PROGRESS, priority = TaskPriority.LOW,
        dueDate = monday, projectUuid = "home", labelUuids = setOf("bills", "flat"), assigneeId = "m1",
    )

    /** Every field that the sheet can change, as something else than [rent] and an empty task have. */
    private fun TaskDraft.allChanged() = copy(
        title = "Pay the rent = \"January\"", description = "To Ana,\nby transfer", status = TaskStatus.DONE, priority = TaskPriority.HIGH,
        dueDate = monday.plusDays(25), projectUuid = "trip", labelUuids = setOf("flat", "travel", "soon"), dateNote = "Check the date.",
        assigneeId = "m2", newSubtask = "Ask for a receipt",
    )

    @Test
    fun everyField_comesBackAsItWasLeft() {
        val edited = TaskSheet.of(rent, emptyMap()).let { it.copy(draft = it.draft.allChanged()) }
        assertEquals(edited, TaskSheet.of(rent, edited.kept))

        val start = TaskDraft(projectUuid = "home", labelUuids = setOf("bills"))
        val new = TaskSheet(task = null, start, draft = start.allChanged())
        assertEquals(new, TaskSheet.ofNew(new.kept))
    }

    @Test
    fun whatWasTakenAway_staysAway() {
        val sheet = TaskSheet.of(rent, emptyMap())
        val emptied = sheet.copy(draft = TaskDraft(taskId = 7, title = "Pay the rent"))

        assertEquals(emptied, TaskSheet.of(rent, emptied.kept))
    }

    @Test
    fun onlyWhatChanged_isKept_soTheRestShowsAsTheTaskIsNow() {
        val sheet = TaskSheet.of(rent, emptyMap())
        assertEquals(emptyMap<String, String>(), sheet.kept)

        val kept = sheet.copy(draft = sheet.draft.copy(title = "Pay it", labelUuids = setOf("bills", "soon"))).kept
        assertEquals(mapOf("title" to "Pay it", "labelsAdded" to "soon", "labelsRemoved" to "flat"), kept)

        val now = rent.copy(title = "From AI Multi", dueDate = null, labelUuids = setOf("bills", "flat", "phone"))
        assertEquals(TaskDraft.of(now).copy(title = "Pay it", labelUuids = setOf("bills", "phone", "soon")), TaskSheet.of(now, kept).draft)
    }

    @Test
    fun whatCannotBeRead_staysAsTheTaskHasIt() {
        val kept = mapOf("status" to "LATER", "priority" to "", "dueDate" to "soon", "color" to "blue", "description" to "Edited")

        assertEquals(TaskDraft.of(rent).copy(description = "Edited"), TaskSheet.of(rent, kept).draft)
    }

    @Test
    fun aBox_namesItsTask() {
        assertEquals("task:7", TaskSheet.of(rent, emptyMap()).box)
        assertEquals(7L, taskIdOf(taskBox(7)))
        assertEquals(NEW_TASK_BOX, TaskSheet(task = null, start = TaskDraft()).box)
        listOf(NEW_TASK_BOX, "event:7", "7").forEach { assertNull(it, taskIdOf(it)) }
    }
}

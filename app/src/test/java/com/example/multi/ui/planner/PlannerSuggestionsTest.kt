package com.example.multi.ui.planner

import com.example.multi.Note
import com.example.multi.Project
import com.example.multi.ProjectStatus
import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.TaskPriority.HIGH
import com.example.multi.TaskPriority.LOW
import com.example.multi.TaskPriority.MEDIUM
import com.example.multi.TaskPriority.NONE
import com.example.multi.TaskPriority.URGENT
import com.example.multi.TaskStatus
import com.example.multi.data.chats.LastMessage
import com.example.multi.data.chats.ProjectChat
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * What the planner suggests, in what order and why (#904), as AI Multi's
 * `smart-planner.ts` does. The two read the same examples once #911 brings AI
 * Multi's; until then these follow its code.
 */
class PlannerSuggestionsTest {

    private val today = LocalDate.of(2026, 12, 7)
    private val now = today.atTime(9, 41).atZone(ZoneOffset.UTC)

    private fun ago(time: Duration) = now.toInstant().minus(time).toEpochMilli()

    private fun task(title: String, dueInDays: Long? = null, priority: TaskPriority = NONE, project: String? = null, updatedAt: Long = 0) =
        Task(
            id = title.hashCode().toLong(), title = title, dueDate = dueInDays?.let(today::plusDays), priority = priority,
            projectUuid = project, updatedAt = updatedAt,
        )

    private fun project(name: String, changed: Duration = Duration.ZERO, status: ProjectStatus = ProjectStatus.ACTIVE) =
        Project(uuid = name, name = name, color = null, status = status, updatedAt = ago(changed))

    private fun note(id: Long, title: String, edited: Duration, content: String = "") =
        Note(id = id, header = title, content = content, updatedAt = ago(edited))

    private fun chat(project: String, lastMessage: Duration?) = ProjectChat(
        projectId = project,
        name = project,
        color = null,
        last = lastMessage?.let { LastMessage("Ana", isMine = false, text = "Hello", files = 0, at = ago(it)) },
    )

    private fun suggestions(
        tasks: List<Task> = emptyList(),
        projects: List<Project> = emptyList(),
        notes: List<Note> = emptyList(),
        chats: List<ProjectChat> = emptyList(),
    ) = plannerSuggestions(tasks, projects, notes, chats, now)

    /** The suggestions as they read, each once: a task due soon comes again among all the open ones. */
    private fun List<PlannerSuggestion>.read() = map { it.title to it.reason }.distinct()

    @Test
    fun lateTasksComeFirst_thenTodays_thenThisWeeks_andThenTheOthersByHowMuchTheyMatter() {
        val tasks = listOf(
            task("Read a book"),
            task("Plan the summer", dueInDays = 40, priority = MEDIUM),
            task("Renew the passport", dueInDays = 8),
            task("Fix the sink", priority = HIGH),
            task("Book the flights", dueInDays = 7),
            task("Water the plants", dueInDays = 1),
            task("Send the invoice", dueInDays = 0),
            task("Pay the rent", dueInDays = -1),
            task("Call the bank", dueInDays = -3),
            task("Old news", dueInDays = -9).copy(status = TaskStatus.DONE),
        )

        assertEquals(
            listOf(
                "Call the bank" to "Overdue by 3 days.",
                "Pay the rent" to "Overdue by 1 day.",
                "Send the invoice" to "Due today; schedule it before flexible work.",
                "Water the plants" to "Due in 1 day.",
                "Book the flights" to "Due in 7 days.",
                "Fix the sink" to "Active high priority task.",
                "Plan the summer" to "Due in 40 days.",
                "Renew the passport" to "Due in 8 days.",
                "Read a book" to "Active task.",
            ),
            suggestions(tasks).read(),
        )
    }

    @Test
    fun onTheSameDay_theHigherPriorityComesFirst_andThenTheTaskThatChangedLast() {
        val tasks = listOf(
            task("Old and low", dueInDays = 2, priority = LOW, updatedAt = 1),
            task("New and low", dueInDays = 2, priority = LOW, updatedAt = 9),
            task("Urgent", dueInDays = 2, priority = URGENT),
            task("Medium", dueInDays = 2, priority = MEDIUM, updatedAt = 99),
        )

        assertEquals(listOf("Urgent", "Medium", "New and low", "Old and low"), suggestions(tasks).map { it.title }.distinct())
    }

    @Test
    fun aTaskWithNoDate_saysItsPriorityAndItsProject() {
        val tasks = listOf(
            task("One", priority = URGENT, project = "Website redesign"),
            task("Two", project = "Website redesign"),
            task("Three", priority = LOW),
            task("Four", project = "gone"),
        )

        assertEquals(
            setOf(
                "One" to "Active urgent priority task in Website redesign.",
                "Two" to "Active task in Website redesign.",
                "Three" to "Active low priority task.",
                "Four" to "Active task.",
            ),
            suggestions(tasks, projects = listOf(project("Website redesign"))).read().toSet(),
        )
    }

    /** AI Multi reads the 80 open tasks due first, and picks among those. */
    @Test
    fun onlyTheEightyTasksDueFirst_arePicked() {
        val later = (1L..80).map { task("Task $it", dueInDays = 10 + it) }

        val titles = suggestions(later + task("Urgent, some day", priority = URGENT)).map { it.title }

        assertEquals(80, titles.size)
        assertEquals("Task 1", titles.first())
    }

    @Test
    fun aNoteEditedInTheLastWeek_comesAfterTheTasks() {
        val notes = listOf(
            note(1, "Ideas for the trip", edited = Duration.ofHours(2)),
            note(2, " ", edited = Duration.ofDays(7), content = "\nAsk Leo about the apartment\nBook the tram tour"),
            note(3, "Old plans", edited = Duration.ofDays(7).plusMinutes(1)),
        )
        val why = "Recently updated note may contain decisions or next steps worth converting into work."

        assertEquals(
            listOf(
                PlannerSuggestion.OfTask(task("Read a book"), "Active task."),
                PlannerSuggestion.OfNote(1, "Turn note into action: Ideas for the trip", why),
                PlannerSuggestion.OfNote(2, "Turn note into action: Ask Leo about the apartment", why),
            ),
            suggestions(listOf(task("Read a book")), notes = notes),
        )
    }

    @Test
    fun anActiveProjectWithLateTasks_orThatHasNotChangedForDays_needsALook_theOneThatChangedLastFirst() {
        val tasks = listOf(
            task("One", dueInDays = -1, project = "Garden"),
            task("Two", dueInDays = -2, project = "Website"),
            task("Three", dueInDays = -2, project = "Website"),
            task("Four", dueInDays = 0, project = "Fresh"),
            task("Five", dueInDays = -2, project = "Finished"),
        )
        val projects = listOf(
            project("Finished", status = ProjectStatus.COMPLETED),
            project("Quiet", changed = Duration.ofDays(5).plusMinutes(1)),
            project("Fresh", changed = Duration.ofDays(5)),
            project("Garden", changed = Duration.ofDays(20)),
            project("Website", changed = Duration.ofHours(1)),
        )

        assertEquals(
            listOf(
                PlannerSuggestion.OfProject("Website", "Review Website", "2 overdue project tasks need follow-up."),
                PlannerSuggestion.OfProject("Quiet", "Review Quiet", "Active project has not changed in several days."),
                PlannerSuggestion.OfProject("Garden", "Review Garden", "1 overdue project task need follow-up."),
            ),
            suggestions(tasks, projects).filterNot { it is PlannerSuggestion.OfTask },
        )
    }

    @Test
    fun aChatWithAMessageInTheLastWeek_comesLast_theLatestFirst() {
        val chats = listOf(
            chat("Garden", lastMessage = Duration.ofDays(2)),
            chat("Website", lastMessage = Duration.ofMinutes(5)),
            chat("Trip", lastMessage = Duration.ofDays(8)),
            chat("Empty", lastMessage = null),
        )
        val why = "Recent project chat activity may need an owner, reply, or next step."

        assertEquals(
            listOf(
                PlannerSuggestion.OfProject("Quiet", "Review Quiet", "Active project has not changed in several days."),
                PlannerSuggestion.OfChat("Website", "Respond or act on Website discussion", why),
                PlannerSuggestion.OfChat("Garden", "Respond or act on Garden discussion", why),
            ),
            suggestions(projects = listOf(project("Quiet", changed = Duration.ofDays(6))), chats = chats),
        )
    }

    @Test
    fun withNothingAtAll_nothingIsSuggested() {
        assertEquals(emptyList<PlannerSuggestion>(), suggestions())
    }
}

package com.example.multi.ui.assistant

import androidx.compose.ui.text.font.FontWeight
import com.example.multi.TaskPriority
import com.example.multi.TaskStatus
import com.example.multi.data.assistant.Answer
import com.example.multi.data.assistant.AssistantProblem
import com.example.multi.data.assistant.AssistantState
import com.example.multi.data.assistant.Availability
import com.example.multi.data.assistant.Chat
import com.example.multi.data.assistant.Decision
import com.example.multi.data.assistant.ExistingTask
import com.example.multi.data.assistant.ItemRef
import com.example.multi.data.assistant.Proposal
import com.example.multi.data.assistant.ProposalState
import com.example.multi.data.assistant.ProposalStep
import com.example.multi.data.assistant.TaskEdit
import com.example.multi.data.assistant.Turn
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

/** How the chat puts an answer and its changes (#766) into words. */
class ChatWordsTest {

    private val saturday = LocalDate.of(2026, 12, 19)

    private fun rows(vararg steps: ProposalStep) = steps.toList().toRows(saturday, is24Hour = false, Locale.US)

    private fun newTask(
        makes: String,
        dueDate: LocalDate? = null,
        priority: TaskPriority = TaskPriority.NONE,
        project: ItemRef? = null,
        parent: ItemRef? = null,
        isSuggested: Boolean = false,
    ) = ProposalStep.NewTask(makes, makes, null, dueDate, priority, project, parent, isSuggested)

    @Test
    fun eachChange_isUnderWhatItGoesIn() {
        val garden = ItemRef("Garden", madeBy = "garden")
        val rows = rows(
            ProposalStep.NewProject("garden", "Garden", "Before spring"),
            newTask("Rent", saturday.plusDays(1), TaskPriority.HIGH),
            newTask("Fence", project = garden),
            newTask("Paint", project = garden, parent = ItemRef("Fence", madeBy = "Fence"), isSuggested = true),
            newTask("Sand", project = garden, parent = ItemRef("Paint", madeBy = "Paint")),
            newTask("Brush", project = garden, parent = ItemRef("Sand", madeBy = "Sand")),
        )

        assertEquals(
            listOf(
                "0 New project: Garden ()",
                "1 New task: Fence (Garden)",
                "2 Suggested subtask: Paint (Under Fence)",
                "2 New subtask: Sand (Under Paint)",
                "2 New subtask: Brush (Under Sand)",
                "0 New task: Rent (Personal · Due tomorrow · High priority)",
            ),
            rows.map { "${it.depth} ${it.verb}: ${it.title} (${it.details})" },
        )
        assertEquals("Each row knows its step", listOf(0, 2, 3, 4, 5, 1), rows.map { it.step })
        assertEquals("Before spring", rows.first().text)
    }

    @Test
    fun events_sayWhen() {
        fun event(start: LocalTime?, end: LocalTime?, project: ItemRef? = null) =
            ProposalStep.NewEvent("e", "Dentist", LocalDate.of(2026, 12, 21), start, end, null, project)

        assertEquals(
            listOf(
                "Monday, December 21 · 3:00 PM to 4:30 PM · Home",
                "Monday, December 21 · 3:00 PM",
                "Monday, December 21 · All day",
            ),
            rows(
                event(LocalTime.of(15, 0), LocalTime.of(16, 30), ItemRef("Home")),
                event(LocalTime.of(15, 0), null),
                event(null, null),
            ).map { it.details },
        )
    }

    @Test
    fun changesToATask_sayWhatItWas() {
        val rent = ExistingTask("Pay the rent", "Home", saturday.minusDays(1))
        val (edit, done, trash) = rows(
            ProposalStep.EditTask(
                rent,
                listOf(
                    TaskEdit.Title("Pay the rent", "Pay January's rent"),
                    TaskEdit.Description("By card", null),
                    TaskEdit.DueDate(null, saturday),
                    TaskEdit.Priority(TaskPriority.NONE, TaskPriority.URGENT),
                    TaskEdit.Status(TaskStatus.TODO, TaskStatus.IN_PROGRESS),
                    TaskEdit.Project(ItemRef("Home"), null),
                ),
            ),
            ProposalStep.FinishTask(rent),
            ProposalStep.TrashTask(ExistingTask("Old list", null, null)),
        )

        assertEquals("Change: Pay the rent (Home · Due yesterday)", "${edit.verb}: ${edit.title} (${edit.details})")
        assertEquals(
            listOf(
                EditRow("Title", "Pay the rent", "Pay January's rent"),
                EditRow("Description", "By card", "None"),
                EditRow("Due date", "None", "Today"),
                EditRow("Priority", "None", "Urgent"),
                EditRow("Status", "To do", "In progress"),
                EditRow("Project", "Home", "Personal"),
            ),
            edit.edits,
        )
        assertEquals("Mark as done" to StepTone.DONE, done.verb to done.tone)
        assertEquals("Move to the Trash" to "Personal", trash.verb to trash.details)
    }

    @Test
    fun anAnswer_hasItsParagraphsAndLists() {
        val blocks = answerBlocks(
            """
            ## Today
            You have **2 tasks**,
            and one is overdue:
            - Pay the **rent**
            * Call Mom

            1. Wake up
            12) Sleep
            5 * 3 and a ** b
            """.trimIndent(),
        )

        assertEquals(
            listOf(
                null to "Today",
                null to "You have 2 tasks,\nand one is overdue:",
                "•" to "Pay the rent",
                "•" to "Call Mom",
                "1." to "Wake up",
                "12." to "Sleep",
                null to "5 * 3 and a ** b",
            ),
            blocks.map { it.marker to it.text.text },
        )
        assertEquals(
            listOf("Today", "2 tasks", "rent"),
            blocks.flatMap { block ->
                block.text.spanStyles
                    .filter { it.item.fontWeight == FontWeight.SemiBold }
                    .map { block.text.text.substring(it.start, it.end) }
            },
        )
    }

    @Test
    fun aStepThatIsOver_saysSo() {
        assertEquals("Checked your open tasks", finished("Checking your open tasks"))
        assertEquals("Prepared the changes", finished("Preparing the changes"))
        assertEquals("Something new", finished("Something new"))
    }

    private fun proposal(state: ProposalState, steps: Int = 2, applied: Int = 0, error: String? = null) =
        Proposal("p1", state, List(steps) { newTask("Task $it") }, List(applied) { it }, error, "{}")

    @Test
    fun whatBecameOfTheChanges_isOneSentence() {
        assertEquals("Applied 2 changes", proposal(ProposalState.APPLIED, applied = 2).result())
        assertEquals("Applied 1 of 2 changes", proposal(ProposalState.APPLIED, applied = 1).result())
        assertEquals("Applied 1 change", proposal(ProposalState.APPLIED, steps = 1, applied = 1).result())
        assertEquals("“Rent” is done already.", proposal(ProposalState.FAILED, error = "“Rent” is done already.").result())
        assertEquals("Cancelled. Nothing was changed.", proposal(ProposalState.CANCELLED).result())
    }

    /** What TalkBack says, once each thing is over. */
    @Test
    fun news_areTheAnswer_thenWhatBecameOfIt() {
        fun state(answer: Answer, isAnswering: Boolean = false, decision: Decision? = null, problem: AssistantProblem? = null) =
            AssistantUiState(
                AssistantState(
                    availability = Availability.ON,
                    canWrite = true,
                    chat = Chat(turns = listOf(Turn("Add two", answer))),
                    isAnswering = isAnswering,
                    problem = problem,
                    decision = decision,
                ),
            )
        val pending = Answer(text = "Here they are.", proposal = proposal(ProposalState.PENDING), isDone = true)

        assertEquals("", news(state(pending.copy(isDone = false), isAnswering = true)))
        assertEquals("Here they are. 2 changes to confirm.", news(state(pending)))
        assertEquals("", news(state(pending, decision = Decision("p1", isApplying = true))))
        assertEquals(
            "These changes aren’t on AI Multi any more.",
            news(state(pending, decision = Decision("p1", isApplying = true, problem = AssistantProblem.Gone))),
        )
        assertEquals("Applied 2 changes", news(state(pending.copy(proposal = proposal(ProposalState.APPLIED, applied = 2)))))
        assertEquals(
            "The AI is busy. Nothing is overdue.",
            news(state(Answer(text = "Nothing is overdue.", notice = "The AI is busy.", isDone = true))),
        )
        assertEquals(AssistantProblem.UsedUp.words(), news(state(pending, problem = AssistantProblem.UsedUp)))
    }
}

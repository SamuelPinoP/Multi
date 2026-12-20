package com.example.multi.data.assistant

import com.example.multi.TaskPriority
import com.example.multi.TaskStatus
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalTime

/** What a proposal's steps are, and which of them go together, by AI Multi's rules. */
@RunWith(RobolectricTestRunner::class)
class ProposalTest {

    private fun task(makes: String, project: ItemRef? = null, parent: ItemRef? = null, isSuggested: Boolean = false) =
        ProposalStep.NewTask(makes, makes, null, null, TaskPriority.NONE, project, parent, isSuggested)

    /** The garden, with the fence in it, with the paint under that; a note that only the garden has; and a task of its own. */
    private val steps = listOf(
        ProposalStep.NewProject("garden", "Garden", null),
        task("fence", project = ItemRef("Garden", madeBy = "garden")),
        task("paint", project = ItemRef("Garden", madeBy = "garden"), parent = ItemRef("fence", madeBy = "fence")),
        task("sand", project = ItemRef("Garden", madeBy = "garden"), parent = ItemRef("fence", madeBy = "fence"), isSuggested = true),
        task("rent", project = ItemRef("Home")),
    )

    private fun picked(leftOut: Set<Int>) = steps.choices(leftOut).withIndex().filter { it.value.isPicked }.map { it.index }

    @Test
    fun aStep_needsTheOnesThatMakeWhatItGoesIn_itsTaskFirst() {
        assertEquals(listOf(emptyList(), listOf(0), listOf(1, 0), listOf(1, 0), emptyList()), steps.needs())
    }

    @Test
    fun suggestedOnes_startLeftOut() {
        assertEquals(setOf(3), steps.leftOutAtFirst())
        assertEquals(listOf(0, 1, 2, 4), picked(steps.leftOutAtFirst()))
    }

    @Test
    fun leavingOneOut_leavesOutWhatGoesInIt_andSaysWhatThatNeeds() {
        val leftOut = steps.toggled(steps.leftOutAtFirst(), 1)

        assertEquals(listOf(0, 4), picked(leftOut))
        assertEquals(listOf(null, null, 1, 1, null), steps.choices(leftOut).map { it.needs })
        assertEquals(listOf(4), picked(steps.toggled(steps.leftOutAtFirst(), 0)))
    }

    @Test
    fun pickingOneAgain_bringsBackWhatGoesInIt_butNotWhatIsOnlySuggested() {
        val without = steps.toggled(steps.toggled(steps.leftOutAtFirst(), 2), 1)
        assertEquals(listOf(0, 4), picked(without))

        assertEquals(listOf(0, 1, 2, 4), picked(steps.toggled(without, 1)))
        assertEquals("A suggested one is picked by itself", listOf(0, 1, 2, 3, 4), picked(steps.toggled(steps.leftOutAtFirst(), 3)))
    }

    @Test
    fun aStepOfANewKind_isNeverPicked() {
        val steps = listOf(ProposalStep.Unknown(makes = "new-1"), task("a", project = ItemRef("New", madeBy = "new-1")))

        assertEquals(setOf(0), steps.leftOutAtFirst())
        assertEquals(setOf(0), steps.toggled(setOf(0), 0))
        assertEquals(listOf(StepChoice(false, null), StepChoice(false, 0)), steps.choices(steps.leftOutAtFirst()))
    }

    private fun read(vararg steps: String): List<ProposalStep> = JSONObject(
        """{"id":"p1","state":"pending","expiresAt":"2026-12-19T18:00:00.000Z","applied":[],"links":[],"error":null,""" +
            """"steps":[${steps.joinToString()}]}""",
    ).toProposal().steps

    @Test
    fun everyKindOfStep_isRead() {
        val rent = ExistingTask("Pay the rent", "Home", LocalDate.of(2026, 12, 1))
        val rentJson = """{"id":"t1","name":"Pay the rent","project":"Home","dueDate":"2026-12-01"}"""

        assertEquals(
            listOf(
                ProposalStep.NewProject("new-1", "Garden", "Before spring"),
                ProposalStep.NewTask(
                    "new-2", "Fix the fence", "With Sam", LocalDate.of(2026, 12, 20), TaskPriority.HIGH,
                    ItemRef("Garden", madeBy = "new-1"), ItemRef("Repairs"), isSuggested = true,
                ),
                ProposalStep.NewEvent("new-3", "Dentist", LocalDate.of(2026, 12, 21), LocalTime.of(15, 0), LocalTime.of(16, 0), null, null),
                ProposalStep.NewEvent("new-4", "Holiday", LocalDate.of(2026, 12, 25), null, null, null, ItemRef("Home")),
                ProposalStep.NewNote("new-5", "Wifi", "The password is on the router", null),
                ProposalStep.EditTask(
                    rent,
                    listOf(
                        TaskEdit.Title("Pay the rent", "Pay January's rent"),
                        TaskEdit.Description(null, "By card"),
                        TaskEdit.DueDate(LocalDate.of(2026, 12, 1), null),
                        TaskEdit.Priority(TaskPriority.NONE, TaskPriority.URGENT),
                        TaskEdit.Status(TaskStatus.TODO, TaskStatus.IN_PROGRESS),
                        TaskEdit.Project(ItemRef("Home"), ItemRef("Garden", madeBy = "new-1")),
                    ),
                ),
                ProposalStep.FinishTask(rent),
                ProposalStep.TrashTask(rent),
            ),
            read(
                """{"kind":"create_project","ref":"new-1","name":"Garden","description":"Before spring"}""",
                """{"kind":"create_task","ref":"new-2","title":"Fix the fence","description":"With Sam","dueDate":"2026-12-20",
                    "priority":"HIGH","project":{"ref":"new-1","name":"Garden"},"parent":{"id":"t9","name":"Repairs"},"suggested":true}""",
                """{"kind":"create_event","ref":"new-3","title":"Dentist","date":"2026-12-21","startTime":"15:00","endTime":"16:00",
                    "description":null,"project":null}""",
                """{"kind":"create_event","ref":"new-4","title":"Holiday","date":"2026-12-25","startTime":null,"endTime":null,
                    "description":null,"project":{"id":"p2","name":"Home"}}""",
                """{"kind":"create_note","ref":"new-5","title":"Wifi","content":"The password is on the router","project":null}""",
                """{"kind":"update_task","task":$rentJson,"changes":[
                    {"field":"title","from":"Pay the rent","to":"Pay January's rent"},
                    {"field":"description","from":null,"to":"By card"},
                    {"field":"dueDate","from":"2026-12-01","to":null},
                    {"field":"priority","from":"NONE","to":"URGENT"},
                    {"field":"status","from":"TODO","to":"IN_PROGRESS"},
                    {"field":"project","from":{"id":"p2","name":"Home"},"to":{"ref":"new-1","name":"Garden"}}]}""",
                """{"kind":"complete_task","task":$rentJson}""",
                """{"kind":"trash_task","task":$rentJson}""",
            ),
        )
    }

    @Test
    fun whatANewerAiMultiProposes_cantBeShown() {
        val steps = read(
            """{"kind":"share_project","ref":"new-1","with":"sam"}""",
            """{"kind":"update_task","task":{"id":"t1","name":"Rent","project":null,"dueDate":null},
                "changes":[{"field":"color","from":"red","to":"blue"}]}""",
        )

        assertTrue(steps.toString(), steps.all { it is ProposalStep.Unknown })
    }
}

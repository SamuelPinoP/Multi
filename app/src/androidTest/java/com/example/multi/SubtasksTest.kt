package com.example.multi

import android.Manifest
import android.os.Build
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.multi.data.EventDatabase
import com.example.multi.data.ProjectMemberEntity
import com.example.multi.data.RoomTasksRepository
import com.example.multi.data.SharedDraftStore
import com.example.multi.di.ServiceLocator
import com.example.multi.util.LastVisitedPreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A task's subtasks in its sheet, and who a task in a shared project is assigned to (#855), in the whole app. */
@RunWith(AndroidJUnit4::class)
class SubtasksTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var database: EventDatabase
    private lateinit var tasks: RoomTasksRepository
    private var app: ActivityScenario<MainActivity>? = null

    private val titleBox = hasContentDescription("Title") and hasSetTextAction()
    private val newSubtask = hasContentDescription("Add a subtask") and hasSetTextAction()
    private val save = hasText("Save") and hasClickAction()

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context)
        database = Room.inMemoryDatabaseBuilder(context, EventDatabase::class.java).build()
        tasks = RoomTasksRepository(database, ServiceLocator.provideAttachedFiles(context))
        ServiceLocator.setTasksRepository(tasks)
        context.getSharedPreferences(DRAFTS_FILE, 0).edit().clear().commit()
        ServiceLocator.setDraftStore(SharedDraftStore(context, DRAFTS_FILE))
    }

    @After
    fun tearDown() {
        app?.close()
        ServiceLocator.setTasksRepository(null)
        ServiceLocator.setDraftStore(null)
        database.close()
    }

    private fun waitFor(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) {
        try {
            composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty()
        } catch (e: IllegalStateException) {
            false // The app hasn't drawn yet.
        }
    }

    private fun waitUntilGone(node: SemanticsMatcher) = composeRule.waitUntil(TIMEOUT_MS) {
        composeRule.onAllNodes(node).fetchSemanticsNodes().isEmpty()
    }

    /** A task or a subtask with this title, as TalkBack reads it, with these [words] after it. */
    private fun row(title: String, words: String = "") =
        SemanticsMatcher("the row of $title, with “$words”") { node ->
            node.config.getOrElseNullable(SemanticsProperties.ContentDescription) { null }.orEmpty()
                .any { it.startsWith("$title, ") && words in it }
        } and hasClickAction()

    /** What the sheet says over the subtasks: how many are done. */
    private fun progress(words: String) = hasContentDescription("Subtasks") and hasContentDescription(words)

    /** Opens the Tasks tab, once it lists the task [title]. */
    private fun openTasks(title: String) {
        app = ActivityScenario.launch(MainActivity::class.java)
        val tab = hasText("Tasks") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        waitFor(tab)
        composeRule.onNode(tab).tap()
        waitFor(row(title))
    }

    private fun open(title: String) = composeRule.onNode(row(title)).tap()

    private fun saved(): Map<String, Task> = runBlocking { tasks.observeTasks().first().associateBy { it.title } }

    @Test
    fun subtasks_areAdded_checkedOff_edited_andDeletedInTheirTasksSheet() {
        val trip = runBlocking { tasks.insert(Task(title = "Plan the trip")) }
        openTasks("Plan the trip")
        open("Plan the trip")

        waitFor(newSubtask)
        composeRule.onNode(newSubtask).tap()
        composeRule.onNode(newSubtask).performTextInput("Book the hotel")
        composeRule.onNode(newSubtask).performImeAction()
        waitFor(row("Book the hotel"))
        composeRule.onNode(newSubtask).assertIsFocused().performTextInput("Pack the bags")
        composeRule.onNode(hasText("Add") and hasClickAction()).tap()
        waitFor(row("Pack the bags"))
        waitFor(progress("0 of 2 done"))
        assertEquals("", composeRule.onNode(newSubtask).fetchSemanticsNode().config[SemanticsProperties.EditableText].text)

        // The list under the sheet has rings too.
        val ring = composeRule.onNode(isToggleable() and hasAnyAncestor(row("Book the hotel")))
        ring.tap()
        waitFor(progress("1 of 2 done"))
        ring.assertIsOn()

        // A subtask has a sheet of its own, which says what it's part of and has no subtasks or project.
        open("Pack the bags")
        waitFor(hasText("Edit subtask"))
        composeRule.onNode(hasText("Subtask of Plan the trip")).assertExists()
        composeRule.onNode(newSubtask).assertDoesNotExist()
        composeRule.onNode(hasContentDescription("Project: none")).assertDoesNotExist()
        composeRule.onNode(titleBox).performTextReplacement("Pack two bags")
        composeRule.onNode(save).tap()
        waitFor(row("Pack two bags"))

        open("Pack two bags")
        waitFor(hasText("Edit subtask"))
        composeRule.onNode(hasContentDescription("Move to the trash")).tap()
        waitFor(progress("1 of 1 done"))
        val undo = hasText("Undo") and hasClickAction()
        waitFor(undo)
        composeRule.waitForIdle()
        val (message, button) = listOf(undo, save).map { composeRule.onNode(it).fetchSemanticsNode().boundsInRoot }
        assertTrue("$message covers Save, which is at $button", message.bottom < button.top - with(composeRule.density) { 24.dp.toPx() })
        composeRule.onNode(undo).tap()
        waitFor(progress("1 of 2 done"))

        composeRule.onNode(hasContentDescription("Close")).tap()
        waitUntilGone(newSubtask)
        waitFor(row("Plan the trip", "1 of 2 subtasks done"))
        composeRule.onNode(row("Pack two bags")).assertDoesNotExist()
        val parent = runBlocking { tasks.getTask(trip) }!!.uuid
        assertEquals(mapOf("Plan the trip" to null, "Book the hotel" to parent, "Pack two bags" to parent), saved().mapValues { it.value.parentUuid })
    }

    /** The second tap comes while the subtask's sheet slides away, and its task's comes up under the finger. */
    @Test
    fun tappingDeleteTwice_onASubtask_leavesItsTask() {
        runBlocking {
            val trip = tasks.getTask(tasks.insert(Task(title = "Plan the trip")))!!
            tasks.insert(Task(title = "Book the hotel", parentUuid = trip.uuid))
        }
        openTasks("Plan the trip")
        open("Plan the trip")
        waitFor(row("Book the hotel"))
        open("Book the hotel")
        waitFor(hasText("Edit subtask"))

        val delete = composeRule.onNode(hasContentDescription("Move to the trash")).fetchSemanticsNode()
        instrumentation.runOnMainSync {
            val click = delete.config[SemanticsActions.OnClick].action!!
            click()
            click()
        }

        waitFor(newSubtask)
        waitUntilGone(row("Book the hotel"))
        composeRule.waitForIdle()
        assertEquals(setOf("Plan the trip"), saved().keys)
        composeRule.onNode(newSubtask).assertExists()
    }

    @Test
    fun aTaskInASharedProject_isAssignedToOneOfItsPeople_orToNobody() {
        runBlocking {
            val home = tasks.insertProject(Project(uuid = "", name = "Home", color = null))
            database.syncDao().saveMembers(listOf(ProjectMemberEntity(home.uuid, "m1", "Ana"), ProjectMemberEntity(home.uuid, "m2", "Leo")))
            tasks.insert(Task(title = "Fix the sink", projectUuid = home.uuid))
        }
        openTasks("Fix the sink")
        open("Fix the sink")

        waitFor(hasContentDescription("Assignee: none"))
        composeRule.onNode(hasContentDescription("Assignee: none")).tap()
        waitFor(hasText("Leo"))
        composeRule.onNode(hasText("Leo") and hasClickAction()).tap()
        waitFor(hasContentDescription("Assignee: Leo"))
        composeRule.onNode(save).tap()
        waitFor(row("Fix the sink", "assigned to Leo"))
        assertEquals("m2", saved().getValue("Fix the sink").assigneeId)

        open("Fix the sink")
        waitFor(hasContentDescription("Assignee: Leo"))
        composeRule.onNode(hasContentDescription("Assignee: Leo")).tap()
        waitFor(hasText("Unassigned"))
        composeRule.onNode(hasText("Unassigned") and hasClickAction()).tap()
        waitFor(hasContentDescription("Assignee: none"))
        composeRule.onNode(save).tap()
        waitUntilGone(save)
        composeRule.waitUntil(TIMEOUT_MS) { saved().getValue("Fix the sink").assigneeId == null }
    }

    private companion object {
        const val DRAFTS_FILE = "subtasks-test"
        const val TIMEOUT_MS = 15_000L
    }
}

package com.example.multi

import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.data.attachments.Attachment
import com.example.multi.data.attachments.FileState
import com.example.multi.ui.attachments.AddFilesButton
import com.example.multi.ui.attachments.AttachmentActions
import com.example.multi.ui.attachments.FilePickers
import com.example.multi.ui.attachments.FilesRow
import com.example.multi.ui.projects.ProjectsScreen
import com.example.multi.ui.projects.ProjectsUiState
import com.example.multi.ui.projects.projectSections
import com.example.multi.ui.tasks.TasksScreen
import com.example.multi.ui.tasks.TasksUiState
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * The buttons that start something new, and those that share or delete the notes selected, as a screen reader finds
 * them (#800): each has its name and its click on one node of the merged semantics tree, which is what TalkBack reads.
 * A button can lose either and still look right and take taps: Material hides the text of its extended floating
 * button, and `clearAndSetSemantics` on a button itself takes its click away.
 */
@RunWith(AndroidJUnit4::class)
class ButtonNamesTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val pressed = mutableListOf<String>()

    private fun show(content: @Composable () -> Unit) = composeRule.setContent { MultiTheme(content = content) }

    /** Presses the button that TalkBack calls [name], as TalkBack does: by its click, not by its place on the screen. */
    private fun press(name: String) {
        val button = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button) and hasClickAction()
        composeRule.onNode((hasContentDescription(name) or hasText(name)) and button)
            .performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun assertPressed(vararg names: String) = composeRule.runOnIdle { assertEquals(names.toList(), pressed) }

    @Test
    fun plusNote_atTheTopOfNotes_isAButtonCalledNewNote() {
        show {
            NotesHeader(
                showsTitle = true,
                summary = "12 notes",
                showsActions = true,
                canRecordVoiceNotes = true,
                onNewNote = { pressed += "New note" },
                onNewVoiceNote = { pressed += "New voice note" },
                onImport = {},
                onOpenTrash = {},
            )
        }

        press("New note")
        press("New voice note")

        assertPressed("New note", "New voice note")
    }

    @Test
    fun shareAndDelete_whileNotesAreSelected_areButtonsWithTheirNames() {
        show { SelectionBar(count = 2, onClose = { pressed += "Stop selecting" }, onShare = {}, onDelete = { pressed += "Delete" }) }

        press("Delete")
        press("Stop selecting")
        press("Share")

        composeRule.onNodeWithText("Word (.docx)").assertExists() // The menu that Share opens.
        assertPressed("Delete", "Stop selecting")
    }

    @Test
    fun newProject_atTheBottomOfProjects_isAButtonWithItsName() {
        showProjects(Project("home", "Home", LabelColor.BLUE.value))

        press("New project")

        assertPressed("New project")
    }

    @Test
    fun newProject_onTheEmptyPage_isAButtonWithItsName() {
        showProjects()

        press("Create your first project")

        assertPressed("New project")
    }

    @Test
    fun newTask_onTheEmptyPageOfAProject_isAButtonWithItsName() {
        show {
            TasksScreen(
                state = TasksUiState(today = LocalDate.now(), isLoading = false),
                onNewTask = { pressed += "New task" },
                onOpenTask = {},
                onToggleDone = {},
                onProjectFilter = {},
                onLabelFilter = {},
                onClearFilters = {},
                onRetry = {},
                isOneProject = true,
            )
        }

        press("Add your first task")

        assertPressed("New task")
    }

    @Test
    fun aFilesMenu_isAButtonWithTheFilesName_andSoIsWhatItOffers() {
        val roses = Attachment("1", "roses.jpg", "image/jpeg", size = 512, state = FileState.Here(), isShared = true)
        val actions = object : AttachmentActions {
            override fun get(file: Attachment) = Unit
            override fun removeFromPhone(file: Attachment) {
                pressed += "Remove ${file.name}"
            }
            override fun askToDelete(file: Attachment) {
                pressed += "Delete ${file.name}"
            }
            override fun clearProblem(file: Attachment) = Unit
        }
        show { FilesRow(listOf(roses), actions, onOpen = {}, canEdit = true, margin = 16.dp) }

        press("More actions for roses.jpg")
        composeRule.onNodeWithText("Remove from this phone").performSemanticsAction(SemanticsActions.OnClick)
        press("More actions for roses.jpg")
        composeRule.onNodeWithText("Delete").performSemanticsAction(SemanticsActions.OnClick)

        assertPressed("Remove roses.jpg", "Delete roses.jpg")
    }

    @Test
    fun thePaperclipOnANote_isAButtonCalledAddFiles() {
        show { AddFilesButton(FilePickers(pickPhotos = { pressed += "Photos" }, pickFiles = { pressed += "Files" })) }

        press("Add files")
        composeRule.onNodeWithText("Photos and videos").performSemanticsAction(SemanticsActions.OnClick)
        press("Add files")
        composeRule.onNodeWithText("Files").performSemanticsAction(SemanticsActions.OnClick)

        assertPressed("Photos", "Files")
    }

    private fun showProjects(vararg projects: Project) = show {
        ProjectsScreen(
            state = ProjectsUiState(sections = projectSections(projects.toList(), tasks = emptyList()), isLoading = false),
            onNewProject = { pressed += "New project" },
            onOpenProject = {},
            onOpenChat = {},
            onDraftChange = {},
            onSave = {},
            onDiscard = {},
            onCloseEditor = {},
            onUndo = {},
            onMessageShown = {},
            onRetry = {},
        )
    }
}

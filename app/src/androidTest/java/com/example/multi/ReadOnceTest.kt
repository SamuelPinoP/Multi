package com.example.multi

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.multi.data.SearchWords
import com.example.multi.data.assistant.ExistingTask
import com.example.multi.data.assistant.Proposal
import com.example.multi.data.assistant.ProposalState
import com.example.multi.data.assistant.ProposalStep
import com.example.multi.data.assistant.TaskEdit
import com.example.multi.data.assistant.toggled
import com.example.multi.data.attachments.Attachment
import com.example.multi.data.attachments.AttachmentsRepository
import com.example.multi.data.attachments.FileState
import com.example.multi.data.attachments.FilesOf
import com.example.multi.data.attachments.MissingReason
import com.example.multi.data.chats.ChatAvailability
import com.example.multi.data.chats.ChatFile
import com.example.multi.data.chats.ChatFileStates
import com.example.multi.data.chats.ChatMessage
import com.example.multi.data.chats.LastMessage
import com.example.multi.data.chats.ProjectChat
import com.example.multi.ui.aibar.AiBarSheet
import com.example.multi.ui.aibar.AiBarUiState
import com.example.multi.ui.aibar.PhoneCardActions
import com.example.multi.ui.assistant.AssistantUiState
import com.example.multi.ui.assistant.ChatActions
import com.example.multi.ui.assistant.ProposalCard
import com.example.multi.ui.attachments.AttachmentActions
import com.example.multi.ui.attachments.AttachmentsSection
import com.example.multi.ui.attachments.AttachmentsViewModel
import com.example.multi.ui.attachments.FilesRow
import com.example.multi.ui.chats.ChatRow
import com.example.multi.ui.chats.ChatsScreen
import com.example.multi.ui.chats.ChatsUiState
import com.example.multi.ui.chats.FileActions
import com.example.multi.ui.chats.MessageActions
import com.example.multi.ui.chats.MessageBubble
import com.example.multi.ui.chats.shortTime
import com.example.multi.ui.components.rememberMessages
import com.example.multi.ui.home.HomeActions
import com.example.multi.ui.home.HomeScreen
import com.example.multi.ui.home.HomeUiState
import com.example.multi.ui.home.NextEvent
import com.example.multi.ui.home.NowAndNext
import com.example.multi.ui.navigation.AppMenu
import com.example.multi.ui.navigation.AppMenuActions
import com.example.multi.ui.navigation.MenuProject
import com.example.multi.ui.navigation.MenuState
import com.example.multi.ui.navigation.Section
import com.example.multi.ui.navigation.WhoIsSignedIn
import com.example.multi.ui.planner.PlannerSuggestion
import com.example.multi.ui.projects.ProjectsScreen
import com.example.multi.ui.projects.ProjectsUiState
import com.example.multi.ui.projects.projectSections
import com.example.multi.ui.search.SearchField
import com.example.multi.ui.search.SearchGroup
import com.example.multi.ui.search.SearchKind
import com.example.multi.ui.search.SearchScreen
import com.example.multi.ui.search.SearchUiState
import com.example.multi.ui.search.TaskResult
import com.example.multi.ui.tasks.LabelManagerDialog
import com.example.multi.ui.tasks.LabelPickerDialog
import com.example.multi.ui.tasks.SubtaskActions
import com.example.multi.ui.tasks.TaskDraft
import com.example.multi.ui.tasks.TaskEditorSheet
import com.example.multi.ui.tasks.TaskFamily
import com.example.multi.ui.tasks.TaskOrganizer
import com.example.multi.ui.tasks.TasksScreen
import com.example.multi.ui.tasks.TasksUiState
import com.example.multi.ui.tasks.taskSections
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.trash.TrashActions
import com.example.multi.ui.trash.TrashKind
import com.example.multi.ui.trash.TrashScreen
import com.example.multi.ui.trash.TrashUiState
import com.example.multi.ui.trash.trashItems
import com.example.multi.util.formatTime
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * What TalkBack says where it isn't just the text on the screen, each word once (#836): "Upcoming, 14 tasks" for
 * UPCOMING 14. TalkBack reads a row's description and then every text in the row, so a description that stands for
 * those texts is heard twice, although the row looks right and takes taps.
 *
 * The rows also keep what else TalkBack needs: the click, the heading, and whether it's selected or folded.
 */
@RunWith(AndroidJUnit4::class)
class ReadOnceTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val today = LocalDate.of(2026, 12, 7)
    private val home = Project("home", "Home", LabelColor.TEAL.value)
    private val bills = Label("bills", "Bills", LabelColor.BLUE.value)

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    /** What a double tap opened, in order. */
    private val opened = mutableListOf<String>()

    private fun show(content: @Composable () -> Unit) = composeRule.setContent { MultiTheme(content = content) }

    /**
     * What TalkBack reads here: a description in place of this node's own text, then the same of what is inside. A
     * button inside, such as Restore in a row of the trash, is a stop of its own.
     */
    private fun SemanticsNode.words(): List<String> {
        val own = config.getOrNull(SemanticsProperties.ContentDescription)
            ?: config.getOrNull(SemanticsProperties.Text)?.map { it.text }
        val inside = if (config.isClearingSemantics) emptyList() else children.filterNot { it.config.isMergingSemanticsOfDescendants }
        return own.orEmpty() + inside.flatMap { it.words() }
    }

    private fun SemanticsNode.said(): String = words().joinToString(", ")

    /** Finds what TalkBack stops at and starts to read as [words], and checks that it says nothing after them. */
    private fun assertSaid(words: String): SemanticsNodeInteraction {
        val stop = SemanticsMatcher("TalkBack says \"$words\"") {
            it.config.isMergingSemanticsOfDescendants && it.said().startsWith(words)
        }
        val node = composeRule.onNode(stop, useUnmergedTree = true)
        assertEquals(words, node.fetchSemanticsNode().said())
        return node
    }

    /** A double tap in TalkBack, which presses the click and not a place on the screen. */
    private fun SemanticsNodeInteraction.press() = performSemanticsAction(SemanticsActions.OnClick)

    private fun assertOpened(vararg what: String) = composeRule.runOnIdle { assertEquals(what.toList(), opened) }

    private fun isButton() = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    private fun hasState(state: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, state)

    private fun showProjects() = show {
        ProjectsScreen(
            state = ProjectsUiState(
                sections = projectSections(listOf(home), tasks = listOf(task("Pay the rent"), task("Water the plants"))),
                isLoading = false,
                withChat = setOf(home.uuid),
            ),
            onNewProject = {},
            onOpenProject = { opened += it.name },
            onOpenChat = { opened += "Chat of ${it.name}" },
            onDraftChange = {},
            onSave = {},
            onDiscard = {},
            onCloseEditor = {},
            onUndo = {},
            onMessageShown = {},
            onRetry = {},
        )
    }

    private fun task(title: String, due: LocalDate? = null, status: TaskStatus = TaskStatus.TODO) =
        Task(id = title.hashCode().toLong(), title = title, dueDate = due, status = status, projectUuid = home.uuid)

    private fun showTasks() {
        val tasks = listOf(
            task("Pay the rent", due = today.plusDays(3)),
            task("Water the plants", due = today.plusDays(4)),
            task("Call Ana", status = TaskStatus.DONE),
        )
        show {
            TasksScreen(
                state = TasksUiState(
                    sections = taskSections(tasks, today),
                    today = today,
                    isLoading = false,
                    tasks = tasks,
                    labels = listOf(bills),
                    projects = listOf(home),
                ),
                onNewTask = {},
                onOpenTask = {},
                onToggleDone = {},
                onProjectFilter = {},
                onLabelFilter = {},
                onClearFilters = {},
                onRetry = {},
            )
        }
    }

    @Test
    fun aProject_saysItsNameAndItsOpenTasks_andOpens() {
        showProjects()

        assertSaid("Home, 2 open tasks").press()
        assertSaid("Open the chat of Home").assert(isButton()).press()

        assertOpened("Home", "Chat of Home")
    }

    @Test
    fun aChatInTheList_saysItsLastMessageAndHowManyAreNew_andOpens() {
        val last = LastMessage("Ana Ruiz", isMine = false, "Copy is ready", files = 0, at = System.currentTimeMillis())
        val time = shortTime(last.at, ZonedDateTime.now(), DateFormat.is24HourFormat(context))
        val chats = listOf(ProjectChat("site", "Website", null, unread = 2, last), ProjectChat("trip", "Trip", null))
        show {
            ChatsScreen(
                state = ChatsUiState(ChatAvailability.ON, chats, isLoading = false),
                onOpen = { opened += it.name },
                onRetry = {},
                onSignIn = {},
                onOpenProjects = {},
            )
        }

        assertSaid("Website, $time, Ana: Copy is ready, 2 new").press()
        assertSaid("Trip, No messages yet").press()

        assertOpened("Website", "Trip")
    }

    /** Its menu opens by holding it, so TalkBack has the menu's choices as actions. */
    @Test
    fun aMessageInAChat_saysWhoWroteItWhenAndWhat_andHasItsMenuAsActions() {
        val others = ChatMessage("a", "ana", "Ana Ruiz", isMine = false, "Copy is ready", createdAt = 0)
        val mine = ChatMessage("b", "sam", "Sam", isMine = true, "On my way", createdAt = 0, isEdited = true)
        show {
            Column {
                listOf(others, mine).forEach {
                    MessageBubble(
                        ChatRow.Message(it, isFirst = true), time = "4:05 PM", canWrite = true,
                        MessageActions(
                            onCopy = { opened += "Copied ${it.id}" },
                            onEdit = { opened += "Edit ${it.id}" },
                            onDelete = { opened += "Delete ${it.id}" },
                            onSendAgain = {},
                        ),
                        FileActions(ChatFileStates(), { false }, { _, _ -> }),
                    )
                }
            }
        }

        fun SemanticsNodeInteraction.actions() = fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Copy text"), assertSaid("Ana Ruiz, 4:05 PM, Copy is ready").actions().map { it.label })
        val actions = assertSaid("You, 4:05 PM, edited, On my way").actions()
        composeRule.runOnUiThread { actions.forEach { it.action() } }

        assertOpened("Copied b", "Edit b", "Delete b")
        composeRule.onNode(hasText("Ana Ruiz"), useUnmergedTree = true).assertDoesNotExist()
    }

    /** With its text or without: the message comes first, and then one file after the other. */
    @Test
    fun filesInAChat_sayWhatTheyAre_afterTheirMessage_andOpen() {
        val files = listOf(
            ChatFile("1", "roses.jpg", "image/jpeg", 2_400_000), ChatFile("2", "garden.mp4", "video/mp4", 48_000_000),
            ChatFile("3", "Contract.pdf", "application/pdf", 640_000),
        )
        val states = ChatFileStates(here = mapOf("1" to File("roses.jpg")), coming = mapOf("3" to 0.4f))
        val withText = ChatMessage("a", "ana", "Ana Ruiz", isMine = false, "Have a look", createdAt = 0, files = files)
        val without = withText.copy(id = "b", text = "", files = files.take(1), author = "Leo Park")
        show {
            Column {
                listOf(withText, without).forEach { message ->
                    MessageBubble(
                        ChatRow.Message(message, isFirst = false), time = "4:05 PM", canWrite = true, MessageActions({}, {}, {}, {}),
                        FileActions(states, { false }, { id, index -> opened += "$index of $id" }),
                    )
                }
            }
        }

        assertSaid("Ana Ruiz, 4:05 PM, Have a look, 3 files")
        assertSaid("Leo Park, 4:05 PM, 1 file")
        assertSaid("garden.mp4, MP4 video · 45.8 MB, Not on this phone yet. Tap to get it").assert(isButton()).press()
        assertSaid("Contract.pdf, PDF document · 625.0 KB, Getting it…")
        assertOpened("1 of a")
    }

    @Test
    fun aTitleOnProjects_saysItsStatusAndHowManyThereAre_asAHeading() {
        showProjects()

        assertSaid("Active, 1 project").assert(isHeading())
    }

    @Test
    fun aTitleOnTasks_saysItsGroupAndHowManyThereAre_asAHeading() {
        showTasks()

        assertSaid("Upcoming, 2 tasks").assert(isHeading())
    }

    /** The sheet of a task with two subtasks, one of them done. */
    private fun showSubtasks() {
        val trip = task("Plan the trip").copy(uuid = "trip")
        val hotel = task("Book the hotel", status = TaskStatus.DONE).copy(parentUuid = "trip", assigneeId = "ana")
        val bags = task("Pack the bags").copy(parentUuid = "trip")
        val shared = home.copy(members = listOf(ProjectMember("ana", "Ana")))
        show {
            TaskEditorSheet(
                draft = TaskDraft.of(trip),
                today = today,
                labels = emptyList(),
                projects = listOf(shared),
                organizer = NoOrganizer,
                onChange = {},
                onSave = {},
                onDiscard = {},
                onClose = {},
                onMoveToTrash = {},
                saved = trip,
                family = TaskFamily(listOf(trip, hotel, bags), listOf(shared)),
                subtaskActions = object : SubtaskActions {
                    override fun addSubtask(title: String, onFailure: () -> Unit) = Unit
                    override fun toggleSubtask(subtask: Task) = Unit
                    override fun openSubtask(subtask: Task) {
                        opened += subtask.title
                    }
                    override fun openParent() = Unit
                },
            )
        }
    }

    @Test
    fun theSubtasksInASheet_sayHowManyAreDone_asAHeading_andEachItsDetails_andOpens() {
        showSubtasks()
        assertSaid("Subtasks, 1 of 2 done").assert(isHeading())

        assertSaid("Book the hotel, no due date, no priority, done, assigned to Ana").press()

        assertOpened("Book the hotel")
    }

    private val roses = Attachment("1", "roses.jpg", "image/jpeg", size = 512, state = FileState.Here())
    private val contract =
        Attachment("2", "Rent contract.pdf", "application/pdf", size = 512, state = FileState.Missing(MissingReason.Waiting))
    private val garden = Attachment("3", "garden.mp4", "video/mp4", size = 512, state = FileState.Coming(0.5f))

    @Test
    fun theFilesOnATaskOrANote_sayWhatTheyAreAndHowTheyAre_andOpenOrCome() {
        val actions = object : AttachmentActions {
            override fun get(file: Attachment) {
                opened += "Get ${file.name}"
            }
            override fun removeFromPhone(file: Attachment) = Unit
            override fun askToDelete(file: Attachment) = Unit
            override fun clearProblem(file: Attachment) = Unit
        }
        show { FilesRow(listOf(roses, contract, garden), actions, onOpen = { opened += it.name }, canEdit = true, margin = 16.dp) }

        assertSaid("roses.jpg, JPG image · 512 B").assert(isButton()).press()
        assertSaid("Rent contract.pdf, Waiting for a device that has this file").assert(isButton()).press()
        assertSaid("garden.mp4, MP4 video · 512 B, Getting it…")

        assertOpened("roses.jpg", "Get Rent contract.pdf")
    }

    @Test
    fun theFilesOnATask_sayHowManyThereAre_asAHeading() {
        val viewModel = AttachmentsViewModel(object : AttachmentsRepository {
            override fun observeFilesOn(item: FilesOf) = flowOf(listOf(roses, contract))
            override suspend fun add(item: FilesOf, picked: List<String>) = emptyList<String>()
            override suspend fun get(uuid: String): MissingReason? = null
            override suspend fun removeFromPhone(uuid: String) = true
            override suspend fun delete(uuid: String) = Unit
            override suspend fun clearProblem(uuid: String) = Unit
        })
        show { AttachmentsSection(FilesOf.task("trip"), viewModel) }

        assertSaid("Attachments, 2 files").assert(isHeading())
        assertSaid("Add files").assert(isButton())
    }

    @Test
    fun doneOnTasks_saysHowManyThereAre_asAHeadingThatUnfolds() {
        showTasks()

        assertSaid("Done, 1 task").assert(isHeading()).assert(isButton()).assert(hasState("Folded")).press()

        assertSaid("Done, 1 task").assert(hasState("Shown"))
    }

    @Test
    fun theFiltersOnTasks_sayWhatTheyFilterAndWhatTheyShow_andOpen() {
        showTasks()
        assertSaid("Filter by project: Project").assert(isButton())

        assertSaid("Filter by label: Labels").assert(isButton()).press()

        composeRule.onNodeWithText("Filter by label").assertExists() // The title of what it opens.
    }

    @Test
    fun thePagesInTheMenu_sayWhatTheirNumbersCount_andWhichOneIsInFront() {
        showMenu(MenuState(openTasks = 16, unreadChats = 2, trash = 3), current = Section.TASKS)

        assertSaid("Home").assertIsNotSelected()
        assertSaid("Tasks, 16 open").assertIsSelected()
        assertSaid("Chats, 2 with new messages").assertIsNotSelected().press()
        assertSaid("AI").assertIsNotSelected().press()
        assertSaid("Trash, 3 items").assertIsNotSelected().press()
        assertSaid("Work").assert(isHeading())
        assertOpened("Chats", "AI", "Trash")
    }

    @Test
    fun aNumberOfNone_isNotSaid_andOneItemInTheTrash_isOne() {
        showMenu(MenuState(unreadChats = 0, trash = 1), current = Section.TRASH)

        assertSaid("Tasks")
        assertSaid("Chats")
        assertSaid("Trash, 1 item").assertIsSelected()
    }

    @Test
    fun aProjectInTheMenu_saysItsTasksAndItsNews_andItsArrowWhetherItsPagesShow() {
        val projects = listOf(
            MenuProject("site", "Website relaunch", LabelColor.TEAL.value, openTasks = 7, unreadChat = 1),
            MenuProject("trip", "Trip", null, openTasks = 1, unreadChat = 2),
        )
        showMenu(MenuState(projects = projects, activeProjects = 12), openProjects = setOf("trip"))

        assertSaid("Website relaunch, 7 open tasks, 1 unread chat message").assert(isButton()).press()
        assertSaid("Website relaunch pages").assert(isButton()).assert(hasState("Hidden")).press()
        // With its chat in view, which says it.
        assertSaid("Trip, 1 open task")
        assertSaid("Trip pages").assert(hasState("Shown")).press()
        assertSaid("Chat, 2 unread").assert(isButton()).press()
        assertSaid("Projects").assert(isHeading()).assert(isButton()).press()
        assertSaid("Create a project").assert(isButton()).press()
        assertSaid("All 12 projects").assert(isButton())
        assertOpened("Project site", "site: true", "trip: false", "Chat trip", "Projects", "New project")
    }

    @Test
    fun theAccountInTheMenu_saysWhoseItIs_andOpens() {
        showMenu(signedIn = WhoIsSignedIn.Person("Ana Ruiz", "ana-1"))

        assertSaid("Ana Ruiz, Settings and theme").assert(isButton()).press()

        assertOpened("Account")
    }

    @Test
    fun theAccountInTheMenu_saysThatNobodyIsSignedIn_asOneButton() {
        showMenu(signedIn = WhoIsSignedIn.Nobody)

        assertSaid("Not signed in, Only on this phone, Sign in").assert(isButton()).press()

        assertOpened("Account")
    }

    private fun showMenu(
        state: MenuState = MenuState(),
        current: Section = Section.HOME,
        openProjects: Set<String> = emptySet(),
        signedIn: WhoIsSignedIn? = null,
    ) = show {
        AppMenu(
            state = state,
            current = current,
            openProjects = openProjects,
            offersAi = true,
            signedIn = signedIn,
            actions = AppMenuActions(
                onOpen = { opened += it.label },
                onNewTask = { opened += "New task" },
                onNewProject = { opened += "New project" },
                onOpenProject = { opened += "Project $it" },
                onOpenChat = { opened += "Chat $it" },
                onShowPages = { uuid, show -> opened += "$uuid: $show" },
                onOpenAccount = { opened += "Account" },
                onClose = {},
            ),
        )
    }

    private fun showTrash() {
        val day = 24 * 60 * 60 * 1000L
        show {
            TrashScreen(
                state = TrashUiState(
                    items = trashItems(
                        notes = listOf(TrashedNote(id = 5, header = "Summer recipes", content = "Gazpacho", created = 0, deleted = 3 * day)),
                        events = listOf(TrashedEvent(id = 6, title = "Piano lessons", description = "", date = null, deleted = 20 * day)),
                        tasks = emptyList(),
                    ),
                    isLoading = false,
                ),
                actions = TrashActions(
                    onOpenNote = { opened += "Note $it" },
                    onRestore = { opened += "Restored ${it.title}" },
                    onDeleteForever = {},
                    onEmpty = { opened += "Emptied ${it?.plural}" },
                    onOpenMaps = {},
                    onRetry = {},
                ),
                now = 30 * day,
            )
        }
    }

    @Test
    fun aRowInTheTrash_saysItsTitleItsKindAndTheDaysLeft_andOpens() {
        showTrash()

        assertSaid("Piano lessons, Event, 20 days left").assert(isButton())
        assertSaid("Summer recipes, Note, 3 days left").assert(isButton()).press()

        assertOpened("Note 5")
    }

    @Test
    fun theButtonOfARowInTheTrash_saysWhatItRestores() {
        showTrash()

        assertSaid("Restore Summer recipes").assert(isButton()).press()

        assertOpened("Restored Summer recipes")
    }

    @Test
    fun theTrashsFilter_saysWhichKindShows() {
        showTrash()

        assertSaid("All").assertIsSelected()
        assertSaid("Events").assertIsNotSelected().press()

        assertSaid("Events").assertIsSelected()
        assertSaid("Piano lessons, Event, 20 days left")
        composeRule.onNodeWithText("Summer recipes").assertDoesNotExist()
        // What the button at the top deletes is what shows.
        assertSaid("Delete all").assert(isButton()).press()
        composeRule.onNodeWithText("Delete 1 event forever?").assertExists()
        assertSaid("Delete forever").assert(isButton()).press()
        assertOpened("Emptied ${TrashKind.EVENT.plural}")
    }

    @Test
    fun aLabelInEditLabels_saysItsNameAndItsColor_andOpens() {
        show { LabelManagerDialog(scopeProject = null, labels = listOf(bills), organizer = NoOrganizer, onDismiss = {}) }

        assertSaid("Bills, Blue").assert(isButton()).press()

        composeRule.onNodeWithText("Delete label").assertExists() // In its name and colors, open to change.
    }

    @Test
    fun theFieldThatFindsALabel_saysItsName() {
        show {
            LabelPickerDialog(
                scopeProject = null,
                labels = listOf(bills),
                selected = emptySet(),
                onChange = {},
                onCreate = { Result.success(bills) },
                onEditLabels = {},
                onDismiss = {},
            )
        }

        assertSaid("Find or create a label").assert(hasSetTextAction())
    }

    @Test
    fun theQuickAddLineOnHome_saysItsName() {
        show {
            HomeScreen(
                state = HomeUiState(today = today, isLoading = false),
                quickAddText = "",
                actions = HomeActions({ true }, { true }, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}),
            )
        }

        assertSaid("Quick add a task").assert(hasSetTextAction())
    }

    /** The band's two halves are each one stop, and headings, as its sections are on AI Multi (#904). */
    @Test
    fun theBandOnHome_saysWhatIsNowAndNext_andWhatThePlannerSuggests() {
        val standup = Event(1, "Team standup", "", "Every Monday", startTime = LocalTime.of(10, 30))
        val dentist = Event(2, "Dentist", "", "$today", "2 Elm St", startTime = LocalTime.of(16, 30))
        fun time(event: Event) = formatTime(checkNotNull(event.startTime), DateFormat.is24HourFormat(context))
        val band = NowAndNext(
            task = task("Pay the rent", due = today),
            next = NextEvent(standup, minutes = 15, later = dentist),
            hasEvents = true,
            suggestion = PlannerSuggestion.OfTask(task("Water the plants"), "Active task."),
        )
        show {
            HomeScreen(
                state = HomeUiState(today = today, isLoading = false, band = band),
                quickAddText = "",
                actions = HomeActions(
                    { true }, { true }, {}, {}, {}, {}, { opened += it.title }, {}, {}, { opened += it.title }, {}, { opened += "start ${it.title}" },
                    {}, {}, {},
                ),
            )
        }

        assertSaid("Now, Pay the rent, top of your list, due today").assert(isButton() and isHeading()).press()
        assertSaid("Next, in 15 minutes, Team standup, ${time(standup)}").assert(isButton() and isHeading()).press()
        assertSaid("Then Dentist, ${time(dentist)}").assert(isButton()).press()
        assertSaid("Start Water the plants").assert(isButton()).press()
        assertOpened("Pay the rent", "Team standup", "Dentist", "start Water the plants")
    }

    private fun showSearch() = show {
        val rent = TaskResult(task("Pay the rent", due = today.plusDays(3)), home, excerpt = "…to the office on Elm St…")
        SearchScreen(
            state = SearchUiState(
                today = today,
                now = 0,
                words = SearchWords.of("rent office"),
                groups = listOf(SearchGroup(SearchKind.TASKS, listOf(rent), count = 23)),
            ),
            onOpen = { opened += it.title },
            onShowAll = { opened += "All ${it.title}" },
        )
    }

    @Test
    fun aSearchResult_saysItsTitle_itsDetailsAndTheWordsFound_andOpens() {
        showSearch()

        assertSaid("Pay the rent, due Thursday, December 10, no priority, to do, in Home. to the office on Elm St").press()

        assertOpened("Pay the rent")
    }

    @Test
    fun aTitleInSearch_saysItsKindAndHowManyThereAre_asAHeading() {
        showSearch()

        assertSaid("Tasks, 23 results").assert(isHeading())
    }

    @Test
    fun showAllInSearch_saysWhatItLists_andListsIt() {
        showSearch()

        assertSaid("Show all 23 tasks").assert(isButton()).press()

        assertOpened("All Tasks")
    }

    @Test
    fun theSearchField_saysItsName() {
        show { SearchField(text = "", onType = {}, focus = remember { FocusRequester() }) }

        assertSaid("Search").assert(hasSetTextAction())
    }

    @OptIn(ExperimentalMaterial3Api::class) // rememberModalBottomSheetState
    @Test
    fun theAiBarsField_saysItsName() {
        show {
            AiBarSheet(
                state = AiBarUiState(today = today),
                chat = AssistantUiState(),
                chatActions = ChatActions({ _, _ -> }, {}, {}, {}, {}, {}),
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                messages = rememberMessages(),
                microphone = null,
                canMinimize = true,
                onType = {},
                onSend = {},
                onAddOnPhone = {},
                card = PhoneCardActions(onPickDate = {}, onPickPriority = {}, onEdit = {}, onSave = {}),
                onNewChat = {},
                onOpenPage = {},
                onMinimize = {},
                onHide = {},
                onClose = {},
            )
        }

        assertSaid("Add a task").assert(hasSetTextAction())
    }

    private fun showProposal(vararg steps: ProposalStep) {
        val proposal = Proposal("p1", ProposalState.PENDING, steps.toList(), applied = emptyList(), error = null, json = "{}")
        var leftOut by mutableStateOf(emptySet<Int>())
        show {
            ProposalCard(
                proposal = proposal,
                leftOut = leftOut,
                decision = null,
                canWrite = true,
                today = today,
                onToggle = { leftOut = proposal.steps.toggled(leftOut, it) },
                onApply = { opened += "Apply" },
                onCancel = { opened += "Cancel" },
            )
        }
    }

    @Test
    fun aChangeToConfirm_saysWhatItDoes_andIsACheckbox() {
        showProposal(
            ProposalStep.NewTask("t", "Buy milk", null, today.plusDays(1), TaskPriority.HIGH, project = null, parent = null, isSuggested = false),
            ProposalStep.EditTask(
                ExistingTask("Pay the rent", "Home", today),
                listOf(TaskEdit.DueDate(today, today.plusDays(1))),
            ),
        )

        assertSaid("Change, Pay the rent, Home · Due today, Due date, from Today to Tomorrow").assertIsOn()
        assertSaid("New task, Buy milk, Personal · Due tomorrow · High priority").assertIsOn().press()

        assertSaid("New task, Buy milk, Personal · Due tomorrow · High priority").assertIsOff()
        assertSaid("Apply 1 of 2").assert(isButton()).press()
        assertOpened("Apply")
    }

    /** Changes nothing: these tests only read the labels. */
    private object NoOrganizer : TaskOrganizer {
        override suspend fun createLabel(name: String, projectUuid: String?) = Result.success(Label("new", name, LabelColor.TEAL.value))
        override suspend fun renameLabel(uuid: String, name: String) = Result.success(Unit)
        override fun recolorLabel(uuid: String, color: LabelColor) = Unit
        override fun deleteLabel(uuid: String) = Unit
        override suspend fun createProject(name: String) = Result.success(Project("new", name, LabelColor.TEAL.value))
    }
}

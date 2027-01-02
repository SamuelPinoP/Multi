package com.example.multi.ui.projects

import android.content.res.Configuration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.multi.LabelColor
import com.example.multi.PROJECT_NAME_MAX
import com.example.multi.Project
import com.example.multi.ProjectStatus
import com.example.multi.Task
import com.example.multi.ui.components.ColorDot
import com.example.multi.ui.components.CouldNotLoad
import com.example.multi.ui.components.DraftDiscarded
import com.example.multi.ui.components.EmptyCard
import com.example.multi.ui.components.FloatingMessages
import com.example.multi.ui.components.LoadingCards
import com.example.multi.ui.components.Message
import com.example.multi.ui.components.MessageKind
import com.example.multi.ui.components.MultiCard
import com.example.multi.ui.components.SegmentedControl
import com.example.multi.ui.components.rememberMessages
import com.example.multi.ui.components.tapPutsBack
import com.example.multi.ui.tasks.ColorSwatches
import com.example.multi.ui.tasks.EditorSheet
import com.example.multi.ui.tasks.LINE_BREAK
import com.example.multi.ui.tasks.OPEN_DELAY_MS
import com.example.multi.ui.tasks.PlainTextField
import com.example.multi.ui.tasks.label
import com.example.multi.ui.theme.MultiTheme
import kotlinx.coroutines.delay

/**
 * The projects page: the projects by status, Active, Completed and Archived,
 * each with its color, how many of its tasks are open and its chat on AI
 * Multi, if it has one (#858); the New project button; the sheet of the
 * project being written; and the message that offers Undo.
 */
@Composable
fun ProjectsScreen(
    state: ProjectsUiState,
    onNewProject: () -> Unit,
    onOpenProject: (Project) -> Unit,
    onOpenChat: (Project) -> Unit,
    onDraftChange: (ProjectDraft) -> Unit,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onCloseEditor: () -> Unit,
    onUndo: (ProjectsMessage) -> Unit,
    onMessageShown: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    val colors = MultiTheme.colors
    val messages = rememberMessages()

    state.message?.let { message ->
        LaunchedEffect(message) {
            onMessageShown()
            val said = when (message) {
                is ProjectsMessage.DraftDiscarded -> DraftDiscarded
                is ProjectsMessage.Error -> Message(message.text, kind = MessageKind.ERROR)
            }
            messages.say(said) { onUndo(message) }
        }
    }

    Box(modifier.fillMaxSize().tapPutsBack(messages)) {
        if (state.isLoading || state.loadFailed || state.isEmpty) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
            ) {
                when {
                    state.isLoading -> LoadingCards("Loading projects", count = 3, height = 128.dp, gap = 12.dp)
                    state.loadFailed -> CouldNotLoad("Could not load projects.", onRetry)
                    else -> EmptyCard(
                        title = "No projects yet.",
                        // The web goes on with its field to add one, which comes with #925.
                        text = "A project groups tasks, notes, events and a team chat.",
                        action = "Create your first project",
                        onAction = onNewProject,
                    )
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                // Ends with room for the New project button, so it never covers the last row.
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = MultiTheme.spacing.fabClearance),
            ) {
                state.sections.forEach { section ->
                    item(key = "header-${section.status}") { ProjectSectionHeader(section) }
                    item(key = "card-${section.status}") {
                        MultiCard(contentPadding = PaddingValues(0.dp)) {
                            Column {
                                section.projects.forEachIndexed { index, summary ->
                                    if (index > 0) HorizontalDivider(color = colors.line, modifier = Modifier.padding(start = TextStart))
                                    val project = summary.project
                                    ProjectRow(
                                        summary = summary,
                                        onOpen = { onOpenProject(project) },
                                        onOpenChat = if (project.uuid in state.withChat) ({ onOpenChat(project) }) else null,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.End,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = 16.dp),
        ) {
            FloatingMessages(messages)
            if (state.sections.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = onNewProject,
                    // Material hides this button's text from TalkBack, which reads the icon's description instead.
                    icon = { Icon(Icons.Default.Add, contentDescription = "New project") },
                    text = { Text("New project") },
                    shape = MaterialTheme.shapes.small,
                    containerColor = colors.accent,
                    contentColor = colors.accentInk,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }
    }

    state.sheet?.let { sheet ->
        key(sheet.opening) {
            ProjectSheet(draft = sheet.draft, onChange = onDraftChange, onSave = onSave, onDiscard = onDiscard, onClose = onCloseEditor)
        }
    }
}

/** A status's label, such as ACTIVE 3, in capitals. TalkBack reads "Active, 3 projects". */
@Composable
private fun ProjectSectionHeader(section: ProjectSection) {
    val colors = MultiTheme.colors
    val count = section.projects.size
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(start = 4.dp, top = 10.dp)
            .semantics(mergeDescendants = true) { heading() },
    ) {
        Text(
            text = section.status.label.uppercase(),
            style = MultiTheme.typography.label,
            color = colors.muted,
            modifier = Modifier
                .padding(end = 8.dp)
                .semantics { contentDescription = section.status.label },
        )
        Text(
            text = count.toString(),
            style = MultiTheme.typography.numbers,
            color = colors.muted,
            modifier = Modifier.semantics { contentDescription = if (count == 1) "1 project" else "$count projects" },
        )
    }
}

/** A project: its color, its name, how many of its tasks are open and its chat's button. A tap elsewhere opens its sheet. */
@Composable
private fun ProjectRow(summary: ProjectSummary, onOpen: () -> Unit, onOpenChat: (() -> Unit)?) {
    val colors = MultiTheme.colors
    val project = summary.project
    val open = openTasksText(summary.openTasks)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClickLabel = "Edit", onClick = onOpen)
            .padding(start = 16.dp, end = if (onOpenChat == null) 16.dp else 4.dp, top = 10.dp, bottom = 10.dp),
    ) {
        Box(Modifier.width(TextStart - 16.dp)) { ColorDot(project.color, size = 12.dp) }
        Column(Modifier.weight(1f)) {
            Text(
                text = project.name,
                style = MultiTheme.typography.rowTitle,
                color = colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(text = open, style = MultiTheme.typography.secondary, color = colors.muted)
        }
        if (onOpenChat != null) {
            IconButton(onClick = onOpenChat) {
                Icon(Icons.Outlined.Forum, contentDescription = "Open the chat of ${project.name}", tint = colors.muted)
            }
        }
    }
}

/** "3 open tasks", or "No open tasks". */
internal fun openTasksText(count: Int): String = when (count) {
    0 -> "No open tasks"
    1 -> "1 open task"
    else -> "$count open tasks"
}

/** Where a row's name starts, after its color dot, and where the line between rows starts. */
private val TextStart = 42.dp

/**
 * DESIGN.md's editor sheet for a project: its name, its color, and for a
 * project already made, its status: Active, Completed or Archived, as AI
 * Multi has them. Then Discard and "Create project" or "Save".
 *
 * The sheet holds what is typed and hands every change to [onChange], so the
 * ViewModel always has the draft to save or keep.
 */
@Composable
fun ProjectSheet(
    draft: ProjectDraft,
    onChange: (ProjectDraft) -> Unit,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onClose: () -> Unit,
) {
    // What the sheet shows: the draft it opened with, then every change typed or picked in it.
    var current by remember(draft.uuid) { mutableStateOf(draft) }
    var name by remember(draft.uuid) { mutableStateOf(TextFieldValue(draft.name, TextRange(draft.name.length))) }
    fun change(next: ProjectDraft) {
        current = next
        onChange(next)
    }

    val nameFocus = remember { FocusRequester() }
    if (draft.isNew && draft.name.isEmpty()) {
        LaunchedEffect(Unit) {
            // Once the sheet is on screen, so the keyboard comes up with it.
            delay(OPEN_DELAY_MS)
            runCatching { nameFocus.requestFocus() }
        }
    }

    EditorSheet(
        title = if (current.isNew) "New project" else "Edit project",
        saveText = if (current.isNew) "Create project" else "Save",
        canSave = current.canSave,
        onSave = onSave,
        onDiscard = onDiscard,
        onClose = onClose,
    ) {
        PlainTextField(
            value = name,
            onValueChange = { typed ->
                // One line of at most PROJECT_NAME_MAX characters, as AI Multi takes it.
                name = typed.copy(text = typed.text.replace(LINE_BREAK, ' ').take(PROJECT_NAME_MAX))
                change(current.copy(name = name.text))
            },
            placeholder = "Project name",
            label = "Name",
            textStyle = MultiTheme.typography.itemTitle,
            imeAction = ImeAction.Done,
            modifier = Modifier.focusRequester(nameFocus),
        )
        SheetTitle("Color")
        ColorSwatches(
            selected = LabelColor.of(current.color),
            onPick = { change(current.copy(color = it.value)) },
            modifier = Modifier.padding(horizontal = 10.dp),
        )
        if (!current.isNew) {
            SheetTitle("Status")
            SegmentedControl(
                options = ProjectStatus.entries,
                selected = current.status,
                onSelect = { change(current.copy(status = it)) },
                label = { it.label },
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** A part of the sheet, such as COLOR, in the Label style. */
@Composable
private fun SheetTitle(title: String) {
    Text(
        text = title.uppercase(),
        style = MultiTheme.typography.label,
        color = MultiTheme.colors.muted,
        modifier = Modifier
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)
            .semantics { heading() },
    )
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7, heightDp = 640)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, heightDp = 640, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ProjectsScreenPreview() {
    val projects = listOf(
        Project("home", "Home", LabelColor.BLUE.value),
        Project("trip", "Trip to Lisbon", LabelColor.AMBER.value),
        Project("garden", "Garden", LabelColor.GREEN.value, ProjectStatus.COMPLETED),
    )
    val tasks = listOf(
        Task(1, "Fix the kitchen tap", projectUuid = "home"),
        Task(2, "Book the flights", projectUuid = "trip"),
        Task(3, "Pack", projectUuid = "trip"),
    )
    MultiTheme {
        ProjectsScreen(
            state = ProjectsUiState(sections = projectSections(projects, tasks), isLoading = false, withChat = setOf("trip")),
            onNewProject = {}, onOpenProject = {}, onOpenChat = {}, onDraftChange = {}, onSave = {}, onDiscard = {},
            onCloseEditor = {}, onUndo = {}, onMessageShown = {}, onRetry = {},
        )
    }
}

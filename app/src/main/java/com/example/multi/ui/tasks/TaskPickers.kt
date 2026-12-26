package com.example.multi.ui.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.LABELS_PER_TASK_MAX
import com.example.multi.LABEL_NAME_MAX
import com.example.multi.Label
import com.example.multi.LabelColor
import com.example.multi.PROJECT_NAME_MAX
import com.example.multi.Project
import com.example.multi.ProjectStatus
import com.example.multi.cleanLabelName
import com.example.multi.cleanProjectName
import com.example.multi.labelNameKey
import com.example.multi.ui.components.MultiAlertDialog
import com.example.multi.ui.components.MultiDialog
import com.example.multi.ui.components.labelColor
import com.example.multi.ui.theme.MultiTheme
import kotlinx.coroutines.launch

/**
 * What the task sheet's label and project pickers can do. [TasksViewModel]
 * does it; previews pass a stand-in. Creating and renaming fail with what to
 * tell the person, which the picker shows.
 */
interface TaskOrganizer {
    suspend fun createLabel(name: String, projectUuid: String?): Result<Label>
    suspend fun renameLabel(uuid: String, name: String): Result<Unit>
    fun recolorLabel(uuid: String, color: LabelColor)
    fun deleteLabel(uuid: String)
    suspend fun createProject(name: String): Result<Project>
}

/** What the pickers say about a scope: whose labels these are. */
internal fun scopeDescription(project: Project?): String =
    if (project == null) "Your personal labels, for tasks in no project." else "Labels of ${project.name}, for its tasks."

/**
 * Picks a task's labels, as AI Multi's label menu does: type to find one, tap
 * to add or take it off, and the dialog stays open for the next. Typing a new
 * name offers to create it in the task's scope. "Edit labels" renames,
 * recolors and deletes them.
 *
 * @param labels the labels of the task's scope, by name.
 */
@Composable
internal fun LabelPickerDialog(
    scopeProject: Project?,
    labels: List<Label>,
    selected: Set<String>,
    onChange: (Set<String>) -> Unit,
    onCreate: suspend (String) -> Result<Label>,
    onEditLabels: () -> Unit,
    onDismiss: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val currentLabels by rememberUpdatedState(labels)
    val currentSelected by rememberUpdatedState(selected)
    val currentOnChange by rememberUpdatedState(onChange)
    val currentOnCreate by rememberUpdatedState(onCreate)

    /** The name typed, cleaned, when no label of the scope has it yet. */
    fun newName(): String? = cleanLabelName(query)?.takeIf { typed ->
        currentLabels.none { labelNameKey(it.name) == labelNameKey(typed) }
    }

    val name = newName()
    val shown = labels.filter { it.name.contains(query.trim(), ignoreCase = true) }
    val full = "A task can have at most $LABELS_PER_TASK_MAX labels."

    fun toggle(uuid: String) {
        error = null
        when {
            uuid in selected -> onChange(selected - uuid)
            selected.size >= LABELS_PER_TASK_MAX -> error = full
            else -> onChange(selected + uuid)
        }
    }

    // Reads what is typed when it runs: a create row or Done key from an
    // earlier keystroke would otherwise create only the first letters.
    fun create() {
        val typed = newName()
        if (typed == null || creating) return
        if (currentSelected.size >= LABELS_PER_TASK_MAX) {
            error = full
            return
        }
        creating = true
        scope.launch {
            currentOnCreate(typed)
                .onSuccess { label ->
                    query = ""
                    error = null
                    currentOnChange(currentSelected + label.uuid)
                }
                .onFailure { error = it.message }
            creating = false
        }
    }

    PickerDialog(
        title = "Labels",
        subtitle = scopeDescription(scopeProject),
        onDismiss = onDismiss,
        top = {
            FindField(
                value = query,
                onValueChange = {
                    query = it
                    error = null
                },
                placeholder = "Find or create a label…",
                maxLength = LABEL_NAME_MAX,
                onDone = { create() },
            )
            ErrorText(error)
        },
        buttons = {
            TextButton(onClick = onEditLabels) { Text("Edit labels") }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    ) {
        items(shown, key = { it.uuid }) { label ->
            OptionRow(
                text = label.name,
                checked = label.uuid in selected,
                single = false,
                onClick = { toggle(label.uuid) },
                dot = labelColor(label.color),
            )
        }
        if (name != null) {
            item(key = "create") { ActionRow("Create label “$name”", Icons.Default.Add, enabled = !creating, onClick = { create() }) }
        } else if (shown.isEmpty()) {
            item(key = "empty") { NoneText(if (labels.isEmpty()) "No labels yet. Type a name to create one." else "No label matches.") }
        }
    }
}

/**
 * Renames, recolors or deletes the labels of one scope, as AI Multi's "Edit
 * labels" does. A tap opens a label's name and colors; deleting asks first.
 */
@Composable
internal fun LabelManagerDialog(
    scopeProject: Project?,
    labels: List<Label>,
    organizer: TaskOrganizer,
    onDismiss: () -> Unit,
) {
    // The uuids of the label that is open, and of the one that the question is about.
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    PickerDialog(
        title = "Edit labels",
        subtitle = scopeDescription(scopeProject) + " Changes apply to every task that has the label.",
        onDismiss = onDismiss,
        buttons = {
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    ) {
        if (labels.isEmpty()) {
            item(key = "empty") { NoneText("No labels yet. Create one from a task’s Labels.") }
        }
        items(labels, key = { it.uuid }) { label ->
            if (editing == label.uuid) {
                LabelEditor(
                    label = label,
                    organizer = organizer,
                    onDelete = { deleting = label.uuid },
                    onClose = { editing = null },
                )
            } else {
                LabelManagerRow(label, onClick = { editing = label.uuid })
            }
        }
    }
    labels.find { it.uuid == deleting }?.let { label ->
        MultiAlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete “${label.name}”?") },
            text = { Text("Every task with this label loses it. The tasks themselves stay.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        organizer.deleteLabel(label.uuid)
                        deleting = null
                        editing = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MultiTheme.colors.danger),
                ) { Text("Delete label") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

/** A label in "Edit labels": its dot, its name and its color's name; a tap opens it. */
@Composable
private fun LabelManagerRow(label: Label, onClick: () -> Unit) {
    val colors = MultiTheme.colors
    val colorName = LabelColor.of(label.color)?.displayName ?: "Custom"
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClickLabel = "Edit", role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp),
    ) {
        Box(Modifier.size(12.dp).background(labelColor(label.color), CircleShape))
        Text(
            text = label.name,
            style = MultiTheme.typography.body,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(colorName, style = MultiTheme.typography.secondary, color = colors.muted)
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = colors.muted, modifier = Modifier.size(18.dp))
    }
}

/** One label open in "Edit labels": its name and the palette, Delete, Cancel and Save. */
@Composable
private fun LabelEditor(label: Label, organizer: TaskOrganizer, onDelete: () -> Unit, onClose: () -> Unit) {
    var name by rememberSaveable(label.uuid) { mutableStateOf(label.name) }
    var color by rememberSaveable(label.uuid) { mutableStateOf(LabelColor.of(label.color)) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun save() {
        if (saving) return
        saving = true
        scope.launch {
            color?.takeIf { it.value != label.color }?.let { organizer.recolorLabel(label.uuid, it) }
            val renamed = if (name.trim() == label.name) Result.success(Unit) else organizer.renameLabel(label.uuid, name)
            saving = false
            renamed.onSuccess { onClose() }.onFailure { error = it.message }
        }
    }

    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        OutlinedTextField(
            value = name,
            onValueChange = {
                name = it.replace('\n', ' ').take(LABEL_NAME_MAX)
                error = null
            },
            label = { Text("Name") },
            singleLine = true,
            shape = MaterialTheme.shapes.small,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
            modifier = Modifier.fillMaxWidth(),
        )
        ErrorText(error)
        ColorSwatches(selected = color, onPick = { color = it }, modifier = Modifier.padding(top = 4.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            TextButton(
                onClick = onDelete,
                colors = ButtonDefaults.textButtonColors(contentColor = MultiTheme.colors.danger),
            ) { Text("Delete label") }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onClose) { Text("Cancel") }
            Button(onClick = { save() }, enabled = !saving && cleanLabelName(name) != null, shape = MaterialTheme.shapes.small) {
                Text("Save")
            }
        }
    }
}

/**
 * The eight palette colors as round swatches in 48 dp targets. The chosen one
 * has an `ink` ring, so the choice never rests on color alone, and TalkBack
 * reads each color's name.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColorSwatches(selected: LabelColor?, onPick: (LabelColor) -> Unit, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    FlowRow(modifier = modifier.semantics { contentDescription = "Color" }) {
        LabelColor.entries.forEach { color ->
            val isSelected = color == selected
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onPick(color) })
                    .semantics { contentDescription = color.displayName },
            ) {
                Box(
                    Modifier
                        .size(34.dp)
                        .then(if (isSelected) Modifier.border(2.dp, colors.ink, CircleShape) else Modifier)
                        .padding(5.dp)
                        .background(colors.labelTones.getValue(color), CircleShape)
                )
            }
        }
    }
}

/**
 * Picks the project a task is in, or none, as AI Multi's project menu does.
 * Typing a new name offers to create the project and put the task in it.
 * Archived projects take no new tasks, as on AI Multi, so only the one the
 * task is already in shows.
 */
@Composable
internal fun ProjectPickerDialog(
    projects: List<Project>,
    selected: String?,
    onPick: (String?) -> Unit,
    onCreate: suspend (String) -> Result<Project>,
    onDismiss: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val currentOnPick by rememberUpdatedState(onPick)
    val currentProjects by rememberUpdatedState(projects)
    val currentOnCreate by rememberUpdatedState(onCreate)

    /** The name typed, cleaned, when no project has it yet. */
    fun newName(): String? = cleanProjectName(query)?.takeIf { typed ->
        currentProjects.none { it.name.equals(typed, ignoreCase = true) }
    }

    val name = newName()
    val shown = projects
        .filter { it.status != ProjectStatus.ARCHIVED || it.uuid == selected }
        .filter { it.name.contains(query.trim(), ignoreCase = true) }
        .byStatus()
    // A name typed in full that only an archived project has.
    val archived = cleanProjectName(query)?.let { typed ->
        projects.find { it.status == ProjectStatus.ARCHIVED && it.name.equals(typed, ignoreCase = true) }
    }

    // Reads what is typed when it runs, as the label picker's does.
    fun create() {
        val typed = newName()
        if (typed == null || creating) return
        creating = true
        scope.launch {
            currentOnCreate(typed).onSuccess { currentOnPick(it.uuid) }.onFailure { error = it.message }
            creating = false
        }
    }

    PickerDialog(
        title = "Project",
        subtitle = "A task is in one project at most. Moving it takes off the labels of its old one.",
        onDismiss = onDismiss,
        top = {
            FindField(
                value = query,
                onValueChange = {
                    query = it
                    error = null
                },
                placeholder = "Find or create a project…",
                maxLength = PROJECT_NAME_MAX,
                onDone = { create() },
            )
            ErrorText(error)
        },
        buttons = {
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    ) {
        if (query.isBlank()) {
            item(key = "none") { OptionRow("No project", checked = selected == null, single = true, onClick = { onPick(null) }) }
        }
        items(shown, key = { it.uuid }) { project ->
            OptionRow(
                text = project.name,
                checked = project.uuid == selected,
                single = true,
                onClick = { onPick(project.uuid) },
                dot = labelColor(project.color),
                detail = project.status.takeIf { it != ProjectStatus.ACTIVE }?.label,
            )
        }
        if (name != null) {
            item(key = "create") { ActionRow("Create project “$name”", Icons.Default.Add, enabled = !creating, onClick = { create() }) }
        } else if (shown.isEmpty() && archived != null) {
            item(key = "archived") { NoneText("“${archived.name}” is archived. Make it active on the Projects page to add tasks to it.") }
        } else if (shown.isEmpty() && query.isNotBlank()) {
            item(key = "empty") { NoneText("No project matches.") }
        }
    }
}

/**
 * Picks who a task is assigned to, one of the people in its [project], or
 * nobody, as AI Multi's assignee menu does.
 */
@Composable
internal fun AssigneePickerDialog(project: Project, selected: String?, onPick: (String?) -> Unit, onDismiss: () -> Unit) {
    PickerDialog(
        title = "Assignee",
        subtitle = "The people in ${project.name}.",
        onDismiss = onDismiss,
        buttons = {
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    ) {
        item { OptionRow("Unassigned", checked = selected == null, single = true, onClick = { onPick(null) }) }
        items(project.members, key = { it.id }) { member ->
            OptionRow(member.name, checked = member.id == selected, single = true, onClick = { onPick(member.id) })
        }
    }
}

/** The Project filter: the tasks in any project checked, or in none. */
@Composable
internal fun ProjectFilterDialog(
    projects: List<Project>,
    selected: Set<String?>,
    onChange: (Set<String?>) -> Unit,
    onDismiss: () -> Unit,
) {
    fun toggle(project: String?) = onChange(if (project in selected) selected - project else selected + project)
    PickerDialog(
        title = "Filter by project",
        subtitle = "Shows the tasks in any project you check.",
        onDismiss = onDismiss,
        buttons = {
            if (selected.isNotEmpty()) TextButton(onClick = { onChange(emptySet()) }) { Text("Clear") }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    ) {
        item(key = "none") { OptionRow("No project", checked = null in selected, single = false, onClick = { toggle(null) }) }
        items(projects.byStatus(), key = { it.uuid }) { project ->
            OptionRow(
                text = project.name,
                checked = project.uuid in selected,
                single = false,
                onClick = { toggle(project.uuid) },
                dot = labelColor(project.color),
                detail = project.status.takeIf { it != ProjectStatus.ACTIVE }?.label,
            )
        }
    }
}

/** The Labels filter, as AI Multi's: the tasks with any label checked, the labels grouped by scope. */
@Composable
internal fun LabelFilterDialog(
    labels: List<Label>,
    projects: List<Project>,
    selected: Set<String>,
    onChange: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    PickerDialog(
        title = "Filter by label",
        subtitle = "Shows the tasks with any label you check.",
        onDismiss = onDismiss,
        buttons = {
            if (selected.isNotEmpty()) TextButton(onClick = { onChange(emptySet()) }) { Text("Clear") }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    ) {
        if (labels.isEmpty()) {
            item(key = "empty") { NoneText("No labels yet. Add them from a task.") }
        }
        labelGroups(labels, projects).forEach { group ->
            item(key = "group-${group.labels.first().projectUuid}") { GroupTitle(group.title) }
            items(group.labels, key = { it.uuid }) { label ->
                OptionRow(
                    text = label.name,
                    checked = label.uuid in selected,
                    single = false,
                    onClick = { onChange(if (label.uuid in selected) selected - label.uuid else selected + label.uuid) },
                    dot = labelColor(label.color),
                )
            }
        }
    }
}

/**
 * A dialog of options, as AI Multi's menus are on a phone: a title and what it
 * does, an optional field on [top], the rows, which scroll, and the
 * [buttons] along the bottom.
 */
@Composable
internal fun PickerDialog(
    title: String,
    onDismiss: () -> Unit,
    buttons: @Composable RowScope.() -> Unit,
    subtitle: String? = null,
    top: (@Composable () -> Unit)? = null,
    rows: LazyListScope.() -> Unit,
) {
    val colors = MultiTheme.colors
    MultiDialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = colors.raised,
            contentColor = colors.ink,
            shadowElevation = 6.dp,
        ) {
            Column(Modifier.padding(top = 20.dp, bottom = 8.dp)) {
                Text(
                    text = title,
                    style = MultiTheme.typography.cardTitle.copy(fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight(650)),
                    modifier = Modifier
                        .padding(horizontal = 20.dp)
                        .semantics { heading() },
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MultiTheme.typography.secondary,
                        color = colors.muted,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp),
                    )
                }
                if (top != null) {
                    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) { top() }
                }
                LazyColumn(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .padding(top = 8.dp),
                    content = rows,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    content = buttons,
                )
            }
        }
    }
}

/** A field that finds as it's typed in, and creates what it names on the keyboard's Done. */
@Composable
private fun FindField(value: String, onValueChange: (String) -> Unit, placeholder: String, maxLength: Int, onDone: () -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(it.replace('\n', ' ').take(maxLength)) },
        // TalkBack would read it after the field's name, which already says it.
        placeholder = { Text(placeholder, color = MultiTheme.colors.muted, modifier = Modifier.clearAndSetSemantics {}) },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = MultiTheme.colors.muted) },
        singleLine = true,
        shape = MaterialTheme.shapes.small,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = placeholder.removeSuffix("…") },
    )
}

/** Why something couldn't be saved, under the field, read out by TalkBack as it appears. */
@Composable
private fun ErrorText(error: String?) {
    if (error == null) return
    Text(
        text = error,
        style = MultiTheme.typography.secondary,
        color = MultiTheme.colors.danger,
        modifier = Modifier
            .padding(top = 6.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/**
 * An option to check: a box, or a round mark when only one can be chosen,
 * then the color [dot], the [text] and a [detail] such as "Completed". The
 * whole row is the 48 dp target.
 */
@Composable
private fun OptionRow(
    text: String,
    checked: Boolean,
    single: Boolean,
    onClick: () -> Unit,
    dot: Color? = null,
    detail: String? = null,
) {
    val colors = MultiTheme.colors
    val shape = if (single) CircleShape else RoundedCornerShape(4.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .then(
                if (single) {
                    Modifier.selectable(selected = checked, role = Role.RadioButton, onClick = onClick)
                } else {
                    Modifier.toggleable(value = checked, role = Role.Checkbox, onValueChange = { onClick() })
                }
            )
            .padding(horizontal = 20.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(18.dp)
                .clip(shape)
                .then(if (checked) Modifier.background(colors.accent) else Modifier.border(1.5.dp, colors.muted, shape)),
        ) {
            if (checked) Icon(Icons.Default.Check, contentDescription = null, tint = colors.accentInk, modifier = Modifier.size(14.dp))
        }
        if (dot != null) Box(Modifier.size(10.dp).background(dot, CircleShape))
        Text(
            text = text,
            style = MultiTheme.typography.body,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (detail != null) Text(detail, style = MultiTheme.typography.secondary, color = colors.muted)
    }
}

/** A row that does something, such as creating a label, with its icon in `accent`. */
@Composable
private fun ActionRow(text: String, icon: ImageVector, enabled: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp),
    ) {
        Icon(icon, contentDescription = null, tint = MultiTheme.colors.accent, modifier = Modifier.size(18.dp))
        Text(text, style = MultiTheme.typography.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A group's title in a picker, such as PERSONAL, in the Label style. */
@Composable
private fun GroupTitle(title: String) {
    Text(
        text = title.uppercase(),
        style = MultiTheme.typography.label,
        color = MultiTheme.colors.muted,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp)
            .semantics { heading() },
    )
}

/** What a picker says when it has nothing to list. */
@Composable
private fun NoneText(text: String) {
    Text(
        text = text,
        style = MultiTheme.typography.secondary,
        color = MultiTheme.colors.muted,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
    )
}

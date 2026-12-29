package com.example.multi.ui.trash

import android.content.res.Configuration
import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.Label
import com.example.multi.LabelColor
import com.example.multi.Project
import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.TrashedEvent
import com.example.multi.ui.components.DeleteForeverDialog
import com.example.multi.ui.components.LabelChip
import com.example.multi.ui.components.Pill
import com.example.multi.ui.components.PillTone
import com.example.multi.ui.components.labelColor
import com.example.multi.ui.events.OpenInMapsButton
import com.example.multi.ui.events.eventDateText
import com.example.multi.ui.tasks.SheetFrame
import com.example.multi.ui.tasks.label
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.util.formatDate
import com.example.multi.util.formatTime
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * A deleted event or task to read, in a sheet over the Trash: what it says and
 * the days it has left; then Delete forever, which asks first, and Restore.
 * Either one runs once the sheet has slid away. A deleted note opens on a page
 * of its own instead.
 */
@Composable
internal fun TrashItemSheet(
    item: TrashItem,
    now: Long,
    onRestore: () -> Unit,
    onDeleteForever: () -> Unit,
    onOpenMaps: (address: String) -> Unit,
    onClose: () -> Unit,
) {
    val colors = MultiTheme.colors
    var deleting by rememberSaveable { mutableStateOf(false) }
    SheetFrame(
        title = "Deleted ${item.kind.noun.lowercase()}",
        onClose = onClose,
        buttons = { hideThen ->
            OutlinedButton(
                onClick = { deleting = true },
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, colors.line),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = colors.surface, contentColor = colors.danger),
            ) { Text("Delete forever") }
            Button(
                onClick = {
                    hideThen {
                        onClose()
                        onRestore()
                    }
                },
                shape = MaterialTheme.shapes.small,
            ) { Text("Restore") }
        },
    ) { hideThen ->
        TrashItemDetails(item, now, onOpenMaps)
        if (deleting) {
            DeleteForeverDialog(
                kind = item.kind,
                onConfirm = {
                    hideThen {
                        onClose()
                        onDeleteForever()
                    }
                },
                onDismiss = { deleting = false },
            )
        }
    }
}

/** Asks before an item of this [kind] is deleted forever. */
@Composable
internal fun DeleteForeverDialog(kind: TrashKind, onConfirm: () -> Unit, onDismiss: () -> Unit) = DeleteForeverDialog(
    title = "Delete this ${kind.noun.lowercase()} forever?",
    detail = "This can’t be undone.",
    confirmText = "Delete forever",
    onConfirm = onConfirm,
    onDismiss = onDismiss,
)

/** How many days an item [deleted] then has left at [now], on a warning chip. */
@Composable
internal fun DaysLeftChip(deleted: Long, now: Long) =
    Pill(text = daysLeftText(daysLeft(deleted, now)), icon = Icons.Default.Schedule, tone = PillTone.Warning)

@Composable
private fun TrashItemDetails(item: TrashItem, now: Long, onOpenMaps: (address: String) -> Unit) {
    val colors = MultiTheme.colors
    val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
    val description = when (item) {
        is DeletedEvent -> item.event.description
        is DeletedTask -> item.task.description
        is DeletedNote -> item.note.content
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
        Text(item.title, style = MultiTheme.typography.itemTitle, color = colors.ink)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("In the trash", style = MultiTheme.typography.secondary, color = colors.muted)
            DaysLeftChip(item.deleted, now)
        }
        if (description.isNotBlank()) Text(description, style = MultiTheme.typography.body, color = colors.muted)
    }
    when (item) {
        is DeletedEvent -> EventDetails(item.event.date, item.event.startTime, item.event.address, today, onOpenMaps)
        is DeletedTask -> TaskDetails(item.task, item.project, item.labels, today)
        is DeletedNote -> Unit
    }
}

/** The event's day or the days it repeats on, when it starts, and its address with its way to Maps. */
@Composable
internal fun EventDetails(date: String?, startTime: LocalTime?, address: String?, today: LocalDate, onOpenMaps: (address: String) -> Unit) {
    val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    eventDateText(date, today)?.let { DetailRow(Icons.Outlined.CalendarToday, it) }
    startTime?.let { DetailRow(Icons.Outlined.Schedule, formatTime(it, is24Hour)) }
    address?.takeIf { it.isNotBlank() }?.let {
        DetailRow(Icons.Outlined.Place, address) { OpenInMapsButton { onOpenMaps(address) } }
    }
}

/** The task's due date, priority, status, project and labels, those it has. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TaskDetails(task: Task, project: Project?, labels: List<Label>, today: LocalDate) {
    task.dueDate?.let { DetailRow(Icons.Outlined.CalendarToday, "Due " + formatDate(it, today, "EEEE, MMMM d")) }
    if (task.priority != TaskPriority.NONE) DetailRow(Icons.Outlined.Flag, "${task.priority.label} priority")
    DetailRow(Icons.Outlined.RadioButtonChecked, task.status.label)
    project?.let { DetailRow(Icons.Outlined.Folder, it.name, iconColor = labelColor(it.color)) }
    if (labels.isNotEmpty()) {
        DetailRow(Icons.Outlined.Sell, text = null) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(vertical = 12.dp),
            ) { labels.forEach { LabelChip(it) } }
        }
    }
}

/** One thing the item has, as the sheets that edit it show it: an [icon], the [text] and what goes [after] it. */
@Composable
internal fun DetailRow(
    icon: ImageVector,
    text: String?,
    iconColor: Color = MultiTheme.colors.muted,
    after: @Composable RowScope.() -> Unit = {},
) {
    HorizontalDivider(color = MultiTheme.colors.line)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(start = 16.dp, end = 4.dp),
    ) {
        Icon(icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(20.dp))
        if (text != null) {
            Text(
                text = text,
                style = MultiTheme.typography.body.copy(lineHeight = 21.sp),
                color = MultiTheme.colors.ink,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 8.dp),
            )
        }
        after()
    }
}

@Preview(name = "Light", showBackground = true)
@Preview(name = "Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun TrashItemDetailsPreview() {
    val event = TrashedEvent(
        id = 1,
        title = "Piano lessons",
        description = "Bring the blue book.",
        date = "Every Monday",
        address = "2 Elm St",
        deleted = 0,
        startTime = LocalTime.of(17, 0),
    )
    val task = Task(
        id = 1,
        title = "Book the hotel",
        description = "Two nights, near the station.",
        priority = TaskPriority.HIGH,
        dueDate = LocalDate.of(2026, 12, 20),
    )
    MultiTheme {
        Surface(color = MultiTheme.colors.raised) {
            Column {
                TrashItemDetails(DeletedEvent(event), now = 0, onOpenMaps = {})
                TrashItemDetails(
                    DeletedTask(task, 0, Project("1", "Trip", LabelColor.BLUE.value), listOf(Label("1", "Bookings", LabelColor.TEAL.value))),
                    now = 0,
                    onOpenMaps = {},
                )
            }
        }
    }
}

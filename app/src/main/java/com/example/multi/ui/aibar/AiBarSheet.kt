package com.example.multi.ui.aibar

import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.example.multi.TaskPriority
import com.example.multi.ui.assistant.AssistantUiState
import com.example.multi.ui.assistant.Bubble
import com.example.multi.ui.assistant.ChatActions
import com.example.multi.ui.assistant.ChatBody
import com.example.multi.ui.assistant.NewChatButton
import com.example.multi.ui.components.MultiCard
import com.example.multi.ui.components.MultiSheet
import com.example.multi.ui.components.rememberTyped
import com.example.multi.ui.tasks.DueDateChip
import com.example.multi.ui.tasks.LINE_BREAK
import com.example.multi.ui.tasks.OPEN_DELAY_MS
import com.example.multi.ui.tasks.PriorityChip
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.voice.VoiceTarget
import com.example.multi.util.formatTime
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.util.Locale

/**
 * The AI bar open (#759): a sheet over the page, up to the status bar, with
 * the keyboard below it. Its header has ⋯, to minimize the bar to the ✦ or
 * hide it, and ⌄, which closes it, as Back and a swipe down do; what is
 * typed stays either way.
 *
 * On a phone that is connected to AI Multi, it has the chat with AI Multi's
 * assistant (#766). Otherwise, before Send, it says what the bar does. After
 * it, it shows what was sent, and the card of the task, event or note it
 * makes, which Save saves and Edit opens in its editor. [snackbarHostState] is
 * the sheet's own, for what went wrong while it was saved, or while the
 * [microphone] listened.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AiBarSheet(
    state: AiBarUiState,
    chat: AssistantUiState,
    chatActions: ChatActions,
    sheetState: SheetState,
    snackbarHostState: SnackbarHostState,
    microphone: AiBarMicrophone?,
    canMinimize: Boolean,
    onType: (String) -> Unit,
    onSend: () -> Unit,
    onAddOnPhone: () -> Unit,
    card: PhoneCardActions,
    onNewChat: () -> Unit,
    onOpenPage: () -> Unit,
    onMinimize: () -> Unit,
    onHide: () -> Unit,
    onClose: () -> Unit,
) {
    val item = state.item
    val hasAssistant = chat.assistant.isOn
    MultiSheet(onDismissRequest = onClose, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            Header(
                title = if (hasAssistant) chat.assistant.chat.title ?: AiBarWords.ASSISTANT.label else AiBarWords.PHONE.label,
                canMinimize = canMinimize,
                onNewChat = onNewChat.takeIf { hasAssistant && chat.assistant.chat.turns.isNotEmpty() },
                onOpenPage = onOpenPage.takeIf { hasAssistant },
                onMinimize = onMinimize,
                onHide = onHide,
                onClose = onClose,
            )
            if (hasAssistant) {
                ChatBody(
                    bar = state,
                    chat = chat,
                    actions = chatActions,
                    // A chat with something to read or to confirm comes up without the keyboard over it.
                    focusesBox = chat.assistant.chat.turns.isEmpty(),
                    onType = onType,
                    onSend = onSend,
                    onAddOnPhone = onAddOnPhone,
                    phoneCard = item?.let { { PhoneCard(state, it, card) } },
                    microphone = microphone,
                    aboveBox = { SnackbarHost(snackbarHostState) },
                )
                return@Column
            }
            if (item == null) {
                Intro(Modifier.weight(1f))
            } else {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) { PhoneCard(state, item, card) }
            }
            SnackbarHost(snackbarHostState)
            Composer(
                text = if (item == null) state.text else "",
                label = AiBarWords.PHONE.label,
                placeholder = AiBarWords.PHONE.placeholder,
                enabled = item == null && !state.isSaving,
                canSend = state.canSend,
                focusesOnOpen = true,
                onType = onType,
                onSend = onSend,
                microphone = microphone,
            )
            Foot(sent = item != null)
        }
    }
}

/**
 * ✦ and the [title]: "Add a task", or the chat's. Then New chat, ⋯ and ⌄.
 *
 * @param onNewChat null when there is no chat to leave.
 * @param onOpenPage opens the AI page, or null without one.
 */
@Composable
private fun Header(
    title: String,
    canMinimize: Boolean,
    onNewChat: (() -> Unit)?,
    onOpenPage: (() -> Unit)?,
    onMinimize: () -> Unit,
    onHide: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = MultiTheme.colors
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .padding(start = 16.dp, end = 6.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            modifier = Modifier.weight(1f),
        ) {
            Spark(20.dp)
            Text(
                text = title,
                style = MultiTheme.typography.cardTitle.copy(fontSize = 16.sp, fontWeight = FontWeight(650)),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
        }
        if (onNewChat != null) NewChatButton(onNewChat)
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Default.MoreHoriz, contentDescription = "More options", tint = colors.muted)
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                if (onOpenPage != null) {
                    DropdownMenuItem(
                        text = { Text("Open on the AI page") },
                        leadingIcon = { Icon(Icons.Outlined.OpenInFull, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onOpenPage()
                        },
                    )
                }
                if (canMinimize) {
                    DropdownMenuItem(
                        text = { Text("Minimize to a button") },
                        leadingIcon = { Icon(Icons.Outlined.CloseFullscreen, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onMinimize()
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text("Hide from pages") },
                    leadingIcon = { Icon(Icons.Outlined.VisibilityOff, contentDescription = null) },
                    onClick = {
                        menuOpen = false
                        onHide()
                    },
                )
            }
        }
        IconButton(onClick = onClose) {
            Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Close", tint = colors.muted)
        }
    }
}

/** What the bar does, before anything is sent. */
@Composable
private fun Intro(modifier: Modifier) {
    val colors = MultiTheme.colors
    BoxWithConstraints(modifier.fillMaxWidth()) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(start = 36.dp, end = 36.dp, bottom = 12.dp),
        ) {
            Spark(44.dp)
            Text(
                text = "Add a task from any screen",
                style = MultiTheme.typography.cardTitle.copy(fontSize = 17.5.sp, lineHeight = 24.sp, letterSpacing = (-0.01).em),
                color = colors.ink,
                textAlign = TextAlign.Center,
            )
            Text(
                text = "Send shows the task before it’s saved. Everything stays on this phone.",
                style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp),
                color = colors.muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 300.dp),
            )
        }
    }
}

/** What the person can do with the card of what the phone made of the text. */
internal class PhoneCardActions(
    val onPickDate: (LocalDate?) -> Unit,
    val onPickPriority: (TaskPriority) -> Unit,
    val onEdit: () -> Unit,
    val onSave: () -> Unit,
)

/** What was sent, in a bubble on the right, then the card of the [item] that the phone made of it. */
@Composable
internal fun PhoneCard(state: AiBarUiState, item: AiBarItem, actions: PhoneCardActions) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Bubble(state.text)
        ItemCard(item, state.today, state.isSaving, actions.onPickDate, actions.onPickPriority, actions.onEdit, actions.onSave)
    }
}

/**
 * The card of what Send makes: "New task", "New event" or "New note", its
 * title and text, a task's date and priority and an event's date, start time
 * and reminder, and what to check about a guessed day; then Edit and Save.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ItemCard(
    item: AiBarItem,
    today: LocalDate,
    isSaving: Boolean,
    onPickDate: (LocalDate?) -> Unit,
    onPickPriority: (TaskPriority) -> Unit,
    onEdit: () -> Unit,
    onSave: () -> Unit,
) {
    val colors = MultiTheme.colors
    val kind = item.target.noun()
    MultiCard(contentPadding = PaddingValues(14.dp)) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Spark(16.dp)
                Text(
                    text = "New $kind".uppercase(Locale.getDefault()),
                    style = MultiTheme.typography.label,
                    color = colors.accent,
                    modifier = Modifier.semantics { contentDescription = "New $kind" },
                )
            }
            if (item.title.isNotBlank()) {
                Text(
                    text = item.title,
                    style = MultiTheme.typography.cardTitle.copy(fontSize = 16.sp, lineHeight = 22.sp),
                    color = colors.ink,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            if (item.description.isNotBlank()) {
                Text(
                    text = item.description,
                    style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp),
                    color = colors.muted,
                    modifier = Modifier.padding(top = if (item.title.isBlank()) 8.dp else 4.dp),
                )
            }
            if (item.target != VoiceTarget.NOTE) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 10.dp),
                ) {
                    DueDateChip(
                        due = item.date,
                        today = today,
                        unsetText = "No date",
                        name = if (item.target == VoiceTarget.TASK) "Due date" else "Date",
                        onPick = onPickDate,
                    )
                    if (item.target == VoiceTarget.TASK) {
                        PriorityChip(item.priority, unsetText = "No priority", onPick = onPickPriority)
                    }
                }
            }
            item.time?.let { time ->
                val said = formatTime(time, is24Hour = DateFormat.is24HourFormat(LocalContext.current))
                Detail(Icons.Outlined.Schedule, "Starts at $said")
                Detail(Icons.Outlined.Notifications, "Reminder at $said")
            }
            item.dateNote?.let { note ->
                Text(
                    text = note,
                    style = MultiTheme.typography.secondary,
                    color = colors.warning,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp),
            ) {
                OutlinedButton(
                    onClick = onEdit,
                    enabled = !isSaving,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, colors.line),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = colors.surface, contentColor = colors.ink),
                ) { Text("Edit") }
                Button(
                    onClick = onSave,
                    enabled = item.canSave && !isSaving,
                    shape = MaterialTheme.shapes.small,
                ) { Text("Save $kind") }
            }
        }
    }
}

/** A line of the card: something the event will have, after its [icon]. */
@Composable
private fun Detail(icon: ImageVector, text: String) {
    val colors = MultiTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        modifier = Modifier.padding(top = 10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = colors.muted, modifier = Modifier.size(17.dp))
        Text(text, style = MultiTheme.typography.secondary, color = colors.muted)
    }
}

/**
 * The box to type in, and Send. A line break goes in as a space, since the
 * text becomes a title, and the keyboard's action key sends, unless the text
 * [breaksLines], as a message in a project's chat does (#858).
 *
 * @param focusesOnOpen whether it comes up with the keyboard, once the sheet is on screen.
 * @param microphone what the round button is while there's nothing to send (#899), or null where it's always Send.
 * @param start a button before the text, if there is one.
 */
@Composable
internal fun Composer(
    text: String,
    label: String,
    placeholder: String,
    enabled: Boolean,
    canSend: Boolean,
    focusesOnOpen: Boolean,
    onType: (String) -> Unit,
    onSend: () -> Unit,
    breaksLines: Boolean = false,
    sendLabel: String = "Send",
    microphone: AiBarMicrophone? = null,
    start: (@Composable () -> Unit)? = null,
) {
    val colors = MultiTheme.colors
    var value by rememberTyped(text)
    var focused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (!enabled || !focusesOnOpen) return@LaunchedEffect
        delay(OPEN_DELAY_MS)
        runCatching { focus.requestFocus() }
    }
    val place = remember { PlaceOnScreen() }
    val shape = RoundedCornerShape(16.dp)
    val textStyle = MultiTheme.typography.body.copy(fontSize = 16.sp, lineHeight = 24.sp, color = colors.ink)
    Row(
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .padding(horizontal = 9.dp)
            .fillMaxWidth()
            // The focus ring, 3 dp around the box.
            .border(3.dp, if (focused) colors.accent.copy(alpha = 0.15f) else Color.Transparent, RoundedCornerShape(19.dp))
            .padding(3.dp)
            .keepsPlace(place)
            .background(colors.surface, shape)
            .border(1.dp, if (focused) colors.accent.copy(alpha = 0.45f) else colors.line, shape)
            .padding(start = if (start == null) 16.dp else 0.dp, top = 6.dp, end = 6.dp, bottom = 6.dp),
    ) {
        // Its icon has room around it already.
        start?.invoke()
        BasicTextField(
            value = value,
            onValueChange = { typed ->
                val text = if (breaksLines) typed.text else typed.text.replace(LINE_BREAK, ' ')
                // The keyboard also says which word it underlines, sometimes once Send has emptied the box and before
                // the box shows it: that types nothing, or the text sent would come back (#845).
                val changed = text != value.text
                value = typed.copy(text = text)
                if (changed) onType(text)
            },
            enabled = enabled,
            textStyle = textStyle,
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = if (breaksLines) ImeAction.Default else ImeAction.Send,
            ),
            keyboardActions = KeyboardActions(onSend = { onSend() }),
            maxLines = 5,
            decorationBox = { field ->
                Box(Modifier.padding(vertical = 10.dp)) {
                    if (value.text.isEmpty()) {
                        // TalkBack would read it after the field's name, which already says it.
                        Text(placeholder, style = textStyle, color = colors.muted, modifier = Modifier.clearAndSetSemantics {})
                    }
                    field()
                }
            },
            modifier = Modifier
                .weight(1f)
                .focusRequester(focus)
                .onFocusChanged { focused = it.isFocused }
                .semantics { contentDescription = label },
        )
        if (microphone != null && enabled && !canSend) {
            MicrophoneCircle(onClick = { microphone.speakInto(place) })
        } else {
            SendCircle(ready = canSend, label = sendLabel, onClick = onSend)
        }
    }
}

/** What becomes of the text: kept until it's saved. */
@Composable
private fun Foot(sent: Boolean) {
    val colors = MultiTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 18.dp, end = 18.dp, top = 7.dp, bottom = 10.dp),
    ) {
        Icon(
            if (sent) Icons.Outlined.Info else Icons.Default.Check,
            contentDescription = null,
            tint = colors.muted,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = if (sent) "Not saved yet. It waits here until you save it." else "Your text stays here until the task is saved.",
            style = MultiTheme.typography.small.copy(fontSize = 12.sp, lineHeight = 16.sp),
            color = colors.muted,
        )
    }
}

/** "task", "event" or "note", as the card and Save call it. */
internal fun VoiceTarget.noun(): String = name.lowercase(Locale.ROOT)

package com.example.multi

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.multi.R
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.attachments.filesCount
import com.example.multi.ui.components.EmptyCard
import com.example.multi.ui.components.LoadingCards
import com.example.multi.ui.components.MenuItem
import com.example.multi.ui.components.Message
import com.example.multi.ui.components.MessageKind
import com.example.multi.ui.components.Messages
import com.example.multi.ui.components.MultiCard
import com.example.multi.ui.components.MultiMenu
import com.example.multi.ui.components.PageError
import com.example.multi.ui.components.Pill
import com.example.multi.ui.components.PillTone
import com.example.multi.ui.components.QuietButton
import com.example.multi.ui.components.menuGround
import com.example.multi.ui.components.rememberTakesLong
import com.example.multi.ui.navigation.LocalPageChrome
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.ScrollsToTopOnReselect
import com.example.multi.ui.notes.NoteItem
import com.example.multi.ui.notes.NotesViewModel
import com.example.multi.ui.notes.editedLabel
import com.example.multi.ui.notes.fileUri
import com.example.multi.ui.notes.notesCount
import com.example.multi.ui.notes.wordsLabel
import com.example.multi.ui.theme.MultiMotion
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.trash.TrashKind
import com.example.multi.util.formatDuration
import com.example.multi.util.shareNotesAsDocx
import com.example.multi.util.shareNotesAsPdf
import com.example.multi.util.shareNotesAsTxt
import com.example.multi.util.spokenDuration

/** Opens note [id], or the file that it is, [fileUri], in the app that the phone opens such a file with. */
internal fun Navigator.openNote(id: Long, fileUri: String?, context: Context) {
    if (fileUri == null) return open(Screen.Note(id))
    val file = fileUri.toUri()
    context.contentResolver.takePersistableUriPermission(file, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent(Intent.ACTION_VIEW, file).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
}

/** Room at the bottom of the list for the selection bar, which floats over it. */
private val SELECTION_BAR_SPACE = 88.dp

/**
 * The notes list, in the menu (#762, #897), as DESIGN.md draws it: "Notes"
 * with "+ Note" and how many there are, then a card for each note, most
 * recently opened first. A long press selects notes, to delete or share them
 * from the bar that comes up at the bottom. [NotesViewModel] owns the notes.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NotesDestination(navigator: Navigator, messages: Messages) {
    val context = LocalContext.current
    val viewModel: NotesViewModel = viewModel(
        factory = NotesViewModel.factory(
            ServiceLocator.provideNotesRepository(context),
            ServiceLocator.provideEventsRepository(context),
            ServiceLocator.provideAttachmentsRepository(context),
        ),
    )
    val voiceNotes = remember { ServiceLocator.provideAudioNoteRecorder(context) }
    val newVoiceNote = rememberVoiceNoteStart(voiceNotes.modes) {
        voiceNotes.startAtOnce()
        navigator.open(Screen.AudioNote())
    }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    ScrollsToTopOnReselect(listState)
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    val selectedIds = rememberSaveable(
        saver = listSaver<SnapshotStateList<Long>, Long>(save = { it.toList() }, restore = { it.toMutableStateList() }),
    ) { mutableStateListOf() }

    // Now, for when each note was edited: read again as the list changes and when the page is back in front.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { now = System.currentTimeMillis() }
    LaunchedEffect(uiState.items) { now = System.currentTimeMillis() }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        uri?.let {
            context.contentResolver.takePersistableUriPermission(
                it, Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
            var name: String? = null
            context.contentResolver.query(
                it, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) name = c.getString(idx)
                }
            }
            viewModel.importNote(name ?: "Imported File", it.toString())
        }
    }
    uiState.errorMessage?.let { message ->
        LaunchedEffect(message) {
            viewModel.consumeError()
            messages.say(Message(message, kind = MessageKind.ERROR))
        }
    }

    fun exitSelection() {
        selectedIds.clear()
        selectionMode = false
    }

    fun toggle(id: Long) {
        if (id in selectedIds) {
            selectedIds.remove(id)
            if (selectedIds.isEmpty()) selectionMode = false
        } else {
            selectedIds.add(id)
        }
    }

    BackHandler(enabled = selectionMode) { exitSelection() }

    val showsTitle = LocalPageChrome.current.isTopLevel
    SegmentPage(title = "Notes", onBack = navigator::back, showsTitle = false, isLoading = uiState.isLoading) {
        if (uiState.loadFailed) return@SegmentPage PageError(onRetry = viewModel::retry)
        val header = @Composable {
            NotesHeader(
                showsTitle = showsTitle,
                // While they load the line is there, but empty, so that nothing moves once they do.
                summary = if (!uiState.isLoading) notesCount(uiState.items.size) else if (rememberTakesLong()) "Loading..." else "",
                showsActions = !selectionMode,
                // It needs a microphone (#737).
                canRecordVoiceNotes = voiceNotes.modes.isNotEmpty(),
                onNewNote = { navigator.open(Screen.NewNote()) },
                onNewVoiceNote = newVoiceNote,
                onImport = { importLauncher.launch(arrayOf("*/*")) },
                onOpenTrash = { navigator.open(Screen.Trash(TrashKind.NOTE)) },
            )
        }
        Box(modifier = Modifier.fillMaxSize()) {
            // One list whatever there is to show, so the header, with its menu if it's open, stays as notes load,
            // come or go.
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = if (selectionMode) SELECTION_BAR_SPACE else 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "header") { header() }
                if (uiState.isLoading) {
                    item(key = "loading") {
                        LoadingCards("Loading notes", count = 3, height = 144.dp, gap = 12.dp, Modifier.padding(horizontal = 16.dp), corners = 16.dp)
                    }
                }
                if (uiState.isEmpty) {
                    item(key = "empty") {
                        EmptyCard(
                            title = "No notes yet.",
                            text = "Capture meeting takeaways, research and ideas. Link a note to a project to share it with the team.",
                            action = "Write your first note",
                            actionHeight = 44.dp,
                            onAction = { navigator.open(Screen.NewNote()) },
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                }
                items(uiState.items, key = { it.id }) { item ->
                    NoteCard(
                        item = item,
                        now = now,
                        selectionMode = selectionMode,
                        selected = item.id in selectedIds,
                        onClick = { if (selectionMode) toggle(item.id) else navigator.openNote(item.id, item.note.fileUri, context) },
                        onLongClick = {
                            if (!selectionMode) selectionMode = true
                            toggle(item.id)
                        },
                        onOpenEvent = { eventId -> navigator.open(Screen.Calendar(eventId = eventId)) },
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }

            AnimatedVisibility(
                visible = selectionMode,
                enter = fadeIn(tween(MultiMotion.DurationFast)) + slideInVertically { it / 2 },
                exit = fadeOut(tween(MultiMotion.DurationFast)) + slideOutVertically { it / 2 },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                SelectionBar(
                    count = selectedIds.size,
                    onClose = { exitSelection() },
                    onShare = { share ->
                        share(uiState.notes.filter { it.id in selectedIds })
                        exitSelection()
                    },
                    onDelete = {
                        viewModel.moveToTrash(selectedIds.toSet())
                        exitSelection()
                    },
                )
            }
        }
    }
}

/**
 * "Notes", then its buttons: ⋯ (Import a file, Trash), the microphone for a
 * new voice note and "+ Note"; under them, how many notes there are. A list
 * opened over another page has its title in the top bar instead.
 */
@Composable
internal fun NotesHeader(
    showsTitle: Boolean,
    summary: String?,
    showsActions: Boolean,
    canRecordVoiceNotes: Boolean,
    onNewNote: () -> Unit,
    onNewVoiceNote: () -> Unit,
    onImport: () -> Unit,
    onOpenTrash: () -> Unit,
) {
    val colors = MultiTheme.colors
    Column(Modifier.padding(bottom = 4.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(start = 16.dp, end = 16.dp),
        ) {
            if (showsTitle) {
                Text(
                    text = "Notes",
                    style = MultiTheme.typography.pageTitle,
                    color = colors.ink,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            if (showsActions) {
                MoreOptions(onImport = onImport, onOpenTrash = onOpenTrash)
                if (canRecordVoiceNotes) NewVoiceNoteButton(onNewVoiceNote)
                QuietButton(
                    onClick = onNewNote,
                    height = 36.dp,
                    corners = 12.dp,
                    modifier = Modifier.padding(start = 4.dp),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(
                        text = "Note",
                        style = MultiTheme.typography.body.copy(fontSize = 13.5.sp, fontWeight = FontWeight(600)),
                        // What TalkBack calls the button. On the button itself, this would take its click away.
                        modifier = Modifier
                            .padding(start = 6.dp)
                            .clearAndSetSemantics { contentDescription = "New note" },
                    )
                }
            }
        }
        if (summary != null) {
            Text(
                text = summary,
                style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp),
                color = colors.muted,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }
}

/** ⋯, with what the list does besides making notes: Import a file and Trash. */
@Composable
private fun MoreOptions(onImport: () -> Unit, onOpenTrash: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, modifier = Modifier.menuGround(expanded)) {
            Icon(Icons.Default.MoreHoriz, contentDescription = "More options", tint = MultiTheme.colors.ink)
        }
        MultiMenu(expanded = expanded, onDismiss = { expanded = false }) {
            MenuItem(
                text = "Import a file",
                icon = R.drawable.ic_folder,
                onClick = {
                    expanded = false
                    onImport()
                },
            )
            MenuItem(
                text = "Trash",
                icon = R.drawable.ic_trash_2,
                onClick = {
                    expanded = false
                    onOpenTrash()
                },
            )
        }
    }
}

/** New voice note (#737): a 40 dp `raised` circle with an `accent` microphone, in its 48 dp target. */
@Composable
private fun NewVoiceNoteButton(onClick: () -> Unit) {
    val colors = MultiTheme.colors
    IconButton(onClick = onClick) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(40.dp)
                .background(colors.raised, CircleShape)
                .border(1.dp, colors.line, CircleShape),
        ) {
            Icon(Icons.Outlined.Mic, contentDescription = "New voice note", tint = colors.accent, modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * A note's card: its title, the start of its text, then when it was edited
 * and its words, with a chip for its recording, its files or its event. While
 * notes are selected, a box says whether this one is.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun NoteCard(
    item: NoteItem,
    now: Long,
    selectionMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onOpenEvent: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MultiTheme.colors
    val typography = MultiTheme.typography
    MultiCard(
        selected = selected,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 13.dp, bottom = 14.dp),
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .combinedClickable(
                onClick = onClick,
                role = if (selectionMode) Role.Checkbox else null,
                onLongClickLabel = if (selectionMode) null else "Select",
                // While notes are selected, a long press is a tap: it selects this one or leaves it out.
                onLongClick = if (selectionMode) null else onLongClick,
            )
            // TalkBack says whether it's selected: the box in it is only a picture.
            .then(if (selectionMode) Modifier.semantics { toggleableState = ToggleableState(selected) } else Modifier),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (selectionMode) {
                Checkbox(
                    checked = selected,
                    onCheckedChange = null,
                    colors = CheckboxDefaults.colors(checkedColor = colors.accent, uncheckedColor = colors.muted, checkmarkColor = colors.accentInk),
                    modifier = Modifier.padding(end = 12.dp),
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = typography.cardTitle.copy(fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = (-0.01).em),
                    color = colors.ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val preview = item.preview.ifEmpty { if (item.isWriting) "Writing the words…" else "" }
                if (preview.isNotEmpty()) {
                    Text(
                        text = preview,
                        style = typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp),
                        color = colors.muted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                ) {
                    Text(
                        text = cardMeta(item, now),
                        style = typography.small,
                        color = colors.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (item.isFile) Pill(text = "File", icon = Icons.Outlined.Description)
                    if (item.files > 0) Pill(text = filesCount(item.files), icon = Icons.Outlined.AttachFile)
                    if (item.isAudio) SoundPill(item.length)
                    item.event?.let { event ->
                        Pill(
                            text = event.title?.takeIf { it.isNotBlank() }?.let { "Event · $it" } ?: "Event",
                            icon = Icons.Outlined.CalendarToday,
                            tone = PillTone.Accent,
                            onClick = { onOpenEvent(event.id) },
                            modifier = Modifier.widthIn(max = 200.dp),
                        )
                    }
                }
            }
        }
    }
}

/** How long a voice note's sound is, such as "0:36", or "Voice note" when that can't be read. */
@Composable
private fun SoundPill(length: Long?) = Pill(
    text = length?.let(::formatDuration) ?: "Voice note",
    icon = ImageVector.vectorResource(R.drawable.ic_audio_lines),
    modifier = Modifier.clearAndSetSemantics {
        contentDescription = listOfNotNull("Voice note", length?.let(::spokenDuration)).joinToString(", ")
    },
)

/** "Edited today · 72 words": a voice note's chip says how long it is in place of its words, and a note without words has none. */
private fun cardMeta(item: NoteItem, now: Long): String = listOfNotNull(
    item.edited.takeIf { it > 0 }?.let { editedLabel(it, now) },
    wordsLabel(item.words).takeIf { item.words > 0 && !item.isAudio },
).joinToString(" · ")

/**
 * What can be done with the notes selected: share them as a Word file, plain
 * text or a PDF, or delete them, which moves them to the trash. × or Back
 * stops selecting. A `raised` bar, as the AI bar is, that floats over the
 * bottom of the list.
 */
@Composable
internal fun SelectionBar(
    count: Int,
    onClose: () -> Unit,
    onShare: (share: (List<Note>) -> Unit) -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MultiTheme.colors
    var shareMenuExpanded by remember { mutableStateOf(false) }
    Surface(
        color = colors.raised,
        contentColor = colors.ink,
        shape = CircleShape,
        border = BorderStroke(1.dp, colors.line),
        shadowElevation = 6.dp,
        modifier = Modifier
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .heightIn(min = 56.dp)
                .padding(horizontal = 4.dp),
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = "Stop selecting", tint = colors.ink)
            }
            Text(
                // Empty while the bar leaves, once nothing is selected.
                text = if (count > 0) "$count selected" else "",
                style = MultiTheme.typography.cardTitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box {
                IconButton(onClick = { shareMenuExpanded = true }, modifier = Modifier.menuGround(shareMenuExpanded)) {
                    Icon(Icons.Outlined.Share, contentDescription = "Share", tint = colors.ink)
                }
                MultiMenu(expanded = shareMenuExpanded, onDismiss = { shareMenuExpanded = false }) {
                    fun shareAs(share: (List<Note>) -> Unit) {
                        shareMenuExpanded = false
                        onShare(share)
                    }
                    MenuItem("Word (.docx)", onClick = { shareAs { shareNotesAsDocx(it, context) } })
                    MenuItem("Plain text (.txt)", onClick = { shareAs { shareNotesAsTxt(it, context) } })
                    MenuItem("PDF", onClick = { shareAs { shareNotesAsPdf(it, context) } })
                }
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Outlined.Delete, contentDescription = "Delete", tint = colors.danger)
            }
        }
    }
}

package com.example.multi

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.Composable
import com.example.multi.ui.components.Pill
import com.example.multi.ui.components.PillTone
import com.example.multi.ui.theme.Geist
import com.example.multi.ui.theme.MultiTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.viewModels
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.notes.AudioPlayerCard
import com.example.multi.ui.notes.NoteEditorArgs
import com.example.multi.ui.notes.NoteEditorViewModel
import com.example.multi.ui.notes.NotePlayerViewModel
import com.example.multi.ui.voice.DictationResults
import com.example.multi.ui.voice.DictationViewModel
import com.example.multi.ui.voice.ListeningPanel
import com.example.multi.ui.voice.MicrophoneButton
import com.example.multi.ui.voice.withDictation
import com.example.multi.util.capitalizeSentences
import com.example.multi.util.toDateString
import com.example.multi.util.shareAsTxt
import com.example.multi.util.showModernToast
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

const val EXTRA_NOTE_ID = "extra_note_id"
const val EXTRA_NOTE_CONTENT = "extra_note_content"
const val EXTRA_NOTE_CREATED = "extra_note_created"
const val EXTRA_NOTE_HEADER = "extra_note_header"
const val EXTRA_NOTE_READ_ONLY = "extra_note_read_only"
const val EXTRA_NOTE_DELETED = "extra_note_deleted"
const val EXTRA_NOTE_SCROLL = "extra_note_scroll"
const val EXTRA_NOTE_CURSOR = "extra_note_cursor"
const val EXTRA_NOTE_ATTACHMENT_URI = "extra_note_attachment_uri"
/** An audio note's recording (#737): without it, the editor shows no player and may delete an emptied note. */
const val EXTRA_NOTE_AUDIO_FILE = "extra_note_audio_file"
const val EXTRA_NOTE_BACK_TARGET = "extra_note_back_target"

/** Saved state: the note's ID, to read the note again if Android ends the app's process. */
private const val STATE_NOTE_ID = "state_note_id"

/** The note's fields, for where spoken words go: the one last typed in. */
private enum class NoteField { TITLE, TEXT }

class NoteEditorActivity : SegmentActivity("Note") {
    override val hasOverflowMenu: Boolean get() = true

    /** The note ID saved before Android ended the app's process, or null when the editor opens afresh. */
    private var restoredNoteId: Long? = null

    private val viewModel: NoteEditorViewModel by viewModels {
        NoteEditorViewModel.factory(ServiceLocator.provideNotesRepository(this), intent.toNoteEditorArgs(restoredNoteId))
    }

    private val dictation: DictationViewModel by viewModels {
        DictationViewModel.factory(ServiceLocator.provideSpeechToText(this))
    }

    /** The player for an audio note's recording, made the first time it shows. */
    private val player: NotePlayerViewModel by viewModels {
        NotePlayerViewModel.factory(
            audioFile = checkNotNull(viewModel.audioFile) { "Not an audio note" },
            files = ServiceLocator.provideAudioFiles(this),
            newPlayer = { ServiceLocator.provideAudioPlayer() },
        )
    }

    /** Whether the microphone button shows: for a note that can be changed, on a phone that can turn speech into text. */
    private val canDictate: Boolean get() = !viewModel.readOnly && dictation.available

    private val textSizeState = mutableIntStateOf(20)
    private val showSizeDialogState = mutableStateOf(false)

    private var textSize by textSizeState
    private var showSizeDialog by showSizeDialogState

    override fun onCreate(savedInstanceState: Bundle?) {
        // Read before super.onCreate sets the content, which asks for the ViewModel.
        restoredNoteId = savedInstanceState?.takeIf { it.containsKey(STATE_NOTE_ID) }?.getLong(STATE_NOTE_ID)
        super.onCreate(savedInstanceState)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!viewModel.readOnly) outState.putLong(STATE_NOTE_ID, viewModel.noteId)
    }

    override fun navigateBackOrFinish() {
        val backTargetName = intent.getStringExtra(EXTRA_NOTE_BACK_TARGET)
        if (!backTargetName.isNullOrBlank()) {
            val backTarget = runCatching { Class.forName(backTargetName) }
                .getOrNull()
                ?.takeIf { Activity::class.java.isAssignableFrom(it) } as? Class<out Activity>
            if (backTarget != null) {
                startActivity(
                    Intent(this, backTarget).apply {
                        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                )
                finish()
                return
            }
        }
        super.navigateBackOrFinish()
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    override fun SegmentContent() {
        val context = LocalContext.current
        val ready by viewModel.ready.collectAsStateWithLifecycle()
        val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
        errorMessage?.let { message ->
            LaunchedEffect(message) {
                context.showModernToast(message)
                viewModel.consumeError()
            }
        }
        LaunchedEffect(viewModel) {
            // Delete moved the note to the trash: close the editor.
            viewModel.closed.first { it }
            finish()
        }

        Surface(modifier = Modifier.fillMaxSize()) {
            // An editor that Android brought back shows its note once it has read it again.
            if (!ready) return@Surface
            val scope = rememberCoroutineScope()
            val readOnly = viewModel.readOnly
            val scrollState = rememberScrollState(initial = viewModel.scroll)
            val headerBringIntoView = remember { BringIntoViewRequester() }
            val textBringIntoView = remember { BringIntoViewRequester() }
            val headerState = remember { mutableStateOf(TextFieldValue(viewModel.header, TextRange(viewModel.header.length))) }
            val textState = remember { mutableStateOf(TextFieldValue(viewModel.content, TextRange(viewModel.cursor))) }
            val textFocusRequester = remember { FocusRequester() }
            var dictationTarget by remember { mutableStateOf(NoteField.TEXT) }
            var textSize by textSizeState
            var showSizeDialog by showSizeDialogState

            val density = LocalDensity.current

            LaunchedEffect(scrollState.value) { viewModel.onScroll(scrollState.value) }
            LaunchedEffect(Unit) {
                if (!readOnly) {
                    textFocusRequester.requestFocus()
                }
            }

            // Typed and spoken words both go through these.
            fun onHeaderTyped(value: TextFieldValue) {
                if (value.text.lines().size <= 3) {
                    val formatted = value.text.capitalizeSentences()
                    val changed = formatted != headerState.value.text
                    headerState.value = value.copy(text = formatted)
                    if (changed) viewModel.onHeaderChange(formatted)
                }
            }

            fun onTextTyped(value: TextFieldValue) {
                val formatted = value.text.capitalizeSentences()
                textState.value = value.copy(text = formatted)
                viewModel.onContentChange(formatted, value.selection.start)
            }

            if (canDictate) {
                DictationResults(dictation) { spoken ->
                    when (dictationTarget) {
                        NoteField.TITLE -> onHeaderTyped(headerState.value.withDictation(spoken.replace('\n', ' ')))
                        NoteField.TEXT -> onTextTyped(textState.value.withDictation(spoken))
                    }
                }
            }

            val spacing = MultiTheme.spacing
            Column(Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = spacing.xl)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scrollState)
                            .imePadding()
                    ) {
                        Spacer(Modifier.height(spacing.sm))
                        Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                            Pill(
                                text = viewModel.created.toDateString(),
                                icon = Icons.Default.CalendarToday,
                            )
                            if (readOnly && viewModel.deleted != 0L) {
                                val daysLeft = ((viewModel.deleted + 30L * 24 * 60 * 60 * 1000 - System.currentTimeMillis()) / (24 * 60 * 60 * 1000)).toInt().coerceAtLeast(0)
                                Pill(
                                    text = "$daysLeft days left",
                                    icon = Icons.Default.Schedule,
                                    tone = PillTone.Warning,
                                )
                            }
                        }
                        if (viewModel.audioFile != null) {
                            val playerState by player.state.collectAsStateWithLifecycle()
                            Spacer(Modifier.height(spacing.md))
                            AudioPlayerCard(
                                state = playerState,
                                onToggle = { player.toggle() },
                                onSeek = { player.seekTo(it) },
                            )
                        }
                        Spacer(Modifier.height(spacing.lg))
                        Box {
                            if (headerState.value.text.isEmpty()) {
                                Text(
                                    text = "Title",
                                    style = MaterialTheme.typography.headlineSmall.copy(
                                        fontFamily = Geist,
                                        fontSize = (textSize + 6).sp,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                )
                            }
                            BasicTextField(
                                value = headerState.value,
                                onValueChange = { onHeaderTyped(it) },
                                enabled = !readOnly,
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .bringIntoViewRequester(headerBringIntoView)
                                    .onFocusEvent {
                                        if (it.isFocused) {
                                            dictationTarget = NoteField.TITLE
                                            scope.launch {
                                                headerBringIntoView.bringIntoView()
                                            }
                                        }
                                    },
                                textStyle = TextStyle(
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontFamily = Geist,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = (textSize + 6).sp,
                                    lineHeight = (textSize + 12).sp,
                                ),
                                keyboardOptions = KeyboardOptions.Default.copy(
                                    capitalization = KeyboardCapitalization.Sentences
                                ),
                                maxLines = 3
                            )
                        }

                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = spacing.md),
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )

                        Box(modifier = Modifier.weight(1f)) {
                            if (textState.value.text.isEmpty()) {
                                Text(
                                    text = "Start writing…",
                                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = textSize.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                )
                            }
                            BasicTextField(
                                value = textState.value,
                                onValueChange = { onTextTyped(it) },
                                enabled = !readOnly,
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .focusRequester(textFocusRequester)
                                    .bringIntoViewRequester(textBringIntoView)
                                    .onFocusEvent {
                                        if (it.isFocused) {
                                            dictationTarget = NoteField.TEXT
                                            scope.launch {
                                                textBringIntoView.bringIntoView()
                                            }
                                        }
                                    },
                                textStyle = TextStyle(
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontFamily = Geist,
                                    fontSize = textSize.sp,
                                    lineHeight = (textSize * 1.55f).sp,
                                ),
                                keyboardOptions = KeyboardOptions.Default.copy(
                                    capitalization = KeyboardCapitalization.Sentences
                                )
                            )
                        }
                        Spacer(Modifier.height(spacing.xxl))
                    }


                    if (!readOnly) {
                        // Top bar actions handle share and delete. Only dialog is shown here.
                        if (showSizeDialog) {
                            AlertDialog(
                                onDismissRequest = { showSizeDialog = false },
                                confirmButton = {
                                    TextButton(onClick = { showSizeDialog = false }) { Text("Close") }
                                },
                                title = { Text("Select Text Size") },
                                text = {
                                    Column {
                                        listOf(16, 20, 24, 28, 32).forEach { size ->
                                            Button(
                                                onClick = {
                                                    textSize = size
                                                    showSizeDialog = false
                                                },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 4.dp)
                                            ) {
                                                Text("${size}sp")
                                            }
                                        }
                                    }
                                }
                            )
                        }
                    }

                }
                // Spoken words show here while the person speaks, above the keyboard.
                if (canDictate) {
                    ListeningPanel(dictation, Modifier.padding(horizontal = spacing.md, vertical = spacing.sm))
                }
            }
        }
    }

    @Composable
    override fun SegmentActions() {
        // The microphone; the rest is in the overflow menu.
        val ready by viewModel.ready.collectAsStateWithLifecycle()
        if (ready && canDictate) MicrophoneButton(dictation)
    }

    @Composable
    override fun OverflowMenuItems(onDismiss: () -> Unit) {
        val context = LocalContext.current

        DropdownMenuItem(
            text = { Text("Share") },
            onClick = {
                onDismiss()
                viewModel.currentNote().shareAsTxt(context)
            }
        )
        DropdownMenuItem(
            text = { Text("Text Size") },
            onClick = {
                onDismiss()
                showSizeDialog = true
            }
        )
        DropdownMenuItem(
            text = { Text("Delete") },
            onClick = {
                onDismiss()
                viewModel.moveToTrash()
            }
        )
    }

    override fun onStop() {
        super.onStop()
        // What was said before leaving goes in when the editor is back.
        dictation.stop()
        if (viewModel.audioFile != null) player.pause()
        viewModel.saveOnLeave()
    }
}

/** Opens [note] in the editor, where it was left, with its recording if it's an audio note. */
fun noteEditorIntent(context: Context, note: Note): Intent =
    Intent(context, NoteEditorActivity::class.java)
        .putExtra(EXTRA_NOTE_ID, note.id)
        .putExtra(EXTRA_NOTE_HEADER, note.header)
        .putExtra(EXTRA_NOTE_CONTENT, note.content)
        .putExtra(EXTRA_NOTE_CREATED, note.created)
        .putExtra(EXTRA_NOTE_SCROLL, note.scroll)
        .putExtra(EXTRA_NOTE_CURSOR, note.cursor)
        .putExtra(EXTRA_NOTE_ATTACHMENT_URI, note.attachmentUri)
        .putExtra(EXTRA_NOTE_AUDIO_FILE, note.audioFile)

private fun Intent.toNoteEditorArgs(restoredNoteId: Long?) = NoteEditorArgs(
    noteId = getLongExtra(EXTRA_NOTE_ID, 0L),
    header = getStringExtra(EXTRA_NOTE_HEADER) ?: "",
    content = getStringExtra(EXTRA_NOTE_CONTENT) ?: "",
    created = getLongExtra(EXTRA_NOTE_CREATED, System.currentTimeMillis()),
    deleted = getLongExtra(EXTRA_NOTE_DELETED, 0L),
    scroll = getIntExtra(EXTRA_NOTE_SCROLL, 0),
    cursor = getIntExtra(EXTRA_NOTE_CURSOR, 0),
    attachmentUri = getStringExtra(EXTRA_NOTE_ATTACHMENT_URI),
    audioFile = getStringExtra(EXTRA_NOTE_AUDIO_FILE),
    readOnly = getBooleanExtra(EXTRA_NOTE_READ_ONLY, false),
    restoredNoteId = restoredNoteId,
)

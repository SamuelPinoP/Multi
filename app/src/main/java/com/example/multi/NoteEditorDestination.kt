package com.example.multi

import android.os.Bundle
import androidx.activity.compose.BackHandler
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.core.os.bundleOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.multi.data.NotesRepository
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.navigation.LeaveEffect
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.Screen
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

/** Saved state: the note's ID, to read the note again if Android ends the app's process. */
private const val STATE_NOTE_ID = "state_note_id"

/** The note's fields, for where spoken words go: the one last typed in. */
private enum class NoteField { TITLE, TEXT }

/** The note editor, with the note that [screen] names: a saved one, a new one or one in the trash. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NoteEditorDestination(screen: Screen, navigator: Navigator) {
    val context = LocalContext.current
    val viewModel: NoteEditorViewModel = viewModel(
        factory = noteEditorFactory(screen, ServiceLocator.provideNotesRepository(context)),
    )
    val dictation: DictationViewModel = viewModel(
        factory = DictationViewModel.factory(ServiceLocator.provideSpeechToText(context)),
    )
    val readOnly = viewModel.readOnly
    // Whether the microphone button shows: for a note that can be changed, on a phone that can turn speech into text.
    val canDictate = !readOnly && dictation.available
    var textSize by rememberSaveable { mutableIntStateOf(20) }
    var showSizeDialog by rememberSaveable { mutableStateOf(false) }
    val ready by viewModel.ready.collectAsStateWithLifecycle()
    val revision by viewModel.revision.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()

    val backToNotes = (screen as? Screen.Note)?.backToNotes == true
    fun goBack() = if (backToNotes) navigator.replaceWith(Screen.Notes) else navigator.back()
    BackHandler(enabled = backToNotes) { goBack() }

    LeaveEffect {
        // What was said before leaving goes in when the editor is back.
        dictation.stop()
        viewModel.saveOnLeave()
    }
    // The widget can open this note again, over this editor, and it can be changed there.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.onReturn() }
    DisposableEffect(viewModel) {
        onDispose { viewModel.onCovered() }
    }
    errorMessage?.let { message ->
        LaunchedEffect(message) {
            context.showModernToast(message)
            viewModel.consumeError()
        }
    }
    LaunchedEffect(viewModel) {
        // Delete moved the note to the trash: close the editor.
        viewModel.closed.first { it }
        navigator.back()
    }
    LaunchedEffect(viewModel, navigator) {
        viewModel.gone.first { it }
        navigator.startOver(Screen.Notes)
    }
    LaunchedEffect(viewModel, navigator) {
        // The app reopens on a new note as well, once it's saved. That can be after the person left the app, so this
        // collects in the background too.
        if (!readOnly) viewModel.savedId.collect { id -> if (id != 0L) navigator.becomes(Screen.Note(id)) }
    }
    SegmentPage(
        title = "Note",
        onBack = { goBack() },
        // The microphone; the rest is in the overflow menu.
        actions = { if (ready && canDictate) MicrophoneButton(dictation) },
        overflowItems = { onDismiss ->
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
        },
    ) {
        Surface(modifier = Modifier.fillMaxSize()) {
            // An editor that Android or the person brought back shows its note once it has read it again.
            if (!ready) return@Surface
            val scope = rememberCoroutineScope()
            val scrollState = key(revision) { rememberScrollState(initial = viewModel.scroll) }
            val headerBringIntoView = remember { BringIntoViewRequester() }
            val textBringIntoView = remember { BringIntoViewRequester() }
            val headerState = remember(revision) { mutableStateOf(TextFieldValue(viewModel.header, TextRange(viewModel.header.length))) }
            val textState = remember(revision) { mutableStateOf(TextFieldValue(viewModel.content, TextRange(viewModel.cursor))) }
            val textFocusRequester = remember { FocusRequester() }
            var dictationTarget by remember { mutableStateOf(NoteField.TEXT) }

            val density = LocalDensity.current

            LaunchedEffect(scrollState.value) { viewModel.onScroll(scrollState.value) }
            LaunchedEffect(Unit) {
                if (!readOnly) {
                    textFocusRequester.requestFocus()
                }
            }

            // Sync changed the note and that isn't drawn yet: a letter typed into the old text would bring all of it back.
            fun isOld() = revision != viewModel.revision.value

            // Typed and spoken words both go through these.
            fun onHeaderTyped(value: TextFieldValue) {
                if (value.text.lines().size <= 3 && !isOld()) {
                    val formatted = value.text.capitalizeSentences()
                    val changed = formatted != headerState.value.text
                    headerState.value = value.copy(text = formatted)
                    if (changed) viewModel.onHeaderChange(formatted)
                }
            }

            fun onTextTyped(value: TextFieldValue) {
                if (isOld()) return
                val formatted = value.text.capitalizeSentences()
                // The keyboard also reports which word it underlines, even after the person left: that changes nothing.
                val changed = formatted != textState.value.text || value.selection.start != textState.value.selection.start
                textState.value = value.copy(text = formatted)
                if (changed) viewModel.onContentChange(formatted, value.selection.start)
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
                        viewModel.audioFile?.let { audioFile ->
                            val player: NotePlayerViewModel = viewModel(
                                factory = NotePlayerViewModel.factory(
                                    audioFile = audioFile,
                                    files = ServiceLocator.provideAudioFiles(context),
                                    newPlayer = { ServiceLocator.provideAudioPlayer() },
                                ),
                            )
                            LeaveEffect { player.pause() }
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
}

/**
 * Makes the editor's ViewModel for [screen]. It keeps the note's ID in the
 * screen's saved state, so an editor that Android brings back after ending the
 * app's process opens the note it had, also when it started as a new one.
 */
private fun noteEditorFactory(screen: Screen, repository: NotesRepository): ViewModelProvider.Factory = viewModelFactory {
    initializer {
        val state = createSavedStateHandle()
        val restoredNoteId = state.get<Bundle>(STATE_NOTE_ID)?.getLong(STATE_NOTE_ID)
        val args = when {
            restoredNoteId != null ->
                NoteEditorArgs(noteId = restoredNoteId, trashed = screen is Screen.TrashedNote, broughtBack = true)
            screen is Screen.Note -> NoteEditorArgs(noteId = screen.id)
            screen is Screen.TrashedNote -> NoteEditorArgs(noteId = screen.id, trashed = true)
            screen is Screen.NewNote -> NoteEditorArgs(header = screen.title, content = screen.text, cursor = screen.text.length)
            else -> error("$screen isn't a note")
        }
        NoteEditorViewModel(repository, args).also { viewModel ->
            state.setSavedStateProvider(STATE_NOTE_ID) { bundleOf(STATE_NOTE_ID to viewModel.noteId) }
        }
    }
}

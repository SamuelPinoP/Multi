package com.example.multi

import android.os.Bundle
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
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
import com.example.multi.data.RecordingWords
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.attachments.AddFilesButton
import com.example.multi.ui.attachments.AttachmentsStrip
import com.example.multi.ui.attachments.AttachmentsViewModel
import com.example.multi.ui.attachments.filesOn
import com.example.multi.ui.attachments.rememberFilePickers
import com.example.multi.ui.attachments.titleOf
import com.example.multi.ui.navigation.LeaveEffect
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.notes.NoteEditorArgs
import com.example.multi.ui.notes.NoteEditorViewModel
import com.example.multi.ui.notes.NotePlayerViewModel
import com.example.multi.ui.notes.NoteTextField
import com.example.multi.ui.notes.PlayerState
import com.example.multi.ui.notes.VoiceNoteButton
import com.example.multi.ui.notes.VoiceNoteSound
import com.example.multi.ui.notes.editedLabel
import com.example.multi.ui.notes.noteTitle
import com.example.multi.ui.notes.soundName
import com.example.multi.ui.notes.wordsLabel
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.trash.DaysLeftChip
import com.example.multi.ui.trash.DeleteForeverDialog
import com.example.multi.ui.trash.TrashKind
import com.example.multi.ui.trash.text
import com.example.multi.ui.voice.DictationResults
import com.example.multi.ui.voice.DictationViewModel
import com.example.multi.ui.voice.ListeningPanel
import com.example.multi.ui.voice.MicrophoneButton
import com.example.multi.ui.voice.withDictation
import com.example.multi.util.TextMetrics
import com.example.multi.util.offMainThread
import com.example.multi.util.shareAsTxt
import com.example.multi.util.showModernToast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Saved state: the note's ID, to read the note again if Android ends the app's process. */
private const val STATE_NOTE_ID = "state_note_id"

/** The note's fields, for where spoken words go: the one last typed in. */
private enum class NoteField { TITLE, TEXT }

/** The text sizes the editor offers, in sp, with their names. The title is 6 sp bigger. */
private val TEXT_SIZES = listOf(16 to "Small", 20 to "Medium", 24 to "Large", 28 to "Larger", 32 to "Largest")

/** The text size a note opens with: its title is then 26 sp, as DESIGN.md has it. */
private const val DEFAULT_TEXT_SIZE = 20

/** The space on both sides of the note. */
private val PAGE_MARGIN = 20.dp

/** How high the page above the keyboard has to be for the note's files to stay, with room for a few lines of text under them. */
private val HEIGHT_WITH_FILES = 360.dp

/**
 * The note editor, with the note that [screen] names: a saved one, a new one or one in the trash.
 *
 * A page over the notes list (#762), as DESIGN.md draws it: Back, then whether the note is saved, the microphone, the
 * text size, Share and ⋯ (Delete) in the top bar; the title, when it was edited and its words, with "Voice note" to add a
 * recording (#905) and a paperclip that adds files, then its files (#865), its recording and its text. For a note in the
 * trash, ⋯ has Restore and Delete forever (#764), and [say] tells the person which one it did.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun NoteEditorDestination(screen: Screen, navigator: Navigator, say: (String) -> Unit = {}) {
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
    var textSize by rememberSaveable { mutableIntStateOf(DEFAULT_TEXT_SIZE) }
    var deletingForever by rememberSaveable { mutableStateOf(false) }
    val ready by viewModel.ready.collectAsStateWithLifecycle()
    val revision by viewModel.revision.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val savedId by viewModel.savedId.collectAsStateWithLifecycle()
    val edited by viewModel.edited.collectAsStateWithLifecycle()
    val saveFailed by viewModel.saveFailed.collectAsStateWithLifecycle()

    val attachments: AttachmentsViewModel = viewModel(
        factory = AttachmentsViewModel.factory(ServiceLocator.provideAttachmentsRepository(context)),
    )
    val attachmentsState by attachments.uiState.collectAsStateWithLifecycle()
    val filesOf by viewModel.filesOf.collectAsStateWithLifecycle()
    LaunchedEffect(filesOf) { attachments.show(filesOf) }
    val files = attachmentsState.filesOn(filesOf)
    // The note's recording, with a player of its own: another one can take its place.
    val audioFile by viewModel.audioFile.collectAsStateWithLifecycle()
    val voiceNotes = remember { ServiceLocator.provideAudioNoteRecorder(context) }
    val sound: NotePlayerViewModel? = audioFile?.let { name ->
        viewModel(
            key = name,
            factory = NotePlayerViewModel.factory(
                audioFile = name,
                files = ServiceLocator.provideAudioFiles(context),
                words = voiceNotes.wordsOf(name),
                newPlayer = { ServiceLocator.provideAudioPlayer() },
            ),
        )
    }
    val soundState = sound?.state?.collectAsStateWithLifecycle()
    // It changes all the time while the sound plays, and the page only needs to know this about it.
    val soundOpens by remember(soundState) { derivedStateOf { soundState?.value == PlayerState.Loading } }
    val pageScope = rememberCoroutineScope()
    val addVoiceNote = rememberVoiceNoteStart(voiceNotes.modes) {
        // What was dictated goes in when the editor is back. The recording needs the microphone now.
        dictation.stop()
        pageScope.launch {
            val id = viewModel.saveForRecording() ?: return@launch
            navigator.becomes(Screen.Note(id))
            voiceNotes.startAtOnce(noteId = id)
            navigator.open(Screen.AudioNote(noteId = id))
        }
    }
    // Whether the person is in one of Android's pickers. They come back with the files, so they haven't left the note.
    var picking by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val pickers = rememberFilePickers(onOpen = { picking = true }) { picked ->
        picking = false
        // The keyboard closes, so that the files show on a low screen too.
        if (picked.isNotEmpty()) focus.clearFocus()
        attachments.add(picked, to = { viewModel.saveForFiles() }, then = { viewModel.onFilesAdded() })
    }

    LeaveEffect {
        // What was said before leaving goes in when the editor is back.
        dictation.stop()
        viewModel.saveOnLeave(title = if (picking) null else titleOf(files))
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
    attachmentsState.message?.let { message ->
        LaunchedEffect(message) {
            context.showModernToast(message)
            attachments.consumeMessage()
        }
    }
    LaunchedEffect(viewModel) {
        // The note went to the trash, or left it: close the editor.
        viewModel.closed.first { it }
        viewModel.trashMessage?.let { say(it.text) }
        navigator.back()
    }
    LaunchedEffect(viewModel, navigator) {
        // The note is gone, deleted on another phone: back to the list it was opened from.
        viewModel.gone.first { it }
        navigator.back()
    }
    LaunchedEffect(viewModel, navigator) {
        // The app reopens on a new note as well, once it's saved. That can be after the person left the app, so this
        // collects in the background too.
        if (!readOnly) viewModel.savedId.collect { id -> if (id != 0L) navigator.becomes(Screen.Note(id)) }
    }
    SegmentPage(
        title = "Note",
        onBack = navigator::back,
        // The note's title is the page's heading.
        titleInBar = false,
        // Its files and its recording come after its text.
        isLoading = !ready || (savedId != 0L && (filesOf == null || attachmentsState.item != filesOf)) || soundOpens,
        actions = {
            if (ready) {
                if (!readOnly) SaveState(saved = savedId != 0L, failed = saveFailed)
                if (canDictate) MicrophoneButton(dictation)
                TextSizeButton(size = textSize, onPick = { textSize = it })
                IconButton(onClick = { viewModel.currentNote().shareAsTxt(context) }) {
                    Icon(Icons.Outlined.Share, contentDescription = "Share")
                }
            }
        },
        overflowItems = { onDismiss ->
            if (readOnly) {
                DropdownMenuItem(
                    text = { Text("Restore") },
                    onClick = {
                        onDismiss()
                        viewModel.restore()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Delete forever") },
                    onClick = {
                        onDismiss()
                        deletingForever = true
                    },
                )
            } else {
                DropdownMenuItem(
                    text = { Text("Delete") },
                    onClick = {
                        onDismiss()
                        viewModel.moveToTrash()
                    },
                )
            }
        },
    ) {
        // An editor that Android or the person brought back shows its note once it has read it again.
        if (!ready) return@SegmentPage
        val scope = rememberCoroutineScope()
        val scrollState = key(revision) { rememberScrollState(initial = viewModel.scroll) }
        val headerBringIntoView = remember { BringIntoViewRequester() }
        val textBringIntoView = remember { BringIntoViewRequester() }
        val headerState = remember(revision) { mutableStateOf(TextFieldValue(viewModel.header, TextRange(viewModel.header.length))) }
        val textState = remember(revision) { mutableStateOf(TextFieldValue(viewModel.content, TextRange(viewModel.cursor))) }
        val textFocusRequester = remember { FocusRequester() }
        var dictationTarget by remember { mutableStateOf(NoteField.TEXT) }

        LaunchedEffect(scrollState.value) { viewModel.onScroll(scrollState.value) }
        LaunchedEffect(Unit) {
            // A voice note opens to be heard and read: the keyboard comes when the person taps its text.
            if (!readOnly && audioFile == null) {
                textFocusRequester.requestFocus()
            }
        }
        // The last words of its recording go into the text, which can be changed once they're in.
        val isWriting = sound != null && sound.words.collectAsStateWithLifecycle().value == RecordingWords.WRITING

        // Sync changed the note and that isn't drawn yet: a letter typed into the old text would bring all of it back.
        fun isOld() = revision != viewModel.revision.value

        // Typed and spoken words both go through these.
        fun onHeaderTyped(value: TextFieldValue) {
            if (value.text.lines().size <= 3 && !isOld()) {
                val changed = value.text != headerState.value.text
                headerState.value = value
                if (changed) viewModel.onHeaderChange(value.text)
            }
        }

        fun onTextTyped(value: TextFieldValue) {
            if (isOld()) return
            // The keyboard also reports which word it underlines, even after the person left: that changes nothing.
            val changed = value.text != textState.value.text || value.selection.start != textState.value.selection.start
            textState.value = value
            if (changed) viewModel.onContentChange(value.text, value.selection.start)
        }

        if (canDictate) {
            DictationResults(dictation) { spoken ->
                when (dictationTarget) {
                    NoteField.TITLE -> onHeaderTyped(headerState.value.withDictation(spoken.replace('\n', ' ')))
                    NoteField.TEXT -> onTextTyped(textState.value.withDictation(spoken))
                }
            }
        }

        val density = LocalDensity.current
        val keyboard = WindowInsets.ime
        // The page ends above the keyboard. It has room until it has been measured.
        var pageHeight by remember { mutableIntStateOf(Int.MAX_VALUE) }
        // On a low screen, the files step aside for the keyboard: the text needs the room.
        val hasRoomForFiles by remember(density, keyboard) {
            derivedStateOf {
                keyboard.getBottom(density) == 0 || pageHeight >= with(density) { HEIGHT_WITH_FILES.roundToPx() }
            }
        }

        val colors = MultiTheme.colors
        val typography = MultiTheme.typography
        // The files scroll under the page's margins, and everything else stays between them.
        val margins = Modifier.padding(horizontal = PAGE_MARGIN)
        Column(Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onSizeChanged { pageHeight = it.height },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .imePadding(),
                ) {
                    Spacer(Modifier.height(14.dp))
                    val titleStyle = typography.noteTitle.copy(
                        color = colors.ink,
                        fontSize = (textSize + 6).sp,
                        lineHeight = (textSize + 12).sp,
                    )
                    Box(margins) {
                        if (headerState.value.text.isEmpty()) {
                            Text(text = "Title", style = titleStyle.copy(color = colors.muted))
                        }
                        NoteTextField(
                            value = headerState.value,
                            onValueChange = { onHeaderTyped(it) },
                            readOnly = readOnly,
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
                            textStyle = titleStyle,
                            maxLines = 3,
                        )
                    }

                    val text = textState.value.text
                    // Counted off the main thread, as the person types: a long note has many words.
                    val words by produceState(initialValue = remember { TextMetrics.wordCount(text) }, text) {
                        value = offMainThread(Dispatchers.Default) { TextMetrics.wordCount(text) }
                    }
                    val meta: @Composable (Modifier) -> Unit = { modifier ->
                        Text(
                            text = editorMeta(readOnly = readOnly, edited = edited, words = words),
                            style = typography.secondary,
                            color = colors.muted,
                            modifier = modifier,
                        )
                    }
                    if (readOnly) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = margins.padding(top = 8.dp),
                        ) {
                            meta(Modifier.weight(1f, fill = false))
                            DaysLeftChip(deleted = viewModel.deleted, now = System.currentTimeMillis())
                        }
                    } else {
                        // On a narrow screen, or with a big font, the buttons go on a line of their own.
                        FlowRow(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            // The paperclip, which is smaller than its button, ends at the margin.
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = PAGE_MARGIN, end = 6.dp),
                        ) {
                            meta(Modifier.align(Alignment.CenterVertically).padding(end = 8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                // A note has one recording, so the button shows only while it has none. Its place until #906.
                                if (audioFile == null && voiceNotes.modes.isNotEmpty()) VoiceNoteButton(onClick = addVoiceNote)
                                AddFilesButton(pickers)
                            }
                        }
                    }
                    Spacer(Modifier.height(if (readOnly) 18.dp else 4.dp))
                    if (hasRoomForFiles) {
                        AttachmentsStrip(
                            files = files,
                            viewModel = attachments,
                            canEdit = !readOnly,
                            margin = PAGE_MARGIN,
                            modifier = Modifier.padding(bottom = 16.dp),
                        )
                    }
                    sound?.let { player ->
                        VoiceNoteSound(
                            player = player,
                            soundName = soundName(noteTitle(headerState.value.text, text, isAudio = true)),
                            hasText = text.isNotBlank(),
                            onDelete = if (readOnly) null else ({ viewModel.deleteRecording() }),
                            modifier = margins.padding(top = 4.dp, bottom = 16.dp),
                        )
                    }

                    val textStyle = typography.body.copy(
                        color = colors.ink,
                        fontSize = textSize.sp,
                        lineHeight = (textSize * 1.55f).sp,
                    )
                    Box(modifier = margins.weight(1f)) {
                        if (text.isEmpty() && !isWriting) {
                            Text(text = "Start writing…", style = textStyle.copy(color = colors.muted))
                        }
                        NoteTextField(
                            value = textState.value,
                            onValueChange = { onTextTyped(it) },
                            readOnly = readOnly || isWriting,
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
                            textStyle = textStyle,
                        )
                    }
                    Spacer(Modifier.height(32.dp))
                }
            }
            // Spoken words show here while the person speaks, above the keyboard.
            if (canDictate) {
                ListeningPanel(dictation, Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
            }
        }
    }
    if (deletingForever) {
        DeleteForeverDialog(
            kind = TrashKind.NOTE,
            onConfirm = { viewModel.deleteForever() },
            onDismiss = { deletingForever = false },
        )
    }
}

/**
 * Under the title: "Edited just now · 72 words", or "In the trash · 72 words",
 * or only the words while a new note isn't saved yet.
 */
private fun editorMeta(readOnly: Boolean, edited: Long?, words: Int): String = listOfNotNull(
    when {
        readOnly -> "In the trash"
        edited != null && edited > 0 -> editedLabel(edited, System.currentTimeMillis())
        else -> null
    },
    wordsLabel(words),
).joinToString(" · ")

/**
 * "Saved" after a check in `success`, once the note is saved, or "Not saved" in `danger` after a save failed.
 * TalkBack says it when it changes.
 */
@Composable
private fun SaveState(saved: Boolean, failed: Boolean) {
    val colors = MultiTheme.colors
    if (!saved && !failed) return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier
            .padding(horizontal = 4.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) {
        Icon(
            imageVector = if (failed) Icons.Outlined.ErrorOutline else Icons.Default.Check,
            contentDescription = null,
            tint = if (failed) colors.danger else colors.success,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = if (failed) "Not saved" else "Saved",
            style = MultiTheme.typography.secondary,
            color = if (failed) colors.danger else colors.muted,
            maxLines = 1,
        )
    }
}

/** AA: the note's text size, from a menu of [TEXT_SIZES] with a check by the one it has. */
@Composable
private fun TextSizeButton(size: Int, onPick: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Default.FormatSize, contentDescription = "Text size")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            TEXT_SIZES.forEach { (value, name) ->
                DropdownMenuItem(
                    text = { Text(name) },
                    trailingIcon = if (value == size) {
                        { Icon(Icons.Default.Check, contentDescription = null, tint = MultiTheme.colors.accent) }
                    } else {
                        null
                    },
                    onClick = {
                        expanded = false
                        onPick(value)
                    },
                    modifier = Modifier.semantics { selected = value == size },
                )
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

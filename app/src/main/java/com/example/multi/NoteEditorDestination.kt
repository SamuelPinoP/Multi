package com.example.multi

import android.os.Bundle
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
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
import com.example.multi.data.EventsRepository
import com.example.multi.data.NotesRepository
import com.example.multi.data.WordsWriting
import com.example.multi.data.attachments.Attachment
import com.example.multi.data.attachments.MAX_FILES
import com.example.multi.data.attachments.WordsNews
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.attachments.AttachmentsStrip
import com.example.multi.ui.attachments.AttachmentsViewModel
import com.example.multi.ui.attachments.filesOn
import com.example.multi.ui.attachments.rememberFilePickers
import com.example.multi.ui.attachments.titleOf
import com.example.multi.ui.components.Message
import com.example.multi.ui.components.MessageKind
import com.example.multi.ui.components.Messages
import com.example.multi.ui.components.movedToTrash
import com.example.multi.ui.navigation.LeaveEffect
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.notes.NOTE_TEXT_SIZES
import com.example.multi.ui.notes.NoteEditorArgs
import com.example.multi.ui.notes.NoteEditorViewModel
import com.example.multi.ui.notes.NoteEventChip
import com.example.multi.ui.notes.NoteMenu
import com.example.multi.ui.notes.NotePageLayout
import com.example.multi.ui.notes.NoteRecordings
import com.example.multi.ui.notes.NoteTextField
import com.example.multi.ui.notes.NoteTools
import com.example.multi.ui.notes.PlayerState
import com.example.multi.ui.notes.RecordingActions
import com.example.multi.ui.notes.editedLabel
import com.example.multi.ui.notes.noteTitle
import com.example.multi.ui.notes.playersOf
import com.example.multi.ui.notes.recordingsAmong
import com.example.multi.ui.notes.rememberLineInView
import com.example.multi.ui.notes.rememberWriteWords
import com.example.multi.ui.notes.wordsLabel
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.trash.DaysLeftChip
import com.example.multi.ui.trash.DeleteForeverDialog
import com.example.multi.ui.trash.TrashKind
import com.example.multi.ui.trash.toMessage
import com.example.multi.ui.voice.DictationResults
import com.example.multi.ui.voice.DictationViewModel
import com.example.multi.ui.voice.ListeningPanel
import com.example.multi.ui.voice.withDictation
import com.example.multi.util.TextMetrics
import com.example.multi.util.shareAsTxt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Saved state: the note's ID, to read the note again if Android ends the app's process. */
private const val STATE_NOTE_ID = "state_note_id"

/** The note's fields, for where spoken words go: the one last typed in. */
private enum class NoteField { TITLE, TEXT }

/** The space on both sides of the note. */
private val PAGE_MARGIN = 20.dp

/**
 * The note editor, with the note that [screen] names: a saved one, a new one or one in the trash.
 *
 * A page over the notes list (#762), as AI Multi has it on the web (#906): Back, then whether the note is saved, Share
 * and ⋯ in the top bar; the title, the event it's for, its files (#865), its recordings (#907) and its text, which scroll
 * together; and the [NoteTools], right above the keyboard. ⋯ has when it was edited, its words, the text size and Delete,
 * or, for a note in the trash, Restore and Delete forever (#764). [messages] tell the person which one it did, with Undo for Delete.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NoteEditorDestination(screen: Screen, navigator: Navigator, messages: Messages) {
    val context = LocalContext.current
    val viewModel: NoteEditorViewModel = viewModel(
        factory = noteEditorFactory(
            screen,
            ServiceLocator.provideNotesRepository(context),
            ServiceLocator.provideEventsRepository(context),
        ),
    )
    val dictation: DictationViewModel = viewModel(
        factory = DictationViewModel.factory(ServiceLocator.provideSpeechToText(context)),
    )
    val readOnly = viewModel.readOnly
    // Whether the microphone button shows: for a note that can be changed, on a phone that can turn speech into text.
    val canDictate = !readOnly && dictation.available
    var textSize by rememberSaveable { mutableFloatStateOf(NOTE_TEXT_SIZES.first().first) }
    var deletingForever by rememberSaveable { mutableStateOf(false) }
    val ready by viewModel.ready.collectAsStateWithLifecycle()
    val revision by viewModel.revision.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val savedId by viewModel.savedId.collectAsStateWithLifecycle()
    val edited by viewModel.edited.collectAsStateWithLifecycle()
    val saveFailed by viewModel.saveFailed.collectAsStateWithLifecycle()
    val event by viewModel.event.collectAsStateWithLifecycle()

    val attachments: AttachmentsViewModel = viewModel(
        factory = AttachmentsViewModel.factory(ServiceLocator.provideAttachmentsRepository(context)),
    )
    val attachmentsState by attachments.uiState.collectAsStateWithLifecycle()
    val filesOf by viewModel.filesOf.collectAsStateWithLifecycle()
    LaunchedEffect(filesOf) { attachments.show(filesOf) }
    val files = attachmentsState.filesOn(filesOf)
    val recordings = recordingsAmong(files)
    // The last words of a recording go into the text, which can be changed once they're in.
    val isWriting = recordings.any { it.recording?.news == WordsNews.WRITING }
    val players = playersOf(recordings)
    val sounds = players.values.map { player -> key(player) { player.state.collectAsStateWithLifecycle() } }
    // They change all the time while a sound plays, and the page only needs to know this about them.
    val soundOpens by remember(sounds) { derivedStateOf { sounds.any { it.value == PlayerState.Loading } } }
    val recordedWords = remember { ServiceLocator.provideRecordedWords(context) }
    val wordsWriting by recordedWords.progress.collectAsStateWithLifecycle()
    val writeWords = rememberWriteWords(recordedWords)
    val voiceNotes = remember { ServiceLocator.provideAudioNoteRecorder(context) }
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

    val recordingActions = remember(attachments, viewModel, writeWords) {
        object : RecordingActions {
            override fun get(recording: Attachment) = attachments.get(recording)

            override fun delete(recording: Attachment) = attachments.delete(recording, then = { viewModel.onFileDeleted() })

            override fun clearProblem(recording: Attachment) = attachments.clearProblem(recording)

            override fun writeWords(recording: Attachment) = writeWords(recording)
        }
    }

    LeaveEffect {
        // What was said before leaving goes in when the editor is back.
        dictation.stop()
        viewModel.saveOnLeave(title = if (picking || isWriting) null else titleOf(files))
    }
    // The widget can open this note again, over this editor, and it can be changed there.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.onReturn() }
    DisposableEffect(viewModel) {
        onDispose { viewModel.onCovered() }
    }
    errorMessage?.let { message ->
        LaunchedEffect(message) {
            viewModel.consumeError()
            messages.say(Message(message, kind = MessageKind.ERROR))
        }
    }
    attachmentsState.message?.let { message ->
        LaunchedEffect(message) {
            attachments.consumeMessage()
            messages.say(message)
        }
    }
    for (player in players.values) key(player) {
        val message by player.message.collectAsStateWithLifecycle()
        message?.let {
            LaunchedEffect(it) {
                player.consumeMessage()
                messages.say(it)
            }
        }
    }
    LaunchedEffect(viewModel) {
        // The note went to the trash, or left it: close the editor.
        viewModel.closed.first { it }
        viewModel.trashMessage?.let { messages.say(it.toMessage()) }
        viewModel.inTrash?.let { note ->
            messages.say(movedToTrash(note.header.trim().ifEmpty { "Untitled note" })) {
                if (!viewModel.undoMoveToTrash()) messages.say(Message("Couldn't bring the note back", kind = MessageKind.ERROR))
            }
        }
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
        // Its files, its recordings among them, come after its text.
        isLoading = !ready || (savedId != 0L && (filesOf == null || attachmentsState.item != filesOf)) || soundOpens,
        actions = {
            if (ready) {
                if (!readOnly) SaveState(saved = savedId != 0L, failed = saveFailed)
                IconButton(onClick = { viewModel.currentNote().shareAsTxt(context) }, modifier = Modifier.size(48.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_share_2),
                        contentDescription = "Share",
                        tint = MultiTheme.colors.ink,
                        modifier = Modifier.size(20.dp),
                    )
                }
                NoteMenu(
                    about = { if (readOnly) null else noteMeta(readOnly = false, edited = edited, content = viewModel.content) },
                    textSize = textSize,
                    onTextSize = { textSize = it },
                    onDelete = if (!readOnly && savedId != 0L) ({ viewModel.moveToTrash() }) else null,
                    onRestore = if (readOnly) ({ viewModel.restore() }) else null,
                    onDeleteForever = if (readOnly) ({ deletingForever = true }) else null,
                )
            }
        },
    ) {
        // An editor that Android or the person brought back shows its note once it has read it again.
        if (!ready) return@SegmentPage
        val scope = rememberCoroutineScope()
        // Not rememberScrollState() in a key(): once its key changed, Compose 1.7 went on drawing what comes after it with the
        // files that the note had before (#907).
        val scrollState = rememberSaveable(revision, saver = ScrollState.Saver) { ScrollState(viewModel.scroll) }
        val headerBringIntoView = remember { BringIntoViewRequester() }
        val headerState = remember(revision) { mutableStateOf(TextFieldValue(viewModel.header, TextRange(viewModel.header.length))) }
        val textState = remember(revision) { mutableStateOf(TextFieldValue(viewModel.content, TextRange(viewModel.cursor))) }
        val textFocusRequester = remember { FocusRequester() }
        val line = rememberLineInView(key = textState, cursor = textState.value.selection)
        var dictationTarget by remember { mutableStateOf(NoteField.TEXT) }

        LaunchedEffect(scrollState) { snapshotFlow { scrollState.value }.collect { viewModel.onScroll(it) } }
        LaunchedEffect(Unit) {
            // A voice note opens to be heard and read: the keyboard comes when the person taps its text.
            if (!readOnly && !viewModel.hasRecording) {
                textFocusRequester.requestFocus()
            }
        }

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
            line.onSelection(textState.value.selection, value.selection)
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

        val colors = MultiTheme.colors
        val typography = MultiTheme.typography
        // The files scroll under the page's margins, and everything else stays between them.
        val margins = Modifier.padding(horizontal = PAGE_MARGIN)
        val text = textState.value.text
        val top: @Composable ColumnScope.() -> Unit = {
            // At the first text size, the title is as in DESIGN.md: 25 / 32, over a text of 16.5 / 26.
            val titleStyle = typography.noteTitle.copy(
                color = colors.ink,
                fontSize = (textSize + 8.5f).sp,
                lineHeight = (textSize + 15.5f).sp,
            )
            Box(margins.padding(top = 8.dp)) {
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
            if (readOnly) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = margins.padding(top = 10.dp),
                ) {
                    Text(
                        text = remember { noteMeta(readOnly = true, edited = null, content = viewModel.content) },
                        style = typography.secondary,
                        color = colors.muted,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    DaysLeftChip(deleted = viewModel.deleted, now = System.currentTimeMillis())
                }
            }
            // Its project goes before it, once it reaches the phone (SamuelPinoP/AI-Multi-Task-Management#790).
            event?.let {
                NoteEventChip(
                    event = it,
                    today = LocalDate.now(),
                    onOpen = { navigator.open(Screen.Calendar(eventId = it.id)) },
                    modifier = margins.padding(top = 10.dp),
                )
            }
            AttachmentsStrip(
                files = files - recordings.toSet(),
                viewModel = attachments,
                canEdit = !readOnly,
                margin = PAGE_MARGIN,
                modifier = Modifier.padding(top = 14.dp),
            )
            NoteRecordings(
                recordings = recordings,
                players = players,
                title = noteTitle(headerState.value.text, text, isAudio = true),
                hasText = text.isNotBlank(),
                words = wordsWriting,
                canWriteWords = recordedWords.canWrite,
                actions = if (readOnly) null else recordingActions,
                modifier = margins.padding(top = 14.dp),
            )
        }
        Column(Modifier.fillMaxSize()) {
            NotePageLayout(
                scroll = scrollState,
                line = line,
                top = top,
                text = {
                    val textStyle = typography.body.copy(
                        color = colors.ink,
                        fontSize = textSize.sp,
                        lineHeight = (textSize * 26f / 16.5f).sp,
                    )
                    Box(margins.padding(top = 16.dp, bottom = 32.dp), propagateMinConstraints = true) {
                        // While a recording's words are written, lines stand there for them.
                        if (text.isEmpty() && !isWriting && recordings.none { wordsWriting[it.uuid] == WordsWriting.WRITING }) {
                            Text(text = "Start writing", style = textStyle.copy(color = colors.muted))
                        }
                        NoteTextField(
                            value = textState.value,
                            onValueChange = { onTextTyped(it) },
                            readOnly = readOnly || isWriting,
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(textFocusRequester)
                                .then(line.modifier)
                                .onFocusEvent {
                                    line.hasFocus = it.isFocused
                                    if (it.isFocused) dictationTarget = NoteField.TEXT
                                },
                            textStyle = textStyle,
                            onTextLayout = { line.layout = it },
                        )
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
            // Spoken words show here while the person speaks, over the microphone.
            if (canDictate) {
                ListeningPanel(dictation, Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
            }
            if (!readOnly) {
                NoteTools(
                    pickers = pickers,
                    dictation = dictation.takeIf { canDictate },
                    onVoiceNote = {
                        if (files.size >= MAX_FILES) {
                            attachments.say("A note has room for $MAX_FILES files, and a recording is one.")
                        } else {
                            addVoiceNote()
                        }
                    }.takeIf { voiceNotes.modes.isNotEmpty() },
                )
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
 * About the note, in ⋯: "Edited just now · 72 words", or only the words while a new one isn't saved yet. In the trash
 * it's under the title: "In the trash · 72 words".
 */
private fun noteMeta(readOnly: Boolean, edited: Long?, content: String): String = listOfNotNull(
    when {
        readOnly -> "In the trash"
        edited != null && edited > 0 -> editedLabel(edited, System.currentTimeMillis())
        else -> null
    },
    wordsLabel(TextMetrics.wordCount(content)),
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
            .padding(end = 4.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) {
        Icon(
            painter = painterResource(if (failed) R.drawable.ic_circle_alert else R.drawable.ic_check),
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

/**
 * Makes the editor's ViewModel for [screen]. It keeps the note's ID in the
 * screen's saved state, so an editor that Android brings back after ending the
 * app's process opens the note it had, also when it started as a new one.
 */
private fun noteEditorFactory(
    screen: Screen,
    repository: NotesRepository,
    events: EventsRepository,
): ViewModelProvider.Factory = viewModelFactory {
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
        NoteEditorViewModel(repository, args, events).also { viewModel ->
            state.setSavedStateProvider(STATE_NOTE_ID) { bundleOf(STATE_NOTE_ID to viewModel.noteId) }
        }
    }
}

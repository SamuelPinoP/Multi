package com.example.multi

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.components.Message
import com.example.multi.ui.components.MessageKind
import com.example.multi.ui.components.Messages
import com.example.multi.ui.events.EventEditorHost
import com.example.multi.ui.events.EventEditorViewModel
import com.example.multi.ui.goals.GoalEditorHost
import com.example.multi.ui.goals.GoalEditorViewModel
import com.example.multi.ui.goals.GoalSheet
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.search.EventResult
import com.example.multi.ui.search.GoalResult
import com.example.multi.ui.search.NoteResult
import com.example.multi.ui.search.SEARCH_EVENT
import com.example.multi.ui.search.SEARCH_GOAL
import com.example.multi.ui.search.SearchField
import com.example.multi.ui.search.SearchResult
import com.example.multi.ui.search.SearchScreen
import com.example.multi.ui.search.SearchViewModel
import com.example.multi.ui.search.TaskResult
import com.example.multi.ui.tasks.OPEN_DELAY_MS
import com.example.multi.ui.tasks.TasksViewModel
import kotlinx.coroutines.delay

/**
 * Search (#765): its field in the top bar, and what it finds. It only renders:
 * [SearchViewModel] owns the words and the results. A task, an event and a
 * goal open in their sheets over the results: the shell's one for tasks, from
 * [tasks], and the Calendar's and Weekly Goals' own. A note opens as its page,
 * and Back returns to the results. The shell's [messages] tell the person
 * something, such as that a goal couldn't be saved, and offer the sheets' Undo.
 */
@Composable
fun SearchDestination(navigator: Navigator, tasks: TasksViewModel, messages: Messages) {
    val context = LocalContext.current
    val viewModel: SearchViewModel = viewModel(factory = SearchViewModel.factory(context))
    val eventEditor: EventEditorViewModel = viewModel(
        factory = EventEditorViewModel.factory(
            events = ServiceLocator.provideEventsRepository(context),
            notes = ServiceLocator.provideNotesRepository(context),
            reminders = ServiceLocator.provideEventReminders(context),
            drafts = ServiceLocator.provideDraftStore(context),
            screen = SEARCH_EVENT,
        ),
    )
    val goalEditor: GoalEditorViewModel = viewModel(
        factory = GoalEditorViewModel.factory(ServiceLocator.provideDraftStore(context), screen = SEARCH_GOAL),
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        viewModel.shown()
        // The sheet that was open when the app closed.
        eventEditor.reopen()
        goalEditor.goalLeftOpen?.let { viewModel.goal(it) }?.let { (goal, description) -> goalEditor.openGoal(goal, description) }
    }
    LaunchedEffect(Unit) {
        if (viewModel.text.value.isNotEmpty()) return@LaunchedEffect
        // So the keyboard comes up once the page is in.
        delay(OPEN_DELAY_MS)
        runCatching { focus.requestFocus() }
    }
    message?.let {
        LaunchedEffect(it) {
            viewModel.consumeMessage()
            messages.say(Message(it, kind = MessageKind.ERROR))
        }
    }

    val focusManager = LocalFocusManager.current
    fun open(result: SearchResult) {
        // Or the keyboard comes back once the sheet closes.
        focusManager.clearFocus()
        when (result) {
            is TaskResult -> tasks.openTask(result.task)
            is EventResult -> eventEditor.openEvent(result.event)
            is NoteResult -> navigator.openNote(result.id, result.fileUri, context)
            is GoalResult -> goalEditor.openGoal(result.goal, result.description)
        }
    }

    // What the page opened with: from then on, the field has its own text.
    val text = remember(viewModel) { viewModel.text.value }
    SegmentPage(
        title = "Search",
        onBack = navigator::back,
        field = {
            SearchField(
                text = text,
                onType = { viewModel.type(it) },
                focus = focus,
                modifier = Modifier.padding(end = 12.dp),
            )
        },
        isLoading = state.isLoading,
    ) {
        SearchScreen(state = state, onOpen = { open(it) }, onShowAll = { viewModel.showAll(it) })
    }
    EventSheet(eventEditor, viewModel, messages, onOpenNote = { navigator.open(Screen.Note(it)) })
    GoalEditorHost(
        viewModel = goalEditor,
        messages = messages,
        // Only goals are found, not the mindsets that Weekly Goals has too.
        onSave = { if (it is GoalSheet) viewModel.saveGoal(it) },
        onDelete = { if (it is GoalSheet) viewModel.deleteGoal(it) },
    )
}

/** The sheet of an event that was found. The titles of the events' notes are read only while it's open, for its own one. */
@Composable
private fun EventSheet(editor: EventEditorViewModel, search: SearchViewModel, messages: Messages, onOpenNote: (Long) -> Unit) {
    val state by search.uiState.collectAsStateWithLifecycle()
    val isOpen = editor.uiState.collectAsStateWithLifecycle().value.sheet != null
    val noteTitles = if (isOpen) search.noteTitles.collectAsStateWithLifecycle().value else emptyMap()
    EventEditorHost(
        viewModel = editor,
        today = state.today,
        noteTitles = noteTitles,
        messages = messages,
        onMoved = {},
        onOpenNote = onOpenNote,
    )
}

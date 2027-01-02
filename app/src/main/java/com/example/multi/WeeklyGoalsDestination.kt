package com.example.multi

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.calendar.CalendarView
import com.example.multi.ui.components.Message
import com.example.multi.ui.components.MessageKind
import com.example.multi.ui.components.Messages
import com.example.multi.ui.goals.CONFETTI_MS
import com.example.multi.ui.goals.GoalConfetti
import com.example.multi.ui.goals.GoalEditorHost
import com.example.multi.ui.goals.GoalEditorViewModel
import com.example.multi.ui.goals.WeekCompletedDialog
import com.example.multi.ui.goals.WeekDoneEdges
import com.example.multi.ui.goals.WeeklyGoalsActions
import com.example.multi.ui.goals.WeeklyGoalsCard
import com.example.multi.ui.goals.WeeklyGoalsMessage
import com.example.multi.ui.goals.WeeklyGoalsScreen
import com.example.multi.ui.goals.WeeklyGoalsViewModel
import com.example.multi.ui.navigation.LocalPageChrome
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.Screen
import kotlinx.coroutines.delay

/**
 * Weekly Goals (#763): the week's goals and mindsets, with their sheets over
 * them. It only renders: [WeeklyGoalsViewModel] owns the page and
 * [GoalEditorViewModel] the sheets. With [Screen.WeeklyGoals.goalId], that
 * goal's sheet opens once the goals load. What the page tells the person
 * shows in the shell's [messages].
 */
@Composable
fun WeeklyGoalsDestination(screen: Screen.WeeklyGoals, navigator: Navigator, messages: Messages) {
    val context = LocalContext.current
    val viewModel: WeeklyGoalsViewModel = viewModel(
        factory = WeeklyGoalsViewModel.factory(
            ServiceLocator.provideWeeklyGoalsRepository(context),
            ServiceLocator.provideWeeklyGoalsPreferences(context),
        ),
    )
    val editor: GoalEditorViewModel = viewModel(
        factory = GoalEditorViewModel.factory(ServiceLocator.provideDraftStore(context)),
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.shown() }

    // Once: after that, the sheet that was open comes back.
    var opened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.isLoading) {
        if (state.isLoading) return@LaunchedEffect
        val goals = state.cards.filterIsInstance<WeeklyGoalsCard.GoalCard>()
        val goal = if (opened) null else goals.firstOrNull { it.goal.id == screen.goalId }
        if (goal != null) editor.openGoal(goal) else editor.reopen(state.cards)
        opened = true
    }

    var showConfetti by remember { mutableStateOf(false) }
    state.message?.let { message ->
        LaunchedEffect(message) {
            viewModel.consumeMessage()
            if (message == WeeklyGoalsMessage.GoalCompleted) showConfetti = true
            messages.say(message.toMessage())
        }
    }
    LaunchedEffect(showConfetti) {
        if (!showConfetti) return@LaunchedEffect
        delay(CONFETTI_MS)
        showConfetti = false
    }

    val actions = remember(viewModel, editor, navigator) {
        WeeklyGoalsActions(
            onNewGoal = { editor.newGoal() },
            onOpenGoal = { editor.openGoal(it) },
            onCheckToday = { viewModel.checkToday(it) },
            onMarkDay = { goalId, dayIndex, done ->
                if (done) viewModel.completeDay(goalId, dayIndex) else viewModel.missDay(goalId, dayIndex)
            },
            onToggleDescription = { viewModel.toggleDescription(it) },
            onNewMindset = { editor.newMindset() },
            onOpenMindset = { editor.openMindset(it) },
            onToggleMindset = { viewModel.toggleMindset(it) },
            onReorder = { viewModel.reorder(it) },
            onOpenCalendar = { navigator.open(Screen.Calendar(view = CalendarView.GOALS)) },
            onOpenPastWeeks = { navigator.open(Screen.Record) },
            onRetry = { viewModel.retry() },
        )
    }

    SegmentPage(title = "Weekly Goals", onBack = navigator::back, showsTitle = false, isLoading = state.isLoading) {
        Box(Modifier.fillMaxSize()) {
            if (state.weekCelebrated) WeekDoneEdges(Modifier.matchParentSize())
            WeeklyGoalsScreen(state, actions, showsTitle = LocalPageChrome.current.isTopLevel)
            if (showConfetti) GoalConfetti(Modifier.matchParentSize())
        }
    }
    GoalEditorHost(
        viewModel = editor,
        messages = messages,
        onSave = { viewModel.save(it) },
        onDelete = { viewModel.delete(it) },
    )
    if (state.showWeekCompleted) {
        WeekCompletedDialog(
            onDismiss = viewModel::dismissWeekCompleted,
            onOpenPastWeeks = {
                viewModel.dismissWeekCompleted()
                navigator.open(Screen.Record)
            },
        )
    }
}

private fun WeeklyGoalsMessage.toMessage(): Message = when (this) {
    WeeklyGoalsMessage.GoalCompleted -> Message("Goal completed!")
    WeeklyGoalsMessage.MindsetSaved -> Message("Mindset saved")
    WeeklyGoalsMessage.MindsetDeleted -> Message("Mindset deleted")
    WeeklyGoalsMessage.DescriptionSaved -> Message("Description saved")
    is WeeklyGoalsMessage.Error -> Message(text, kind = MessageKind.ERROR)
}

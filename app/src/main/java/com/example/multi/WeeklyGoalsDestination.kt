package com.example.multi

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.goals.WeeklyGoalsCard
import com.example.multi.ui.goals.WeeklyGoalsMessage
import com.example.multi.ui.goals.WeeklyGoalsUiState
import com.example.multi.ui.goals.WeeklyGoalsViewModel
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.util.capitalizeSentences
import kotlinx.coroutines.launch
import java.io.Serializable
import java.util.concurrent.TimeUnit

// Konfetti (Compose) ✨
import nl.dionsegijn.konfetti.compose.KonfettiView
import nl.dionsegijn.konfetti.core.Angle
import nl.dionsegijn.konfetti.core.Party
import nl.dionsegijn.konfetti.core.Position
import nl.dionsegijn.konfetti.core.Rotation
import nl.dionsegijn.konfetti.core.emitter.Emitter
import nl.dionsegijn.konfetti.core.models.Shape
import nl.dionsegijn.konfetti.core.models.Size

// Reorderable (drag & drop)
import org.burnoutcrew.reorderable.ReorderableItem
import org.burnoutcrew.reorderable.detectReorderAfterLongPress
import org.burnoutcrew.reorderable.rememberReorderableLazyListState
import org.burnoutcrew.reorderable.reorderable
import com.example.multi.ui.calendar.CalendarView
import com.example.multi.ui.components.optionButtonColors
import com.example.multi.ui.drafts.DraftsViewModel
import com.example.multi.ui.drafts.KeepDraft
import com.example.multi.ui.goals.GOAL_FREQUENCY
import com.example.multi.ui.goals.GOAL_NAME
import com.example.multi.ui.goals.NEW_GOAL_BOX
import com.example.multi.ui.goals.NEW_MINDSET_BOX
import com.example.multi.ui.goals.descriptionBox
import com.example.multi.ui.goals.descriptionGoalOf
import com.example.multi.ui.goals.goalBox
import com.example.multi.ui.goals.goalFields
import com.example.multi.ui.goals.goalIdOf
import com.example.multi.ui.goals.mindsetBox
import com.example.multi.ui.goals.mindsetTextOf
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.ScrollsToTopOnReselect
import com.example.multi.ui.navigation.Screen

/** The week's goals and mindset cards. With [Screen.WeeklyGoals.goalId], that goal's dialog opens once the goals load. */
@Composable
fun WeeklyGoalsDestination(screen: Screen.WeeklyGoals, navigator: Navigator) {
    val context = LocalContext.current
    val viewModel: WeeklyGoalsViewModel = viewModel(
        factory = WeeklyGoalsViewModel.factory(
            ServiceLocator.provideWeeklyGoalsRepository(context),
            ServiceLocator.provideWeeklyGoalsPreferences(context),
        ),
    )
    val drafts: DraftsViewModel = viewModel(
        factory = DraftsViewModel.factory(ServiceLocator.provideDraftStore(context), Screen.WeeklyGoals().route),
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    SegmentPage(title = "Weekly Goals", onBack = navigator::back) {
        WeeklyGoalsScreen(
            uiState = uiState,
            viewModel = viewModel,
            drafts = drafts,
            highlightGoalId = screen.goalId,
            onOpen = navigator::open,
        )
    }
}

@Composable
private fun DayChoiceDialog(
    onDismiss: () -> Unit,
    onMiss: () -> Unit,
    onComplete: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Button(
                onClick = {
                    onComplete()
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50))
            ) { Icon(Icons.Default.Check, contentDescription = null) }
        },
        dismissButton = {
            Button(
                onClick = {
                    onMiss()
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color.Red)
            ) { Icon(Icons.Default.Close, contentDescription = null) }
        },
        title = { Text("Mark Day") },
        text = { Text("Choose status") }
    )
}

/** The mindset dialog: it edits mindset [mindsetId], or adds one when [mindsetId] is null. */
private data class MindsetDialogState(val mindsetId: Long?, val text: String) : Serializable

/** The description dialog for goal [goalId]. */
private data class DescriptionDialogState(val goalId: Long, val text: String) : Serializable

/** A day picked on a goal's card: day [dayIndex] of this week (0 is Sunday). */
private data class SelectedDay(val goalId: Long, val dayIndex: Int) : Serializable

/** The goal dialog's goal ID when it adds a goal. */
private const val NEW_GOAL_ID = 0L

/** The field of the mindset's and the description's drafts. */
private const val TEXT = "text"

private fun WeeklyGoalsMessage.text(): String = when (this) {
    WeeklyGoalsMessage.GoalCompleted -> "Goal completed!"
    WeeklyGoalsMessage.MindsetSaved -> "Mindset saved"
    WeeklyGoalsMessage.MindsetDeleted -> "Mindset deleted"
    WeeklyGoalsMessage.DescriptionSaved -> "Description saved"
    is WeeklyGoalsMessage.Error -> text
}

/**
 * Renders [uiState] and hands what the person does to [viewModel]. Only which
 * dialog is open, the confetti and a drag in progress live here; [drafts] keeps
 * what is typed in the dialogs until it's saved (#757).
 */
@Composable
private fun WeeklyGoalsScreen(
    uiState: WeeklyGoalsUiState,
    viewModel: WeeklyGoalsViewModel,
    drafts: DraftsViewModel,
    highlightGoalId: Long?,
    onOpen: (Screen) -> Unit,
) {
    val goals = uiState.goals
    // What the screen was asked to show comes first; or else the box that was open when the person left it.
    val leftOpen = drafts.leftOpen.takeIf { highlightGoalId == null }
    // Saveable, as in every screen's dialogs: what is typed stays when a link opens another screen over this one.
    var editingGoalId by rememberSaveable { mutableStateOf(if (leftOpen == NEW_GOAL_BOX) NEW_GOAL_ID else null) } // NEW_GOAL_ID adds a goal
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var selectedDay by rememberSaveable { mutableStateOf<SelectedDay?>(null) }
    var showConfetti by remember { mutableStateOf(false) }
    var mindsetDialog by rememberSaveable {
        mutableStateOf(if (leftOpen == NEW_MINDSET_BOX) MindsetDialogState(mindsetId = null, text = "") else null)
    }
    var descriptionDialog by rememberSaveable { mutableStateOf<DescriptionDialogState?>(null) }
    var pendingOpenGoalId by rememberSaveable { mutableStateOf(highlightGoalId ?: leftOpen?.let(::goalIdOf)) }
    // A mindset's or a description's box that was left open, until the cards have loaded.
    var pendingBox by rememberSaveable {
        mutableStateOf(leftOpen?.takeIf { mindsetTextOf(it) != null || descriptionGoalOf(it) != null })
    }

    // Open the goal the screen was asked to show, once the goals have loaded.
    LaunchedEffect(uiState.isLoading, pendingOpenGoalId) {
        val id = pendingOpenGoalId
        if (id != null && !uiState.isLoading) {
            if (goals.any { it.id == id }) editingGoalId = id else drafts.closed(goalBox(id))
            pendingOpenGoalId = null
        }
    }
    // Open the mindset or the description that was open, once the cards have loaded, if it's still there.
    LaunchedEffect(uiState.isLoading, pendingBox) {
        val box = pendingBox
        if (box != null && !uiState.isLoading) {
            val mindset = mindsetTextOf(box)?.let { text -> uiState.mindsets.firstOrNull { it.text == text } }
            val goal = descriptionGoalOf(box)?.let { id ->
                uiState.cards.filterIsInstance<WeeklyGoalsCard.GoalCard>().firstOrNull { it.goal.id == id }
            }
            when {
                mindset != null -> mindsetDialog = MindsetDialogState(mindset.id, mindset.text)
                goal != null -> descriptionDialog = DescriptionDialogState(goal.goal.id, goal.description)
                else -> drafts.closed(box)
            }
            pendingBox = null
        }
    }

    uiState.message?.let { message ->
        LaunchedEffect(message) {
            viewModel.consumeMessage()
            when (message) {
                WeeklyGoalsMessage.GoalCompleted -> showConfetti = true
                WeeklyGoalsMessage.MindsetDeleted -> snackbarHostState.currentSnackbarData?.dismiss()
                else -> Unit
            }
            // The screen's scope, not this effect's, so a newer message queues behind this one.
            scope.launch { snackbarHostState.showSnackbar(message.text()) }
        }
    }

    // Auto stop confetti after 3s
    LaunchedEffect(showConfetti) {
        if (showConfetti) {
            kotlinx.coroutines.delay(3000)
            showConfetti = false
        }
    }

    // The cards as drawn. A drag moves them here at once; the order goes to the
    // ViewModel when the drag ends. The callbacks read the latest copy, because
    // the reorder state keeps the ones it was first given.
    val cards = remember(uiState.cards) { uiState.cards.toMutableStateList() }
    val currentCards by rememberUpdatedState(cards)
    val reorderState = rememberReorderableLazyListState(
        onMove = { from, to ->
            currentCards.add(to.index, currentCards.removeAt(from.index))
        },
        onDragEnd = { _, _ ->
            viewModel.reorder(currentCards.map { it.key })
        }
    )
    ScrollsToTopOnReselect(reorderState.listState)

    Box(modifier = Modifier.fillMaxSize()) {
        if (uiState.weekCelebrated) {
            EdgeCelebrationOverlay(modifier = Modifier.matchParentSize())
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            // Header (not draggable). Mindsets + Goals list below IS draggable & scrolls together.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.Center
            ) {
                ElevatedButton(
                    onClick = { onOpen(Screen.Record) },
                    modifier = Modifier
                        .height(50.dp)
                        .defaultMinSize(minWidth = 170.dp)
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                    Text("Record", fontSize = 18.sp)
                }
            }

            Spacer(Modifier.height(10.dp))

            val remaining = uiState.daysRemaining
            Text(
                text = "$remaining days remaining",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center
            )

            // Tiny + when there are NO mindsets yet
            if (uiState.mindsets.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    IconButton(
                        onClick = { mindsetDialog = MindsetDialogState(mindsetId = null, text = "") },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Add mindset")
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // --- ONE mixed list: Mindsets + Goals, fully draggable ---
            LazyColumn(
                state = reorderState.listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .reorderable(reorderState),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 96.dp)
            ) {
                items(
                    items = cards,
                    key = { it.key }
                ) { item ->
                    ReorderableItem(
                        state = reorderState,
                        key = item.key
                    ) { _ ->
                        // Long-press anywhere on the row to drag
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .detectReorderAfterLongPress(reorderState)
                        ) {

                            when (item) {
                                is WeeklyGoalsCard.MindsetCard -> {
                                    val mindset = item.mindset
                                    val expanded = mindset.expanded
                                    val rotation by animateFloatAsState(
                                        if (expanded) 180f else 0f,
                                        label = "mindset-${mindset.id}"
                                    )

                                    ElevatedCard(
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = CardDefaults.elevatedCardColors(
                                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 20.dp, vertical = 16.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable { viewModel.toggleMindset(mindset.id) }
                                                    .padding(vertical = 2.dp),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    Icons.Default.DragHandle,
                                                    contentDescription = "Drag",
                                                    tint = MaterialTheme.colorScheme.outline
                                                )

                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = "Mindset",
                                                        style = MaterialTheme.typography.titleMedium,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                    Spacer(Modifier.height(2.dp))
                                                    Text(
                                                        text = if (expanded) "Your focus is:" else "Tap to view",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                                    )
                                                }

                                                IconButton(
                                                    onClick = { mindsetDialog = MindsetDialogState(mindsetId = null, text = "") }
                                                ) { Icon(Icons.Default.Add, contentDescription = "Add another mindset") }

                                                IconButton(
                                                    onClick = { mindsetDialog = MindsetDialogState(mindset.id, mindset.text) }
                                                ) { Icon(Icons.Default.Edit, contentDescription = "Edit mindset") }

                                                IconButton(
                                                    onClick = { viewModel.deleteMindset(mindset.id) }
                                                ) { Icon(Icons.Default.Delete, contentDescription = "Delete mindset") }

                                                Icon(
                                                    imageVector = Icons.Filled.ExpandMore,
                                                    contentDescription = if (expanded) "Collapse mindset" else "Expand mindset",
                                                    modifier = Modifier.rotate(rotation)
                                                )
                                            }

                                            AnimatedVisibility(
                                                visible = expanded,
                                                enter = fadeIn() + expandVertically(),
                                                exit = fadeOut() + shrinkVertically()
                                            ) {
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(top = 8.dp),
                                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    val txt = mindset.text
                                                    if (txt.isNotBlank()) {
                                                        Text(
                                                            text = txt,
                                                            style = MaterialTheme.typography.titleMedium,
                                                            fontWeight = FontWeight.SemiBold
                                                        )
                                                    } else {
                                                        Text(
                                                            text = "No text yet. Tap the pencil to edit.",
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                is WeeklyGoalsCard.GoalCard -> {
                                    val goal = item.goal
                                    val desc = item.description
                                    val isExpanded = item.descriptionExpanded
                                    val rotation by animateFloatAsState(
                                        targetValue = if (isExpanded) 180f else 0f,
                                        label = "goal-desc-chevron-${goal.id}"
                                    )

                                    ElevatedCard(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { editingGoalId = goal.id }
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(16.dp)
                                        ) {
                                            // Title + description controls
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(
                                                        Icons.Default.DragHandle,
                                                        contentDescription = "Drag",
                                                        tint = MaterialTheme.colorScheme.outline,
                                                        modifier = Modifier.padding(end = 8.dp)
                                                    )
                                                    Text(goal.header, style = MaterialTheme.typography.bodyLarge)
                                                }

                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    IconButton(
                                                        onClick = { descriptionDialog = DescriptionDialogState(goal.id, desc) }
                                                    ) {
                                                        Icon(
                                                            imageVector = if (desc.isBlank()) Icons.Default.Add else Icons.Default.Edit,
                                                            contentDescription = if (desc.isBlank()) "Add description" else "Edit description"
                                                        )
                                                    }
                                                    IconButton(
                                                        onClick = { viewModel.toggleDescription(goal.id) }
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Default.ExpandMore,
                                                            contentDescription = if (isExpanded) "Collapse description" else "Expand description",
                                                            modifier = Modifier.rotate(rotation)
                                                        )
                                                    }
                                                }
                                            }

                                            // Counts row
                                            val completed = goal.completedDays
                                            val over = overageCount(completed, goal.frequency)
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = 2.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.semantics {
                                                        contentDescription =
                                                            "$completed of ${goal.frequency} completed" +
                                                                    if (over > 0) ", $over over target" else ""
                                                    }
                                                ) {
                                                    if (goal.remaining == 0) {
                                                        Text(
                                                            text = "Completed!",
                                                            color = Color(0xFF43A047),
                                                            style = MaterialTheme.typography.bodySmall,
                                                            modifier = Modifier.padding(end = 8.dp),
                                                        )
                                                    }
                                                    Text(
                                                        text = "$completed/${goal.frequency}",
                                                        style = MaterialTheme.typography.bodyLarge
                                                    )
                                                    if (over > 0) {
                                                        Spacer(Modifier.width(4.dp))
                                                        Text(
                                                            text = "+$over",
                                                            color = MaterialTheme.colorScheme.tertiary,
                                                            style = MaterialTheme.typography.bodyLarge,
                                                            fontWeight = FontWeight.Medium
                                                        )
                                                    }
                                                }

                                                if (item.canCheckToday) {
                                                    Icon(
                                                        Icons.Default.Check,
                                                        contentDescription = "Completed",
                                                        tint = Color(0xFF43A047),
                                                        modifier = Modifier
                                                            .padding(start = 8.dp)
                                                            .clickable { viewModel.checkToday(goal.id) }
                                                    )
                                                }
                                            }

                                            // Progress bar
                                            val progress = (goal.frequency - goal.remaining).toFloat() / goal.frequency
                                            LinearProgressIndicator(
                                                progress = progress,
                                                color = MaterialTheme.colorScheme.primary,
                                                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = 8.dp)
                                            )

                                            // Description
                                            AnimatedVisibility(
                                                visible = isExpanded,
                                                enter = fadeIn() + expandVertically(),
                                                exit = fadeOut() + shrinkVertically()
                                            ) {
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(top = 10.dp),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    if (desc.isBlank()) {
                                                        Text(
                                                            text = "No description yet. Tap + to add one.",
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    } else {
                                                        Text(
                                                            text = desc,
                                                            style = MaterialTheme.typography.bodyMedium
                                                        )
                                                    }
                                                }
                                            }

                                            Spacer(Modifier.height(8.dp))
                                            DayButtonsRow(states = goal.dayStates) { dayIndex ->
                                                selectedDay = SelectedDay(goal.id, dayIndex)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Dialogs & overlays live outside the list

        // Mindset Dialog
        mindsetDialog?.let { dialog ->
            MindsetInputDialog(
                box = if (dialog.mindsetId == null) NEW_MINDSET_BOX else mindsetBox(dialog.text),
                initial = dialog.text,
                drafts = drafts,
                onDismiss = { mindsetDialog = null },
                onSave = { newText ->
                    val id = dialog.mindsetId
                    if (id == null) viewModel.addMindset(newText) else viewModel.editMindset(id, newText)
                    mindsetDialog = null
                }
            )
        }

        // Goal Description Dialog
        descriptionDialog?.let { dialog ->
            GoalDescriptionDialog(
                box = descriptionBox(dialog.goalId),
                initial = dialog.text,
                drafts = drafts,
                onDismiss = { descriptionDialog = null },
                onSave = { newText ->
                    viewModel.saveDescription(dialog.goalId, newText)
                    descriptionDialog = null
                }
            )
        }

        // --- Add/Edit Goal dialog ---
        editingGoalId?.let { id ->
            // Adding uses the defaults; editing starts from the goal as shown.
            val initialForDialog =
                if (id == NEW_GOAL_ID) WeeklyGoal(header = "", frequency = 3) else goals.firstOrNull { it.id == id }
            if (initialForDialog != null) {
                WeeklyGoalDialog(
                    box = if (id == NEW_GOAL_ID) NEW_GOAL_BOX else goalBox(id),
                    initial = initialForDialog,
                    drafts = drafts,
                    onDismiss = { editingGoalId = null },
                    onSave = { header, freq ->
                        if (id == NEW_GOAL_ID) viewModel.addGoal(header, freq) else viewModel.editGoal(id, header, freq)
                        editingGoalId = null
                    },
                    onDelete = if (id != NEW_GOAL_ID) {
                        {
                            viewModel.deleteGoal(id)
                            editingGoalId = null
                        }
                    } else null,
                    onProgress = null
                )
            }
        }
        // Empty state animation (when there is nothing to show)
        if (uiState.isEmpty) {
            val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(R.raw.making))
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                LottieAnimation(
                    composition = composition,
                    iterations = LottieConstants.IterateForever,
                    modifier = Modifier.size(200.dp)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "No goals yet",
                    style = MaterialTheme.typography.bodyLarge.copy(color = MultiTheme.colors.muted, fontSize = 18.sp)
                )
            }
        }

        // Bottom action bar
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp, start = 16.dp, end = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ExtendedFloatingActionButton(
                onClick = { editingGoalId = NEW_GOAL_ID },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Add Goal") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
            ExtendedFloatingActionButton(
                onClick = { onOpen(Screen.Calendar(view = CalendarView.GOALS)) },
                icon = { Icon(Icons.Default.DateRange, contentDescription = null) },
                text = { Text("Calendar") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        }

        // Day status chooser
        selectedDay?.let { day ->
            DayChoiceDialog(
                onDismiss = { selectedDay = null },
                onMiss = { viewModel.missDay(day.goalId, day.dayIndex) },
                onComplete = { viewModel.completeDay(day.goalId, day.dayIndex) }
            )
        }

        // Confetti
        if (showConfetti) {
            val confettiColors = listOf(
                MaterialTheme.colorScheme.primary,
                MaterialTheme.colorScheme.secondary,
                MaterialTheme.colorScheme.tertiary,
                Color(0xFFFFD54F),
                Color(0xFF80DEEA)
            ).map { it.toArgb() }

            val shapes: List<Shape> = listOf(Shape.Square, Shape.Circle)
            val sizes: List<Size> = listOf(Size.SMALL, Size.MEDIUM, Size.LARGE)

            val burstTop = Party(
                angle = Angle.BOTTOM,
                spread = 70,
                speed = 0f,
                maxSpeed = 22f,
                damping = 0.9f,
                rotation = Rotation.enabled(),
                timeToLive = 3500L,
                colors = confettiColors,
                shapes = shapes,
                size = sizes,
                position = Position.Relative(0.5, 0.0),
                emitter = Emitter(1200, TimeUnit.MILLISECONDS).perSecond(140)
            )

            val sideLeft = Party(
                angle = Angle.RIGHT,
                spread = 45,
                speed = 4f,
                maxSpeed = 18f,
                rotation = Rotation.enabled(),
                timeToLive = 3000L,
                colors = confettiColors,
                shapes = shapes,
                size = sizes,
                position = Position.Relative(0.0, 0.4),
                emitter = Emitter(1000, TimeUnit.MILLISECONDS).perSecond(90)
            )

            val sideRight = Party(
                angle = Angle.LEFT,
                spread = 45,
                speed = 4f,
                maxSpeed = 18f,
                rotation = Rotation.enabled(),
                timeToLive = 3000L,
                colors = confettiColors,
                shapes = shapes,
                size = sizes,
                position = Position.Relative(1.0, 0.4),
                emitter = Emitter(1000, TimeUnit.MILLISECONDS).perSecond(90)
            )

            val fountainBottom = Party(
                angle = Angle.TOP,
                spread = 80,
                speed = 0f,
                maxSpeed = 20f,
                rotation = Rotation.enabled(),
                timeToLive = 3200L,
                colors = confettiColors,
                shapes = shapes,
                size = sizes,
                position = Position.Relative(0.5, 1.0),
                emitter = Emitter(1400, TimeUnit.MILLISECONDS).perSecond(120)
            )

            KonfettiView(
                modifier = Modifier
                    .matchParentSize()
                    .alpha(0.98f),
                parties = listOf(burstTop, sideLeft, sideRight, fountainBottom)
            )
        }

        // "All Goals Complete" Dialog
        if (uiState.showWeekCompleted) {
            WeeklyWinDialog(
                onDismiss = viewModel::dismissWeekCompleted,
                onOpenRecords = {
                    viewModel.dismissWeekCompleted()
                    onOpen(Screen.Record)
                }
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 64.dp)
        )
    }
}

/**
 * Adds a goal or changes one. What is typed in it stays in [drafts] under [box]
 * until it's saved, cancelled or the goal is deleted (#757).
 */
@Composable
private fun WeeklyGoalDialog(
    box: String,
    initial: WeeklyGoal,
    drafts: DraftsViewModel,
    onDismiss: () -> Unit,
    onSave: (String, Int) -> Unit,
    onDelete: (() -> Unit)? = null,
    onProgress: (() -> Unit)? = null
) {
    val saved = remember { goalFields(initial.header, initial.frequency) }
    val opening = remember { drafts.opening(box, saved) }
    var header by rememberSaveable { mutableStateOf(opening.getValue(GOAL_NAME)) }
    var frequency by rememberSaveable { mutableStateOf(opening.getValue(GOAL_FREQUENCY).toIntOrNull()?.takeIf { it in 1..7 }) }
    KeepDraft(drafts, box, saved) { goalFields(header, frequency) }

    AlertDialog(
        onDismissRequest = {
            drafts.closed(box)
            onDismiss()
        },
        confirmButton = {
            Button(
                onClick = {
                    frequency?.let {
                        drafts.done(box)
                        onSave(header, it)
                    }
                },
                enabled = header.isNotBlank() && frequency != null
            ) { Text("Save") }
        },
        dismissButton = {
            Row {
                onProgress?.let { prog ->
                    Button(
                        onClick = {
                            prog()
                            onDismiss()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                        modifier = Modifier.padding(end = 8.dp)
                    ) { Text("Progress") }
                }
                onDelete?.let { del ->
                    TextButton(
                        onClick = {
                            drafts.done(box)
                            del()
                        }
                    ) { Text("Delete") }
                }
                TextButton(
                    onClick = {
                        drafts.done(box)
                        onDismiss()
                    }
                ) { Text("Cancel") }
            }
        },
        title = { Text("Customize your Weekly Routine!") },
        text = {
            Column {
                Text("Header", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = header,
                    onValueChange = { header = it.capitalizeSentences() },
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions.Default.copy(
                        capitalization = KeyboardCapitalization.Sentences
                    )
                )
                Spacer(Modifier.height(8.dp))
                Text("Frequency", style = MaterialTheme.typography.bodySmall)
                val scrollState = rememberScrollState()
                Row(
                    modifier = Modifier
                        .horizontalScroll(scrollState)
                        .fillMaxWidth()
                ) {
                    for (i in 1..7) {
                        val text = when (i) {
                            1 -> "Once a Week"
                            2 -> "Twice a Week"
                            7 -> "Every Day"
                            else -> "$i Times a Week"
                        }
                        val selected = frequency == i
                        Button(
                            onClick = { frequency = i },
                            colors = optionButtonColors(selected = selected),
                            modifier = Modifier.padding(end = 8.dp)
                        ) { Text(text) }
                    }
                }
            }
        }
    )
}

@Composable
private fun WeeklyWinDialog(
    onDismiss: () -> Unit,
    onOpenRecords: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(24.dp)
        ) {
            ElevatedCard(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.elevatedCardColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
                ),
                elevation = CardDefaults.elevatedCardElevation(defaultElevation = 12.dp),
                shape = MaterialTheme.shapes.extraLarge
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            brush = Brush.linearGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primary,
                                    MaterialTheme.colorScheme.tertiary
                                )
                            )
                        )
                        .padding(vertical = 18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Week Completed! 🏆",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }

                Column(
                    modifier = Modifier
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "You crushed every goal this week.\nKeep the streak alive!",
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    Box(
                        Modifier
                            .height(1.dp)
                            .fillMaxWidth(0.7f)
                            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                    )
                    Spacer(Modifier.height(16.dp))
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ElevatedButton(
                            onClick = onOpenRecords,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = null,
                                modifier = Modifier.padding(end = 6.dp)
                            )
                            Text("View Records")
                        }
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Awesome!") }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun EdgeCelebrationOverlay(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val thickness = 32.dp.toPx()
        drawRect(
            brush = Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.12f), Color.Transparent)),
            size = androidx.compose.ui.geometry.Size(size.width, thickness)
        )
        drawRect(
            brush = Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.12f))),
            topLeft = Offset(0f, size.height - thickness),
            size = androidx.compose.ui.geometry.Size(size.width, thickness)
        )
        drawRect(
            brush = Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.12f), Color.Transparent)),
            size = androidx.compose.ui.geometry.Size(thickness, size.height)
        )
        drawRect(
            brush = Brush.horizontalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.12f))),
            topLeft = Offset(size.width - thickness, 0f),
            size = androidx.compose.ui.geometry.Size(thickness, size.height)
        )
    }
}

// ---------- Mindset input dialog ----------
/** Adds a mindset or changes one. What is typed stays in [drafts] under [box] until it's saved or cancelled (#757). */
@Composable
private fun MindsetInputDialog(
    box: String,
    initial: String,
    drafts: DraftsViewModel,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    val saved = remember { mapOf(TEXT to initial) }
    var text by rememberSaveable { mutableStateOf(drafts.opening(box, saved).getValue(TEXT)) }
    KeepDraft(drafts, box, saved) { mapOf(TEXT to text) }

    AlertDialog(
        onDismissRequest = {
            drafts.closed(box)
            onDismiss()
        },
        title = { Text("Edit Mindset") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("e.g., Loving Jesus") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 6,
                keyboardOptions = KeyboardOptions.Default
            )
        },
        confirmButton = {
            TextButton(
                enabled = text.isNotBlank(),
                onClick = {
                    drafts.done(box)
                    onSave(text.trim())
                }
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    drafts.done(box)
                    onDismiss()
                }
            ) { Text("Cancel") }
        }
    )
}

// ---------- Goal description dialog ----------
/** Changes a goal's description. What is typed stays in [drafts] under [box] until it's saved or cancelled (#757). */
@Composable
private fun GoalDescriptionDialog(
    box: String,
    initial: String,
    drafts: DraftsViewModel,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    val saved = remember { mapOf(TEXT to initial) }
    var text by rememberSaveable { mutableStateOf(drafts.opening(box, saved).getValue(TEXT)) }
    KeepDraft(drafts, box, saved) { mapOf(TEXT to text) }
    AlertDialog(
        onDismissRequest = {
            drafts.closed(box)
            onDismiss()
        },
        title = { Text("Edit Goal Description") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("Add purpose to this goal") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 6,
                keyboardOptions = KeyboardOptions.Default
            )
        },
        confirmButton = {
            TextButton(
                enabled = text.isNotBlank(),
                onClick = {
                    drafts.done(box)
                    onSave(text.trim())
                }
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    drafts.done(box)
                    onDismiss()
                }
            ) { Text("Cancel") }
        }
    )
}
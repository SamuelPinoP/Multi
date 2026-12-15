package com.example.multi

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.goals.GoalsCalendarUiState
import com.example.multi.ui.goals.GoalsCalendarViewModel
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.util.capitalizeSentences
import com.example.multi.util.LastCalendarPreferences
import com.example.multi.util.showModernToast
import com.kizitonwose.calendar.compose.HorizontalCalendar
import com.kizitonwose.calendar.compose.rememberCalendarState
import com.kizitonwose.calendar.core.DayPosition
import com.kizitonwose.calendar.core.firstDayOfWeekFromLocale
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import com.example.multi.ui.components.optionButtonColors
import com.example.multi.ui.drafts.DraftsViewModel
import com.example.multi.ui.drafts.KeepDraft
import com.example.multi.ui.goals.GOAL_FREQUENCY
import com.example.multi.ui.goals.GOAL_NAME
import com.example.multi.ui.goals.NEW_GOAL_BOX
import com.example.multi.ui.goals.goalFields
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.Screen

/** The days goals were done, in a month. */
@Composable
fun WeeklyGoalsCalendarDestination(navigator: Navigator) {
    val context = LocalContext.current
    val viewModel: GoalsCalendarViewModel = viewModel(
        factory = GoalsCalendarViewModel.factory(ServiceLocator.provideWeeklyGoalsRepository(context)),
    )
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        LastCalendarPreferences.setLastCalendar(context, Screen.GoalsCalendar)
    }
    val drafts: DraftsViewModel = viewModel(
        factory = DraftsViewModel.factory(ServiceLocator.provideDraftStore(context), Screen.GoalsCalendar.route),
    )
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    uiState.errorMessage?.let { message ->
        LaunchedEffect(message) {
            context.showModernToast(message)
            viewModel.consumeError()
        }
    }
    if (uiState.openWeeklyGoals) {
        LaunchedEffect(Unit) {
            navigator.open(Screen.WeeklyGoals())
            viewModel.consumeOpenWeeklyGoals()
        }
    }
    SegmentPage(title = "Goals Calendar", onBack = navigator::back) {
        WeeklyGoalsCalendarScreen(
            uiState = uiState,
            drafts = drafts,
            onAddGoal = viewModel::addGoal,
            onOpenGoals = { goalId -> navigator.open(Screen.WeeklyGoals(goalId)) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WeeklyGoalsCalendarScreen(
    uiState: GoalsCalendarUiState,
    drafts: DraftsViewModel,
    onAddGoal: (header: String, frequency: Int) -> Unit,
    onOpenGoals: (goalId: Long?) -> Unit,
) {
    val currentMonth = remember { YearMonth.now() }
    val startMonth = remember { currentMonth.minusMonths(12) }
    val endMonth = remember { currentMonth.plusMonths(12) }
    val firstDayOfWeek = firstDayOfWeekFromLocale()
    val state = rememberCalendarState(
        startMonth = startMonth,
        endMonth = endMonth,
        firstVisibleMonth = currentMonth,
        firstDayOfWeek = firstDayOfWeek
    )
    val locale = Locale.getDefault()
    val daysOfWeek = remember { DayOfWeek.entries.toList() }
    val daysOfWeekOrdered = remember(firstDayOfWeek) {
        val startIndex = firstDayOfWeek.ordinal
        daysOfWeek.drop(startIndex) + daysOfWeek.take(startIndex)
    }

    var selectedCompletions by remember { mutableStateOf<List<DailyCompletion>>(emptyList()) }
    var showDialog by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState()
    val scope = rememberCoroutineScope()
    // The new-goal dialog opens again if it was open when the person left (#757).
    var creatingGoal by rememberSaveable { mutableStateOf(drafts.leftOpen == NEW_GOAL_BOX) }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val visibleMonth = state.firstVisibleMonth.yearMonth
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
            ) {
                IconButton(onClick = {
                    scope.launch { state.animateScrollToMonth(visibleMonth.minusMonths(1)) }
                }) {
                    Icon(Icons.Filled.ChevronLeft, contentDescription = "Previous month")
                }

                val isCurrentMonthVisible = visibleMonth == currentMonth
                Box(
                    modifier = Modifier
                        .padding(horizontal = 8.dp)
                        .background(
                            if (isCurrentMonthVisible) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            RoundedCornerShape(16.dp)
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "${visibleMonth.month.getDisplayName(TextStyle.FULL, locale)} ${visibleMonth.year}",
                        style = MaterialTheme.typography.titleLarge,
                        textAlign = TextAlign.Center,
                        color = if (isCurrentMonthVisible) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(onClick = {
                    scope.launch { state.animateScrollToMonth(visibleMonth.plusMonths(1)) }
                }) {
                    Icon(Icons.Filled.ChevronRight, contentDescription = "Next month")
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(12.dp))
                    .padding(vertical = 6.dp)
            ) {
                for (day in daysOfWeekOrdered) {
                    Text(
                        text = day.getDisplayName(TextStyle.SHORT, locale),
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            HorizontalCalendar(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(420.dp),
                state = state,
                dayContent = { day ->
                    val completionsForDay = uiState.completionsOn(day.date)

                    val isCurrentMonth = day.position == DayPosition.MonthDate
                    val textColor = when {
                        completionsForDay.isNotEmpty() -> MaterialTheme.colorScheme.primary
                        isCurrentMonth -> MaterialTheme.colorScheme.onSurface
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    val isToday = day.date == LocalDate.now()
                    val bgColor = when {
                        isToday -> MultiTheme.colors.accentSoft
                        else -> Color.Transparent
                    }

                    Box(
                        modifier = Modifier
                            .aspectRatio(1f)
                            .padding(2.dp)
                            .then(
                                when {
                                    isToday -> Modifier.border(2.dp, MultiTheme.colors.accent, RoundedCornerShape(8.dp))
                                    isCurrentMonth -> Modifier.border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                                    else -> Modifier
                                }
                            )
                            .background(bgColor, RoundedCornerShape(8.dp))
                            .then(if (!isCurrentMonth) Modifier.alpha(0.5f) else Modifier)
                            .clickable(enabled = completionsForDay.isNotEmpty()) {
                                selectedCompletions = completionsForDay
                                showDialog = true
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = day.date.dayOfMonth.toString(),
                            color = if (isToday) MaterialTheme.colorScheme.onSurface else textColor,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        // Only show indicator if there are actual completions
                        if (completionsForDay.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .align(Alignment.BottomCenter)
                                    .background(MaterialTheme.colorScheme.primary, CircleShape)
                            )
                        }
                    }
                }
            )
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp, start = 16.dp, end = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ExtendedFloatingActionButton(
                onClick = { creatingGoal = true },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Add Goal") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
            ExtendedFloatingActionButton(
                onClick = { onOpenGoals(null) },
                icon = { Icon(Icons.Default.Flag, contentDescription = null) },
                text = { Text("My Goals") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        }

        if (showDialog) {
            ModalBottomSheet(
                onDismissRequest = { showDialog = false },
                sheetState = sheetState
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Goals completed on ${selectedCompletions.firstOrNull()?.completionDate}",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    selectedCompletions.forEach { completion ->
                        ElevatedCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showDialog = false
                                    onOpenGoals(completion.goalId)
                                }
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(completion.goalHeader, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "Completed on ${completion.completionDate}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    TextButton(
                        onClick = { showDialog = false },
                        modifier = Modifier.align(Alignment.End)
                    ) { Text("Close") }
                }
            }
        }

        if (creatingGoal) {
            WeeklyGoalDialog(
                initial = WeeklyGoal(header = "", frequency = 1),
                drafts = drafts,
                onDismiss = { creatingGoal = false },
                onSave = { header, freq ->
                    creatingGoal = false
                    onAddGoal(header, freq)
                }
            )
        }
    }
}

/** Adds a goal. What is typed stays in [drafts], in the same box as on Weekly Goals, until it's saved or cancelled (#757). */
@Composable
private fun WeeklyGoalDialog(
    initial: WeeklyGoal,
    drafts: DraftsViewModel,
    onDismiss: () -> Unit,
    onSave: (String, Int) -> Unit
) {
    val saved = remember { goalFields(initial.header, initial.frequency) }
    val opening = remember { drafts.opening(NEW_GOAL_BOX, saved) }
    var header by rememberSaveable { mutableStateOf(opening.getValue(GOAL_NAME)) }
    var frequency by rememberSaveable { mutableStateOf(opening.getValue(GOAL_FREQUENCY).toIntOrNull()?.takeIf { it in 1..7 }) }
    KeepDraft(drafts, NEW_GOAL_BOX, saved) { goalFields(header, frequency) }

    AlertDialog(
        onDismissRequest = {
            drafts.closed(NEW_GOAL_BOX)
            onDismiss()
        },
        confirmButton = {
            Button(
                onClick = {
                    frequency?.let {
                        drafts.done(NEW_GOAL_BOX)
                        onSave(header, it)
                    }
                },
                enabled = header.isNotBlank() && frequency != null
            ) { Text("Save") }
        },
        dismissButton = {
            Row {
                TextButton(
                    onClick = {
                        drafts.done(NEW_GOAL_BOX)
                        onDismiss()
                    }
                ) { Text("Cancel") }
            }
        },
        title = { Text("Weekly Goal") },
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
                Spacer(modifier = Modifier.height(8.dp))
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
                        ) {
                            Text(text)
                        }
                    }
                }
            }
        }
    )
}

package com.example.multi

import android.content.res.Configuration
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.calendar.DayHeader
import com.example.multi.ui.components.DeleteForeverDialog
import com.example.multi.ui.components.EmptyCard
import com.example.multi.ui.components.LoadingCards
import com.example.multi.ui.components.Message
import com.example.multi.ui.components.MessageKind
import com.example.multi.ui.components.Messages
import com.example.multi.ui.components.PageError
import com.example.multi.ui.goals.PastGoalCard
import com.example.multi.ui.goals.PastWeek
import com.example.multi.ui.goals.RecordUiState
import com.example.multi.ui.goals.RecordViewModel
import com.example.multi.ui.goals.weekDates
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.theme.MultiTheme
import java.time.LocalDate

/**
 * Past weeks (#763), a page over Weekly Goals: how each goal did, week by
 * week, the newest first. [RecordViewModel] owns them. What goes wrong shows
 * in the shell's [messages].
 */
@Composable
fun RecordDestination(navigator: Navigator, messages: Messages) {
    val context = LocalContext.current
    val viewModel: RecordViewModel = viewModel(
        factory = RecordViewModel.factory(ServiceLocator.provideWeeklyGoalsRepository(context)),
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    state.errorMessage?.let { message ->
        LaunchedEffect(message) {
            viewModel.consumeError()
            messages.say(Message(message, kind = MessageKind.ERROR))
        }
    }
    SegmentPage(title = "Past weeks", onBack = navigator::back, isLoading = state.isLoading) {
        if (state.loadFailed) PageError(onRetry = viewModel::retry) else PastWeeks(state, LocalDate.now(), onDelete = { viewModel.delete(it) })
    }
}

/** A title for each week, then a card for each goal it had. Nothing brings a deleted one back, so that asks first. */
@Composable
private fun PastWeeks(state: RecordUiState, today: LocalDate, onDelete: (WeeklyGoalRecord) -> Unit) {
    var deletingId by rememberSaveable { mutableStateOf<Long?>(null) }
    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp), modifier = Modifier.fillMaxSize()) {
        if (state.isLoading) {
            item(key = "loading") {
                LoadingCards("Loading past weeks", count = 3, height = 144.dp, gap = 12.dp, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
        }
        if (state.isEmpty) {
            item(key = "empty") {
                EmptyCard(
                    title = "No past weeks yet.",
                    text = "When a week ends, how each goal went shows here.",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
        }
        state.weeks.forEach { week ->
            val start = LocalDate.parse(week.weekStart)
            item(key = "${week.weekStart} ${week.weekEnd}") {
                DayHeader(weekDates(start, LocalDate.parse(week.weekEnd), today), isToday = false)
            }
            items(week.records, key = { it.id }) { record ->
                PastGoalCard(
                    record = record,
                    weekStart = start,
                    today = today,
                    onDelete = { deletingId = record.id },
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
                )
            }
        }
    }
    val deleting = remember(deletingId, state.weeks) {
        state.weeks.firstNotNullOfOrNull { week -> week.records.firstOrNull { it.id == deletingId } }
    }
    if (deleting != null) {
        DeleteForeverDialog(
            title = "Delete “${deleting.header}” from this week?",
            detail = "This can’t be undone. The goal itself and its other weeks stay.",
            confirmText = "Delete",
            onConfirm = { onDelete(deleting) },
            onDismiss = { deletingId = null },
        )
    }
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7, heightDp = 560)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, uiMode = Configuration.UI_MODE_NIGHT_YES, heightDp = 560)
@Composable
private fun PastWeeksPreview() {
    fun record(id: Long, name: String, target: Int, days: String) =
        WeeklyGoalRecord(id, name, completed = days.count { it == 'C' }, frequency = target, weekStart = "2026-11-29", weekEnd = "2026-12-05", dayStates = days)
    val records = listOf(record(1, "Run 3× a week", 3, "-CMC-C-"), record(2, "Read 20 pages every day", 7, "CCCMCC-"))
    MultiTheme {
        PastWeeks(
            state = RecordUiState(weeks = listOf(PastWeek("2026-11-29", "2026-12-05", records)), isLoading = false),
            today = LocalDate.of(2026, 12, 7),
            onDelete = {},
        )
    }
}

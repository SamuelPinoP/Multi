package com.example.multi.ui.goals

import android.content.res.Configuration
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.R
import com.example.multi.ui.components.CouldNotLoad
import com.example.multi.ui.components.EmptyLine
import com.example.multi.ui.components.LoadingCards
import com.example.multi.ui.components.MenuItem
import com.example.multi.ui.components.MultiMenu
import com.example.multi.ui.components.QuietButton
import com.example.multi.ui.components.dashedCard
import com.example.multi.ui.components.menuGround
import com.example.multi.ui.navigation.ScrollsToTopOnReselect
import com.example.multi.ui.theme.MultiTheme
import org.burnoutcrew.reorderable.ReorderableItem
import org.burnoutcrew.reorderable.detectReorderAfterLongPress
import org.burnoutcrew.reorderable.rememberReorderableLazyListState
import org.burnoutcrew.reorderable.reorderable
import java.time.LocalDate

/** What the person can do on Weekly Goals. */
class WeeklyGoalsActions(
    val onNewGoal: () -> Unit,
    val onOpenGoal: (WeeklyGoalsCard.GoalCard) -> Unit,
    val onCheckToday: (goalId: Long) -> Unit,
    val onMarkDay: (goalId: Long, dayIndex: Int, done: Boolean) -> Unit,
    val onToggleDescription: (goalId: Long) -> Unit,
    val onNewMindset: () -> Unit,
    val onOpenMindset: (Mindset) -> Unit,
    val onToggleMindset: (id: Long) -> Unit,
    val onReorder: (keys: List<String>) -> Unit,
    val onOpenCalendar: () -> Unit,
    val onOpenPastWeeks: () -> Unit,
    val onRetry: () -> Unit,
)

/**
 * Weekly Goals (#763), as DESIGN.md draws it: "Weekly Goals" with "+ Goal",
 * the week and the way to past weeks, then the mindset and goal cards, in the
 * order the person drags them into after a long press.
 *
 * @param showsTitle whether the title is on the page. A page opened over another one has it in its top bar instead.
 */
@Composable
fun WeeklyGoalsScreen(
    state: WeeklyGoalsUiState,
    actions: WeeklyGoalsActions,
    modifier: Modifier = Modifier,
    showsTitle: Boolean = true,
) {
    // The cards as drawn. A drag moves them here at once; the order goes to the
    // ViewModel when the drag ends. The callbacks read the latest copy, because
    // the reorder state keeps the ones it was first given.
    val cards = remember(state.cards) { state.cards.toMutableStateList() }
    val currentCards by rememberUpdatedState(cards)
    fun indexOf(key: Any?) = currentCards.indexOfFirst { it.key == key }
    val reorderState = rememberReorderableLazyListState(
        // By their keys: the list has the header in it too, which stays first.
        canDragOver = { over, _ -> indexOf(over.key) >= 0 },
        onMove = { from, to ->
            val start = indexOf(from.key)
            val end = indexOf(to.key)
            if (start >= 0 && end >= 0) currentCards.add(end, currentCards.removeAt(start))
        },
        onDragEnd = { _, _ -> actions.onReorder(currentCards.map { it.key }) },
    )
    ScrollsToTopOnReselect(reorderState.listState)

    // One list whatever there is to show, so the header, with its menu if it's open, stays as goals load, come or go.
    LazyColumn(
        state = reorderState.listState,
        contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxSize()
            .reorderable(reorderState),
    ) {
        item(key = "header") { Header(weekSummary(state.today, state.daysRemaining), showsTitle, actions) }
        items(cards, key = { it.key }) { card ->
            ReorderableItem(reorderState, key = card.key) {
                val cardModifier = Modifier
                    .detectReorderAfterLongPress(reorderState)
                    .padding(horizontal = 16.dp)
                when (card) {
                    is WeeklyGoalsCard.MindsetCard -> MindsetCard(
                        mindset = card.mindset,
                        onToggle = { actions.onToggleMindset(card.mindset.id) },
                        onEdit = { actions.onOpenMindset(card.mindset) },
                        modifier = cardModifier,
                    )
                    is WeeklyGoalsCard.GoalCard -> GoalCard(
                        card = card,
                        today = state.today,
                        onOpen = { actions.onOpenGoal(card) },
                        onCheckToday = { actions.onCheckToday(card.goal.id) },
                        onMarkDay = { dayIndex, done -> actions.onMarkDay(card.goal.id, dayIndex, done) },
                        onToggleDescription = { actions.onToggleDescription(card.goal.id) },
                        modifier = cardModifier,
                    )
                }
            }
        }
        if (state.isLoading) {
            item(key = "loading") {
                LoadingCards("Loading goals", count = 3, height = 80.dp, gap = 8.dp, Modifier.padding(horizontal = 16.dp))
            }
        } else if (state.loadFailed) {
            item(key = "failed") { CouldNotLoad("Could not load your goals.", actions.onRetry, Modifier.padding(horizontal = 16.dp)) }
        } else if (state.goals.isEmpty()) {
            item(key = "empty") {
                EmptyLine(
                    text = "No goals for this week yet. Two or three is plenty.",
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .dashedCard(MultiTheme.colors)
                        .padding(horizontal = 17.dp, vertical = 25.dp),
                )
            }
        }
    }
}

/** "Weekly Goals", ⋯ and "+ Goal", then the week with how much of it is left, and "Past weeks ›". */
@Composable
private fun Header(week: String, showsTitle: Boolean, actions: WeeklyGoalsActions) {
    val colors = MultiTheme.colors
    // The week is close under the title, in the room that the buttons' touch targets leave there.
    Column(verticalArrangement = Arrangement.spacedBy((-4).dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp),
        ) {
            if (showsTitle) {
                Text(
                    text = "Weekly Goals",
                    style = MultiTheme.typography.pageTitle,
                    color = colors.ink,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            MoreOptions(onAddMindset = actions.onNewMindset, onOpenCalendar = actions.onOpenCalendar)
            QuietButton(
                onClick = actions.onNewGoal,
                height = 36.dp,
                corners = 12.dp,
                modifier = Modifier.padding(start = 4.dp),
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(
                    text = "Goal",
                    style = MultiTheme.typography.body.copy(fontSize = 13.5.sp, fontWeight = FontWeight(600)),
                    // What TalkBack calls the button. On the button itself, this would take its click away.
                    modifier = Modifier
                        .padding(start = 6.dp)
                        .clearAndSetSemantics { contentDescription = "New goal" },
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, end = 10.dp)) {
            Text(
                text = week,
                style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp),
                color = colors.muted,
                modifier = Modifier.weight(1f),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    // Compose makes its touch target 48 dp tall, with the room above and below it.
                    .heightIn(min = 28.dp)
                    .clip(MaterialTheme.shapes.small)
                    .clickable(role = Role.Button, onClick = actions.onOpenPastWeeks)
                    .padding(start = 8.dp, end = 2.dp),
            ) {
                Text(
                    text = "Past weeks",
                    style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight(550)),
                    color = colors.accent,
                )
                Icon(Icons.Default.ChevronRight, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** ⋯, with what the page does besides adding goals: Add a mindset and Goals calendar. */
@Composable
private fun MoreOptions(onAddMindset: () -> Unit, onOpenCalendar: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, modifier = Modifier.menuGround(expanded)) {
            Icon(Icons.Default.MoreHoriz, contentDescription = "More options", tint = MultiTheme.colors.ink)
        }
        MultiMenu(expanded = expanded, onDismiss = { expanded = false }) {
            MenuItem(
                text = "Add a mindset",
                icon = R.drawable.ic_plus,
                onClick = {
                    expanded = false
                    onAddMindset()
                },
            )
            MenuItem(
                text = "Goals calendar",
                icon = R.drawable.ic_calendar_days,
                onClick = {
                    expanded = false
                    onOpenCalendar()
                },
            )
        }
    }
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7, heightDp = 800)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, uiMode = Configuration.UI_MODE_NIGHT_YES, heightDp = 800)
@Composable
private fun WeeklyGoalsScreenPreview() {
    MultiTheme {
        WeeklyGoalsScreen(
            state = WeeklyGoalsUiState(LocalDate.of(2026, 12, 7), sampleCards(), daysRemaining = 5, isLoading = false),
            actions = WeeklyGoalsActions({}, {}, {}, { _, _, _ -> }, {}, {}, {}, {}, {}, {}, {}, {}),
        )
    }
}

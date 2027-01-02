package com.example.multi.ui.goals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.WeeklyGoal
import com.example.multi.completedDays
import com.example.multi.data.WeeklyGoalsPreferences
import com.example.multi.data.WeeklyGoalsRepository
import com.example.multi.daysRemainingInWeek
import com.example.multi.di.ServiceLocator
import com.example.multi.startOfWeek
import com.example.multi.ui.Reading
import com.example.multi.weekNumber
import com.example.multi.withRemainingFromDays
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.LocalDate

/** A mindset card. [id] only lives while the screen is open: mindsets are saved as a plain list of texts. */
data class Mindset(val id: Long, val text: String, val expanded: Boolean)

/** One card in the Weekly Goals list, which mixes mindsets and goals in an order the person can drag. */
sealed interface WeeklyGoalsCard {
    /** Stable key for the list and for saving the order: "M:<mindset ID>" or "G:<goal ID>". */
    val key: String

    data class MindsetCard(val mindset: Mindset) : WeeklyGoalsCard {
        override val key: String get() = mindsetKey(mindset.id)
    }

    data class GoalCard(
        val goal: WeeklyGoal,
        val description: String,
        val descriptionExpanded: Boolean,
        /** The check that marks today done shows until today is done, and while the goal is under 20 over its target. */
        val canCheckToday: Boolean,
    ) : WeeklyGoalsCard {
        override val key: String get() = goalKey(goal.id)
    }
}

/** What the Weekly Goals screen tells the person. */
sealed interface WeeklyGoalsMessage {
    /** A goal just reached its target. The screen also throws confetti. */
    data object GoalCompleted : WeeklyGoalsMessage
    data object MindsetSaved : WeeklyGoalsMessage
    data object MindsetDeleted : WeeklyGoalsMessage
    data object DescriptionSaved : WeeklyGoalsMessage
    data class Error(val text: String) : WeeklyGoalsMessage
}

/** Immutable snapshot the Weekly Goals screen renders from. */
data class WeeklyGoalsUiState(
    val today: LocalDate,
    /** Mindsets and goals, in the order shown. */
    val cards: List<WeeklyGoalsCard> = emptyList(),
    /** Days left in the week after today. */
    val daysRemaining: Int = 0,
    /** Every goal was done this week: the screen's edges stay shaded until the week ends. */
    val weekCelebrated: Boolean = false,
    /** Every goal was just done: the screen shows the "Week Completed!" dialog. */
    val showWeekCompleted: Boolean = false,
    val isLoading: Boolean = true,
    /** The goals couldn't be read. The mindsets still show. */
    val loadFailed: Boolean = false,
    val message: WeeklyGoalsMessage? = null,
) {
    val goals: List<WeeklyGoal> get() = cards.filterIsInstance<WeeklyGoalsCard.GoalCard>().map { it.goal }
    val mindsets: List<Mindset> get() = cards.filterIsInstance<WeeklyGoalsCard.MindsetCard>().map { it.mindset }
    val isEmpty: Boolean get() = !isLoading && !loadFailed && cards.isEmpty()
}

/**
 * Owns the Weekly Goals screen: the goals and the new week, marking days done or
 * missed, the celebrations, the mindset cards, the goals' descriptions and the
 * order of the cards. Goals come from a Room [Flow], so changes made on other
 * screens (the goals calendar) show up without reopening.
 *
 * @param clock injected so tests can choose the day; every date is read from it.
 */
class WeeklyGoalsViewModel(
    private val repository: WeeklyGoalsRepository,
    private val preferences: WeeklyGoalsPreferences,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val reading: Reading = Reading(),
) : ViewModel() {

    private val local = MutableStateFlow(openScreen())
    private val goalChanges = Mutex()

    /** The goals' keys as last shown, so a new mindset goes after them, as before. */
    private var shownGoalKeys: List<String> = emptyList()
    private var savedOrder: List<String> = local.value.order

    private val goals: Flow<Result<List<WeeklyGoal>>> = reading.of {
        flow {
            // Start the new week first, so the list never shows a finished week's days.
            runCatching { repository.closeFinishedWeeks(today()) }
                .onFailure { showError(it, "Could not start the new week") }
            emitAll(repository.observeGoals())
        }.map { goals -> goals.map(WeeklyGoal::withRemainingFromDays) }
            .onEach { goals -> shownGoalKeys = goals.map { goalKey(it.id) } }
    }

    val uiState: StateFlow<WeeklyGoalsUiState> =
        combine(goals, local) { goals, local ->
            uiState(goals.getOrDefault(emptyList()), local, isLoading = false).copy(loadFailed = goals.isFailure)
        }
            .onEach { state -> saveOrder(state.cards.map { it.key }) }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = uiState(goals = emptyList(), local.value, isLoading = true),
            )

    /** Reads the goals again, after they couldn't be. */
    fun retry() = reading.again()

    /**
     * The page is in front again. Search (#765) can have changed why a goal
     * matters meanwhile, so that's read again from where it's saved.
     */
    fun shown() {
        local.update { it.copy(descriptions = emptyMap(), descriptionsExpanded = emptyMap(), timesShown = it.timesShown + 1) }
    }

    /** Marks today done, from the check on the goal's card. */
    fun checkToday(goalId: Long) = changeGoal(goalId) { goal, goals, today ->
        val day = dayIndex(today)
        if (goal.dayStates[day] == 'C') return@changeGoal
        val updated = goal.withDay(day, 'C').copy(lastCheckedDate = today.toString())
        repository.addCompletion(goal.id, goal.header, today)
        repository.update(updated)
        celebrate(before = goal, after = updated, goals = goals, today = today)
    }

    /**
     * Marks day [dayIndex] of this week (0 is Sunday) done, from the day's menu.
     * Like the check, it counts as checking in today.
     */
    fun completeDay(goalId: Long, dayIndex: Int) = changeGoal(goalId) { goal, goals, today ->
        val alreadyDone = goal.dayStates[dayIndex] == 'C'
        val updated = goal.withDay(dayIndex, 'C').copy(lastCheckedDate = today.toString())
        if (!alreadyDone) repository.addCompletion(goal.id, goal.header, dayOfThisWeek(today, dayIndex))
        repository.update(updated)
        celebrate(before = goal, after = updated, goals = goals, today = today)
    }

    /** Marks day [dayIndex] of this week (0 is Sunday) missed, from the day's menu. */
    fun missDay(goalId: Long, dayIndex: Int) = changeGoal(goalId) { goal, _, today ->
        val wasDone = goal.dayStates[dayIndex] == 'C'
        repository.update(goal.withDay(dayIndex, 'M'))
        if (wasDone) repository.removeCompletion(goal.id, dayOfThisWeek(today, dayIndex))
    }

    /**
     * Saves what [sheet] finished with: a new goal or mindset, or what the
     * person changed in one.
     */
    fun save(sheet: GoalsSheet) = when (sheet) {
        is GoalSheet -> saveGoal(sheet)
        is MindsetSheet -> if (sheet.mindsetId == null) addMindset(sheet.text) else editMindset(sheet.mindsetId, sheet.text)
    }

    private fun saveGoal(sheet: GoalSheet) {
        val (_, description, frequency) = sheet.form
        val name = sheet.form.name.trim()
        if (sheet.goalId == null) return addGoal(name, frequency, description)
        if (name != sheet.start.name || frequency != sheet.start.frequency) editGoal(sheet.goalId, name, frequency)
        if (description != sheet.start.description) saveDescription(sheet.goalId, description)
    }

    /** Deletes what [sheet] edits, for good: goals and mindsets have no trash. */
    fun delete(sheet: GoalsSheet) {
        when (sheet) {
            is GoalSheet -> sheet.goalId?.let { deleteGoal(it) }
            is MindsetSheet -> sheet.mindsetId?.let { deleteMindset(it) }
        }
    }

    /** Adds a goal for this week, with its [description] if it has one. It goes at the end of the list. */
    fun addGoal(header: String, frequency: Int, description: String = "") = launchCatching {
        val id = repository.insert(
            WeeklyGoal(
                header = header,
                frequency = frequency,
                remaining = frequency,
                lastCheckedDate = null,
                weekNumber = weekNumber(today()),
                dayStates = NEW_GOAL_DAY_STATES,
            )
        )
        if (description.isNotBlank()) keepDescription(id, description)
    }

    /** Renames the goal and changes its target. The days done stay. */
    fun editGoal(goalId: Long, header: String, frequency: Int) = changeGoal(goalId) { goal, _, _ ->
        repository.update(goal.copy(header = header, frequency = frequency).withRemainingFromDays())
    }

    fun deleteGoal(goalId: Long) = changeGoal(goalId) { goal, _, _ ->
        repository.delete(goal)
    }

    /** Opens or closes the goal's description. */
    fun toggleDescription(goalId: Long) {
        val expanded = !isDescriptionExpanded(goalId, local.value)
        preferences.setGoalExpanded(goalId, expanded)
        local.update { it.copy(descriptionsExpanded = it.descriptionsExpanded + (goalId to expanded)) }
    }

    /** Saves the goal's description, trimmed, and opens it. */
    fun saveDescription(goalId: Long, text: String) = keepDescription(goalId, text, WeeklyGoalsMessage.DescriptionSaved)

    private fun keepDescription(goalId: Long, text: String, message: WeeklyGoalsMessage? = null) {
        val cleaned = text.trim()
        preferences.setGoalDescription(goalId, cleaned)
        preferences.setGoalExpanded(goalId, true)
        local.update {
            it.copy(
                descriptions = it.descriptions + (goalId to cleaned),
                descriptionsExpanded = it.descriptionsExpanded + (goalId to true),
                message = message ?: it.message,
            )
        }
    }

    /** Adds an open mindset card at the end of the list. Blank text is ignored. */
    fun addMindset(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        local.update { state ->
            val mindset = Mindset(id = clock.millis() + state.mindsets.size, text = trimmed, expanded = true)
            state.copy(
                mindsets = state.mindsets + mindset,
                order = shownOrder(state) + mindsetKey(mindset.id),
                message = WeeklyGoalsMessage.MindsetSaved,
            )
        }
        saveMindsets()
    }

    /** Changes a mindset card's text. Blank text is ignored. */
    fun editMindset(id: Long, text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        local.update { state ->
            state.copy(
                mindsets = state.mindsets.map { if (it.id == id) it.copy(text = trimmed) else it },
                message = WeeklyGoalsMessage.MindsetSaved,
            )
        }
        saveMindsets()
    }

    fun deleteMindset(id: Long) {
        if (local.value.mindsets.none { it.id == id }) return
        local.update { state ->
            state.copy(
                mindsets = state.mindsets.filterNot { it.id == id },
                order = shownOrder(state) - mindsetKey(id),
                message = WeeklyGoalsMessage.MindsetDeleted,
            )
        }
        saveMindsets()
    }

    /** Opens or closes a mindset card. */
    fun toggleMindset(id: Long) {
        local.update { state ->
            state.copy(mindsets = state.mindsets.map { if (it.id == id) it.copy(expanded = !it.expanded) else it })
        }
        saveMindsets()
    }

    /** Keeps the order the person dragged the cards into. */
    fun reorder(keys: List<String>) {
        local.update { it.copy(order = keys) }
    }

    fun dismissWeekCompleted() {
        local.update { it.copy(showWeekCompleted = false) }
    }

    fun consumeMessage() {
        local.update { it.copy(message = null) }
    }

    /** Reads what the screen keeps in preferences, as the screen did each time it opened. */
    private fun openScreen(): LocalState {
        val base = clock.millis()
        val expanded = preferences.mindsetsExpanded()
        val mindsets = preferences.mindsets().mapIndexed { i, text ->
            Mindset(id = base + i, text = text, expanded = expanded.getOrNull(i) ?: false)
        }
        // Mindsets get new IDs each time the screen opens, and the goals haven't loaded yet,
        // so this comes out as the mindsets, then (once loaded) the goals in the order added:
        // the screen has never brought back an order dragged into before.
        val order = cardOrder(preferences.cardOrder(), mindsets.map { mindsetKey(it.id) }, goalKeys = emptyList())
        preferences.setCardOrder(order)
        return LocalState(mindsets = mindsets, order = order, weekCelebrated = preferences.isWeekCelebrated(today()))
    }

    private fun uiState(goals: List<WeeklyGoal>, local: LocalState, isLoading: Boolean): WeeklyGoalsUiState {
        val today = today()
        val mindsetCards = local.mindsets.associateBy({ mindsetKey(it.id) }) { WeeklyGoalsCard.MindsetCard(it) }
        val goalCards = goals.associateBy({ goalKey(it.id) }) { goal ->
            WeeklyGoalsCard.GoalCard(
                goal = goal,
                description = local.descriptions[goal.id] ?: preferences.goalDescription(goal.id),
                descriptionExpanded = isDescriptionExpanded(goal.id, local),
                canCheckToday = goal.lastCheckedDate != today.toString() &&
                    goal.completedDays < goal.frequency + MAX_OVER_TARGET,
            )
        }
        val order = cardOrder(local.order, mindsetCards.keys.toList(), goalCards.keys.toList())
        return WeeklyGoalsUiState(
            today = today,
            cards = order.map { key -> mindsetCards[key] ?: goalCards.getValue(key) },
            daysRemaining = daysRemainingInWeek(today),
            weekCelebrated = local.weekCelebrated,
            showWeekCompleted = local.showWeekCompleted,
            isLoading = isLoading,
            message = local.message,
        )
    }

    /**
     * Runs [change] on the goal as last saved, one change at a time, so quick taps
     * never undo each other. [change] also gets every goal and today's date.
     */
    private fun changeGoal(
        goalId: Long,
        change: suspend (goal: WeeklyGoal, goals: List<WeeklyGoal>, today: LocalDate) -> Unit,
    ) = launchCatching {
        goalChanges.withLock {
            val goals = repository.getGoals().map(WeeklyGoal::withRemainingFromDays)
            val goal = goals.firstOrNull { it.id == goalId } ?: return@withLock
            change(goal, goals, today())
        }
    }

    /** Confetti when [after] reaches its target; the "Week Completed!" dialog when every goal has. */
    private fun celebrate(before: WeeklyGoal, after: WeeklyGoal, goals: List<WeeklyGoal>, today: LocalDate) {
        if (before.remaining > 0 && after.remaining == 0) {
            local.update { it.copy(message = WeeklyGoalsMessage.GoalCompleted) }
        }
        if (goals.all { goal -> (if (goal.id == after.id) after else goal).remaining == 0 }) {
            preferences.celebrateWeek(today)
            local.update { it.copy(weekCelebrated = true, showWeekCompleted = true) }
        }
    }

    private fun isDescriptionExpanded(goalId: Long, local: LocalState): Boolean =
        local.descriptionsExpanded[goalId] ?: preferences.isGoalExpanded(goalId)

    /** The cards' keys as shown now. */
    private fun shownOrder(state: LocalState): List<String> =
        cardOrder(state.order, state.mindsets.map { mindsetKey(it.id) }, shownGoalKeys)

    private fun saveMindsets() {
        val mindsets = local.value.mindsets
        preferences.saveMindsets(mindsets.map { it.text }, mindsets.map { it.expanded })
    }

    private fun saveOrder(keys: List<String>) {
        if (keys == savedOrder) return
        preferences.setCardOrder(keys)
        savedOrder = keys
    }

    private fun today(): LocalDate = LocalDate.now(clock)

    private fun launchCatching(block: suspend () -> Unit) {
        viewModelScope.launch {
            runCatching { block() }.onFailure { showError(it, "Could not save the change") }
        }
    }

    private fun showError(throwable: Throwable, fallback: String) {
        local.update { it.copy(message = WeeklyGoalsMessage.Error(throwable.message ?: fallback)) }
    }

    /** What the screen changes outside Room. */
    private data class LocalState(
        val mindsets: List<Mindset>,
        /** Descriptions saved since the screen was last [shown], by goal ID. The rest are read from preferences. */
        val descriptions: Map<Long, String> = emptyMap(),
        /** Descriptions opened or closed since then, by goal ID. */
        val descriptionsExpanded: Map<Long, Boolean> = emptyMap(),
        /** Goes up each time the screen is [shown], so the cards are made again. */
        val timesShown: Int = 0,
        /** The order last set on this screen. Cards not in it go after it (see [cardOrder]). */
        val order: List<String>,
        val weekCelebrated: Boolean,
        val showWeekCompleted: Boolean = false,
        val message: WeeklyGoalsMessage? = null,
    )

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        /** The check that marks today done hides once a goal is this many days over its target. */
        private const val MAX_OVER_TARGET = 20

        /** Factory so the screen can hand in the dependencies from the [com.example.multi.di.ServiceLocator]. */
        fun factory(
            repository: WeeklyGoalsRepository,
            preferences: WeeklyGoalsPreferences,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(WeeklyGoalsViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return WeeklyGoalsViewModel(repository, preferences, reading = ServiceLocator.reading) as T
                }
            }
    }
}

/**
 * New goals added on this screen have always started with dots, while a new week
 * starts with dashes ([com.example.multi.DEFAULT_DAY_STATES]). Both show as days
 * still to come.
 */
internal const val NEW_GOAL_DAY_STATES = "......."

internal fun mindsetKey(id: Long): String = "M:$id"

internal fun goalKey(id: Long): String = "G:$id"

/**
 * The order of the cards: [saved] first, without cards that are gone, then the
 * mindsets not in it, then the goals not in it, each in their own order.
 */
internal fun cardOrder(saved: List<String>, mindsetKeys: List<String>, goalKeys: List<String>): List<String> {
    val existing = (mindsetKeys + goalKeys).toSet()
    val kept = saved.filter { it in existing }.distinct()
    val keptSet = kept.toSet()
    return kept + mindsetKeys.filterNot { it in keptSet } + goalKeys.filterNot { it in keptSet }
}

/** 0 for Sunday through 6 for Saturday, the index into [WeeklyGoal.dayStates]. */
private fun dayIndex(date: LocalDate): Int = date.dayOfWeek.value % 7

private fun dayOfThisWeek(today: LocalDate, dayIndex: Int): LocalDate = startOfWeek(today).plusDays(dayIndex.toLong())

/** This goal with day [dayIndex] set to [state] and what is left worked out again. */
private fun WeeklyGoal.withDay(dayIndex: Int, state: Char): WeeklyGoal {
    val days = dayStates.toCharArray()
    days[dayIndex] = state
    return copy(dayStates = String(days)).withRemainingFromDays()
}

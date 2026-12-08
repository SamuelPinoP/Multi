package com.example.multi.ui.goals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.DailyCompletion
import com.example.multi.WeeklyGoal
import com.example.multi.data.WeeklyGoalsRepository
import com.example.multi.weekNumber
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** Immutable snapshot the goals calendar renders from. */
data class GoalsCalendarUiState(
    /** The days goals were done, by date, from a year before today to a year after. */
    val completionsByDate: Map<LocalDate, List<DailyCompletion>> = emptyMap(),
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    /** A goal was just added: the screen opens Weekly Goals, as it always has. */
    val openWeeklyGoals: Boolean = false,
) {
    /** The goals done on [date], in the order they were saved. */
    fun completionsOn(date: LocalDate): List<DailyCompletion> = completionsByDate[date].orEmpty()
}

/**
 * Owns the goals calendar: the days goals were done, and adding a goal.
 *
 * When the screen opens, it starts the new week, as Weekly Goals does, then marks
 * this week's earlier days that were never marked as missed: the calendar has
 * always done both. The days come from a Room [Flow], so a day marked done on
 * Weekly Goals shows when you come back.
 *
 * @param clock injected so tests can choose the day; every date is read from it.
 */
class GoalsCalendarViewModel(
    private val repository: WeeklyGoalsRepository,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ViewModel() {

    private val errorMessage = MutableStateFlow<String?>(null)
    private val openWeeklyGoals = MutableStateFlow(false)

    private val completions: Flow<Map<LocalDate, List<DailyCompletion>>> = flow {
        val today = today()
        emitAll(repository.observeCompletions(today.minusMonths(MONTHS_AROUND_TODAY), today.plusMonths(MONTHS_AROUND_TODAY)))
    }.map(::completionsByDate)
        .catch { throwable ->
            showError(throwable, "Could not load the calendar")
            emit(emptyMap())
        }

    val uiState: StateFlow<GoalsCalendarUiState> =
        combine(completions, errorMessage, openWeeklyGoals) { completions, errorMessage, openWeeklyGoals ->
            GoalsCalendarUiState(
                completionsByDate = completions,
                isLoading = false,
                errorMessage = errorMessage,
                openWeeklyGoals = openWeeklyGoals,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = GoalsCalendarUiState(),
        )

    init {
        viewModelScope.launch {
            runCatching {
                val today = today()
                repository.closeFinishedWeeks(today)
                markEarlierDaysMissed(repository.getGoals(), today).forEach { repository.update(it) }
            }.onFailure { showError(it, "Could not start the new week") }
        }
    }

    /**
     * Adds a goal for this week with no days marked, as the calendar always has,
     * then asks the screen to open Weekly Goals.
     */
    fun addGoal(header: String, frequency: Int) {
        viewModelScope.launch {
            runCatching {
                repository.insert(WeeklyGoal(header = header, frequency = frequency, weekNumber = weekNumber(today())))
            }.onSuccess { openWeeklyGoals.value = true }
                .onFailure { showError(it, "Could not save the goal") }
        }
    }

    /** The screen has opened Weekly Goals. */
    fun consumeOpenWeeklyGoals() {
        openWeeklyGoals.value = false
    }

    fun consumeError() {
        errorMessage.value = null
    }

    private fun today(): LocalDate = LocalDate.now(clock)

    private fun showError(throwable: Throwable, fallback: String) {
        errorMessage.value = throwable.message ?: fallback
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        /** The calendar shows the days goals were done this many months either side of today. */
        private const val MONTHS_AROUND_TODAY = 12L

        /** Factory so the Activity can hand in the repository from the [com.example.multi.di.ServiceLocator]. */
        fun factory(repository: WeeklyGoalsRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(GoalsCalendarViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return GoalsCalendarViewModel(repository) as T
                }
            }
    }
}

/**
 * The days goals were done, by date, each day's in the order given. Rows whose
 * date isn't an ISO date are left out: the calendar never showed them.
 */
internal fun completionsByDate(completions: List<DailyCompletion>): Map<LocalDate, List<DailyCompletion>> =
    completions.mapNotNull { completion -> completion.date()?.let { date -> date to completion } }
        .groupBy(keySelector = { it.first }, valueTransform = { it.second })

private fun DailyCompletion.date(): LocalDate? =
    try {
        LocalDate.parse(completionDate)
    } catch (_: DateTimeParseException) {
        null
    }

/**
 * The goals that have days before [today] in its week (Sunday to Saturday) still
 * unmarked ('-'), with those days marked missed ('M'). Goals with nothing to mark
 * are left out. Days done or already missed, today, the days to come, and dots
 * ('.', how goals added on the Weekly Goals screen start) stay as they are.
 */
internal fun markEarlierDaysMissed(goals: List<WeeklyGoal>, today: LocalDate): List<WeeklyGoal> {
    val todayIndex = today.dayOfWeek.value % 7 // 0 is Sunday, as in WeeklyGoal.dayStates
    return goals.mapNotNull { goal ->
        val days = goal.dayStates.mapIndexed { i, day -> if (i < todayIndex && day == '-') 'M' else day }
            .joinToString(separator = "")
        if (days == goal.dayStates) null else goal.copy(dayStates = days)
    }
}

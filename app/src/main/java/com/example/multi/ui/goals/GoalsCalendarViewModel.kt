package com.example.multi.ui.goals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.DailyCompletion
import com.example.multi.WeeklyGoal
import com.example.multi.data.WeeklyGoalsRepository
import com.example.multi.di.ServiceLocator
import com.example.multi.startOfWeek
import com.example.multi.ui.Reading
import com.example.multi.ui.calendar.calendarRange
import com.example.multi.ui.orElse
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** A goal done on a day, with how many [daysDone] it has that week, and the [target] it has now, unless it's gone. */
data class GoalDone(val goalId: Long, val name: String, val daysDone: Int, val target: Int?) {

    /** "1 of 3 this week" for the week it is, or "3 days that week". */
    fun weekText(isThisWeek: Boolean): String = when {
        !isThisWeek -> "${days(daysDone)} that week"
        target == null -> "${days(daysDone)} this week"
        else -> "${daysDone.coerceAtMost(target)} of $target this week"
    }

    private fun days(count: Int): String = if (count == 1) "1 day" else "$count days"
}

/** Immutable snapshot the calendar's goals render from. */
data class GoalsCalendarUiState(
    /** The days goals were done, by date, as far as the calendar goes. */
    val completionsByDate: Map<LocalDate, List<DailyCompletion>> = emptyMap(),
    /** How many days a week each goal is for, by its ID. */
    val targets: Map<Long, Int> = emptyMap(),
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
) {
    /** The goals done on [date], in the order they were saved. */
    fun completionsOn(date: LocalDate): List<DailyCompletion> = completionsByDate[date].orEmpty()

    /** The goals done on [date], as the calendar lists them. Goals' weeks run from Sunday to Saturday. */
    fun goalsDoneOn(date: LocalDate): List<GoalDone> {
        val sunday = startOfWeek(date)
        val week = (0L..6L).flatMap { completionsOn(sunday.plusDays(it)) }
        return completionsOn(date).map { done ->
            GoalDone(done.goalId, done.goalHeader, week.count { it.goalId == done.goalId }, targets[done.goalId])
        }
    }
}

/**
 * Owns the days that goals were done, for the calendar's Goals view (#761).
 *
 * When the view opens, it starts the new week, as Weekly Goals does, then marks
 * this week's earlier days that were never marked as missed: the calendar has
 * always done both. The days come from a Room [Flow], so a day marked done on
 * Weekly Goals shows when you come back.
 *
 * @param clock injected so tests can choose the day; every date is read from it.
 */
class GoalsCalendarViewModel(
    private val repository: WeeklyGoalsRepository,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val reading: Reading = Reading(),
) : ViewModel() {

    private val errorMessage = MutableStateFlow<String?>(null)

    private val completions: Flow<Map<LocalDate, List<DailyCompletion>>> = reading.of {
        flow {
            val days = calendarRange(today())
            emitAll(repository.observeCompletions(days.start, days.endInclusive))
        }.map(::completionsByDate)
    }.onEach { it.onFailure { throwable -> showError(throwable, "Could not load the calendar") } }.orElse(emptyMap())

    private val targets: Flow<Map<Long, Int>> = reading.of {
        repository.observeGoals().map { goals -> goals.associate { it.id to it.frequency } }
    }.onEach { it.onFailure { throwable -> showError(throwable, "Could not load the goals") } }.orElse(emptyMap())

    val uiState: StateFlow<GoalsCalendarUiState> =
        combine(completions, targets, errorMessage) { completions, targets, errorMessage ->
            GoalsCalendarUiState(
                completionsByDate = completions,
                targets = targets,
                isLoading = false,
                errorMessage = errorMessage,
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

    fun consumeError() {
        errorMessage.value = null
    }

    private fun today(): LocalDate = LocalDate.now(clock)

    private fun showError(throwable: Throwable, fallback: String) {
        errorMessage.value = throwable.message ?: fallback
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        /** Factory so the screen can hand in the repository from the [com.example.multi.di.ServiceLocator]. */
        fun factory(repository: WeeklyGoalsRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(GoalsCalendarViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return GoalsCalendarViewModel(repository, reading = ServiceLocator.reading) as T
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

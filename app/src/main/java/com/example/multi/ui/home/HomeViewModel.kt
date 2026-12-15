package com.example.multi.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.Event
import com.example.multi.WeeklyGoal
import com.example.multi.data.EventsRepository
import com.example.multi.data.NotesRepository
import com.example.multi.data.WeeklyGoalsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** The home screen's events: how many are today and this week. */
data class EventsSummary(
    val todayCount: Int = 0,
    val weekCount: Int = 0,
)

/** The home screen's goals: this week's days done out of the days planned. */
data class GoalsSummary(
    val completed: Int = 0,
    val total: Int = 0,
) {
    val cappedCompleted: Int = completed.coerceAtMost(total)
    val percent: Int = if (total <= 0) 0 else (cappedCompleted * 100) / total
}

/** Immutable snapshot the home screen renders from. */
data class HomeUiState(
    val notesCount: Int = 0,
    val events: EventsSummary = EventsSummary(),
    val goals: GoalsSummary = GoalsSummary(),
)

/**
 * Counts [events] on [today] and in its week, Monday to Sunday. A recurring
 * event ("Every Monday and Thursday") counts once for each of its days, and
 * events without a date or with one that doesn't parse don't count.
 */
fun summarizeEvents(events: List<Event>, today: LocalDate): EventsSummary {
    val todayDay = today.dayOfWeek
    val startOfWeek = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val endOfWeek = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
    var todayCount = 0
    var weekCount = 0

    events.forEach { event ->
        val rawDate = event.date?.trim().orEmpty()
        if (rawDate.isEmpty()) return@forEach

        if (rawDate.startsWith("Every", ignoreCase = true)) {
            val normalized = rawDate.lowercase(Locale.ENGLISH)
            val matchingDays = DayOfWeek.values().filter { day ->
                val name = day.getDisplayName(TextStyle.FULL, Locale.ENGLISH).lowercase(Locale.ENGLISH)
                normalized.contains(name)
            }
            if (matchingDays.contains(todayDay)) {
                todayCount += 1
            }
            weekCount += matchingDays.size
        } else {
            val parsed = runCatching { LocalDate.parse(rawDate) }.getOrNull()
            if (parsed != null) {
                if (parsed == today) {
                    todayCount += 1
                }
                if (!parsed.isBefore(startOfWeek) && !parsed.isAfter(endOfWeek)) {
                    weekCount += 1
                }
            }
        }
    }
    return EventsSummary(todayCount = todayCount, weekCount = weekCount)
}

/** Adds up [goals]' days done this week, each capped at its frequency, out of their frequencies. */
fun summarizeGoals(goals: List<WeeklyGoal>): GoalsSummary {
    var completed = 0
    var total = 0
    goals.forEach { goal ->
        val frequency = goal.frequency.coerceAtLeast(0)
        val done = goal.dayStates.count { it == 'C' }.coerceAtMost(frequency)
        completed += done
        total += frequency
    }
    return GoalsSummary(completed = completed, total = total)
}

/** "Good morning", "Good afternoon" or "Good evening", for [time]. */
fun greeting(time: LocalTime): String = when (time.hour) {
    in 5..11 -> "Good morning"
    in 12..17 -> "Good afternoon"
    else -> "Good evening"
}

/** The home screen's line on [events]: "2 today · 5 this week", or that there are none. */
fun eventsLine(events: EventsSummary): String =
    if (events.weekCount == 0 && events.todayCount == 0) "No events this week" else "${events.todayCount} today · ${events.weekCount} this week"

/** The home screen's line on [goals]: "3 of 7 days done this week", or that there are none. */
fun goalsLine(goals: GoalsSummary): String =
    if (goals.total == 0) "No goals this week" else "${goals.cappedCompleted} of ${goals.total} days done this week"

/** The home screen's line on the notes: "12 notes", "1 note", or that there are none. */
fun notesLine(count: Int): String = when (count) {
    0 -> "No notes yet"
    1 -> "1 note"
    else -> "$count notes"
}

/**
 * Owns the home screen's data: the number of notes, the events today and this
 * week, and this week's goals.
 */
class HomeViewModel(
    notesRepository: NotesRepository,
    eventsRepository: EventsRepository,
    weeklyGoalsRepository: WeeklyGoalsRepository,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ViewModel() {

    // A slice that can't be read shows its empty value, instead of closing the app.
    val uiState: StateFlow<HomeUiState> =
        combine(
            notesRepository.observeCount().catch { emit(0) },
            eventsRepository.observeEvents()
                .map { summarizeEvents(it, LocalDate.now(clock)) }
                .catch { emit(EventsSummary()) },
            weeklyGoalsRepository.observeGoals()
                .map(::summarizeGoals)
                .catch { emit(GoalsSummary()) },
            ::HomeUiState,
        ).stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = HomeUiState(),
        )

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        /** Factory so the screen can hand in the repositories from the [com.example.multi.di.ServiceLocator]. */
        fun factory(
            notesRepository: NotesRepository,
            eventsRepository: EventsRepository,
            weeklyGoalsRepository: WeeklyGoalsRepository,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(HomeViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return HomeViewModel(notesRepository, eventsRepository, weeklyGoalsRepository) as T
                }
            }
    }
}

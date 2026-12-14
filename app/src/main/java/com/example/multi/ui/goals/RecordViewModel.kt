package com.example.multi.ui.goals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.WeeklyGoalRecord
import com.example.multi.data.WeeklyGoalsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate

/** One past week on the Record screen: its dates (ISO, Sunday to Saturday) and how each goal did. */
data class PastWeek(
    val weekStart: String,
    val weekEnd: String,
    val records: List<WeeklyGoalRecord>,
)

/** Immutable snapshot the Record screen renders from. */
data class RecordUiState(
    /** The newest week first. */
    val weeks: List<PastWeek> = emptyList(),
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
) {
    val isEmpty: Boolean get() = !isLoading && weeks.isEmpty()
}

/**
 * Owns the Record screen: the past weeks the goals were closed into, and deleting them.
 *
 * @param clock injected so tests can choose the day.
 */
class RecordViewModel(
    private val repository: WeeklyGoalsRepository,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ViewModel() {

    private val errorMessage = MutableStateFlow<String?>(null)

    private val records = flow {
        // Start the new week first: the app can open here before Weekly Goals does it (#756).
        runCatching { repository.closeFinishedWeeks(LocalDate.now(clock)) }
            .onFailure { errorMessage.value = it.message ?: "Could not start the new week" }
        emitAll(repository.observeRecords())
    }.catch { throwable ->
        errorMessage.value = throwable.message ?: "Could not load past weeks"
        emit(emptyList())
    }

    val uiState: StateFlow<RecordUiState> =
        combine(records, errorMessage) { records, errorMessage ->
            RecordUiState(weeks = pastWeeks(records), isLoading = false, errorMessage = errorMessage)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = RecordUiState(),
        )

    /** Removes one goal's past week for good. */
    fun delete(record: WeeklyGoalRecord) {
        viewModelScope.launch {
            runCatching { repository.deleteRecord(record) }
                .onFailure { errorMessage.value = it.message ?: "Could not delete the record" }
        }
    }

    fun consumeError() {
        errorMessage.value = null
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        /** Factory so the screen can hand in the repository from the [com.example.multi.di.ServiceLocator]. */
        fun factory(repository: WeeklyGoalsRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(RecordViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return RecordViewModel(repository) as T
                }
            }
    }
}

/** Groups [records] by week, keeping their order, so the weeks stay newest first. */
internal fun pastWeeks(records: List<WeeklyGoalRecord>): List<PastWeek> =
    records.groupBy { it.weekStart to it.weekEnd }
        .map { (week, weekRecords) -> PastWeek(week.first, week.second, weekRecords) }

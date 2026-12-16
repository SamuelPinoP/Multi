package com.example.multi.ui.events

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.Event
import com.example.multi.data.DraftStore
import com.example.multi.data.EventReminders
import com.example.multi.data.EventsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** How saving a new event went. */
sealed interface CreateEventResult {
    /** Saved. [event] has its new ID, and its reminder is scheduled if it has a reminder time. */
    data class Created(val event: Event) : CreateEventResult

    /** The reminder couldn't be scheduled, so the event wasn't kept. */
    data object ReminderFailed : CreateEventResult

    /** Android 12 or newer needs the "Alarms & reminders" permission before an event with a reminder is saved. */
    data object ExactAlarmPermissionNeeded : CreateEventResult
    data class Error(val text: String) : CreateEventResult
}

/**
 * Saves the new [event] in [repository]. When it has a reminder time, its
 * reminder is scheduled with [reminders] too, and the event is kept only if
 * that works. The new-event form and the AI bar (#759) save events this way.
 */
suspend fun createEvent(event: Event, repository: EventsRepository, reminders: EventReminders): CreateEventResult {
    val withReminder = event.notificationEnabled
    if (withReminder && !reminders.canScheduleExactAlarms()) {
        return CreateEventResult.ExactAlarmPermissionNeeded
    }
    val saved = event.copy(id = repository.insert(event))
    if (!withReminder || reminders.schedule(saved)) {
        return CreateEventResult.Created(saved)
    }
    reminders.cancel(saved)
    repository.delete(saved)
    return CreateEventResult.ReminderFailed
}

/** Immutable snapshot the new-event dialog renders from. */
data class CreateEventUiState(
    /** The last save's outcome, until the dialog has shown it. */
    val result: CreateEventResult? = null,
)

/**
 * Saves the events made in `CreateEventDialog`, which the Events list and the
 * calendar screens share. Each of those screens holds one; the dialog keeps
 * the form's text and reports what to save. Once an event is saved, the form's
 * draft goes from [drafts], also when the dialog closed meanwhile, so the form
 * doesn't offer it again.
 */
class CreateEventViewModel(
    private val repository: EventsRepository,
    private val reminders: EventReminders,
    private val drafts: DraftStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(CreateEventUiState())
    val uiState: StateFlow<CreateEventUiState> = _uiState.asStateFlow()

    /** Goes up each time a dialog closes, so a save still running then doesn't report to the next dialog. */
    private var dialogGeneration = 0

    /**
     * Saves [event]. When it has a reminder time, its reminder is scheduled too,
     * and the event is kept only if that works.
     */
    fun create(event: Event) {
        val generation = dialogGeneration
        viewModelScope.launch {
            val result = runCatching { save(event) }
                .getOrElse { CreateEventResult.Error(it.message ?: "Could not save the event") }
            if (generation == dialogGeneration) {
                _uiState.value = CreateEventUiState(result)
            }
        }
    }

    /** The dialog has shown [CreateEventUiState.result]. */
    fun consumeResult() {
        _uiState.value = CreateEventUiState()
    }

    /** The dialog closed. A save still running finishes, but its result is dropped. */
    fun onDialogClosed() {
        dialogGeneration++
        consumeResult()
    }

    private suspend fun save(event: Event): CreateEventResult =
        createEvent(event, repository, reminders).also { if (it is CreateEventResult.Created) drafts.drop(NEW_EVENT_BOX) }

    companion object {
        /** Factory so a screen can hand in the dependencies from the [com.example.multi.di.ServiceLocator]. */
        fun factory(repository: EventsRepository, reminders: EventReminders, drafts: DraftStore): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(CreateEventViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return CreateEventViewModel(repository, reminders, drafts) as T
                }
            }
    }
}

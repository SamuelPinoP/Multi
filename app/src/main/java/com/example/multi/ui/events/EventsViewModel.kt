package com.example.multi.ui.events

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.Event
import com.example.multi.Note
import com.example.multi.data.EventReminders
import com.example.multi.data.EventsRepository
import com.example.multi.data.NotesRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the Events screen tells the person after an action. */
sealed interface EventsMessage {
    data object NotificationScheduled : EventsMessage
    data object NotificationUpdated : EventsMessage
    data object NotificationRemoved : EventsMessage
    data object NotificationFailed : EventsMessage

    /** Android 12 or newer needs the "Alarms & reminders" permission first. */
    data object ExactAlarmPermissionNeeded : EventsMessage
    data class Error(val text: String) : EventsMessage
}

/** Immutable snapshot the Events screen renders from. */
data class EventsUiState(
    val events: List<Event> = emptyList(),
    /** Each event's attached note, by event ID. Only notes with text count. */
    val attachedNotes: Map<Long, Note> = emptyMap(),
    val isLoading: Boolean = true,
    val message: EventsMessage? = null,
    /** A note just attached to an event, for the screen to open in the editor. */
    val noteToOpen: Note? = null,
) {
    val isEmpty: Boolean get() = !isLoading && events.isEmpty()

    /** The events a note can still be attached to. */
    val eventsWithoutNote: List<Event> get() = events.filter { it.id !in attachedNotes }
}

/**
 * Owns the Events list's state and logic: editing, the trash, reminders and
 * attached notes. The list comes from Room [kotlinx.coroutines.flow.Flow]s, so
 * changes made on other screens (the calendar, the trash, the note editor)
 * show up without reloading.
 */
class EventsViewModel(
    private val eventsRepository: EventsRepository,
    private val notesRepository: NotesRepository,
    private val reminders: EventReminders,
    private val now: () -> Long = System::currentTimeMillis,
) : ViewModel() {

    private val message = MutableStateFlow<EventsMessage?>(null)
    private val noteToOpen = MutableStateFlow<Note?>(null)

    private val eventsStream = eventsRepository.observeEvents()
        .catch { throwable ->
            message.value = EventsMessage.Error(throwable.message ?: "Could not load events")
            emit(emptyList())
        }

    private val attachedNotesStream = notesRepository.observeNotes()
        .map(::attachedNotes)
        .catch { emit(emptyMap()) }

    val uiState: StateFlow<EventsUiState> =
        combine(eventsStream, attachedNotesStream, message, noteToOpen) { events, attachedNotes, message, noteToOpen ->
            EventsUiState(
                events = events,
                attachedNotes = attachedNotes,
                isLoading = false,
                message = message,
                noteToOpen = noteToOpen,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = EventsUiState(),
        )

    /** Saves the details changed in the event dialog, which opened with [event]. The reminder is left as it was. */
    fun edit(event: Event, title: String, description: String, date: String?, address: String?) =
        launchCatching {
            eventsRepository.update(
                event.copy(title = title, description = description, date = date, address = address),
                from = event,
            )
        }

    /** Cancels [event]'s reminder and moves it to the trash. */
    fun moveToTrash(event: Event) = launchCatching {
        reminders.cancel(event)
        eventsRepository.moveToTrash(event)
    }

    fun removeNotification(event: Event) = launchCatching {
        reminders.cancel(event)
        eventsRepository.update(
            event.copy(notificationHour = null, notificationMinute = null, notificationEnabled = false),
            from = event,
        )
        message.value = EventsMessage.NotificationRemoved
    }

    /** Adds or changes [event]'s reminder. The new time is saved only if the reminder could be scheduled. */
    fun setNotificationTime(event: Event, hour: Int, minute: Int) = launchCatching {
        if (!reminders.canScheduleExactAlarms()) {
            message.value = EventsMessage.ExactAlarmPermissionNeeded
            return@launchCatching
        }
        val hadReminder = event.getFormattedNotificationTime() != null
        val updated = event.copy(notificationHour = hour, notificationMinute = minute, notificationEnabled = true)
        message.value = if (reminders.schedule(updated)) {
            eventsRepository.update(updated, from = event)
            if (hadReminder) EventsMessage.NotificationUpdated else EventsMessage.NotificationScheduled
        } else {
            EventsMessage.NotificationFailed
        }
    }

    /** Creates an empty note attached to [event]; [EventsUiState.noteToOpen] then asks the screen to open it. */
    fun attachNote(event: Event) = launchCatching {
        val time = now()
        val note = Note(
            header = event.title,
            content = "",
            created = time,
            lastOpened = time,
            attachmentUri = "$EVENT_NOTE_PREFIX${event.id}",
        )
        noteToOpen.value = note.copy(id = notesRepository.insert(note))
    }

    fun consumeMessage() {
        message.value = null
    }

    fun consumeNoteToOpen() {
        noteToOpen.value = null
    }

    private fun launchCatching(block: suspend () -> Unit) {
        viewModelScope.launch {
            runCatching { block() }
                .onFailure { message.value = EventsMessage.Error(it.message ?: "Could not save the change") }
        }
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        /** Factory so the screen can hand in the dependencies from the [com.example.multi.di.ServiceLocator]. */
        fun factory(
            eventsRepository: EventsRepository,
            notesRepository: NotesRepository,
            reminders: EventReminders,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(EventsViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return EventsViewModel(eventsRepository, notesRepository, reminders) as T
                }
            }
    }
}

/** A note is attached to an event when its attachment is "event:<event ID>". */
private const val EVENT_NOTE_PREFIX = "event:"

/**
 * Each event's attached note, by event ID. Notes without text don't count. If
 * several notes are attached to one event, the last one in [notes] wins, as on
 * the screen before it had a ViewModel.
 */
internal fun attachedNotes(notes: List<Note>): Map<Long, Note> =
    notes.mapNotNull { note ->
        note.attachmentUri
            ?.takeIf { it.startsWith(EVENT_NOTE_PREFIX) && note.content.isNotBlank() }
            ?.removePrefix(EVENT_NOTE_PREFIX)
            ?.toLongOrNull()
            ?.let { eventId -> eventId to note }
    }.toMap()

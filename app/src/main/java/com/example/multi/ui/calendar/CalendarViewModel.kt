package com.example.multi.ui.calendar

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.multi.Event
import com.example.multi.Task
import com.example.multi.data.EventsRepository
import com.example.multi.data.NotesRepository
import com.example.multi.data.TasksRepository
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.Reading
import com.example.multi.ui.events.attachedNoteTitles
import com.example.multi.ui.home.everyMinute
import com.example.multi.ui.orElse
import com.example.multi.util.EventDate
import com.example.multi.util.toDayOrNull
import com.kizitonwose.calendar.core.firstDayOfWeekFromLocale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * Immutable snapshot the Calendar tab renders from (#761).
 *
 * @property selected the day selected, which the week or the month on screen has.
 * @property days what is on each day.
 * @property agenda the days the Agenda view lists, from [selected] on.
 * @property noteTitles the titles of the notes that events have, by the event's ID.
 * @property summary the line under the title, or empty until the events are read.
 * @property loadFailed the events couldn't be read. The tasks still show on their days.
 */
data class CalendarUiState(
    val view: CalendarView,
    val today: LocalDate,
    val selected: LocalDate = today,
    val firstDayOfWeek: DayOfWeek = DayOfWeek.SUNDAY,
    val isLoading: Boolean = true,
    val loadFailed: Boolean = false,
    val days: CalendarDays = CalendarDays(),
    val agenda: Agenda = Agenda(),
    val noteTitles: Map<Long, String> = emptyMap(),
    val summary: String = "",
)

/**
 * Owns the Calendar tab (#761): its three views, the day selected, and what is
 * on each day. Everything follows the events, tasks and notes as they change
 * anywhere in the app, and today follows the clock while the calendar is open.
 *
 * The view and the day are kept in [state], so they come back with the screen
 * after Android ends the app's process.
 *
 * @param startView the view it opens on.
 * @param startDay the day it opens on, such as a reminder's, or null for today.
 * @param showsTasks whether tasks show on their due day, as Settings says.
 * @param minutes ticks when the minute changes: tests tick it themselves.
 * @param firstDayOfWeek the day that weeks start on where the person lives.
 */
class CalendarViewModel(
    events: EventsRepository,
    tasks: TasksRepository,
    notes: NotesRepository,
    showsTasks: Flow<Boolean>,
    private val state: SavedStateHandle,
    startView: CalendarView,
    startDay: LocalDate? = null,
    private val clock: Clock = Clock.systemDefaultZone(),
    minutes: Flow<Unit> = everyMinute(clock),
    private val firstDayOfWeek: DayOfWeek = firstDayOfWeekFromLocale(),
    private val reading: Reading = Reading(),
) : ViewModel() {

    /** The days the calendar goes to, for as long as it's open. */
    val range: ClosedRange<LocalDate> = calendarRange(today())

    private class Place(val view: CalendarView, val selected: LocalDate, val today: LocalDate, val agendaDays: Int)

    private val view: StateFlow<String> = state.getStateFlow(VIEW, startView.name)

    // Empty for today, so a calendar left open on today shows the new day after midnight.
    private val selected: StateFlow<String> = state.getStateFlow(SELECTED, startDay?.takeIf { it != today() }?.toString().orEmpty())
    private val agendaDays = MutableStateFlow(AGENDA_DAYS)
    private val shown = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private val today: Flow<LocalDate> = merge(minutes, shown).onStart { emit(Unit) }.map { today() }.distinctUntilChanged()

    private val place: Flow<Place> = combine(view, selected, today, agendaDays) { view, selected, today, agendaDays ->
        Place(viewOf(view), selectedDay(selected, today), today, agendaDays)
    }

    /** What is on each day, [withoutEvents] when those couldn't be read. */
    private class Days(val days: CalendarDays, val withoutEvents: Boolean)

    private val days: Flow<Days> = combine(
        reading.of { events.observeEvents() },
        reading.of { tasks.observeTasks() }.orElse(emptyList()),
        showsTasks,
    ) { events: Result<List<Event>>, tasks: List<Task>, showsTasks ->
        Days(CalendarDays(events.getOrDefault(emptyList()), if (showsTasks) tasks else emptyList()), withoutEvents = events.isFailure)
    }

    private val noteTitles: Flow<Map<Long, String>> =
        reading.of { notes.observeNotes().map(::attachedNoteTitles) }.orElse(emptyMap())

    val uiState: StateFlow<CalendarUiState> =
        combine(place, days, noteTitles) { place, read, noteTitles ->
            val days = read.days
            CalendarUiState(
                view = place.view,
                today = place.today,
                selected = place.selected,
                firstDayOfWeek = firstDayOfWeek,
                isLoading = false,
                loadFailed = read.withoutEvents,
                days = days,
                agenda = days.agenda(place.selected, place.agendaDays, until = range.endInclusive),
                noteTitles = noteTitles,
                summary = if (read.withoutEvents) {
                    ""
                } else {
                    eventsSummary(
                        today = days.eventCount(place.today..place.today),
                        thisWeek = days.eventCount(weekOf(place.today, firstDayOfWeek)),
                    )
                },
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = CalendarUiState(
                view = viewOf(view.value),
                today = today(),
                selected = selectedDay(selected.value, today()),
                firstDayOfWeek = firstDayOfWeek,
            ),
        )

    /** Reads the events again, after they couldn't be. */
    fun retry() = reading.again()

    /** The calendar is in front again: today may have changed meanwhile. */
    fun shown() {
        shown.tryEmit(Unit)
    }

    /** Shows [view], on the same day. */
    fun show(view: CalendarView) {
        state[VIEW] = view.name
    }

    /** Selects [day], and the week or the month on screen turns to it. */
    fun select(day: LocalDate) {
        state[SELECTED] = if (day == today()) "" else day.toString()
        agendaDays.value = AGENDA_DAYS
    }

    /**
     * Selects a day that [event] is on, unless it's on the one selected: the
     * next one when it repeats. One without a date leaves the day as it is.
     */
    fun showDayOf(event: Event) {
        val today = today()
        if (EventDate.of(event.date)?.isOn(selectedDay(selected.value, today)) == true) return
        dayToShow(event, from = today)?.let { select(it) }
    }

    /** Lists more of the days that come after the ones in the agenda. */
    fun showLaterDays() = agendaDays.update { it + AGENDA_DAYS }

    private fun today(): LocalDate = LocalDate.now(clock)

    private fun viewOf(saved: String): CalendarView = CalendarView.entries.firstOrNull { it.name == saved } ?: CalendarView.AGENDA

    /** The day [saved], as far as the calendar goes, or [today]. */
    private fun selectedDay(saved: String, today: LocalDate): LocalDate = saved.toDayOrNull()?.coerceIn(range) ?: today

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        // Not the names of the screen's arguments, which the saved state starts with.
        private const val VIEW = "shownView"
        private const val SELECTED = "selectedDay"

        /** How many days with something on them the agenda lists, and how many more each time it's asked for later ones. */
        private const val AGENDA_DAYS = 30

        fun factory(
            context: Context,
            showsTasks: Flow<Boolean>,
            startView: CalendarView,
            startDay: LocalDate?,
        ): ViewModelProvider.Factory {
            val appContext = context.applicationContext
            return viewModelFactory {
                initializer {
                    CalendarViewModel(
                        events = ServiceLocator.provideEventsRepository(appContext),
                        tasks = ServiceLocator.provideTasksRepository(appContext),
                        notes = ServiceLocator.provideNotesRepository(appContext),
                        showsTasks = showsTasks,
                        state = createSavedStateHandle(),
                        startView = startView,
                        startDay = startDay,
                        reading = ServiceLocator.reading,
                    )
                }
            }
        }
    }
}

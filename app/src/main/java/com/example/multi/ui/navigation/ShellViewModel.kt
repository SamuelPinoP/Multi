package com.example.multi.ui.navigation

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.ThemeChoice
import com.example.multi.ThemePreferences
import com.example.multi.data.EventsRepository
import com.example.multi.data.NotesRepository
import com.example.multi.data.TasksRepository
import com.example.multi.data.chats.ChatsState
import com.example.multi.data.chats.ProjectChats
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.aibar.AiBarPlace
import com.example.multi.ui.aibar.AiBarPreferences
import com.example.multi.ui.calendar.CalendarPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Owns what the app's shell shows around every screen (#758): the theme,
 * which the menu's switch and Settings change, how many items the menu's
 * Trash holds and how many of its Chats have news (#858), where the AI bar
 * waits on the pages (#759), which the bar and Settings change, and whether
 * the calendar shows tasks (#761), which Settings changes.
 *
 * @param readTheme reads the person's [ThemeChoice], and [saveTheme] keeps a new one.
 * @param readAiBar reads where the person put the AI bar, and [saveAiBar] keeps a new place.
 * @param readCalendarTasks reads whether the calendar shows tasks, and [saveCalendarTasks] keeps a new choice.
 * @param chats null in a build without AI Multi's address, which then has no project chats.
 */
class ShellViewModel(
    readTheme: () -> ThemeChoice,
    private val saveTheme: (ThemeChoice) -> Unit,
    notesRepository: NotesRepository,
    eventsRepository: EventsRepository,
    tasksRepository: TasksRepository,
    readAiBar: () -> AiBarPlace,
    private val saveAiBar: (AiBarPlace) -> Unit,
    readCalendarTasks: () -> Boolean,
    private val saveCalendarTasks: (Boolean) -> Unit,
    chats: ProjectChats? = null,
) : ViewModel() {

    private val _theme = MutableStateFlow(readTheme())

    /** Light or dark, or as the phone is set. */
    val theme: StateFlow<ThemeChoice> = _theme.asStateFlow()

    /** How many notes, events and tasks the trash holds. A kind that can't be read counts nothing, instead of closing the app. */
    val trashCount: StateFlow<Int> =
        combine(
            notesRepository.observeTrash().map { it.size }.catch { emit(0) },
            eventsRepository.observeTrash().map { it.size }.catch { emit(0) },
            tasksRepository.observeTrash().map { it.size }.catch { emit(0) },
        ) { counts -> counts.sum() }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = 0,
        )

    /**
     * How many project chats have messages that the person hasn't seen, or null
     * while the app has no chats to offer: without a connection to an AI Multi
     * that has them.
     */
    val unreadChats: StateFlow<Int?> =
        combine(chats?.state ?: flowOf(ChatsState()), chats?.observeUnreadChats()?.catch { emit(0) } ?: flowOf(0)) { state, unread ->
            unread.takeIf { state.isOn }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = null,
        )

    fun choose(theme: ThemeChoice) {
        _theme.value = theme
        saveTheme(theme)
    }

    /** The menu's switch: the theme that isn't showing, which is dark when [isDark] is false. */
    fun switchTheme(isDark: Boolean) = choose(if (isDark) ThemeChoice.LIGHT else ThemeChoice.DARK)

    private val _aiBar = MutableStateFlow(readAiBar())

    /** Where the AI bar waits on the pages: a bar, a ✦ button, or nowhere. */
    val aiBar: StateFlow<AiBarPlace> = _aiBar.asStateFlow()

    fun placeAiBar(place: AiBarPlace) {
        _aiBar.value = place
        saveAiBar(place)
    }

    private val _calendarTasks = MutableStateFlow(readCalendarTasks())

    /** Whether the calendar shows tasks on their due day. */
    val calendarTasks: StateFlow<Boolean> = _calendarTasks.asStateFlow()

    fun showCalendarTasks(show: Boolean) {
        _calendarTasks.value = show
        saveCalendarTasks(show)
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        fun factory(context: Context): ViewModelProvider.Factory {
            val appContext = context.applicationContext
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(ShellViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return ShellViewModel(
                        readTheme = { ThemePreferences.choice(appContext) },
                        saveTheme = { ThemePreferences.setChoice(appContext, it) },
                        notesRepository = ServiceLocator.provideNotesRepository(appContext),
                        eventsRepository = ServiceLocator.provideEventsRepository(appContext),
                        tasksRepository = ServiceLocator.provideTasksRepository(appContext),
                        readAiBar = { AiBarPreferences.place(appContext) },
                        saveAiBar = { AiBarPreferences.setPlace(appContext, it) },
                        readCalendarTasks = { CalendarPreferences.showsTasks(appContext) },
                        saveCalendarTasks = { CalendarPreferences.setShowsTasks(appContext, it) },
                        chats = ServiceLocator.provideProjectChats(appContext),
                    ) as T
                }
            }
        }
    }
}
